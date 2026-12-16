package org.example.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;

/**
 * Centralizes JDBC connection creation and verification for MySQL.
 */
public class DatabaseConnectionManager {

    private static final int LOGIN_TIMEOUT_SECONDS = 5;
    private static final int VALIDATION_TIMEOUT_SECONDS = 3;

    private final DatabaseConfig config;

    public DatabaseConnectionManager(DatabaseConfig config) {
        this.config = Objects.requireNonNull(config, "DatabaseConfig cannot be null");
    }

    /**
     * Opens a new JDBC connection to the configured MySQL database.
     * Callers are responsible for closing the connection via try-with-resources.
     *
     * @return open JDBC Connection
     * @throws DatabaseException if the driver is unavailable or connection fails
     */
    public Connection getConnection() throws DatabaseException {
        try {
            DriverManager.setLoginTimeout(LOGIN_TIMEOUT_SECONDS);
            return DriverManager.getConnection(config.getUrl(), config.getUsername(), config.getPassword());
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Unable to connect to MySQL database", e);
        }
    }

    /**
     * Verifies that a MySQL connection can be established and is valid.
     *
     * @throws DatabaseException if connectivity or authentication fails
     */
    public void verifyConnection() throws DatabaseException {
        try (Connection conn = getConnection()) {
            if (!conn.isValid(VALIDATION_TIMEOUT_SECONDS)) {
                throw new DatabaseException(
                        DatabaseException.ErrorType.CONNECTION_ERROR,
                        "MySQL connection validation failed."
                );
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("MySQL connection verification failed", e);
        }
    }

    public DatabaseConfig getConfig() {
        return config;
    }
}
