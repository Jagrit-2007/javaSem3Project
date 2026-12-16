package org.example;

import org.example.db.DatabaseConfig;
import org.example.db.DatabaseConnectionManager;
import org.example.db.DatabaseException;
import org.example.db.DatabaseInitializer;
import org.example.db.PlaylistDao;
import org.example.db.RecentlyPlayedDao;
import org.example.db.SongDao;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.List;
import java.util.Optional;
import java.util.Scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end MySQL JDBC integration test suite executed against an isolated test database
 * initialized from {@code database/music_playlist_engine.sql}.
 *
 * Activated when MySQL test credentials are available via:
 * - System properties: -Dmusic.test.db.user / -Dmusic.test.db.password (or -Dmusic.db.*)
 * - Environment variables: MUSIC_TEST_DB_USER / MUSIC_TEST_DB_PASSWORD (or MUSIC_DB_* / DB_*)
 * - External properties file: config/db.properties
 */
@EnabledIf("isMySqlTestConfigured")
class MySqlIntegrationTest {

    private static final String DEFAULT_TEST_DB = "music_playlist_engine_test";

    private static DatabaseConfig baseConfig;
    private static String testDbName;
    private static DatabaseConnectionManager testConnectionManager;

    private SongDao songDao;
    private PlaylistDao playlistDao;
    private RecentlyPlayedDao recentlyPlayedDao;

    static boolean isMySqlTestConfigured() {
        try {
            resolveBaseConfig();
            return true;
        } catch (DatabaseException e) {
            return false;
        }
    }

    private static DatabaseConfig resolveBaseConfig() throws DatabaseException {
        String testUser = firstNonBlank(
                System.getProperty("music.test.db.user"),
                System.getenv("MUSIC_TEST_DB_USER"),
                System.getenv("TEST_DB_USER")
        );
        String testPassword = firstNonNull(
                System.getProperty("music.test.db.password"),
                System.getenv("MUSIC_TEST_DB_PASSWORD"),
                System.getenv("TEST_DB_PASSWORD")
        );
        String testHost = firstNonBlank(
                System.getProperty("music.test.db.host"),
                System.getenv("MUSIC_TEST_DB_HOST"),
                DatabaseConfig.DEFAULT_HOST
        );
        String testPort = firstNonBlank(
                System.getProperty("music.test.db.port"),
                System.getenv("MUSIC_TEST_DB_PORT"),
                DatabaseConfig.DEFAULT_PORT
        );

        String configuredTestDb = firstNonBlank(
                System.getProperty("music.test.db.name"),
                System.getenv("MUSIC_TEST_DB_NAME"),
                System.getenv("TEST_DB_NAME"),
                DEFAULT_TEST_DB
        );
        testDbName = configuredTestDb;

        if (testUser != null && testPassword != null) {
            String url = firstNonBlank(
                    System.getProperty("music.test.db.url"),
                    System.getenv("MUSIC_TEST_DB_URL"),
                    DatabaseConfig.buildJdbcUrl(testHost, testPort, configuredTestDb)
            );
            return DatabaseConfig.of(url, testUser, testPassword);
        }

        DatabaseConfig fallback = DatabaseConfig.loadDefault();
        return fallback.withDatabaseName(configuredTestDb);
    }

    @BeforeAll
    static void setUpDatabaseOnce() throws DatabaseException {
        baseConfig = resolveBaseConfig();
        testConnectionManager = DatabaseInitializer.initializeIsolatedTestDatabase(
                baseConfig,
                testDbName,
                DatabaseInitializer.DEFAULT_SQL_SCRIPT_PATH
        );
    }

    @BeforeEach
    void resetIsolatedTestDatabase() throws DatabaseException {
        testConnectionManager = DatabaseInitializer.initializeIsolatedTestDatabase(
                baseConfig,
                testDbName,
                DatabaseInitializer.DEFAULT_SQL_SCRIPT_PATH
        );
        songDao = new SongDao(testConnectionManager);
        playlistDao = new PlaylistDao(testConnectionManager);
        recentlyPlayedDao = new RecentlyPlayedDao(testConnectionManager);
    }

    @Test
    void testConnectivityAndSchemaAndSampleDataLoadedFromSqlScript() throws Exception {
        testConnectionManager.verifyConnection();
        try (Connection conn = testConnectionManager.getConnection()) {
            assertTrue(DatabaseInitializer.findMissingTables(conn).isEmpty());
        }

        List<Song> sampleSongs = songDao.findAll();
        assertEquals(8, sampleSongs.size());

        List<Playlist> samplePlaylists = playlistDao.findAllPlaylists();
        assertEquals(3, samplePlaylists.size());

        Optional<Playlist> myPlaylist = playlistDao.findPlaylistByName("My Playlist");
        assertTrue(myPlaylist.isPresent());
        assertEquals(5, myPlaylist.get().size());
        assertEquals(2, myPlaylist.get().getFavorites().size());
    }

    @Test
    void testInsertRetrieveUpdateDeleteSongs() throws Exception {
        Song inserted = songDao.insertSong(new Song("Numb", "Linkin Park", "3:07"));
        assertNotNull(inserted.getId());

        Optional<Song> fetched = songDao.findById(inserted.getId());
        assertTrue(fetched.isPresent());
        assertEquals("Numb", fetched.get().getTitle());
        assertEquals("Linkin Park", fetched.get().getArtist());
        assertEquals("3:07", fetched.get().getDuration());

        assertTrue(songDao.searchByTitle("Numb").contains(inserted));
        assertTrue(songDao.searchByArtist("Linkin").contains(inserted));

        assertTrue(songDao.updateSong(inserted.getId(), "Numb (Encore)", "Linkin Park & Jay-Z", "3:25"));
        Song updated = songDao.findById(inserted.getId()).orElseThrow();
        assertEquals("Numb (Encore)", updated.getTitle());
        assertEquals("Linkin Park & Jay-Z", updated.getArtist());
        assertEquals("3:25", updated.getDuration());

        assertTrue(songDao.deleteSong(inserted.getId()));
        assertTrue(songDao.findById(inserted.getId()).isEmpty());
        assertFalse(songDao.deleteSong(inserted.getId()));
    }

    @Test
    void testCreateRetrieveUpdateDeletePlaylists() throws Exception {
        Playlist created = playlistDao.createPlaylist("Road Trip", "Highway rock and synthwave");
        assertNotNull(created.getId());

        Optional<Playlist> fetched = playlistDao.findPlaylistById(created.getId());
        assertTrue(fetched.isPresent());
        assertEquals("Road Trip", fetched.get().getName());
        assertEquals("Highway rock and synthwave", fetched.get().getDescription());

        assertTrue(playlistDao.updatePlaylist(created.getId(), "Late Night Drive", "Relaxed electronic"));
        Playlist updated = playlistDao.findPlaylistById(created.getId()).orElseThrow();
        assertEquals("Late Night Drive", updated.getName());
        assertEquals("Relaxed electronic", updated.getDescription());

        assertTrue(playlistDao.deletePlaylist(created.getId()));
        assertTrue(playlistDao.findPlaylistById(created.getId()).isEmpty());
    }

    @Test
    void testAddRemoveReorderFavoritesAndRetrievePlaylistContents() throws Exception {
        Playlist created = playlistDao.createPlaylist("Coding Focus", "Instrumental and lo-fi");
        Song s1 = songDao.insertSong(new Song("Time", "Hans Zimmer", "4:35"));
        Song s2 = songDao.insertSong(new Song("Midnight City", "M83", "4:03"));
        Song s3 = songDao.insertSong(new Song("Intro", "The xx", "2:07"));

        playlistDao.addSongToPlaylist(created.getId(), s1.getId());
        playlistDao.addSongToPlaylist(created.getId(), s2.getId());
        playlistDao.addSongToPlaylist(created.getId(), s3.getId());

        List<Song> contents = playlistDao.getPlaylistSongs(created.getId());
        assertEquals(List.of(s1, s2, s3), contents);

        assertTrue(playlistDao.markFavorite(created.getId(), s2.getId(), true));
        assertEquals(List.of(s2), playlistDao.getFavoriteSongs(created.getId()));

        // Reorder in transaction
        assertTrue(playlistDao.updatePlaylistOrder(created.getId(), List.of(s3, s1, s2)));
        assertEquals(List.of(s3, s1, s2), playlistDao.getPlaylistSongs(created.getId()));

        // Remove middle song and verify position compaction + catalog preservation
        assertTrue(playlistDao.removeSongFromPlaylist(created.getId(), s1.getId()));
        assertEquals(List.of(s3, s2), playlistDao.getPlaylistSongs(created.getId()));
        assertTrue(songDao.findById(s1.getId()).isPresent());
    }

    @Test
    void testInvalidInputsDuplicateRecordsSqlInjectionAndForeignKeys() throws Exception {
        // Invalid inputs
        DatabaseException blankSong = assertThrows(DatabaseException.class,
                () -> songDao.updateSong(1, "   ", "Artist", "3:00"));
        assertEquals(DatabaseException.ErrorType.VALIDATION_ERROR, blankSong.getErrorType());

        DatabaseException invalidId = assertThrows(DatabaseException.class,
                () -> playlistDao.findPlaylistById(0));
        assertEquals(DatabaseException.ErrorType.VALIDATION_ERROR, invalidId.getErrorType());

        // Duplicate song identity
        DatabaseException dupSong = assertThrows(DatabaseException.class,
                () -> songDao.insertSong(new Song("Perfect", "Ed Sheeran", "4:23")));
        assertEquals(DatabaseException.ErrorType.DUPLICATE_ENTRY, dupSong.getErrorType());

        // Duplicate playlist name
        DatabaseException dupPlaylist = assertThrows(DatabaseException.class,
                () -> playlistDao.createPlaylist("My Playlist", "Duplicate"));
        assertEquals(DatabaseException.ErrorType.DUPLICATE_ENTRY, dupPlaylist.getErrorType());

        // Duplicate song in same playlist
        Playlist myPlaylist = playlistDao.findPlaylistByName("My Playlist").orElseThrow();
        Song perfect = myPlaylist.getSongs().get(0);
        DatabaseException dupMembership = assertThrows(DatabaseException.class,
                () -> playlistDao.addSongToPlaylist(myPlaylist.getId(), perfect.getId()));
        assertEquals(DatabaseException.ErrorType.DUPLICATE_ENTRY, dupMembership.getErrorType());

        // Foreign key violation (nonexistent song ID)
        DatabaseException fkViolation = assertThrows(DatabaseException.class,
                () -> playlistDao.addSongToPlaylist(myPlaylist.getId(), 999999));
        assertEquals(DatabaseException.ErrorType.CONSTRAINT_VIOLATION, fkViolation.getErrorType());

        // SQL injection string safely parameterized as literal data
        Song injectionPayload = songDao.insertSong(new Song("100% Real' OR '1'='1", "Bobby; DROP TABLE songs;--", "3:15"));
        assertTrue(songDao.searchByTitle("100% Real' OR").contains(injectionPayload));
        assertFalse(songDao.findAll().isEmpty());

        // Cascade delete verification
        recentlyPlayedDao.recordPlay(injectionPayload.getId(), myPlaylist.getId());
        playlistDao.addSongToPlaylist(myPlaylist.getId(), injectionPayload.getId());
        assertTrue(songDao.deleteSong(injectionPayload.getId()));
        assertFalse(playlistDao.getPlaylistSongs(myPlaylist.getId()).contains(injectionPayload));
        assertFalse(recentlyPlayedDao.getRecentlyPlayed(20).contains(injectionPayload));
    }

    @Test
    void testConnectionFailureAgainstMySqlWithInvalidCredentials() throws Exception {
        DatabaseConfig badCreds = DatabaseConfig.of(
                testConnectionManager.getConfig().getUrl(),
                "nonexistent_invalid_user_999",
                "wrong_password_999"
        );
        DatabaseConnectionManager failingManager = new DatabaseConnectionManager(badCreds);
        DatabaseException ex = assertThrows(DatabaseException.class, failingManager::verifyConnection);
        assertEquals(DatabaseException.ErrorType.CONNECTION_ERROR, ex.getErrorType());
    }

    @Test
    void testPersistenceAcrossApplicationRestartsAndTerminalFlows() throws Exception {
        String session1Input = String.join("\n",
                "18", "Study Mix", "Deep focus tracks",   // Create playlist
                "7", "Clair de Lune", "Debussy", "5:05",   // Add song manually
                "13", "1",                                 // Mark song 1 favorite
                "4", "1",                                  // Play song 1
                "3",                                       // View playlist
                "0"                                        // Exit
        ) + "\n";

        ByteArrayOutputStream out1 = new ByteArrayOutputStream();
        PrintStream originalOut = System.out;
        try {
            System.setOut(new PrintStream(out1, true, StandardCharsets.UTF_8));
            Main.runApplication(new Scanner(session1Input), testConnectionManager);
        } finally {
            System.setOut(originalOut);
        }

        // Simulate restart with fresh connection manager and DAOs
        DatabaseConnectionManager restartedManager = new DatabaseConnectionManager(testConnectionManager.getConfig());
        String session2Input = String.join("\n",
                "17", "4",   // Switch to Study Mix (4th playlist after 3 seeded playlists)
                "3",         // View playlist
                "14",        // View favorites
                "6",         // View recently played
                "0"          // Exit
        ) + "\n";

        ByteArrayOutputStream out2 = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(out2, true, StandardCharsets.UTF_8));
            Main.runApplication(new Scanner(session2Input), restartedManager);
        } finally {
            System.setOut(originalOut);
        }

        String session2Output = out2.toString(StandardCharsets.UTF_8);
        assertTrue(session2Output.contains("Study Mix"));
        assertTrue(session2Output.contains("Clair de Lune - Debussy [5:05]"));
    }

    @Test
    void testBatchTransactionRollbackAndMenuCrudFlows() throws Exception {
        Playlist playlist = playlistDao.createPlaylist("Batch Test", "Transaction verification");
        Song duplicateSong = new Song("Perfect", "Ed Sheeran", "4:23");
        Song uniqueSong = new Song("Temporary Track", "Test Artist", "2:30");

        playlistDao.addNewOrExistingSongToPlaylist(playlist.getId(), duplicateSong);
        DatabaseException batchFailure = assertThrows(DatabaseException.class,
                () -> playlistDao.addSongsToPlaylistBatch(playlist.getId(), List.of(uniqueSong, duplicateSong)));
        assertEquals(DatabaseException.ErrorType.DUPLICATE_ENTRY, batchFailure.getErrorType());

        // Verify transaction rolled back uniqueSong from playlist_songs
        assertEquals(1, playlistDao.getPlaylistSongs(playlist.getId()).size());

        // Test remaining menu options (5 shuffle, 8 remove, 9/10 search, 11/12 nav, 15 batch, 16 stats, 19 update playlist, 21 library add, 22 update song, 23 delete song, 20 delete playlist)
        String cliFlow = String.join("\n",
                "17", "1",                                      // Switch to My Playlist
                "5",                                            // Shuffle and persist order
                "9", "Perfect",                                 // Local title search
                "10", "Ed Sheeran",                             // Local artist search
                "11",                                           // Next song
                "12",                                           // Previous song
                "16",                                           // Statistics
                "19", "4", "Batch Renamed", "Updated desc",     // Update Batch Test playlist
                "17", "4",                                      // Switch to Batch Renamed
                "21", "6",                                      // Add catalog song #6 (Levitating) to active playlist
                "8", "2",                                       // Remove song #2 from active playlist
                "22", "6", "Levitating (Remix)", "", "",        // Update catalog song #6 title
                "15",
                "Batch Song 1", "Batch Artist", "2:10",
                "Batch Song 2", "Batch Artist", "2:20",
                "Batch Song 3", "Batch Artist", "2:30",
                "Batch Song 4", "Batch Artist", "2:40",
                "Batch Song 5", "Batch Artist", "2:50",         // 5-song quick create
                "20", "4", "yes",                               // Delete Batch Renamed playlist
                "23", "9", "yes",                               // Delete Batch Song 1 from library
                "0"
        ) + "\n";

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream originalOut = System.out;
        try {
            System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
            Main.runApplication(new Scanner(cliFlow), testConnectionManager);
        } finally {
            System.setOut(originalOut);
        }

        String text = out.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("Playlist shuffled successfully."));
        assertTrue(text.contains("Playlist updated successfully."));
        assertTrue(text.contains("5 songs added."));
        assertTrue(text.contains("Song updated successfully."));
        assertTrue(text.contains("Deleted playlist: Batch Renamed"));
        assertTrue(text.contains("Deleted from song library:"));
        assertTrue(playlistDao.findPlaylistById(playlist.getId()).isEmpty());
        assertTrue(songDao.searchByTitle("Levitating (Remix)").size() == 1);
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
}
