package org.example;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Manages a playlist and its songs.
 */
public class Playlist {

    private Integer id;
    private String name;
    private String description;
    private final List<Song> songs;
    private final List<Song> favorites;
    private int currentIndex = -1;

    public Playlist() {
        this(null, "My Playlist", "");
    }

    public Playlist(Integer id, String name, String description) {
        Objects.requireNonNull(name, "Playlist name cannot be null");
        String trimmedName = name.trim();
        if (trimmedName.isEmpty()) {
            throw new IllegalArgumentException("Playlist name cannot be blank");
        }
        this.id = id;
        this.name = trimmedName;
        this.description = description == null ? "" : description.trim();
        this.songs = new ArrayList<>();
        this.favorites = new ArrayList<>();
    }

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        Objects.requireNonNull(name, "Playlist name cannot be null");
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Playlist name cannot be blank");
        }
        this.name = trimmed;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description == null ? "" : description.trim();
    }

    /**
     * Replaces the playlist's in-memory songs and favorites with fresh database state
     * while preserving the currently playing song cursor if that song still exists.
     *
     * @param loadedSongs ordered songs loaded from the database
     * @param loadedFavorites subset of loadedSongs marked as favorites
     */
    public void syncWithDatabase(List<Song> loadedSongs, List<Song> loadedFavorites) {
        Song previousCurrent = getCurrentSong();
        this.songs.clear();
        this.favorites.clear();

        if (loadedSongs != null) {
            for (Song song : loadedSongs) {
                if (song != null) {
                    this.songs.add(song);
                }
            }
        }

        if (loadedFavorites != null) {
            for (Song fav : loadedFavorites) {
                if (fav == null) {
                    continue;
                }
                for (Song member : this.songs) {
                    if (matchesSong(member, fav) && !containsByReference(this.favorites, member)) {
                        this.favorites.add(member);
                        break;
                    }
                }
            }
        }

        this.currentIndex = -1;
        if (previousCurrent != null) {
            for (int i = 0; i < this.songs.size(); i++) {
                if (matchesSong(this.songs.get(i), previousCurrent)) {
                    this.currentIndex = i;
                    break;
                }
            }
        }
    }

    private static boolean matchesSong(Song a, Song b) {
        if (a.getId() != null && b.getId() != null) {
            return a.getId().equals(b.getId());
        }
        return a == b || a.equals(b);
    }

    private static boolean containsByReference(List<Song> list, Song target) {
        for (Song item : list) {
            if (item == target) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds a song to the playlist in insertion order.
     * Adding a song does not alter the currentIndex or record playback.
     *
     * @param song the song to add
     * @return true if the song was added, false if null
     */
    public boolean addSong(Song song) {
        if (song == null) {
            return false;
        }
        return songs.add(song);
    }

    /**
     * Removes a song from the playlist using a 1-based song number.
     * Updates currentIndex according to playback preservation rules:
     * - If the last remaining song is removed: currentIndex = -1
     * - If a song before the current song is removed: currentIndex--
     * - If the current song is removed:
     *     - if no songs remain: currentIndex = -1
     *     - if another song now occupies the same index: keep that index
     *     - if the removed current song was the final item: move currentIndex to songs.size() - 1
     * - If a song after the current song is removed: currentIndex remains unchanged
     *
     * Removing a song does not modify RecentlyPlayedManager.
     *
     * @param songNumber 1-based song number
     * @return the removed Song, or null if invalid or playlist is empty
     */
    public Song removeSong(int songNumber) {
        if (songs.isEmpty() || songNumber < 1 || songNumber > songs.size()) {
            return null;
        }

        int index = songNumber - 1;
        Song removedSong = songs.remove(index);
        favorites.removeIf(fav -> fav == removedSong);

        if (songs.isEmpty()) {
            currentIndex = -1;
        } else if (index < currentIndex) {
            currentIndex--;
        } else if (index == currentIndex) {
            if (currentIndex >= songs.size()) {
                currentIndex = songs.size() - 1;
            }
        }

        return removedSong;
    }

    /**
     * Marks a song in the playlist as a favorite using a 1-based song number.
     * Compares by object identity so duplicate song objects are tracked distinctly.
     * Does not alter currentIndex or record playback.
     *
     * @param songNumber 1-based song number
     * @return true if added to favorites, false if invalid, empty, or already a favorite
     */
    public boolean addFavorite(int songNumber) {
        int index = songNumber - 1;
        if (songs.isEmpty() || index < 0 || index >= songs.size()) {
            return false;
        }

        Song target = songs.get(index);
        if (containsByReference(favorites, target)) {
            return false;
        }
        return favorites.add(target);
    }

    /**
     * Checks whether the song at the given 1-based track number is marked as favorite.
     *
     * @param songNumber 1-based song number
     * @return true if valid and marked as favorite
     */
    public boolean isFavorite(int songNumber) {
        int index = songNumber - 1;
        if (songs.isEmpty() || index < 0 || index >= songs.size()) {
            return false;
        }
        return containsByReference(favorites, songs.get(index));
    }

    /**
     * Returns an unmodifiable view of the favorite songs.
     *
     * @return unmodifiable list of favorite songs
     */
    public List<Song> getFavorites() {
        return Collections.unmodifiableList(favorites);
    }

    /**
     * Returns an unmodifiable view of the songs in the playlist.
     *
     * @return unmodifiable list of songs
     */
    public List<Song> getSongs() {
        return Collections.unmodifiableList(songs);
    }

    public boolean isEmpty() {
        return songs.isEmpty();
    }

    public int size() {
        return songs.size();
    }

    /**
     * Returns the currently playing song, or null if no song is selected.
     *
     * @return current Song or null
     */
    public Song getCurrentSong() {
        if (currentIndex >= 0 && currentIndex < songs.size()) {
            return songs.get(currentIndex);
        }
        return null;
    }

    /**
     * Returns the current playback index (0-based) or -1 if no song is selected.
     *
     * @return current index or -1
     */
    public int getCurrentIndex() {
        return currentIndex;
    }

    /**
     * Selects and plays a song using a 1-based user-facing song number.
     * Converts to 0-based index internally and updates currentIndex.
     * Does not print output and does not update recently played history.
     *
     * @param songNumber 1-based song number
     * @return the selected Song, or null if invalid or playlist is empty
     */
    public Song playSong(int songNumber) {
        int index = songNumber - 1;
        if (songs.isEmpty() || index < 0 || index >= songs.size()) {
            return null;
        }
        this.currentIndex = index;
        return songs.get(index);
    }

    /**
     * Moves to the next song. Circular navigation.
     * If no song is selected, selects the first song.
     * Does not print output and does not update recently played history.
     *
     * @return the next Song, or null if the playlist is empty
     */
    public Song playNext() {
        if (songs.isEmpty()) {
            return null;
        }
        if (currentIndex == -1) {
            currentIndex = 0;
        } else {
            currentIndex = (currentIndex + 1) % songs.size();
        }
        return songs.get(currentIndex);
    }

    /**
     * Moves to the previous song. Circular navigation.
     * If no song is selected, selects the last song.
     * Does not print output and does not update recently played history.
     *
     * @return the previous Song, or null if the playlist is empty
     */
    public Song playPrevious() {
        if (songs.isEmpty()) {
            return null;
        }
        if (currentIndex == -1) {
            currentIndex = songs.size() - 1;
        } else {
            currentIndex = (currentIndex - 1 + songs.size()) % songs.size();
        }
        return songs.get(currentIndex);
    }

    /**
     * Searches the local playlist for songs matching the query by title.
     * Case-insensitive, partial match.
     *
     * @param query title search term
     * @return list of matching Song objects, or empty list if no matches or blank query
     */
    public List<Song> searchByTitle(String query) {
        if (query == null || query.trim().isEmpty()) {
            return new ArrayList<>();
        }
        String term = query.trim().toLowerCase();
        List<Song> results = new ArrayList<>();
        for (Song song : songs) {
            if (song.getTitle().toLowerCase().contains(term)) {
                results.add(song);
            }
        }
        return results;
    }

    /**
     * Searches the local playlist for songs matching the query by artist.
     * Case-insensitive, partial match.
     *
     * @param query artist search term
     * @return list of matching Song objects, or empty list if no matches or blank query
     */
    public List<Song> searchByArtist(String query) {
        if (query == null || query.trim().isEmpty()) {
            return new ArrayList<>();
        }
        String term = query.trim().toLowerCase();
        List<Song> results = new ArrayList<>();
        for (Song song : songs) {
            if (song.getArtist().toLowerCase().contains(term)) {
                results.add(song);
            }
        }
        return results;
    }

    /**
     * Randomly reorders the songs in the playlist.
     * If the playlist has 0 or 1 song, returns false without shuffling.
     * If 2 or more songs, reorders with Collections.shuffle.
     * If a current song is selected, preserves the same Song object reference
     * and updates currentIndex to its new position.
     *
     * @return true if shuffled successfully, false if 0 or 1 song
     */
    public boolean shufflePlaylist() {
        if (songs.size() < 2) {
            return false;
        }

        Song currentSong = getCurrentSong();
        Collections.shuffle(songs);

        if (currentSong != null) {
            for (int i = 0; i < songs.size(); i++) {
                if (songs.get(i) == currentSong) {
                    currentIndex = i;
                    break;
                }
            }
        }

        return true;
    }

    /**
     * Displays all songs in the local playlist with numbers.
     * If a song is currently selected/playing, marks it with "  <-- Now Playing".
     */
    public void displayPlaylist() {
        System.out.println("\n===== LOCAL PLAYLIST: " + name + " =====");
        if (songs.isEmpty()) {
            System.out.println("Your playlist is empty!");
        } else {
            for (int i = 0; i < songs.size(); i++) {
                if (i == currentIndex) {
                    System.out.println((i + 1) + ". " + songs.get(i) + "  <-- Now Playing");
                } else {
                    System.out.println((i + 1) + ". " + songs.get(i));
                }
            }
        }
        System.out.println("==========================");
    }

    /**
     * Displays read-only playlist statistics: total song count, longest song,
     * shortest song, and total playlist duration.
     * Songs with invalid m:ss durations are skipped for duration stats while still counted.
     */
    public void displayStatistics() {
        if (songs.isEmpty()) {
            System.out.println("Playlist is empty.");
            return;
        }

        Song longestSong = null;
        Song shortestSong = null;
        int maxSeconds = -1;
        int minSeconds = Integer.MAX_VALUE;
        long totalSeconds = 0;

        for (Song song : songs) {
            int seconds = parseDurationToSeconds(song.getDuration());
            if (seconds < 0) {
                continue;
            }
            totalSeconds += seconds;
            if (seconds > maxSeconds) {
                maxSeconds = seconds;
                longestSong = song;
            }
            if (seconds < minSeconds) {
                minSeconds = seconds;
                shortestSong = song;
            }
        }

        System.out.println("\n===== PLAYLIST STATISTICS =====");
        System.out.println("Total Songs: " + songs.size());
        if (longestSong == null) {
            System.out.println("Longest Song: No valid durations available.");
            System.out.println("Shortest Song: No valid durations available.");
            System.out.println("Total Duration: No valid durations available.");
        } else {
            System.out.println("Longest Song: " + longestSong);
            System.out.println("Shortest Song: " + shortestSong);
            System.out.println("Total Duration: " + formatTotalDuration(totalSeconds));
        }
        System.out.println("===============================");
    }

    /**
     * Converts a duration string in m:ss format to total seconds.
     *
     * @param duration duration string (e.g. "3:45")
     * @return total seconds, or -1 if invalid format
     */
    private int parseDurationToSeconds(String duration) {
        if (!Song.isValidDurationFormat(duration)) {
            return -1;
        }
        String[] parts = duration.trim().split(":");
        try {
            int minutes = Integer.parseInt(parts[0]);
            int seconds = Integer.parseInt(parts[1]);
            return minutes * 60 + seconds;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private String formatTotalDuration(long totalSeconds) {
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) {
            return String.format("%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format("%d:%02d", minutes, seconds);
    }
}
