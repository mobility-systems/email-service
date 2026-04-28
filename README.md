# Email Service

The **Email Service** is one of the microservices in the Mobility app.
It is the internal email delivery service responsible for consuming email
requests from RabbitMQ and dispatching them through the Resend API.

---

## Table of Contents

- [Overview](#overview)
- [Tech Stack](#tech-stack)
- [Architecture & Integrations](#architecture--integrations)
- [Key Features](#key-features)
- [Queue Topology](#queue-topology)
- [Security](#security)
- [Fault Tolerance](#fault-tolerance)
- [Idempotency](#idempotency)
- [Observability](#observability)
- [Error Handling](#error-handling)
- [Configuration](#configuration)
- [Prerequisites](#prerequisites)
- [Running the Service](#running-the-service)
- [Shared Libraries](#shared-libraries)
- [Docker](#docker)

---

## Overview

The Email Service is a headless consumer with no public-facing API.
It listens on the `email.queue` RabbitMQ queue for `EmailDto` messages
published by other microservices (Racing Core, Account Management, etc.)
and delivers them through the Resend transactional email provider.

All email sending is protected by a Resilience4j circuit breaker.
Failed messages are retried with exponential backoff and, after exhausting
retries, routed to a dead letter queue for inspection.

---

## Tech Stack

| Layer             | Technology                     |
|-------------------|--------------------------------|
| Language          | Java 21                        |
| Framework         | Spring Boot 3.5.6              |
| Build Tool        | Maven                          |
| Messaging         | RabbitMQ                       |
| Email Provider    | Resend                         |
| Fault Tolerance   | Resilience4j (Circuit Breaker) |
| Idempotency Cache | Caffeine                       |
| Metrics           | Micrometer + Prometheus        |
| Health Checks     | Spring Boot Actuator           |

---

## Architecture & Integrations

**RabbitMQ** - The Email Service connects to the shared RabbitMQ instance
on the `/mobility` virtual host and consumes messages from `email.queue`.
It does not publish messages to any queue.

**Resend** - Emails are dispatched through the Resend transactional
email API. Errors are classified into retryable
(rate limits, 5xx, network timeouts) and non-retryable
(invalid addresses, validation failures, authentication errors).

---

## Key Features

- **Headless consumer:** no REST API, no inbound HTTP traffic - only RabbitMQ consumption
- **Circuit breaker:** Resilience4j protects against prolonged Resend outages and keeping messages in the queue for
  later delivery
- **Dead-letter queue:** failed messages route to `email.dlq` (24h TTL) then overflow to `email.dlq.overflow`
- **Idempotency:** duplicate message detection via Caffeine cache keyed on RabbitMQ `messageId`, preventing double sends
  on redelivery
- **Retry with exponential backoff:** up to 3 times before routing to DLQ
- **Custom metrics:** `email.sent`, `email.failed`, and `email.duplicate` counters exposed via Prometheus

---

## Queue Topology

| Resource              | Name                          | Purpose                                          |
|-----------------------|-------------------------------|--------------------------------------------------|
| Main Queue            | `email.queue`                 | Primary queue for email requests (quorum queue)  |
| Main Exchange         | `email.exchange`              | Direct exchange bound to the main queue          |
| Main Routing Key      | `email.routing.key`           | Routes messages from exchange to queue           |
| Dead-Letter Queue     | `email.dlq`                   | Failed messages after retry exhaustion (24h TTL) |
| Dead-Letter Exchange  | `email.dlx`                   | Routes rejected messages to the DLQ              |
| DLQ Routing Key       | `email.routing.key.dlx`       | Routes messages from DLX to DLQ                  |
| DLQ Overflow Queue    | `email.dlq.overflow`          | Permanent storage after DLQ TTL expiry           |
| DLQ Overflow Exchange | `email.dlq.overflow.exchange` | Routes expired DLQ messages to overflow          |

Declared by the shared `rabbitmq-common` library via 
`CommonRabbitMqConfigs`, `EmailQueueConfig` and `EmailQueueEnum`.

---

## Security

The email-service has **no public-facing API** and does not participate
in the OAuth 2.1 authentication flow. There are no JWT tokens, no resource
server configuration, and no role-based access control.

The trust boundary is **RabbitMQ itself**. Access is secured through:

- RabbitMQ credentials with permissions scoped to the `/mobility` virtual host
- Network-level isolation (the service is not exposed outside the Docker network)
- Actuator endpoints run on a separate management port (`8093`), accessible only internally

The Resend API key is injected via environment variable and never logged or exposed.

---

## Fault Tolerance

### Circuit Breaker (Resilience4j)

The Resend API call is wrapped in a circuit breaker to prevent cascading
failures during provider outages.

| Parameter                          | Value       |
|------------------------------------|-------------|
| Sliding window type                | COUNT_BASED |
| Sliding window size                | 20 calls    |
| Failure rate threshold             | 50%         |
| Wait duration in open state        | 30 seconds  |
| Permitted calls in half-open state | 5           |
| Slow call duration threshold       | 10 seconds  |
| Slow call rate threshold           | 80%         |

When the circuit opens, all incoming messages throw a `RetryableEmailException`,
keeping them in the queue for redelivery rather than exhausting retry attempts.

### Retry (RabbitMQ Listener)

| Parameter        | Value             |
|------------------|-------------------|
| Max attempts     | 3                 |
| Initial interval | 1,000 ms          |
| Multiplier       | 2.0 (exponential) |
| Max interval     | 10,000 ms         |
| After exhaustion | to DLQ            |

---

## Idempotency

RabbitMQ guarantees **at least once** delivery. To prevent duplicate email
sends, the service maintains a Caffeine cache (60 min TTL, 10,000 max entries)
keyed on the RabbitMQ `messageId`.

Producers must set a `messageId` on outgoing messages for idempotency
to function. The `MessagingServiceImpl` in the shared library sets
`UUID.randomUUID().toString()` as the `messageId`.

>**Limitation**: The cache is in-memory and lost on restart.

---

## Observability

### Health Checks - **http://localhost:8093/actuator/health**

| Indicator         | Source                         |
|-------------------|--------------------------------|
| `rabbit`          | Auto-configured by Spring Boot |
| `resend`          | Custom `ResendHealthIndicator` |
| `circuitBreakers` | Resilience4j health indicator  |

### Metrics - **http://localhost:8093/actuator/prometheus**

| Metric            | Type    | Description                |
|-------------------|---------|----------------------------|
| `email.sent`      | Counter | Emails sent successfully   |
| `email.failed`    | Counter | Emails that failed to send |
| `email.duplicate` | Counter | Duplicate messages skipped |

Resilience4j circuit breaker metrics are also published automatically.

---

## Error Handling

### Error Classification

| Error Type    | Examples                                         | Behavior                   |
|---------------|--------------------------------------------------|----------------------------|
| Retryable     | Rate limits, 5xx, network timeouts, circuit open | Retry up to 3 times -> DLQ |
| Non-retryable | Invalid email, missing fields, 400, auth failure | Immediate rejection -> DLQ |

### Exception Functionality

| Exception                    | Purpose         |
|------------------------------|-----------------|
| `RetryableEmailException`    | Triggers retry  |
| `NonRetryableEmailException` | Straight to DLQ |

---

## Configuration

The service is configured via `application.properties` and environment variables.
Environment-specific overrides are applied via Spring profiles (`local`, `staging`, `prod`),
activated either through the Maven profile flags or by setting `spring.profiles.active` directly.

### Required Environment Variables

| Variable         | Description           | Default             |
|------------------|-----------------------|---------------------|
| `RABBITMQ_HOST`  | RabbitMQ hostname     | `localhost`         |
| `RABBITMQ_PORT`  | RabbitMQ AMQP port    | `5672`              |
| `RABBITMQ_USER`  | RabbitMQ username     | `mobilityqueueuser` |
| `RABBITMQ_PASS`  | RabbitMQ password     | `____________`      |
| `RABBITMQ_VHOST` | RabbitMQ virtual host | `/mobility`         |
| `RESEND_API_KEY` | Resend API key        | `____________`      |
| `EMAIL_FROM`     | Sender address        | `____________`      |

### Maven Profiles

| Profile ID | Usage                                                    |
|------------|----------------------------------------------------------|
| `local`    | Local development --> `application-local.properties`     |
| `staging`  | Staging environment --> `application-staging.properties` |
| `prod`     | Production environment --> `application-prod.properties` |

Activate a profile at build or run time:

```bash
mvn spring-boot:run -Plocal
#or
mvn clean package -DskipTests
java -jar target/email-service-1.0.0.jar --spring.profiles.active=staging
```

---

## Prerequisites

- **Java 21+**
- **Maven 3.9+**
- **Docker**
- **RabbitMQ**
- **Resend account** with a verified sending domain

---

## Running the Service

### Full Stack

All four microservices, databases, and infrastructure are managed from the 
[mobility-app](https://github.com/mobility-systems/mobility-app) repository:

```bash
git clone https://github.com/mobility-systems/mobility-app.git
cd mobility-app
docker compose up -d
```

### Standalone development

> [!WARNING]
>**Make sure RabbitMQ is available before starting.**

```bash
# build
mvn clean package -Plocal -DskipTests
# run
java -jar target/email-service-1.0.0.jar
```

Or with Maven directly:

```bash
mvn spring-boot:run -Plocal
```

---

## Shared Libraries

This service depends on one internal library hosted on GitHub Packages:

| Library           | Purpose                                                                                            |
|-------------------|----------------------------------------------------------------------------------------------------|
| `rabbitmq-common` | Shared RabbitMQ configs, `EmailDto`, `EmailQueueConfig`, `EmailQueueEnum`, `CommonRabbitMqConfigs` |

This must be available in the local Maven repository or a private artifact registry before building.

---

> [!WARNING]
> **The `RESEND_API_KEY` and `EMAIL_FROM` environment variables must be set before starting
> the service. Without it, the application will fail on startup due to
> `@NotBlank` validation on `EmailProperties`.**