package com.theodore.emails.services;

import com.resend.Resend;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
public class EmailProvidersHealthIndicator implements HealthIndicator {

    private final Resend resend;

    public EmailProvidersHealthIndicator(Resend resend) {
        this.resend = resend;
    }

    @Override
    public Health health() {
        try {
            resend.apiKeys().list();
            return Health.up()
                    .withDetail("provider", "resend")
                    .build();
        } catch (Exception e) {
            return Health.down()
                    .withDetail("provider", "resend")
                    .withDetail("error", e.getMessage())
                    .build();
        }
    }

}
