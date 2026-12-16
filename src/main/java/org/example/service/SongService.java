package org.example.service;

import org.example.MusicAPI;
import org.example.Song;
import org.example.db.DatabaseException;
import org.example.db.SongDao;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Application service coordinating song catalog operations, validation,
 * and online MusicBrainz song discovery.
 */
public class SongService {

    private final SongDao songDao;

    public SongService(SongDao songDao) {
        this.songDao = Objects.requireNonNull(songDao, "SongDao cannot be null");
    }

    /**
     * Searches MusicBrainz online for songs by title or artist.
     *
     * @param keyword search keyword
     * @param searchType 1 for title search, 2 for artist search
     * @return list of matching songs
     */
    public List<Song> searchOnline(String keyword, int searchType) {
        return MusicAPI.searchSongs(keyword, searchType);
    }

    /**
     * Retrieves all songs persisted in the shared song library.
     *
     * @return ordered list of songs
     * @throws DatabaseException if retrieval fails
     */
    public List<Song> getAllSongs() throws DatabaseException {
        return songDao.findAll();
    }

    /**
     * Finds a song by its database ID.
     *
     * @param songId positive song ID
     * @return Optional containing the song if present
     * @throws DatabaseException if ID is invalid or query fails
     */
    public Optional<Song> findSongById(int songId) throws DatabaseException {
        return songDao.findById(songId);
    }

    /**
     * Validates user-entered song metadata and builds a {@link Song} instance.
     *
     * @param title song title
     * @param artist song artist
     * @param duration song duration in {@code m:ss} format
     * @return validated Song instance
     * @throws DatabaseException if title/artist is blank or duration format is invalid
     */
    public Song createValidatedSong(String title, String artist, String duration) throws DatabaseException {
        if (title == null || title.trim().isEmpty()
                || artist == null || artist.trim().isEmpty()
                || !Song.isValidDurationFormat(duration)) {
            throw new DatabaseException(
                    DatabaseException.ErrorType.VALIDATION_ERROR,
                    "Title and artist cannot be blank, and duration must be in m:ss format."
            );
        }
        return new Song(title.trim(), artist.trim(), duration.trim());
    }

    /**
     * Checks whether a duration string matches {@code m:ss} format.
     *
     * @param duration duration string
     * @return true if valid
     */
    public boolean isValidDuration(String duration) {
        return Song.isValidDurationFormat(duration);
    }

    /**
     * Updates an existing song's metadata in the library.
     *
     * @param songId target song ID
     * @param newTitle updated title
     * @param newArtist updated artist
     * @param newDuration updated duration
     * @return true if found and updated
     * @throws DatabaseException if validation fails, duplicate exists, or SQL fails
     */
    public boolean updateSong(int songId, String newTitle, String newArtist, String newDuration)
            throws DatabaseException {
        return songDao.updateSong(songId, newTitle, newArtist, newDuration);
    }

    /**
     * Permanently deletes a song from the library.
     *
     * @param songId target song ID
     * @return true if deleted
     * @throws DatabaseException if ID is invalid or deletion fails
     */
    public boolean deleteSong(int songId) throws DatabaseException {
        return songDao.deleteSong(songId);
    }
}
