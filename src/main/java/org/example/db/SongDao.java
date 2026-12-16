package org.example.db;

import org.example.Song;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * JDBC Data Access Object for managing songs in the MySQL {@code songs} table.
 */
public class SongDao {

    private static final int MAX_TITLE_LENGTH = 255;
    private static final int MAX_ARTIST_LENGTH = 255;
    private static final int MAX_DURATION_LENGTH = 20;

    private final DatabaseConnectionManager connectionManager;

    public SongDao(DatabaseConnectionManager connectionManager) {
        this.connectionManager = Objects.requireNonNull(connectionManager, "Connection manager cannot be null");
    }

    /**
     * Inserts a new song into the {@code songs} table and returns a {@link Song}
     * populated with the generated database ID.
     *
     * @param song song to insert
     * @return persisted Song with non-null ID
     * @throws DatabaseException if validation fails, duplicate exists, or SQL fails
     */
    public Song insertSong(Song song) throws DatabaseException {
        Song validated = validateSongFields(song);
        String sql = "INSERT INTO songs (title, artist, duration) VALUES (?, ?, ?)";

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setString(1, validated.getTitle());
            stmt.setString(2, validated.getArtist());
            stmt.setString(3, validated.getDuration());

            stmt.executeUpdate();
            int generatedId = extractGeneratedId(stmt, "song_id");
            return validated.withId(generatedId);
        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) {
                throw new DatabaseException(
                        DatabaseException.ErrorType.DUPLICATE_ENTRY,
                        "Song already exists in library: " + validated,
                        e
                );
            }
            throw DatabaseException.fromSqlException("Failed to insert song", e);
        }
    }

    /**
     * Finds an existing song by exact (title, artist, duration) identity or inserts it
     * within the caller's active JDBC transaction connection.
     *
     * @param conn active JDBC connection (caller manages transaction and closing)
     * @param song song metadata to look up or insert
     * @return persisted Song with database ID
     * @throws SQLException if a database error occurs
     * @throws DatabaseException if validation fails
     */
    public Song findOrInsertSong(Connection conn, Song song) throws SQLException, DatabaseException {
        Song validated = validateSongFields(song);

        Optional<Song> existing = findByIdentity(conn, validated.getTitle(), validated.getArtist(), validated.getDuration());
        if (existing.isPresent()) {
            return existing.get();
        }

        String insertSql = "INSERT INTO songs (title, artist, duration) VALUES (?, ?, ?)";
        try (PreparedStatement stmt = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setString(1, validated.getTitle());
            stmt.setString(2, validated.getArtist());
            stmt.setString(3, validated.getDuration());
            stmt.executeUpdate();
            int id = extractGeneratedId(stmt, "song_id");
            return validated.withId(id);
        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) {
                Optional<Song> concurrent = findByIdentity(
                        conn, validated.getTitle(), validated.getArtist(), validated.getDuration()
                );
                if (concurrent.isPresent()) {
                    return concurrent.get();
                }
            }
            throw e;
        }
    }

    /**
     * Retrieves a song by its primary key ID.
     *
     * @param songId positive song ID
     * @return Optional containing the Song if found
     * @throws DatabaseException if ID is invalid or query fails
     */
    public Optional<Song> findById(int songId) throws DatabaseException {
        validatePositiveId(songId, "songId");
        String sql = "SELECT song_id, title, artist, duration FROM songs WHERE song_id = ?";

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, songId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed to retrieve song by ID", e);
        }
    }

    /**
     * Finds a song matching title, artist, and duration.
     *
     * @param title song title
     * @param artist song artist
     * @param duration song duration
     * @return Optional containing the matching Song if present
     * @throws DatabaseException if query fails
     */
    public Optional<Song> findByIdentity(String title, String artist, String duration) throws DatabaseException {
        if (isBlank(title) || isBlank(artist) || isBlank(duration)) {
            return Optional.empty();
        }
        try (Connection conn = connectionManager.getConnection()) {
            return findByIdentity(conn, title.trim(), artist.trim(), duration.trim());
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed to look up song identity", e);
        }
    }

    private Optional<Song> findByIdentity(Connection conn, String title, String artist, String duration)
            throws SQLException {
        String sql = "SELECT song_id, title, artist, duration FROM songs "
                + "WHERE title = ? AND artist = ? AND duration = ? LIMIT 1";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, title);
            stmt.setString(2, artist);
            stmt.setString(3, duration);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        }
    }

    /**
     * Retrieves all songs in the catalog ordered by ID.
     *
     * @return list of all songs
     * @throws DatabaseException if query fails
     */
    public List<Song> findAll() throws DatabaseException {
        String sql = "SELECT song_id, title, artist, duration FROM songs ORDER BY song_id ASC";
        List<Song> songs = new ArrayList<>();

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                songs.add(mapRow(rs));
            }
            return songs;
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed to retrieve songs", e);
        }
    }

    /**
     * Searches songs in the catalog by partial, case-insensitive title match.
     *
     * @param query title search keyword
     * @return matching songs (empty list if query is null or blank)
     * @throws DatabaseException if query fails
     */
    public List<Song> searchByTitle(String query) throws DatabaseException {
        return searchByColumn("title", query);
    }

    /**
     * Searches songs in the catalog by partial, case-insensitive artist match.
     *
     * @param query artist search keyword
     * @return matching songs (empty list if query is null or blank)
     * @throws DatabaseException if query fails
     */
    public List<Song> searchByArtist(String query) throws DatabaseException {
        return searchByColumn("artist", query);
    }

    private List<Song> searchByColumn(String column, String query) throws DatabaseException {
        if (isBlank(query)) {
            return new ArrayList<>();
        }
        String pattern = "%" + escapeLikePattern(query.trim().toLowerCase()) + "%";
        String sql = "SELECT song_id, title, artist, duration FROM songs "
                + "WHERE LOWER(" + column + ") LIKE ? ESCAPE '\\\\' ORDER BY song_id ASC";
        List<Song> songs = new ArrayList<>();

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, pattern);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    songs.add(mapRow(rs));
                }
                return songs;
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed to search songs by " + column, e);
        }
    }

    /**
     * Updates an existing song's title, artist, and duration.
     *
     * @param songId target song ID
     * @param newTitle updated title
     * @param newArtist updated artist
     * @param newDuration updated duration
     * @return true if the song existed and was updated, false if not found
     * @throws DatabaseException if validation fails, duplicate identity results, or SQL fails
     */
    public boolean updateSong(int songId, String newTitle, String newArtist, String newDuration)
            throws DatabaseException {
        validatePositiveId(songId, "songId");
        Song validated = validateRawFields(newTitle, newArtist, newDuration);
        String sql = "UPDATE songs SET title = ?, artist = ?, duration = ? WHERE song_id = ?";

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, validated.getTitle());
            stmt.setString(2, validated.getArtist());
            stmt.setString(3, validated.getDuration());
            stmt.setInt(4, songId);

            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) {
                throw new DatabaseException(
                        DatabaseException.ErrorType.DUPLICATE_ENTRY,
                        "Another song with identical title, artist, and duration already exists.",
                        e
                );
            }
            throw DatabaseException.fromSqlException("Failed to update song", e);
        }
    }

    /**
     * Deletes a song from the catalog by ID. Dependent entries in {@code playlist_songs}
     * and {@code recently_played} are removed automatically via foreign key cascade.
     *
     * @param songId target song ID
     * @return true if deleted, false if no song existed with that ID
     * @throws DatabaseException if ID is invalid or deletion fails
     */
    public boolean deleteSong(int songId) throws DatabaseException {
        validatePositiveId(songId, "songId");
        String sql = "DELETE FROM songs WHERE song_id = ?";

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, songId);
            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed to delete song", e);
        }
    }

    static Song mapRow(ResultSet rs) throws SQLException {
        return new Song(
                rs.getInt("song_id"),
                rs.getString("title"),
                rs.getString("artist"),
                rs.getString("duration")
        );
    }

    private static Song validateSongFields(Song song) throws DatabaseException {
        if (song == null) {
            throw new DatabaseException(DatabaseException.ErrorType.VALIDATION_ERROR, "Song cannot be null.");
        }
        return validateRawFields(song.getTitle(), song.getArtist(), song.getDuration());
    }

    private static Song validateRawFields(String title, String artist, String duration) throws DatabaseException {
        if (isBlank(title) || isBlank(artist) || isBlank(duration)) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "Song title, artist, and duration cannot be null or blank."
            );
        }
        String t = title.trim();
        String a = artist.trim();
        String d = duration.trim();
        if (t.length() > MAX_TITLE_LENGTH) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "Song title exceeds maximum length of " + MAX_TITLE_LENGTH + " characters."
            );
        }
        if (a.length() > MAX_ARTIST_LENGTH) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "Artist name exceeds maximum length of " + MAX_ARTIST_LENGTH + " characters."
            );
        }
        if (d.length() > MAX_DURATION_LENGTH) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "Duration exceeds maximum length of " + MAX_DURATION_LENGTH + " characters."
            );
        }
        return new Song(t, a, d);
    }

    private static void validatePositiveId(int id, String fieldName) throws DatabaseException {
        if (id <= 0) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    fieldName + " must be a positive integer."
            );
        }
    }

    private static int extractGeneratedId(PreparedStatement stmt, String columnLabel) throws SQLException {
        try (ResultSet keys = stmt.getGeneratedKeys()) {
            if (keys.next()) {
                return keys.getInt(1);
            }
            throw new SQLException("Expected generated key '" + columnLabel + "' was not returned.");
        }
    }

    private static String escapeLikePattern(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
