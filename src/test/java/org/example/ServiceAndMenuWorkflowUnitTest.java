package org.example;

import org.example.db.DatabaseConfig;
import org.example.db.DatabaseConnectionManager;
import org.example.db.DatabaseException;
import org.example.db.PlaylistDao;
import org.example.db.RecentlyPlayedDao;
import org.example.db.SongDao;
import org.example.service.PlaylistService;
import org.example.service.RecentlyPlayedService;
import org.example.service.SongService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for the refactored service layer, domain helpers,
 * and terminal menu routing in {@link Main}.
 */
class ServiceAndMenuWorkflowUnitTest {

    private InMemoryStore store;
    private SongService songService;
    private PlaylistService playlistService;
    private RecentlyPlayedService recentlyPlayedService;

    @BeforeEach
    void setUp() throws DatabaseException {
        DatabaseConfig dummyConfig = DatabaseConfig.of(
                "jdbc:mysql://localhost:3306/music_playlist_engine", "test", "test");
        DatabaseConnectionManager dummyManager = new DatabaseConnectionManager(dummyConfig);

        store = new InMemoryStore();
        InMemorySongDao songDao = new InMemorySongDao(dummyManager, store);
        InMemoryPlaylistDao playlistDao = new InMemoryPlaylistDao(dummyManager, store);
        InMemoryRecentlyPlayedDao recentDao = new InMemoryRecentlyPlayedDao(dummyManager, store);

        songService = new SongService(songDao);
        playlistService = new PlaylistService(playlistDao);
        recentlyPlayedService = new RecentlyPlayedService(recentDao, new RecentlyPlayedManager(10));
    }

    @Test
    void songDurationHelperAndPlaylistFavoriteCheckWorkCorrectly() {
        assertTrue(Song.isValidDurationFormat("3:45"));
        assertTrue(Song.isValidDurationFormat("0:05"));
        assertTrue(Song.isValidDurationFormat("12:00"));
        assertFalse(Song.isValidDurationFormat(null));
        assertFalse(Song.isValidDurationFormat("Unknown"));
        assertFalse(Song.isValidDurationFormat("3:60"));
        assertFalse(Song.isValidDurationFormat("abc"));

        Playlist playlist = new Playlist(1, "Mix", "");
        Song s1 = new Song(1, "Song A", "Artist", "3:00");
        playlist.addSong(s1);
        assertFalse(playlist.isFavorite(1));
        assertFalse(playlist.isFavorite(0));
        assertTrue(playlist.addFavorite(1));
        assertTrue(playlist.isFavorite(1));
    }

    @Test
    void songServiceValidatesManualSongsAndDelegatesCrud() throws DatabaseException {
        Song valid = songService.createValidatedSong("  Viva La Vida ", " Coldplay ", " 4:02 ");
        assertEquals("Viva La Vida", valid.getTitle());
        assertEquals("Coldplay", valid.getArtist());
        assertEquals("4:02", valid.getDuration());

        DatabaseException invalid = assertThrows(DatabaseException.class,
                () -> songService.createValidatedSong("Title", "Artist", "invalid"));
        assertEquals(DatabaseException.ErrorType.VALIDATION_ERROR, invalid.getErrorType());

        Song s1 = store.addCatalogSong(new Song("Perfect", "Ed Sheeran", "4:23"));
        assertEquals(1, songService.getAllSongs().size());
        assertTrue(songService.updateSong(s1.getId(), "Perfect (Acoustic)", "Ed Sheeran", "4:20"));
        assertEquals("Perfect (Acoustic)", songService.findSongById(s1.getId()).orElseThrow().getTitle());
        assertTrue(songService.deleteSong(s1.getId()));
        assertTrue(songService.getAllSongs().isEmpty());
    }

    @Test
    void playlistServiceCoordinatesPersistenceAndRestoresStateOnShuffleFailure() throws DatabaseException {
        Playlist other = store.createPlaylist("Workout", "Gym");
        Playlist defaultPlaylist = store.createPlaylist("My Playlist", "Default");
        Song s1 = store.addCatalogSong(new Song("Perfect", "Ed Sheeran", "4:23"));
        Song s2 = store.addCatalogSong(new Song("Believer", "Imagine Dragons", "3:24"));

        Playlist initial = playlistService.selectInitialPlaylist();
        assertNotNull(initial);
        assertEquals(defaultPlaylist.getId(), initial.getId());

        // Add existing catalog song + new song
        playlistService.addSongToPlaylist(initial, s1);
        Song s2Persisted = playlistService.addSongToPlaylist(initial, new Song("Believer", "Imagine Dragons", "3:24"));
        assertEquals(s2.getId(), s2Persisted.getId());
        assertEquals(2, initial.size());

        // Favorite and remove
        assertTrue(playlistService.markSongAsFavorite(initial, 1));
        assertFalse(playlistService.markSongAsFavorite(initial, 1));
        assertEquals(1, initial.getFavorites().size());

        // Shuffle rollback on DB failure restores persisted order
        List<Song> persistedOrderBeforeFailure = List.copyOf(initial.getSongs());
        store.failNextOrderUpdate = true;
        assertThrows(DatabaseException.class, () -> playlistService.shufflePlaylist(initial));
        assertEquals(persistedOrderBeforeFailure, initial.getSongs());

        // Remove and refresh fallback when deleted
        assertEquals(s1, playlistService.removeSongFromPlaylist(initial, 1));
        assertEquals(1, initial.size());
        assertTrue(playlistService.deletePlaylist(initial.getId()));
        Playlist fallback = playlistService.refreshPlaylist(initial);
        assertNotNull(fallback);
        assertEquals(other.getId(), fallback.getId());
    }

    @Test
    void recentlyPlayedServiceSyncsAndPersistsPlaybackEvents() throws DatabaseException {
        Playlist playlist = store.createPlaylist("My Playlist", "");
        Song s1 = store.addCatalogSong(new Song("Perfect", "Ed Sheeran", "4:23"));
        Song s2 = store.addCatalogSong(new Song("Starboy", "The Weeknd", "3:50"));

        recentlyPlayedService.recordPlay(s1, playlist);
        recentlyPlayedService.recordPlay(s2, playlist);
        assertEquals(List.of(s2, s1), recentlyPlayedService.getRecentlyPlayed());

        // Simulate restart with fresh manager
        RecentlyPlayedService restarted = new RecentlyPlayedService(
                new InMemoryRecentlyPlayedDao(
                        new DatabaseConnectionManager(DatabaseConfig.of("jdbc:mysql://localhost:3306/music_playlist_engine", "u", "p")),
                        store),
                new RecentlyPlayedManager(10)
        );
        restarted.refreshHistory();
        assertEquals(List.of(s2, s1), restarted.getRecentlyPlayed());
    }

    @Test
    void mainMenuWorkflowHandlesOptionsZeroThroughTwentyThreeWithoutRegression() throws Exception {
        Playlist myPlaylist = store.createPlaylist("My Playlist", "Default");
        Song s1 = store.addCatalogSong(new Song("Perfect", "Ed Sheeran", "4:23"));
        Song s2 = store.addCatalogSong(new Song("Shape of You", "Ed Sheeran", "3:53"));
        Song s3 = store.addCatalogSong(new Song("Believer", "Imagine Dragons", "3:24"));
        store.addPlaylistMembership(myPlaylist.getId(), s1.getId(), true);
        store.addPlaylistMembership(myPlaylist.getId(), s2.getId(), false);

        String cliFlow = String.join("\n",
                "3",                                      // View Local Playlist
                "4", "1",                                 // Play Song 1
                "11",                                     // Next Song
                "12",                                     // Previous Song
                "6",                                      // View Recently Played
                "5",                                      // Shuffle Playlist
                "9", "Perfect",                           // Search Playlist By Title
                "10", "Ed Sheeran",                       // Search Playlist By Artist
                "13", "2",                                // Mark Song 2 as Favorite
                "14",                                     // View Favorites
                "16",                                     // Playlist Statistics
                "7", "Viva La Vida", "Coldplay", "4:02",  // Add Song Manually
                "8", "3",                                 // Remove Song 3
                "18", "Study Mix", "Focus music",         // Create New Playlist
                "19", "2", "Study Mix v2", "Deep focus",  // Update Playlist Details
                "21", "3",                                // View Song Library & Add Believer
                "15",
                "Batch 1", "Artist", "2:10",
                "Batch 2", "Artist", "2:20",
                "Batch 3", "Artist", "2:30",
                "Batch 4", "Artist", "2:40",
                "Batch 5", "Artist", "2:50",              // Create 5-Song Playlist
                "22", "3", "Believer (Live)", "", "",     // Update Song Details
                "17", "1",                                // View & Switch back to My Playlist
                "20", "2", "yes",                         // Delete Study Mix v2
                "23", "5", "yes",                         // Delete Batch 1 from Library
                "99",                                     // Invalid option handling
                "0"                                       // Exit
        ) + "\n";

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream originalOut = System.out;
        try {
            System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
            Main.runApplication(new Scanner(cliFlow), songService, playlistService, recentlyPlayedService);
        } finally {
            System.setOut(originalOut);
        }

        String text = out.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("LOCAL PLAYLIST: My Playlist"));
        assertTrue(text.contains("Now Playing: Perfect - Ed Sheeran [4:23]"));
        assertTrue(text.contains("Playlist shuffled successfully."));
        assertTrue(text.contains("Song added successfully: Viva La Vida - Coldplay [4:02]"));
        assertTrue(text.contains("Created and activated playlist: Study Mix"));
        assertTrue(text.contains("Playlist updated successfully."));
        assertTrue(text.contains("5 songs added."));
        assertTrue(text.contains("Song updated successfully."));
        assertTrue(text.contains("Switched active playlist to: My Playlist"));
        assertTrue(text.contains("Deleted playlist: Study Mix v2"));
        assertTrue(text.contains("Deleted from song library:"));
        assertTrue(text.contains("Invalid choice! Please select an option from the menu."));
        assertTrue(text.contains("Thank you for using Music Playlist Engine!"));
    }

    @Test
    void onlineSearchMenuOptionsOneAndTwoRouteConvertAndPersistSongs() throws Exception {
        Playlist myPlaylist = store.createPlaylist("My Playlist", "Default");
        List<String> recordedQueries = new ArrayList<>();

        DatabaseConfig dummyConfig = DatabaseConfig.of(
                "jdbc:mysql://localhost:3306/music_playlist_engine", "test", "test");
        SongService stubOnlineSongService = new SongService(
                new InMemorySongDao(new DatabaseConnectionManager(dummyConfig), store)) {
            @Override
            public List<Song> searchOnline(String keyword, int searchType) {
                recordedQueries.add(searchType + ":" + keyword);
                if ("NoMatches".equals(keyword)) {
                    return List.of();
                }
                if (searchType == 1) {
                    return List.of(
                            new Song("Yellow", "Coldplay", "4:29"),
                            new Song("Yellow Submarine", "The Beatles", "2:40")
                    );
                }
                return List.of(
                        new Song("Fix You", "Coldplay", "4:55"),
                        new Song("Clocks", "Coldplay", "5:07")
                );
            }
        };

        String cliFlow = String.join("\n",
                "1", "Yellow", "1",      // Option 1: Title search -> import result #1
                "2", "Coldplay", "2",    // Option 2: Artist search -> import result #2
                "1", "Yellow", "0",      // Option 1: Cancel import
                "2", "Coldplay", "99",   // Option 2: Invalid selection
                "1", "NoMatches",        // Empty/error API result handling
                "0"
        ) + "\n";

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream originalOut = System.out;
        try {
            System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
            Main.runApplication(
                    new Scanner(cliFlow), stubOnlineSongService, playlistService, recentlyPlayedService);
        } finally {
            System.setOut(originalOut);
        }

        String text = out.toString(StandardCharsets.UTF_8);
        assertEquals(List.of("1:Yellow", "2:Coldplay", "1:Yellow", "2:Coldplay", "1:NoMatches"), recordedQueries);
        assertTrue(text.contains("Song added to your playlist: Yellow - Coldplay [4:29]"));
        assertTrue(text.contains("Song added to your playlist: Clocks - Coldplay [5:07]"));
        assertTrue(text.contains("Song not added."));
        assertTrue(text.contains("Invalid song number! Selection cancelled."));

        Playlist persisted = playlistService.getAllPlaylists().stream()
                .filter(p -> p.getId().equals(myPlaylist.getId()))
                .findFirst()
                .orElseThrow();
        assertEquals(2, persisted.size());
        assertEquals("Yellow", persisted.getSongs().get(0).getTitle());
        assertNotNull(persisted.getSongs().get(0).getId());
        assertEquals("Clocks", persisted.getSongs().get(1).getTitle());
        assertNotNull(persisted.getSongs().get(1).getId());
    }

    private static final class InMemoryStore {
        int nextSongId = 1;
        int nextPlaylistId = 1;
        boolean failNextOrderUpdate;
        final Map<Integer, Song> songs = new LinkedHashMap<>();
        final Map<Integer, PlaylistRecord> playlists = new LinkedHashMap<>();
        final List<Integer> recentlyPlayedSongIdsNewestFirst = new ArrayList<>();

        Song addCatalogSong(Song song) {
            for (Song existing : songs.values()) {
                if (existing.equals(song)) {
                    return existing;
                }
            }
            Song persisted = song.withId(nextSongId++);
            songs.put(persisted.getId(), persisted);
            return persisted;
        }

        Playlist createPlaylist(String name, String description) {
            int id = nextPlaylistId++;
            PlaylistRecord record = new PlaylistRecord(id, name, description == null ? "" : description.trim());
            playlists.put(id, record);
            return new Playlist(id, record.name, record.description);
        }

        void addPlaylistMembership(int playlistId, int songId, boolean favorite) {
            PlaylistRecord record = playlists.get(playlistId);
            if (record != null && !record.songIds.contains(songId)) {
                record.songIds.add(songId);
                if (favorite) {
                    record.favoriteSongIds.add(songId);
                }
            }
        }

        Playlist hydrate(PlaylistRecord record) {
            Playlist copy = new Playlist(record.id, record.name, record.description);
            List<Song> loadedSongs = new ArrayList<>();
            List<Song> loadedFavorites = new ArrayList<>();
            for (Integer songId : record.songIds) {
                Song song = songs.get(songId);
                if (song != null) {
                    loadedSongs.add(song);
                    if (record.favoriteSongIds.contains(songId)) {
                        loadedFavorites.add(song);
                    }
                }
            }
            copy.syncWithDatabase(loadedSongs, loadedFavorites);
            return copy;
        }
    }

    private static final class PlaylistRecord {
        final int id;
        String name;
        String description;
        final List<Integer> songIds = new ArrayList<>();
        final List<Integer> favoriteSongIds = new ArrayList<>();

        PlaylistRecord(int id, String name, String description) {
            this.id = id;
            this.name = name;
            this.description = description;
        }
    }

    private static final class InMemorySongDao extends SongDao {
        private final InMemoryStore store;

        InMemorySongDao(DatabaseConnectionManager manager, InMemoryStore store) {
            super(manager);
            this.store = store;
        }

        @Override
        public List<Song> findAll() {
            return new ArrayList<>(store.songs.values());
        }

        @Override
        public Optional<Song> findById(int songId) {
            return Optional.ofNullable(store.songs.get(songId));
        }

        @Override
        public boolean updateSong(int songId, String newTitle, String newArtist, String newDuration) {
            if (!store.songs.containsKey(songId)) {
                return false;
            }
            store.songs.put(songId, new Song(songId, newTitle, newArtist, newDuration));
            return true;
        }

        @Override
        public boolean deleteSong(int songId) {
            boolean removed = store.songs.remove(songId) != null;
            if (removed) {
                for (PlaylistRecord record : store.playlists.values()) {
                    record.songIds.remove(Integer.valueOf(songId));
                    record.favoriteSongIds.remove(Integer.valueOf(songId));
                }
                store.recentlyPlayedSongIdsNewestFirst.removeIf(id -> id == songId);
            }
            return removed;
        }
    }

    private static final class InMemoryPlaylistDao extends PlaylistDao {
        private final InMemoryStore store;

        InMemoryPlaylistDao(DatabaseConnectionManager manager, InMemoryStore store) {
            super(manager);
            this.store = store;
        }

        @Override
        public Playlist createPlaylist(String name, String description) {
            return store.createPlaylist(name, description);
        }

        @Override
        public Optional<Playlist> findPlaylistById(int playlistId) {
            PlaylistRecord record = store.playlists.get(playlistId);
            return record == null ? Optional.empty() : Optional.of(store.hydrate(record));
        }

        @Override
        public List<Playlist> findAllPlaylists() {
            List<Playlist> result = new ArrayList<>();
            for (PlaylistRecord record : store.playlists.values()) {
                result.add(store.hydrate(record));
            }
            return result;
        }

        @Override
        public boolean updatePlaylist(int playlistId, String newName, String newDescription) {
            PlaylistRecord record = store.playlists.get(playlistId);
            if (record == null) {
                return false;
            }
            record.name = newName.trim();
            record.description = newDescription == null ? "" : newDescription.trim();
            return true;
        }

        @Override
        public boolean deletePlaylist(int playlistId) {
            return store.playlists.remove(playlistId) != null;
        }

        @Override
        public void addSongToPlaylist(int playlistId, int songId) throws DatabaseException {
            PlaylistRecord record = store.playlists.get(playlistId);
            if (record == null) {
                throw new DatabaseException(DatabaseException.ErrorType.NOT_FOUND, "Playlist not found");
            }
            if (record.songIds.contains(songId)) {
                throw new DatabaseException(DatabaseException.ErrorType.DUPLICATE_ENTRY, "Duplicate song");
            }
            record.songIds.add(songId);
        }

        @Override
        public Song addNewOrExistingSongToPlaylist(int playlistId, Song song) throws DatabaseException {
            Song persisted = store.addCatalogSong(song);
            addSongToPlaylist(playlistId, persisted.getId());
            return persisted;
        }

        @Override
        public List<Song> addSongsToPlaylistBatch(int playlistId, List<Song> songs) throws DatabaseException {
            List<Song> result = new ArrayList<>();
            for (Song song : songs) {
                result.add(addNewOrExistingSongToPlaylist(playlistId, song));
            }
            return result;
        }

        @Override
        public boolean removeSongFromPlaylist(int playlistId, int songId) {
            PlaylistRecord record = store.playlists.get(playlistId);
            if (record == null) {
                return false;
            }
            record.favoriteSongIds.remove(Integer.valueOf(songId));
            return record.songIds.remove(Integer.valueOf(songId));
        }

        @Override
        public boolean updatePlaylistOrder(int playlistId, List<Song> orderedSongs) throws DatabaseException {
            if (store.failNextOrderUpdate) {
                store.failNextOrderUpdate = false;
                throw new DatabaseException(DatabaseException.ErrorType.QUERY_ERROR, "Simulated order update failure");
            }
            PlaylistRecord record = store.playlists.get(playlistId);
            if (record == null) {
                return false;
            }
            record.songIds.clear();
            for (Song song : orderedSongs) {
                record.songIds.add(song.getId());
            }
            return true;
        }

        @Override
        public boolean markFavorite(int playlistId, int songId, boolean favorite) {
            PlaylistRecord record = store.playlists.get(playlistId);
            if (record == null || !record.songIds.contains(songId)) {
                return false;
            }
            if (favorite) {
                if (!record.favoriteSongIds.contains(songId)) {
                    record.favoriteSongIds.add(songId);
                }
            } else {
                record.favoriteSongIds.remove(Integer.valueOf(songId));
            }
            return true;
        }
    }

    private static final class InMemoryRecentlyPlayedDao extends RecentlyPlayedDao {
        private final InMemoryStore store;

        InMemoryRecentlyPlayedDao(DatabaseConnectionManager manager, InMemoryStore store) {
            super(manager);
            this.store = store;
        }

        @Override
        public void recordPlay(int songId, Integer playlistId) {
            store.recentlyPlayedSongIdsNewestFirst.add(0, songId);
        }

        @Override
        public List<Song> getRecentlyPlayed(int limit) {
            List<Song> result = new ArrayList<>();
            for (Integer id : store.recentlyPlayedSongIdsNewestFirst) {
                Song song = store.songs.get(id);
                if (song != null) {
                    result.add(song);
                    if (result.size() >= limit) {
                        break;
                    }
                }
            }
            return result;
        }

        @Override
        public void clearHistory() {
            store.recentlyPlayedSongIdsNewestFirst.clear();
        }
    }
}
