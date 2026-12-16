package org.example.service;

import org.example.Playlist;
import org.example.Song;
import org.example.db.DatabaseException;
import org.example.db.PlaylistDao;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Application service coordinating playlist lifecycle, database persistence,
 * and synchronization of in-memory {@link Playlist} state.
 */
public class PlaylistService {

    private static final String DEFAULT_PLAYLIST_NAME = "My Playlist";

    private final PlaylistDao playlistDao;

    public PlaylistService(PlaylistDao playlistDao) {
        this.playlistDao = Objects.requireNonNull(playlistDao, "PlaylistDao cannot be null");
    }

    /**
     * Selects the initial active playlist on startup or fallback after deletion,
     * preferring {@code "My Playlist"} when present.
     *
     * @return selected Playlist, or null if no playlists exist
     * @throws DatabaseException if querying playlists fails
     */
    public Playlist selectInitialPlaylist() throws DatabaseException {
        List<Playlist> playlists = playlistDao.findAllPlaylists();
        if (playlists.isEmpty()) {
            return null;
        }
        for (Playlist playlist : playlists) {
            if (DEFAULT_PLAYLIST_NAME.equalsIgnoreCase(playlist.getName())) {
                return playlist;
            }
        }
        return playlists.get(0);
    }

    /**
     * Retrieves all playlists ordered by ID with their songs and favorites hydrated.
     *
     * @return list of playlists
     * @throws DatabaseException if query fails
     */
    public List<Playlist> getAllPlaylists() throws DatabaseException {
        return playlistDao.findAllPlaylists();
    }

    /**
     * Refreshes an active playlist from MySQL while preserving the playback cursor
     * when the current song still exists. Falls back to {@link #selectInitialPlaylist()}
     * if the playlist was deleted.
     *
     * @param currentPlaylist currently active playlist
     * @return refreshed Playlist (same instance if still present, or fallback playlist)
     * @throws DatabaseException if query fails
     */
    public Playlist refreshPlaylist(Playlist currentPlaylist) throws DatabaseException {
        if (currentPlaylist == null || currentPlaylist.getId() == null) {
            return null;
        }
        Optional<Playlist> latest = playlistDao.findPlaylistById(currentPlaylist.getId());
        if (latest.isPresent()) {
            Playlist fresh = latest.get();
            currentPlaylist.setName(fresh.getName());
            currentPlaylist.setDescription(fresh.getDescription());
            currentPlaylist.syncWithDatabase(fresh.getSongs(), fresh.getFavorites());
            return currentPlaylist;
        }
        return selectInitialPlaylist();
    }

    /**
     * Creates and persists a new playlist.
     *
     * @param name playlist name
     * @param description optional description
     * @return created Playlist with assigned ID
     * @throws DatabaseException if validation fails or duplicate name exists
     */
    public Playlist createPlaylist(String name, String description) throws DatabaseException {
        return playlistDao.createPlaylist(name, description);
    }

    /**
     * Updates a playlist's name and description.
     *
     * @param playlistId target playlist ID
     * @param newName updated name
     * @param newDescription updated description
     * @return true if found and updated
     * @throws DatabaseException if validation fails or duplicate name exists
     */
    public boolean updatePlaylist(int playlistId, String newName, String newDescription) throws DatabaseException {
        return playlistDao.updatePlaylist(playlistId, newName, newDescription);
    }

    /**
     * Deletes a playlist from MySQL.
     *
     * @param playlistId target playlist ID
     * @return true if deleted
     * @throws DatabaseException if deletion fails
     */
    public boolean deletePlaylist(int playlistId) throws DatabaseException {
        return playlistDao.deletePlaylist(playlistId);
    }

    /**
     * Persists and appends either an existing catalog song (with ID) or a new/online song
     * to the target playlist.
     *
     * @param playlist active persisted playlist
     * @param song song to add
     * @return persisted Song with assigned ID
     * @throws DatabaseException if validation fails or song is already in the playlist
     */
    public Song addSongToPlaylist(Playlist playlist, Song song) throws DatabaseException {
        requirePersistedPlaylist(playlist);
        if (song == null) {
            throw new DatabaseException(DatabaseException.ErrorType.VALIDATION_ERROR, "Song cannot be null.");
        }

        Song persisted;
        if (song.hasId()) {
            playlistDao.addSongToPlaylist(playlist.getId(), song.getId());
            persisted = song;
        } else {
            persisted = playlistDao.addNewOrExistingSongToPlaylist(playlist.getId(), song);
        }
        playlist.addSong(persisted);
        return persisted;
    }

    /**
     * Persists and appends a batch of songs atomically to the target playlist.
     *
     * @param playlist active persisted playlist
     * @param songs songs to add
     * @return persisted songs with assigned IDs
     * @throws DatabaseException if batch persistence fails
     */
    public List<Song> addSongsBatch(Playlist playlist, List<Song> songs) throws DatabaseException {
        requirePersistedPlaylist(playlist);
        List<Song> persistedSongs = playlistDao.addSongsToPlaylistBatch(playlist.getId(), songs);
        for (Song saved : persistedSongs) {
            playlist.addSong(saved);
        }
        return persistedSongs;
    }

    /**
     * Removes a 1-based track from both the database playlist and the in-memory playlist.
     * If the track was already absent from the database, refreshes the playlist from MySQL.
     *
     * @param playlist active persisted playlist
     * @param songNumber 1-based song number
     * @return removed Song, or null if invalid index or no longer present in database
     * @throws DatabaseException if database removal fails
     */
    public Song removeSongFromPlaylist(Playlist playlist, int songNumber) throws DatabaseException {
        requirePersistedPlaylist(playlist);
        if (songNumber < 1 || songNumber > playlist.size()) {
            return null;
        }

        Song target = playlist.getSongs().get(songNumber - 1);
        if (target.getId() != null) {
            boolean removedFromDb = playlistDao.removeSongFromPlaylist(playlist.getId(), target.getId());
            if (!removedFromDb) {
                refreshPlaylist(playlist);
                return null;
            }
        }
        return playlist.removeSong(songNumber);
    }

    /**
     * Shuffles the playlist in memory and persists the new track ordering to MySQL.
     * Restores database order in memory if persistence fails.
     *
     * @param playlist active persisted playlist
     * @return true if shuffled and persisted, false if fewer than 2 songs
     * @throws DatabaseException if persisting the shuffled order fails
     */
    public boolean shufflePlaylist(Playlist playlist) throws DatabaseException {
        requirePersistedPlaylist(playlist);
        if (!playlist.shufflePlaylist()) {
            return false;
        }

        try {
            playlistDao.updatePlaylistOrder(playlist.getId(), playlist.getSongs());
            return true;
        } catch (DatabaseException e) {
            try {
                refreshPlaylist(playlist);
            } catch (DatabaseException ignored) {
                // Preserve original shuffle persistence failure
            }
            throw e;
        }
    }

    /**
     * Marks a 1-based track as favorite in both MySQL and the in-memory playlist.
     *
     * @param playlist active persisted playlist
     * @param songNumber 1-based song number
     * @return true if newly marked as favorite, false if invalid, already favorite, or missing in DB
     * @throws DatabaseException if database update fails
     */
    public boolean markSongAsFavorite(Playlist playlist, int songNumber) throws DatabaseException {
        requirePersistedPlaylist(playlist);
        if (songNumber < 1 || songNumber > playlist.size() || playlist.isFavorite(songNumber)) {
            return false;
        }

        Song song = playlist.getSongs().get(songNumber - 1);
        if (song.getId() == null) {
            return playlist.addFavorite(songNumber);
        }

        try {
            boolean updated = playlistDao.markFavorite(playlist.getId(), song.getId(), true);
            if (!updated) {
                refreshPlaylist(playlist);
                return false;
            }
            playlist.addFavorite(songNumber);
            return true;
        } catch (DatabaseException e) {
            try {
                refreshPlaylist(playlist);
            } catch (DatabaseException ignored) {
                // Preserve original favorite persistence failure
            }
            throw e;
        }
    }

    private static void requirePersistedPlaylist(Playlist playlist) throws DatabaseException {
        if (playlist == null || playlist.getId() == null) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "Active playlist must be persisted before modifying songs."
            );
        }
    }
}
