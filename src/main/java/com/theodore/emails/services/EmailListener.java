package com.theodore.emails.services;

import com.github.benmanes.caffeine.cache.Cache;
import com.theodore.emails.exceptions.NonRetryableEmailException;
import com.theodore.queue.common.emails.EmailDto;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

@Component
public class EmailListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(EmailListener.class);

    private final EmailSenderService emailSender;
    private final Cache<String, Boolean> processedCache;
    private final Counter duplicateCounter;

    public EmailListener(EmailSenderService emailSender,
                         Cache<String, Boolean> processedCache,
                         MeterRegistry meterRegistry) {
        this.emailSender = emailSender;
        this.processedCache = processedCache;
        this.duplicateCounter = Counter.builder("email.duplicate")
                .description("Duplicate messages skipped")
                .register(meterRegistry);
    }

    /**
     * RetryableEmailException -> retry up to 3 times
     * NonRetryableEmailException -> straight to DLQ with no retry
     * After 3 failed retries -> DLQ
     */
    @RabbitListener(queues = "${email.queue}")
    public void consume(EmailDto email, Message message) {
        String messageId = getMessageId(message);

        LOGGER.info("Received email message. messageId={}, to={}, subject={}", messageId, email.to(), email.subject());

        if (processedCache.getIfPresent(messageId) != null) {
            LOGGER.info("Duplicate message detected, skipping. messageId={}", messageId);
            duplicateCounter.increment();
            return;
        }

        validateEmail(email);

        emailSender.send(email);

        processedCache.put(messageId, Boolean.TRUE);
    }

    private String getMessageId(Message message) {
        String id = message.getMessageProperties().getMessageId();
        if (StringUtils.hasText(id)) {
            return id;
        }
        return message.getMessageProperties().getConsumerTag() + "-" + message.getMessageProperties().getDeliveryTag();
    }

    private void validateEmail(EmailDto email) {
        if (CollectionUtils.isEmpty(email.to())) {
            throw new NonRetryableEmailException("Email has no recipients");
        }
        if (!StringUtils.hasText(email.subject())) {
            throw new NonRetryableEmailException("Email has no subject");
        }
        if (!StringUtils.hasText(email.body())) {
            throw new NonRetryableEmailException("Email has no body");
        }
    }

}
