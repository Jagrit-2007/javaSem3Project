package org.example.service;

import org.example.Playlist;
import org.example.RecentlyPlayedManager;
import org.example.Song;
import org.example.db.DatabaseException;
import org.example.db.RecentlyPlayedDao;

import java.util.List;
import java.util.Objects;

/**
 * Application service coordinating in-memory recently played history
 * and MySQL persistence via {@link RecentlyPlayedDao}.
 */
public class RecentlyPlayedService {

    private final RecentlyPlayedDao recentlyPlayedDao;
    private final RecentlyPlayedManager recentlyPlayedManager;

    public RecentlyPlayedService(
            RecentlyPlayedDao recentlyPlayedDao,
            RecentlyPlayedManager recentlyPlayedManager) {
        this.recentlyPlayedDao = Objects.requireNonNull(recentlyPlayedDao, "RecentlyPlayedDao cannot be null");
        this.recentlyPlayedManager = Objects.requireNonNull(
                recentlyPlayedManager, "RecentlyPlayedManager cannot be null");
    }

    /**
     * Refreshes the in-memory history from MySQL in newest-first order.
     *
     * @throws DatabaseException if querying history fails
     */
    public void refreshHistory() throws DatabaseException {
        List<Song> recent = recentlyPlayedDao.getRecentlyPlayed(recentlyPlayedManager.getMaximumHistorySize());
        recentlyPlayedManager.replaceHistoryNewestFirst(recent);
    }

    /**
     * Records a song playback in memory and persists it to MySQL when the song has an ID.
     *
     * @param song played song
     * @param activePlaylist active playlist context (may be null)
     * @throws DatabaseException if database persistence fails
     */
    public void recordPlay(Song song, Playlist activePlaylist) throws DatabaseException {
        if (song == null) {
            return;
        }
        recentlyPlayedManager.recordPlay(song);
        if (song.getId() != null) {
            Integer playlistId = activePlaylist != null ? activePlaylist.getId() : null;
            recentlyPlayedDao.recordPlay(song.getId(), playlistId);
        }
    }

    /**
     * Returns an unmodifiable snapshot of recently played songs (newest first).
     *
     * @return list of recently played songs
     */
    public List<Song> getRecentlyPlayed() {
        return recentlyPlayedManager.getRecentlyPlayed();
    }

    /**
     * Returns the underlying history manager for display and capacity inspection.
     *
     * @return RecentlyPlayedManager instance
     */
    public RecentlyPlayedManager getHistoryManager() {
        return recentlyPlayedManager;
    }
}
