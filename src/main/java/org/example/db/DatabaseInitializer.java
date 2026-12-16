package org.example.db;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Verifies MySQL database schema readiness and safely executes SQL initialization scripts.
 * Never drops or resets existing user data during normal application startup.
 */
public final class DatabaseInitializer {

    public static final Path DEFAULT_SQL_SCRIPT_PATH = Path.of("database", "music_playlist_engine.sql");
    public static final List<String> REQUIRED_TABLES = List.of(
            "songs",
            "playlists",
            "playlist_songs",
            "recently_played"
    );

    private DatabaseInitializer() {
    }

    /**
     * Verifies that the MySQL connection succeeds and all required schema tables exist.
     * If tables are missing and autoInit is disabled, throws a SCHEMA_MISSING exception
     * guiding the user to run database/music_playlist_engine.sql.
     *
     * @param connectionManager database connection manager
     * @throws DatabaseException if connection fails or required tables are absent
     */
    public static void verifyDatabaseReady(DatabaseConnectionManager connectionManager) throws DatabaseException {
        try (Connection conn = connectionManager.getConnection()) {
            List<String> missing = findMissingTables(conn);
            if (missing.isEmpty()) {
                return;
            }

            if (!connectionManager.getConfig().isAutoInit()) {
                throw new DatabaseException(
                        DatabaseException.ErrorType.SCHEMA_MISSING,
                        "Missing required MySQL table(s): " + String.join(", ", missing)
                                + ". Execute '" + DEFAULT_SQL_SCRIPT_PATH + "' first "
                                + "(e.g., mysql -u <user> -p < " + DEFAULT_SQL_SCRIPT_PATH + "), "
                                + "or enable MUSIC_DB_AUTO_INIT=true on an empty database."
                );
            }

            if (!Files.exists(DEFAULT_SQL_SCRIPT_PATH)) {
                throw new DatabaseException(
                        DatabaseException.ErrorType.SCHEMA_MISSING,
                        "SQL initialization script not found at " + DEFAULT_SQL_SCRIPT_PATH.toAbsolutePath()
                );
            }

            executeSchemaAndSeedStatements(conn, DEFAULT_SQL_SCRIPT_PATH);
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed while verifying MySQL schema", e);
        }
    }

    /**
     * Returns the list of required tables missing from the connected MySQL catalog.
     *
     * @param conn open JDBC connection
     * @return list of missing table names (empty if all exist)
     * @throws SQLException if metadata inspection fails
     */
    public static List<String> findMissingTables(Connection conn) throws SQLException {
        String catalog = conn.getCatalog();
        DatabaseMetaData metaData = conn.getMetaData();
        Set<String> existingTables = new HashSet<>();

        try (ResultSet rs = metaData.getTables(catalog, null, "%", new String[]{"TABLE"})) {
            while (rs.next()) {
                String tableName = rs.getString("TABLE_NAME");
                if (tableName != null) {
                    existingTables.add(tableName.toLowerCase(Locale.ROOT));
                }
            }
        }

        List<String> missing = new ArrayList<>();
        for (String required : REQUIRED_TABLES) {
            if (!existingTables.contains(required.toLowerCase(Locale.ROOT))) {
                missing.add(required);
            }
        }
        return missing;
    }

    /**
     * Initializes a dedicated test database using the official SQL script without modifying
     * the production database. Resets ONLY tables inside the dedicated test database.
     *
     * @param serverConfig configuration pointing to the MySQL server
     * @param testDbName isolated test database name (must not be music_playlist_engine)
     * @param sqlScriptPath path to the SQL schema and sample-data file
     * @return DatabaseConnectionManager pointing directly to the initialized test database
     * @throws DatabaseException if initialization fails or testDbName is unsafe
     */
    public static DatabaseConnectionManager initializeIsolatedTestDatabase(
            DatabaseConfig serverConfig,
            String testDbName,
            Path sqlScriptPath) throws DatabaseException {

        if (testDbName == null || !testDbName.matches("^[a-zA-Z0-9_]+$")) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "Invalid test database name: " + testDbName
            );
        }
        if (DatabaseConfig.DEFAULT_DB_NAME.equalsIgnoreCase(testDbName)) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "Refusing to reset the primary database '" + DatabaseConfig.DEFAULT_DB_NAME
                            + "' during automated tests. Use a dedicated test database name."
            );
        }

        DatabaseConfig testDbConfig = serverConfig.withDatabaseName(testDbName);
        DatabaseConnectionManager testDbManager = new DatabaseConnectionManager(testDbConfig);

        try (Connection conn = testDbManager.getConnection()) {
            dropTestTablesInOrder(conn);
            executeSchemaAndSeedStatements(conn, sqlScriptPath);
            return testDbManager;
        } catch (DatabaseException e) {
            if (e.getErrorType() != DatabaseException.ErrorType.SCHEMA_MISSING) {
                throw e;
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed to prepare isolated test database", e);
        }

        DatabaseConfig serverOnlyConfig = serverConfig.withDatabaseName("");
        DatabaseConnectionManager serverManager = new DatabaseConnectionManager(serverOnlyConfig);

        try (Connection conn = serverManager.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE DATABASE IF NOT EXISTS `" + testDbName
                    + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
            stmt.execute("USE `" + testDbName + "`");
            executeSchemaAndSeedStatements(conn, sqlScriptPath);
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed to initialize isolated test database", e);
        }

        return testDbManager;
    }

    private static void dropTestTablesInOrder(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TABLE IF EXISTS recently_played");
            stmt.execute("DROP TABLE IF EXISTS playlist_songs");
            stmt.execute("DROP TABLE IF EXISTS playlists");
            stmt.execute("DROP TABLE IF EXISTS songs");
        }
    }

    private static void executeSchemaAndSeedStatements(Connection conn, Path sqlScriptPath)
            throws DatabaseException {
        String rawSql;
        try {
            rawSql = Files.readString(sqlScriptPath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.QUERY_ERROR,
                    "Unable to read SQL script at " + sqlScriptPath.toAbsolutePath(),
                    e
            );
        }

        List<String> statements = parseSqlStatements(rawSql);
        try (Statement stmt = conn.createStatement()) {
            for (String sql : statements) {
                String upper = sql.trim().toUpperCase(Locale.ROOT);
                if (upper.startsWith("CREATE DATABASE") || upper.startsWith("USE ")) {
                    continue;
                }
                stmt.execute(sql);
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed executing SQL schema/seed statements", e);
        }
    }

    /**
     * Executes statements from an SQL script targeting a specific database name safely.
     *
     * @param conn active JDBC connection
     * @param targetDatabaseName database name to apply in place of music_playlist_engine
     * @param sqlScriptPath path to SQL script
     * @throws DatabaseException if reading or executing the script fails
     */
    public static void executeScriptForDatabase(Connection conn, String targetDatabaseName, Path sqlScriptPath)
            throws DatabaseException {
        if (targetDatabaseName == null || !targetDatabaseName.matches("^[a-zA-Z0-9_]+$")) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "Invalid target database name: " + targetDatabaseName
            );
        }

        String rawSql;
        try {
            rawSql = Files.readString(sqlScriptPath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.QUERY_ERROR,
                    "Unable to read SQL script at " + sqlScriptPath.toAbsolutePath(),
                    e
            );
        }

        String scopedSql = rawSql.replace(DatabaseConfig.DEFAULT_DB_NAME, targetDatabaseName);
        List<String> statements = parseSqlStatements(scopedSql);

        try (Statement stmt = conn.createStatement()) {
            for (String sql : statements) {
                stmt.execute(sql);
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed executing SQL initialization script", e);
        }
    }

    /**
     * Parses a multi-statement SQL script into individual executable statements,
     * stripping SQL comments while preserving semicolons inside single-quoted strings.
     *
     * @param sqlContent raw SQL script text
     * @return list of trimmed SQL statements without trailing semicolons
     */
    public static List<String> parseSqlStatements(String sqlContent) {
        List<String> statements = new ArrayList<>();
        if (sqlContent == null || sqlContent.isBlank()) {
            return statements;
        }

        StringBuilder current = new StringBuilder();
        boolean inSingleQuote = false;
        boolean inLineComment = false;
        boolean inBlockComment = false;

        int len = sqlContent.length();
        for (int i = 0; i < len; i++) {
            char c = sqlContent.charAt(i);
            char next = (i + 1 < len) ? sqlContent.charAt(i + 1) : '\0';

            if (inLineComment) {
                if (c == '\n') {
                    inLineComment = false;
                    current.append(c);
                }
                continue;
            }

            if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false;
                    i++;
                }
                continue;
            }

            if (!inSingleQuote) {
                if (c == '-' && next == '-'
                        && (i + 2 >= len || Character.isWhitespace(sqlContent.charAt(i + 2))
                                || sqlContent.charAt(i + 2) == '-')) {
                    inLineComment = true;
                    i++;
                    continue;
                }
                if (c == '/' && next == '*') {
                    inBlockComment = true;
                    i++;
                    continue;
                }
                if (c == ';') {
                    String trimmed = current.toString().trim();
                    if (!trimmed.isEmpty()) {
                        statements.add(trimmed);
                    }
                    current.setLength(0);
                    continue;
                }
                if (c == '\'') {
                    inSingleQuote = true;
                }
            } else {
                if (c == '\\' && next != '\0') {
                    current.append(c).append(next);
                    i++;
                    continue;
                }
                if (c == '\'' && next == '\'') {
                    current.append("''");
                    i++;
                    continue;
                }
                if (c == '\'') {
                    inSingleQuote = false;
                }
            }

            current.append(c);
        }

        String trailing = current.toString().trim();
        if (!trailing.isEmpty()) {
            statements.add(trailing);
        }

        return statements;
    }
}
