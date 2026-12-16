package org.example.db;

import org.example.Playlist;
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
 * JDBC Data Access Object for managing playlists and playlist-song memberships
 * across {@code playlists} and {@code playlist_songs}.
 */
public class PlaylistDao {

    private static final int MAX_NAME_LENGTH = 150;
    private static final int MAX_DESCRIPTION_LENGTH = 500;

    private final DatabaseConnectionManager connectionManager;
    private final SongDao songDao;

    public PlaylistDao(DatabaseConnectionManager connectionManager) {
        this.connectionManager = Objects.requireNonNull(connectionManager, "Connection manager cannot be null");
        this.songDao = new SongDao(connectionManager);
    }

    /**
     * Creates a new playlist in MySQL.
     *
     * @param name playlist name (unique, non-blank)
     * @param description optional playlist description
     * @return created Playlist with assigned database ID
     * @throws DatabaseException if name is invalid, duplicate exists, or SQL fails
     */
    public Playlist createPlaylist(String name, String description) throws DatabaseException {
        String validName = validatePlaylistName(name);
        String validDesc = validateDescription(description);
        String sql = "INSERT INTO playlists (name, description) VALUES (?, ?)";

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setString(1, validName);
            stmt.setString(2, validDesc);
            stmt.executeUpdate();

            try (ResultSet keys = stmt.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new DatabaseException(
                            DatabaseException.ErrorType.QUERY_ERROR,
                            "Failed to retrieve generated playlist ID."
                    );
                }
                int id = keys.getInt(1);
                return new Playlist(id, validName, validDesc);
            }
        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) {
                throw new DatabaseException(
                        DatabaseException.ErrorType.DUPLICATE_ENTRY,
                        "A playlist named '" + validName + "' already exists.",
                        e
                );
            }
            throw DatabaseException.fromSqlException("Failed to create playlist", e);
        }
    }

    /**
     * Retrieves a playlist and all its ordered songs and favorites by ID.
     *
     * @param playlistId positive playlist ID
     * @return Optional containing the hydrated Playlist if found
     * @throws DatabaseException if ID is invalid or query fails
     */
    public Optional<Playlist> findPlaylistById(int playlistId) throws DatabaseException {
        validatePositiveId(playlistId, "playlistId");
        String sql = "SELECT playlist_id, name, description FROM playlists WHERE playlist_id = ?";

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, playlistId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                Playlist playlist = new Playlist(
                        rs.getInt("playlist_id"),
                        rs.getString("name"),
                        rs.getString("description")
                );
                hydratePlaylistContents(conn, playlist);
                return Optional.of(playlist);
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed to retrieve playlist", e);
        }
    }

    /**
     * Retrieves a playlist and its songs by exact playlist name.
     *
     * @param name playlist name
     * @return Optional containing the hydrated Playlist if found
     * @throws DatabaseException if query fails
     */
    public Optional<Playlist> findPlaylistByName(String name) throws DatabaseException {
        if (name == null || name.trim().isEmpty()) {
            return Optional.empty();
        }
        String sql = "SELECT playlist_id, name, description FROM playlists WHERE name = ? LIMIT 1";

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, name.trim());
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                Playlist playlist = new Playlist(
                        rs.getInt("playlist_id"),
                        rs.getString("name"),
                        rs.getString("description")
                );
                hydratePlaylistContents(conn, playlist);
                return Optional.of(playlist);
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed to retrieve playlist by name", e);
        }
    }

    /**
     * Retrieves all playlists ordered by ID, each populated with its ordered songs and favorites.
     *
     * @return list of hydrated playlists
     * @throws DatabaseException if query fails
     */
    public List<Playlist> findAllPlaylists() throws DatabaseException {
        String sql = "SELECT playlist_id, name, description FROM playlists ORDER BY playlist_id ASC";
        List<Playlist> playlists = new ArrayList<>();

        try (Connection conn = connectionManager.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement(sql);
                 ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    Playlist playlist = new Playlist(
                            rs.getInt("playlist_id"),
                            rs.getString("name"),
                            rs.getString("description")
                    );
                    playlists.add(playlist);
                }
            }
            for (Playlist playlist : playlists) {
                hydratePlaylistContents(conn, playlist);
            }
            return playlists;
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed to retrieve playlists", e);
        }
    }

    /**
     * Updates a playlist's name and description.
     *
     * @param playlistId target playlist ID
     * @param newName updated playlist name
     * @param newDescription updated description
     * @return true if found and updated, false if playlist ID does not exist
     * @throws DatabaseException if validation fails, duplicate name exists, or SQL fails
     */
    public boolean updatePlaylist(int playlistId, String newName, String newDescription) throws DatabaseException {
        validatePositiveId(playlistId, "playlistId");
        String validName = validatePlaylistName(newName);
        String validDesc = validateDescription(newDescription);
        String sql = "UPDATE playlists SET name = ?, description = ? WHERE playlist_id = ?";

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, validName);
            stmt.setString(2, validDesc);
            stmt.setInt(3, playlistId);
            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) {
                throw new DatabaseException(
                        DatabaseException.ErrorType.DUPLICATE_ENTRY,
                        "Another playlist named '" + validName + "' already exists.",
                        e
                );
            }
            throw DatabaseException.fromSqlException("Failed to update playlist", e);
        }
    }

    /**
     * Deletes a playlist by ID. Playlist song links are cascade-deleted while songs
     * remain in the {@code songs} catalog.
     *
     * @param playlistId target playlist ID
     * @return true if deleted, false if playlist did not exist
     * @throws DatabaseException if ID is invalid or SQL fails
     */
    public boolean deletePlaylist(int playlistId) throws DatabaseException {
        validatePositiveId(playlistId, "playlistId");
        String sql = "DELETE FROM playlists WHERE playlist_id = ?";

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, playlistId);
            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed to delete playlist", e);
        }
    }

    /**
     * Adds an existing catalog song (by ID) to the end of a playlist inside a transaction.
     *
     * @param playlistId target playlist ID
     * @param songId target song ID
     * @throws DatabaseException if IDs are invalid, foreign key fails, or song is already in the playlist
     */
    public void addSongToPlaylist(int playlistId, int songId) throws DatabaseException {
        validatePositiveId(playlistId, "playlistId");
        validatePositiveId(songId, "songId");

        try (Connection conn = connectionManager.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (!playlistExists(conn, playlistId)) {
                    throw new DatabaseException(
                            DatabaseException.ErrorType.NOT_FOUND,
                            "Playlist not found with ID: " + playlistId
                    );
                }
                int nextPos = getMaxPosition(conn, playlistId) + 1;
                insertPlaylistSong(conn, playlistId, songId, nextPos);
                conn.commit();
            } catch (SQLException e) {
                rollbackQuietly(conn);
                throw translatePlaylistSongError(e);
            } catch (DatabaseException e) {
                rollbackQuietly(conn);
                throw e;
            } finally {
                restoreAutoCommit(conn);
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed adding song to playlist", e);
        }
    }

    /**
     * Finds or inserts a song in {@code songs} and appends it to the playlist in one atomic transaction.
     *
     * @param playlistId target playlist ID
     * @param song song metadata to save and link
     * @return persisted Song with assigned {@code song_id}
     * @throws DatabaseException if validation fails, playlist doesn't exist, or song is already in the playlist
     */
    public Song addNewOrExistingSongToPlaylist(int playlistId, Song song) throws DatabaseException {
        validatePositiveId(playlistId, "playlistId");
        if (song == null) {
            throw new DatabaseException(DatabaseException.ErrorType.VALIDATION_ERROR, "Song cannot be null.");
        }

        try (Connection conn = connectionManager.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (!playlistExists(conn, playlistId)) {
                    throw new DatabaseException(
                            DatabaseException.ErrorType.NOT_FOUND,
                            "Playlist not found with ID: " + playlistId
                    );
                }
                Song persisted = songDao.findOrInsertSong(conn, song);
                int nextPos = getMaxPosition(conn, playlistId) + 1;
                insertPlaylistSong(conn, playlistId, persisted.getId(), nextPos);
                conn.commit();
                return persisted;
            } catch (SQLException e) {
                rollbackQuietly(conn);
                throw translatePlaylistSongError(e);
            } catch (DatabaseException e) {
                rollbackQuietly(conn);
                throw e;
            } finally {
                restoreAutoCommit(conn);
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed saving song to playlist", e);
        }
    }

    /**
     * Saves and appends multiple songs to a playlist within a single atomic transaction.
     * Used by the quick 5-song playlist flow.
     *
     * @param playlistId target playlist ID
     * @param songs list of songs to add
     * @return list of persisted Songs with assigned database IDs
     * @throws DatabaseException if any insert fails (the entire batch is rolled back)
     */
    public List<Song> addSongsToPlaylistBatch(int playlistId, List<Song> songs) throws DatabaseException {
        validatePositiveId(playlistId, "playlistId");
        if (songs == null || songs.isEmpty()) {
            throw new DatabaseException(DatabaseException.ErrorType.VALIDATION_ERROR, "Songs list cannot be empty.");
        }

        List<Song> persistedList = new ArrayList<>();
        try (Connection conn = connectionManager.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (!playlistExists(conn, playlistId)) {
                    throw new DatabaseException(
                            DatabaseException.ErrorType.NOT_FOUND,
                            "Playlist not found with ID: " + playlistId
                    );
                }
                int nextPos = getMaxPosition(conn, playlistId) + 1;
                for (Song song : songs) {
                    Song persisted = songDao.findOrInsertSong(conn, song);
                    insertPlaylistSong(conn, playlistId, persisted.getId(), nextPos++);
                    persistedList.add(persisted);
                }
                conn.commit();
                return persistedList;
            } catch (SQLException e) {
                rollbackQuietly(conn);
                throw translatePlaylistSongError(e);
            } catch (DatabaseException e) {
                rollbackQuietly(conn);
                throw e;
            } finally {
                restoreAutoCommit(conn);
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed saving batch of songs to playlist", e);
        }
    }

    /**
     * Removes a song from a playlist and compacts remaining track positions inside a transaction.
     * Does not delete the song from the {@code songs} catalog.
     *
     * @param playlistId playlist ID
     * @param songId song ID
     * @return true if the song was in the playlist and removed, false otherwise
     * @throws DatabaseException if IDs are invalid or transaction fails
     */
    public boolean removeSongFromPlaylist(int playlistId, int songId) throws DatabaseException {
        validatePositiveId(playlistId, "playlistId");
        validatePositiveId(songId, "songId");

        String deleteSql = "DELETE FROM playlist_songs WHERE playlist_id = ? AND song_id = ?";
        try (Connection conn = connectionManager.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int removed;
                try (PreparedStatement stmt = conn.prepareStatement(deleteSql)) {
                    stmt.setInt(1, playlistId);
                    stmt.setInt(2, songId);
                    removed = stmt.executeUpdate();
                }

                if (removed == 0) {
                    conn.rollback();
                    return false;
                }

                compactPositions(conn, playlistId);
                conn.commit();
                return true;
            } catch (SQLException e) {
                rollbackQuietly(conn);
                throw DatabaseException.fromSqlException("Failed removing song from playlist", e);
            } finally {
                restoreAutoCommit(conn);
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed removing song from playlist", e);
        }
    }

    /**
     * Persists a new ordering of songs in a playlist (e.g., after shuffling) inside a single transaction.
     *
     * @param playlistId playlist ID
     * @param orderedSongs songs in their new 1..N order (each must have a non-null ID)
     * @return true if updated
     * @throws DatabaseException if any song lacks an ID or transaction fails
     */
    public boolean updatePlaylistOrder(int playlistId, List<Song> orderedSongs) throws DatabaseException {
        validatePositiveId(playlistId, "playlistId");
        if (orderedSongs == null) {
            throw new DatabaseException(DatabaseException.ErrorType.VALIDATION_ERROR, "Ordered songs cannot be null.");
        }

        String sql = "UPDATE playlist_songs SET position = ? WHERE playlist_id = ? AND song_id = ?";
        try (Connection conn = connectionManager.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                for (int i = 0; i < orderedSongs.size(); i++) {
                    Song song = orderedSongs.get(i);
                    if (song == null || song.getId() == null) {
                        throw new DatabaseException(
                                DatabaseException.ErrorType.VALIDATION_ERROR,
                                "All songs must have a persisted song ID when updating playlist order."
                        );
                    }
                    stmt.setInt(1, i + 1);
                    stmt.setInt(2, playlistId);
                    stmt.setInt(3, song.getId());
                    stmt.addBatch();
                }
                stmt.executeBatch();
                conn.commit();
                return true;
            } catch (SQLException e) {
                rollbackQuietly(conn);
                throw DatabaseException.fromSqlException("Failed updating playlist song order", e);
            } catch (DatabaseException e) {
                rollbackQuietly(conn);
                throw e;
            } finally {
                restoreAutoCommit(conn);
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed updating playlist song order", e);
        }
    }

    /**
     * Sets or clears the favorite flag for a song within a playlist.
     *
     * @param playlistId playlist ID
     * @param songId song ID
     * @param favorite true to mark as favorite, false to unmark
     * @return true if the playlist entry existed and was updated
     * @throws DatabaseException if IDs are invalid or SQL fails
     */
    public boolean markFavorite(int playlistId, int songId, boolean favorite) throws DatabaseException {
        validatePositiveId(playlistId, "playlistId");
        validatePositiveId(songId, "songId");
        String sql = "UPDATE playlist_songs SET is_favorite = ? WHERE playlist_id = ? AND song_id = ?";

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setBoolean(1, favorite);
            stmt.setInt(2, playlistId);
            stmt.setInt(3, songId);
            return stmt.executeUpdate() > 0;
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed updating favorite status", e);
        }
    }

    /**
     * Retrieves all songs in a playlist ordered by {@code position}.
     *
     * @param playlistId playlist ID
     * @return ordered list of songs
     * @throws DatabaseException if ID is invalid or query fails
     */
    public List<Song> getPlaylistSongs(int playlistId) throws DatabaseException {
        validatePositiveId(playlistId, "playlistId");
        String sql = "SELECT s.song_id, s.title, s.artist, s.duration "
                + "FROM playlist_songs ps "
                + "INNER JOIN songs s ON ps.song_id = s.song_id "
                + "WHERE ps.playlist_id = ? "
                + "ORDER BY ps.position ASC, s.song_id ASC";
        List<Song> songs = new ArrayList<>();

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, playlistId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    songs.add(SongDao.mapRow(rs));
                }
                return songs;
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed retrieving playlist songs", e);
        }
    }

    /**
     * Retrieves all favorite songs in a playlist ordered by {@code position}.
     *
     * @param playlistId playlist ID
     * @return ordered list of favorite songs
     * @throws DatabaseException if ID is invalid or query fails
     */
    public List<Song> getFavoriteSongs(int playlistId) throws DatabaseException {
        validatePositiveId(playlistId, "playlistId");
        String sql = "SELECT s.song_id, s.title, s.artist, s.duration "
                + "FROM playlist_songs ps "
                + "INNER JOIN songs s ON ps.song_id = s.song_id "
                + "WHERE ps.playlist_id = ? AND ps.is_favorite = TRUE "
                + "ORDER BY ps.position ASC, s.song_id ASC";
        List<Song> favorites = new ArrayList<>();

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, playlistId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    favorites.add(SongDao.mapRow(rs));
                }
                return favorites;
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed retrieving favorite songs", e);
        }
    }

    private void hydratePlaylistContents(Connection conn, Playlist playlist) throws SQLException {
        String sql = "SELECT s.song_id, s.title, s.artist, s.duration, ps.is_favorite "
                + "FROM playlist_songs ps "
                + "INNER JOIN songs s ON ps.song_id = s.song_id "
                + "WHERE ps.playlist_id = ? "
                + "ORDER BY ps.position ASC, s.song_id ASC";

        List<Song> songs = new ArrayList<>();
        List<Song> favorites = new ArrayList<>();

        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, playlist.getId());
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    Song song = SongDao.mapRow(rs);
                    songs.add(song);
                    if (rs.getBoolean("is_favorite")) {
                        favorites.add(song);
                    }
                }
            }
        }
        playlist.syncWithDatabase(songs, favorites);
    }

    private static boolean playlistExists(Connection conn, int playlistId) throws SQLException {
        String sql = "SELECT 1 FROM playlists WHERE playlist_id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, playlistId);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static int getMaxPosition(Connection conn, int playlistId) throws SQLException {
        String sql = "SELECT COALESCE(MAX(position), 0) FROM playlist_songs WHERE playlist_id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, playlistId);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static void insertPlaylistSong(Connection conn, int playlistId, int songId, int position)
            throws SQLException {
        String sql = "INSERT INTO playlist_songs (playlist_id, song_id, position, is_favorite) VALUES (?, ?, ?, FALSE)";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, playlistId);
            stmt.setInt(2, songId);
            stmt.setInt(3, position);
            stmt.executeUpdate();
        }
    }

    private static void compactPositions(Connection conn, int playlistId) throws SQLException {
        String selectSql = "SELECT song_id FROM playlist_songs WHERE playlist_id = ? ORDER BY position ASC, song_id ASC";
        List<Integer> remainingIds = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement(selectSql)) {
            stmt.setInt(1, playlistId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    remainingIds.add(rs.getInt("song_id"));
                }
            }
        }

        if (remainingIds.isEmpty()) {
            return;
        }

        String updateSql = "UPDATE playlist_songs SET position = ? WHERE playlist_id = ? AND song_id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(updateSql)) {
            for (int i = 0; i < remainingIds.size(); i++) {
                stmt.setInt(1, i + 1);
                stmt.setInt(2, playlistId);
                stmt.setInt(3, remainingIds.get(i));
                stmt.addBatch();
            }
            stmt.executeBatch();
        }
    }

    private static DatabaseException translatePlaylistSongError(SQLException e) {
        if (e.getErrorCode() == 1062) {
            return new DatabaseException(
                    DatabaseException.ErrorType.DUPLICATE_ENTRY,
                    "This song is already in the playlist.",
                    e
            );
        }
        if (e.getErrorCode() == 1452 || "23000".equals(e.getSQLState())) {
            return new DatabaseException(
                    DatabaseException.ErrorType.CONSTRAINT_VIOLATION,
                    "Referenced playlist or song does not exist.",
                    e
            );
        }
        return DatabaseException.fromSqlException("Playlist operation failed", e);
    }

    private static void rollbackQuietly(Connection conn) {
        try {
            conn.rollback();
        } catch (SQLException ignored) {
            // Preserve original exception
        }
    }

    private static void restoreAutoCommit(Connection conn) {
        try {
            conn.setAutoCommit(true);
        } catch (SQLException ignored) {
            // Connection is being closed immediately via try-with-resources
        }
    }

    private static String validatePlaylistName(String name) throws DatabaseException {
        if (name == null || name.trim().isEmpty()) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "Playlist name cannot be null or blank."
            );
        }
        String trimmed = name.trim();
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "Playlist name exceeds maximum length of " + MAX_NAME_LENGTH + " characters."
            );
        }
        return trimmed;
    }

    private static String validateDescription(String description) throws DatabaseException {
        String trimmed = description == null ? "" : description.trim();
        if (trimmed.length() > MAX_DESCRIPTION_LENGTH) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "Playlist description exceeds maximum length of " + MAX_DESCRIPTION_LENGTH + " characters."
            );
        }
        return trimmed;
    }

    private static void validatePositiveId(int id, String fieldName) throws DatabaseException {
        if (id <= 0) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    fieldName + " must be a positive integer."
            );
        }
    }
}
