# AI Cafe backend
Spring Boot REST API for the AI Cafe application.

## Stack
- Java 21 / Spring Boot 3.5
- SQLite with Flyway migrations (fresh database; no PostgreSQL data import)
- Maven and GitHub Actions

## Windows database location
By default, the API creates its SQLite database at:
`C:\ProgramData\AICafe\Data\ai-cafe.db`

The application creates the parent directory on startup when it is missing, and SQLite creates the database file automatically. The directory is normally hidden in File Explorer. The Windows account running the API must have write access to this directory. For a Windows service, provision the directory and grant access to the service identity during installation; see [scripts/prepare-windows-data.ps1](scripts/prepare-windows-data.ps1).

Set `AICAFE_DB_PATH` to override the full database file path. Keep the database outside the repository and backups/artifacts under access control. A hidden directory is not encryption.

## Local development
Run:
```powershell
mvn spring-boot:run
```
The API listens on port 8080 by default. Health: `/actuator/health`; API status: `/api/v1/system/status`.

No sample menu or customer data is inserted. Staff and manager endpoints require authentication and role authorization. See [STATUS.md](STATUS.md) and [API.md](API.md).
