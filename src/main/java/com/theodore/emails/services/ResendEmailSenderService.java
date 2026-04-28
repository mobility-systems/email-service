package com.theodore.emails.services;

import com.resend.Resend;
import com.resend.core.exception.ResendException;
import com.resend.services.emails.model.CreateEmailOptions;
import com.resend.services.emails.model.CreateEmailResponse;
import com.theodore.emails.exceptions.NonRetryableEmailException;
import com.theodore.emails.exceptions.RetryableEmailException;
import com.theodore.emails.models.EmailProperties;
import com.theodore.queue.common.emails.EmailDto;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ResendEmailSenderService implements EmailSenderService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ResendEmailSenderService.class);

    private final Resend resend;
    private final EmailProperties properties;
    private final Counter sentCounter;
    private final Counter failedCounter;

    public ResendEmailSenderService(Resend resend,
                                    EmailProperties properties,
                                    MeterRegistry meterRegistry) {
        this.resend = resend;
        this.properties = properties;
        this.sentCounter = Counter.builder("email.sent")
                .description("Emails sent successfully")
                .register(meterRegistry);
        this.failedCounter = Counter.builder("email.failed")
                .description("Emails that failed to send")
                .register(meterRegistry);
    }

    @Override
    @CircuitBreaker(name = "resend", fallbackMethod = "circuitBreakerFallback")
    public void send(EmailDto email) {

        var builder = CreateEmailOptions.builder()
                .from(properties.resend().fromAddress())
                .to(email.to()) // put here your email (the one you registered on resend)
                .subject(email.subject())
                .text(email.body());

        try {
            CreateEmailResponse response = resend.emails().send(builder.build());
            sentCounter.increment();

            LOGGER.atInfo()
                    .setMessage("Email sent successfully. Resend ID: {}, to: {}, subject: {}")
                    .addArgument(response::getId)
                    .addArgument(() -> String.join(", ", email.to()))
                    .addArgument(email::subject)
                    .log();

        } catch (ResendException e) {
            failedCounter.increment();
            classifyAndThrow(e, email);
        }
    }

    private void classifyAndThrow(ResendException e, EmailDto email) {
        String message = e.getMessage() != null ? e.getMessage().toLowerCase() : "";

        // Non-retryable: validation errors, bad requests, auth issues
        if (message.contains("validation")
                || message.contains("invalid")
                || message.contains("missing")
                || message.contains("unauthorized")
                || message.contains("forbidden")
                || message.contains("not found")) {
            LOGGER.error("Non-retryable email error for to={}: {}", email.to(), e.getMessage());
            throw new NonRetryableEmailException("Permanent failure: " + e.getMessage(), e);
        }
        LOGGER.warn("Retryable email error for to={}: {}", email.to(), e.getMessage());
        throw new RetryableEmailException("Transient failure: " + e.getMessage(), e);
    }

    /**
     * Called when the circuit breaker is open so the message stays in the queue.
     */
    @SuppressWarnings("unused")
    private void circuitBreakerFallback(EmailDto email, Throwable t) {
        LOGGER.warn("Circuit breaker OPEN for Resend. Email to {} will be retried.", email.to());
        throw new RetryableEmailException("Circuit breaker open. Resend unavailable", t);
    }
}
