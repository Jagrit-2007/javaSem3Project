package org.example.db;

import org.example.Song;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * JDBC Data Access Object for persisting playback history in {@code recently_played}.
 */
public class RecentlyPlayedDao {

    private final DatabaseConnectionManager connectionManager;

    public RecentlyPlayedDao(DatabaseConnectionManager connectionManager) {
        this.connectionManager = Objects.requireNonNull(connectionManager, "Connection manager cannot be null");
    }

    /**
     * Records a song playback event in MySQL.
     *
     * @param songId persisted song ID
     * @param playlistId optional playlist ID from which the song was played
     * @throws DatabaseException if validation or foreign key check fails
     */
    public void recordPlay(int songId, Integer playlistId) throws DatabaseException {
        if (songId <= 0) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "songId must be a positive integer."
            );
        }

        String sql = "INSERT INTO recently_played (song_id, playlist_id) VALUES (?, ?)";
        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, songId);
            if (playlistId != null && playlistId > 0) {
                stmt.setInt(2, playlistId);
            } else {
                stmt.setNull(2, Types.INTEGER);
            }
            stmt.executeUpdate();
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed to record recently played song", e);
        }
    }

    /**
     * Retrieves the most recently played songs, newest first, up to {@code limit}.
     *
     * @param limit maximum number of history rows to return (must be > 0)
     * @return newest-first list of played songs
     * @throws DatabaseException if limit is invalid or query fails
     */
    public List<Song> getRecentlyPlayed(int limit) throws DatabaseException {
        if (limit <= 0) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "History limit must be greater than 0."
            );
        }

        String sql = "SELECT s.song_id, s.title, s.artist, s.duration "
                + "FROM recently_played rp "
                + "INNER JOIN songs s ON rp.song_id = s.song_id "
                + "ORDER BY rp.played_at DESC, rp.play_id DESC "
                + "LIMIT ?";
        List<Song> history = new ArrayList<>();

        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, limit);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    history.add(SongDao.mapRow(rs));
                }
                return history;
            }
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed retrieving recently played history", e);
        }
    }

    /**
     * Clears all rows from {@code recently_played}. Intended for explicit resets or tests.
     *
     * @throws DatabaseException if SQL fails
     */
    public void clearHistory() throws DatabaseException {
        String sql = "DELETE FROM recently_played";
        try (Connection conn = connectionManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.executeUpdate();
        } catch (SQLException e) {
            throw DatabaseException.fromSqlException("Failed clearing recently played history", e);
        }
    }
}
