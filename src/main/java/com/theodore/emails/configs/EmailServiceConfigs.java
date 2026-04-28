package com.theodore.emails.configs;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.resend.Resend;
import com.theodore.emails.models.EmailProperties;
import com.theodore.queue.common.config.CommonRabbitMqConfigs;
import com.theodore.queue.common.emails.EmailQueueConfig;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.time.Duration;

@Configuration
@EnableConfigurationProperties(EmailProperties.class)
@Import({CommonRabbitMqConfigs.class, EmailQueueConfig.class})
public class EmailServiceConfigs {

    @Bean
    public Resend resend(EmailProperties properties) {
        return new Resend(properties.resend().apiKey());
    }

    @Bean
    public Cache<String, Boolean> processedMessageCache(EmailProperties properties) {
        return Caffeine.newBuilder()
                .maximumSize(properties.idempotency().maxSize())
                .expireAfterWrite(Duration.ofMinutes(properties.idempotency().ttlMinutes()))
                .recordStats()
                .build();
    }

}
