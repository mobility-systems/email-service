package com.theodore.emails.models;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "email")
public record EmailProperties(
        ResendProperties resend,
        IdempotencyProperties idempotency
) {
    @Validated
    public record ResendProperties(
            @NotBlank String apiKey,
            @NotBlank String fromAddress,
            @Positive int rateLimitPerSecond
    ) {}

    @Validated
    public record IdempotencyProperties(
            @Positive int ttlMinutes,
            @Positive int maxSize
    ) {}
}
