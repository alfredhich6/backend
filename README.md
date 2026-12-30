# AI Café Backend

Spring Boot REST API for the AI Café operations and management system.

The backend is the source of truth for café data, business rules, permissions, order lifecycle, stock movements, inventory valuation, and financial records. The frontend is maintained separately.

## Product and technical documentation

- [Product Guide](https://github.com/alfredhich6/ai-cafe/blob/main/PRODUCT_GUIDE.md) — explains the purpose and boundaries of each product module.
- [Frontend Roadmap](https://github.com/alfredhich6/ai-cafe/blob/main/ROADMAP.md) — planned product scope and delivery order.
- [Frontend Status](https://github.com/alfredhich6/ai-cafe/blob/main/STATUS.md) — cross-product implementation status.
- [API.md](API.md) — backend API contracts.
- [STATUS.md](STATUS.md) — backend implementation and technical handoff notes.
- [Inventory costing policy](docs/INVENTORY_MOVING_WEIGHTED_AVERAGE.md) — moving weighted-average valuation rules, evidence requirements, currency changes, recipe costing, and actual COGS boundaries.

The Product Guide describes intended behavior, not a claim that every feature is complete. Check the status documents and API contract before relying on a workflow.

## Technology

- Java 21
- Spring Boot 3.5
- SQLite with Flyway migrations for the local Windows-oriented setup
- Maven
- GitHub Actions

## Run locally

Requirements: Java 21 and Maven.

From this repository:

    mvn spring-boot:run

The API listens on port 8080 by default.

- Health: http://localhost:8080/actuator/health
- Service status: http://localhost:8080/api/v1/system/status

Run tests and package the application:

    mvn test
    mvn clean package

## SQLite database on Windows

By default, the API creates its SQLite database at:

    C:\ProgramData\AICafe\Data\ai-cafe.db

The application creates the parent directory on startup when it is missing, and SQLite creates the database file. The Windows account running the API must have write access to this directory.

Set AICAFE_DB_PATH to override the full database file path. Keep the database outside the repository and protect backups. A hidden directory is not encryption.

The SQLite configuration is intended for a fresh database. It does not import data from an earlier PostgreSQL database. Review migrations and take a verified backup before replacing or upgrading an installation.

## Security and operational boundaries

- Staff and Manager endpoints require backend authentication and role authorization. Never make staff APIs public to simplify frontend access.
- Initial Manager setup is restricted to the documented loopback/secure setup procedure. Keep /api/v1/setup/** blocked at public proxies.
- Browser state-changing requests require CSRF protection. Credentialed CORS must use the exact configured frontend origin; never combine credentials with wildcard origins.
- Terminal authorization, where enabled, must fail closed on invalid, expired, revoked, or deactivated credentials.
- No online payment gateway or card processing is provided. The API records tender facts for payments handled outside the application. Never store card numbers, CVVs, PINs, or bank credentials.
- Inventory valuation uses decimal-safe moving weighted average per ingredient and stock location. Unpriced or unsupported stock remains unvalued; do not infer costs or foreign-exchange rates.
- Actual ingredient COGS is based on recipe snapshots and stock issues. It is not a complete profit calculation.
- Posted financial and stock history must be corrected through audited compensating records, not silent destructive edits.

## Development principles

- Keep API contracts explicit and use real persisted records.
- Enforce validation, permissions, idempotency, and transactional integrity on the server.
- Use forward-only database migrations and test fresh SQLite startup.
- Use decimal-safe arithmetic for quantities, exchange rates, and money.
- Preserve actor, timestamp, reason, and source references for auditable operations.
- Test normal, invalid, duplicate/retry, permission-denied, and failure paths.
- Do not claim production readiness solely because a PR merged or CI passed; complete local end-to-end, backup/restore, and deployment checks.

## Related repository

The React/Vite frontend is maintained at [alfredhich6/ai-cafe](https://github.com/alfredhich6/ai-cafe). Its README provides the full local application setup and links to the Product Guide.
