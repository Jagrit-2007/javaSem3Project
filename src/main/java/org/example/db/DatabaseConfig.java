package org.example.db;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Properties;

/**
 * Resolves MySQL JDBC connection settings from external configuration sources
 * (system properties, environment variables, or external properties file) without
 * hardcoding credentials in Java source code.
 */
public final class DatabaseConfig {

    public static final String DEFAULT_HOST = "localhost";
    public static final String DEFAULT_PORT = "3306";
    public static final String DEFAULT_DB_NAME = "music_playlist_engine";
    public static final Path DEFAULT_CONFIG_PATH = Path.of("config", "db.properties");

    private final String url;
    private final String username;
    private final String password;
    private final boolean autoInit;

    private DatabaseConfig(String url, String username, String password, boolean autoInit) {
        this.url = url;
        this.username = username;
        this.password = password;
        this.autoInit = autoInit;
    }

    /**
     * Creates a validated DatabaseConfig with explicit connection parameters.
     *
     * @param url full MySQL JDBC URL
     * @param username MySQL username
     * @param password MySQL password (may be empty string if server allows empty password)
     * @return validated DatabaseConfig
     * @throws DatabaseException if required settings are missing or invalid
     */
    public static DatabaseConfig of(String url, String username, String password) throws DatabaseException {
        return of(url, username, password, false);
    }

    /**
     * Creates a validated DatabaseConfig with explicit connection parameters and auto-init setting.
     *
     * @param url full MySQL JDBC URL
     * @param username MySQL username
     * @param password MySQL password
     * @param autoInit whether missing schema tables may be initialized non-destructively
     * @return validated DatabaseConfig
     * @throws DatabaseException if required settings are missing or invalid
     */
    public static DatabaseConfig of(String url, String username, String password, boolean autoInit)
            throws DatabaseException {
        DatabaseConfig config = new DatabaseConfig(
                trimToNull(url),
                trimToNull(username),
                password,
                autoInit
        );
        config.validate();
        return config;
    }

    /**
     * Loads configuration from (highest to lowest priority):
     * 1. JVM system properties (music.db.url / user / password / host / port / name / autoInit)
     * 2. Environment variables (MUSIC_DB_* or DB_*)
     * 3. External properties file (path in music.db.config / MUSIC_DB_CONFIG, config/db.properties, or classpath db.properties)
     *
     * @return validated DatabaseConfig
     * @throws DatabaseException if credentials are not configured
     */
    public static DatabaseConfig loadDefault() throws DatabaseException {
        Properties fileProps = loadPropertiesFile();

        String host = firstNonBlank(
                System.getProperty("music.db.host"),
                System.getenv("MUSIC_DB_HOST"),
                System.getenv("DB_HOST"),
                fileProps.getProperty("db.host"),
                DEFAULT_HOST
        );

        String port = firstNonBlank(
                System.getProperty("music.db.port"),
                System.getenv("MUSIC_DB_PORT"),
                System.getenv("DB_PORT"),
                fileProps.getProperty("db.port"),
                DEFAULT_PORT
        );

        String dbName = firstNonBlank(
                System.getProperty("music.db.name"),
                System.getenv("MUSIC_DB_NAME"),
                System.getenv("DB_NAME"),
                fileProps.getProperty("db.name"),
                DEFAULT_DB_NAME
        );

        String url = firstNonBlank(
                System.getProperty("music.db.url"),
                System.getenv("MUSIC_DB_URL"),
                System.getenv("DB_URL"),
                fileProps.getProperty("db.url"),
                buildJdbcUrl(host, port, dbName)
        );

        String username = firstNonBlank(
                System.getProperty("music.db.user"),
                System.getenv("MUSIC_DB_USER"),
                System.getenv("DB_USER"),
                fileProps.getProperty("db.user")
        );

        String password = firstNonNull(
                System.getProperty("music.db.password"),
                System.getenv("MUSIC_DB_PASSWORD"),
                System.getenv("DB_PASSWORD"),
                fileProps.getProperty("db.password")
        );

        String autoInitValue = firstNonBlank(
                System.getProperty("music.db.autoInit"),
                System.getenv("MUSIC_DB_AUTO_INIT"),
                System.getenv("DB_AUTO_INIT"),
                fileProps.getProperty("db.autoInit"),
                "false"
        );

        boolean autoInit = Boolean.parseBoolean(autoInitValue);
        return of(url, username, password, autoInit);
    }

    /**
     * Builds a standard MySQL Connector/J JDBC URL with UTF-8 and safe SSL/public-key defaults.
     *
     * @param host database host
     * @param port database port
     * @param databaseName database name (may be null/empty for server-level connections)
     * @return JDBC URL
     */
    public static String buildJdbcUrl(String host, String port, String databaseName) {
        String safeHost = (host == null || host.isBlank()) ? DEFAULT_HOST : host.trim();
        String safePort = (port == null || port.isBlank()) ? DEFAULT_PORT : port.trim();
        String dbPart = (databaseName == null || databaseName.isBlank()) ? "" : databaseName.trim();
        return "jdbc:mysql://" + safeHost + ":" + safePort + "/" + dbPart
                + "?sslMode=PREFERRED&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=UTF-8";
    }

    /**
     * Returns a copy of this configuration targeting a different database name on the same server.
     *
     * @param databaseName target database name (or empty string for server-level connection)
     * @return new DatabaseConfig instance
     * @throws DatabaseException if the resulting configuration is invalid
     */
    public DatabaseConfig withDatabaseName(String databaseName) throws DatabaseException {
        String target = databaseName == null ? "" : databaseName.trim();
        String updatedUrl = replaceDatabaseInUrl(this.url, target);
        return of(updatedUrl, this.username, this.password, this.autoInit);
    }

    private static String replaceDatabaseInUrl(String originalUrl, String newDbName) {
        int schemeIdx = originalUrl.indexOf("://");
        if (schemeIdx < 0) {
            return buildJdbcUrl(DEFAULT_HOST, DEFAULT_PORT, newDbName);
        }
        int slashIdx = originalUrl.indexOf('/', schemeIdx + 3);
        int queryIdx = originalUrl.indexOf('?', schemeIdx + 3);
        String prefix = slashIdx >= 0 ? originalUrl.substring(0, slashIdx + 1)
                : (queryIdx >= 0 ? originalUrl.substring(0, queryIdx) + "/" : originalUrl + "/");
        String query = queryIdx >= 0 ? originalUrl.substring(queryIdx) : "";
        return prefix + newDbName + query;
    }

    private void validate() throws DatabaseException {
        if (url == null || url.isBlank()) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.CONFIGURATION_ERROR,
                    "Database JDBC URL is not configured."
            );
        }
        if (!url.startsWith("jdbc:mysql://")) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.CONFIGURATION_ERROR,
                    "Invalid JDBC URL '" + url + "'. Only MySQL (jdbc:mysql://...) is supported."
            );
        }
        if (username == null || username.isBlank() || password == null) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.CONFIGURATION_ERROR,
                    "MySQL database credentials are not configured. Set MUSIC_DB_USER and MUSIC_DB_PASSWORD "
                            + "(or DB_USER and DB_PASSWORD) environment variables, JVM properties "
                            + "(-Dmusic.db.user=... -Dmusic.db.password=...), or create config/db.properties "
                            + "(see config/db.properties.example)."
            );
        }
    }

    private static Properties loadPropertiesFile() throws DatabaseException {
        Properties props = new Properties();
        String explicitPath = firstNonBlank(
                System.getProperty("music.db.config"),
                System.getenv("MUSIC_DB_CONFIG")
        );

        if (explicitPath != null) {
            Path path = Path.of(explicitPath);
            if (!Files.exists(path)) {
                throw new DatabaseException(
                        DatabaseException.ErrorType.CONFIGURATION_ERROR,
                        "Configured database properties file does not exist: " + path.toAbsolutePath()
                );
            }
            loadFromFile(path, props);
            return props;
        }

        if (Files.exists(DEFAULT_CONFIG_PATH)) {
            loadFromFile(DEFAULT_CONFIG_PATH, props);
            return props;
        }

        try (InputStream stream = DatabaseConfig.class.getClassLoader().getResourceAsStream("db.properties")) {
            if (stream != null) {
                props.load(stream);
            }
        } catch (IOException e) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.CONFIGURATION_ERROR,
                    "Failed to load classpath db.properties",
                    e
            );
        }

        return props;
    }

    private static void loadFromFile(Path path, Properties props) throws DatabaseException {
        try (InputStream stream = Files.newInputStream(path)) {
            props.load(stream);
        } catch (IOException e) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.CONFIGURATION_ERROR,
                    "Failed to read database configuration file: " + path.toAbsolutePath(),
                    e
            );
        }
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.trim().isEmpty()) {
                return candidate.trim();
            }
        }
        return null;
    }

    private static String firstNonNull(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public String getUrl() {
        return url;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public boolean isAutoInit() {
        return autoInit;
    }

    @Override
    public String toString() {
        return "DatabaseConfig{url='" + url + "', username='" + username + "', password='****', autoInit=" + autoInit + "}";
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof DatabaseConfig other)) {
            return false;
        }
        return autoInit == other.autoInit
                && Objects.equals(url, other.url)
                && Objects.equals(username, other.username)
                && Objects.equals(password, other.password);
    }

    @Override
    public int hashCode() {
        return Objects.hash(url, username, password, autoInit);
    }
}
