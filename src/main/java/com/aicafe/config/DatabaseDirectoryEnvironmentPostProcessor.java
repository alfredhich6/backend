package com.aicafe.config;

import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Creates the parent directory for a file-backed SQLite database before
 * Flyway or Hibernate attempts to open the JDBC connection.
 */
public class DatabaseDirectoryEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String jdbcUrl = environment.getProperty("spring.datasource.url", "");
        if (!jdbcUrl.startsWith("jdbc:sqlite:")) {
            return;
        }

        String databaseLocation = jdbcUrl.substring("jdbc:sqlite:".length());
        if (databaseLocation.isBlank() || databaseLocation.equals(":memory:") || databaseLocation.startsWith("file:")) {
            return;
        }

        Path databaseFile = Path.of(databaseLocation).toAbsolutePath().normalize();
        Path parent = databaseFile.getParent();
        if (parent == null) {
            return;
        }

        try {
            Files.createDirectories(parent);
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Cannot create the AI Café SQLite data directory '" + parent
                    + "'. Grant the Windows account running the API write access, "
                    + "or run scripts/prepare-windows-data.ps1 once as Administrator.",
                exception
            );
        }
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
