package org.example.db;

import java.sql.SQLException;
import java.sql.SQLTimeoutException;

/**
 * Domain-friendly checked exception wrapping JDBC configuration, connectivity,
 * schema, and constraint failures without silently swallowing SQL errors.
 */
public class DatabaseException extends Exception {

    public enum ErrorType {
        CONFIGURATION_ERROR,
        CONNECTION_ERROR,
        SCHEMA_MISSING,
        DUPLICATE_ENTRY,
        CONSTRAINT_VIOLATION,
        NOT_FOUND,
        VALIDATION_ERROR,
        QUERY_ERROR
    }

    private final ErrorType errorType;

    public DatabaseException(ErrorType errorType, String message) {
        super(message);
        this.errorType = errorType;
    }

    public DatabaseException(ErrorType errorType, String message, Throwable cause) {
        super(message, cause);
        this.errorType = errorType;
    }

    public ErrorType getErrorType() {
        return errorType;
    }

    /**
     * Translates a JDBC {@link SQLException} into a classified {@link DatabaseException}.
     *
     * @param contextMessage contextual description of the failing operation
     * @param e the underlying SQL exception
     * @return a classified DatabaseException
     */
    public static DatabaseException fromSqlException(String contextMessage, SQLException e) {
        ErrorType type = classifySqlException(e);
        String detail = e.getMessage() != null ? e.getMessage() : "Database operation failed.";
        return new DatabaseException(type, contextMessage + ": " + detail, e);
    }

    private static ErrorType classifySqlException(SQLException e) {
        int errorCode = e.getErrorCode();
        String sqlState = e.getSQLState();

        if (errorCode == 1062) {
            return ErrorType.DUPLICATE_ENTRY;
        }
        if (errorCode == 1451 || errorCode == 1452 || errorCode == 3819
                || "23000".equals(sqlState)) {
            return ErrorType.CONSTRAINT_VIOLATION;
        }
        if (errorCode == 1049 || errorCode == 1146 || "42S02".equals(sqlState)) {
            return ErrorType.SCHEMA_MISSING;
        }
        if (e instanceof SQLTimeoutException
                || errorCode == 1045 || errorCode == 1698 || errorCode == 2002 || errorCode == 2003
                || (sqlState != null && (sqlState.startsWith("08") || "28000".equals(sqlState)))) {
            return ErrorType.CONNECTION_ERROR;
        }
        return ErrorType.QUERY_ERROR;
    }
}
