# AI Cafe backend
Spring Boot REST API for the AI Cafe application.

## Stack
- Java 21 / Spring Boot 3.5
- PostgreSQL with Flyway migrations
- Maven and GitHub Actions

## Local development
Set `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, and `CORS_ALLOWED_ORIGINS`, then run:
```sh
mvn spring-boot:run
```
The API listens on port 8080 by default. Health: `/actuator/health`; API status: `/api/v1/system/status`.

No sample menu or customer data is inserted. Staff and manager endpoints will only be added after authentication and role authorization are in place. See [STATUS.md](STATUS.md) and [API.md](API.md).