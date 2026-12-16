package org.example;

import org.example.db.DatabaseConfig;
import org.example.db.DatabaseConnectionManager;
import org.example.db.DatabaseException;
import org.example.db.DatabaseInitializer;
import org.example.db.PlaylistDao;
import org.example.db.RecentlyPlayedDao;
import org.example.db.SongDao;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Independent unit and component tests covering domain models, existing application compatibility,
 * SQL schema script verification, external configuration resolution, and connection failure handling.
 */
class PlaylistEngineUnitTest {

    @Test
    void songValidationAndIdentityBehaveCorrectly() {
        Song transientSong = new Song("  Perfect  ", "  Ed Sheeran ", " 4:23 ");
        assertNull(transientSong.getId());
        assertFalse(transientSong.hasId());
        assertEquals("Perfect", transientSong.getTitle());
        assertEquals("Ed Sheeran", transientSong.getArtist());
        assertEquals("4:23", transientSong.getDuration());
        assertEquals("Perfect - Ed Sheeran [4:23]", transientSong.toString());

        Song persisted = transientSong.withId(10);
        assertEquals(10, persisted.getId());
        assertTrue(persisted.hasId());
        assertEquals(transientSong, persisted);
        assertEquals(new Song("perfect", "ed sheeran", "4:23"), persisted);
        assertNotEquals(new Song("Believer", "Imagine Dragons", "3:24"), persisted);

        assertThrows(NullPointerException.class, () -> new Song(null, "Artist", "3:00"));
        assertThrows(IllegalArgumentException.class, () -> new Song("   ", "Artist", "3:00"));
        assertThrows(IllegalArgumentException.class, () -> new Song("Title", "  ", "3:00"));
        assertThrows(IllegalArgumentException.class, () -> new Song("Title", "Artist", ""));
        assertThrows(IllegalArgumentException.class, () -> new Song(0, "Title", "Artist", "3:00"));
    }

    @Test
    void playlistOperationsPreserveStateAndCompatibility() {
        Playlist playlist = new Playlist();
        Song s1 = new Song(1, "Perfect", "Ed Sheeran", "4:23");
        Song s2 = new Song(2, "Shape of You", "Ed Sheeran", "3:53");
        Song s3 = new Song(3, "Believer", "Imagine Dragons", "3:24");

        assertTrue(playlist.addSong(s1));
        assertTrue(playlist.addSong(s2));
        assertTrue(playlist.addSong(s3));
        assertFalse(playlist.addSong(null));
        assertEquals(3, playlist.size());

        // Play song 2 -> currentIndex = 1
        assertEquals(s2, playlist.playSong(2));
        assertEquals(1, playlist.getCurrentIndex());
        assertNull(playlist.playSong(0));
        assertNull(playlist.playSong(99));

        // Circular navigation
        assertEquals(s3, playlist.playNext());
        assertEquals(s1, playlist.playNext());
        assertEquals(s3, playlist.playPrevious());

        // Favorites
        assertTrue(playlist.addFavorite(1));
        assertFalse(playlist.addFavorite(1));
        assertFalse(playlist.addFavorite(0));
        assertEquals(1, playlist.getFavorites().size());

        // Shuffle preserves active song
        Song beforeShuffle = playlist.getCurrentSong();
        assertTrue(playlist.shufflePlaylist());
        assertEquals(beforeShuffle, playlist.getCurrentSong());
        assertEquals(3, playlist.size());

        // Local searches
        assertEquals(2, playlist.searchByArtist("sheeran").size());
        assertEquals(1, playlist.searchByTitle("believ").size());
        assertTrue(playlist.searchByTitle("   ").isEmpty());

        // Remove song updates favorites and currentIndex cleanly
        int favIndex = playlist.getSongs().indexOf(s1) + 1;
        assertEquals(s1, playlist.removeSong(favIndex));
        assertTrue(playlist.getFavorites().isEmpty());
        assertEquals(2, playlist.size());
        assertNull(playlist.removeSong(10));
    }

    @Test
    void playlistSyncWithDatabasePreservesActiveSongWhenStillPresent() {
        Playlist playlist = new Playlist(1, "My Playlist", "Demo");
        Song s1 = new Song(1, "Perfect", "Ed Sheeran", "4:23");
        Song s2 = new Song(2, "Believer", "Imagine Dragons", "3:24");
        playlist.syncWithDatabase(List.of(s1, s2), List.of(s2));
        assertEquals(s2, playlist.playSong(2));

        Song updatedS2 = new Song(2, "Believer (Live)", "Imagine Dragons", "3:40");
        playlist.syncWithDatabase(List.of(updatedS2, s1), List.of(updatedS2));
        assertEquals(0, playlist.getCurrentIndex());
        assertEquals(updatedS2, playlist.getCurrentSong());
        assertEquals(1, playlist.getFavorites().size());
    }

    @Test
    void recentlyPlayedManagerMaintainsBoundedNewestFirstOrder() {
        RecentlyPlayedManager manager = new RecentlyPlayedManager(3);
        assertTrue(manager.isEmpty());

        Song s1 = new Song("A", "Artist", "3:00");
        Song s2 = new Song("B", "Artist", "3:10");
        Song s3 = new Song("C", "Artist", "3:20");
        Song s4 = new Song("D", "Artist", "3:30");

        manager.recordPlay(s1);
        manager.recordPlay(s2);
        manager.recordPlay(s3);
        manager.recordPlay(s4);
        assertEquals(List.of(s4, s3, s2), manager.getRecentlyPlayed());

        manager.replaceHistoryNewestFirst(List.of(s1, s2));
        assertEquals(List.of(s1, s2), manager.getRecentlyPlayed());
        assertThrows(UnsupportedOperationException.class, () -> manager.getRecentlyPlayed().add(s3));
        assertThrows(IllegalArgumentException.class, () -> new RecentlyPlayedManager(0));
    }

    @Test
    void inputHelperHandlesInvalidInputAndEofGracefully() {
        Scanner scanner = new Scanner("not_a_number\n42\n\nValid Title\n");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream originalOut = System.out;
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        try {
            int parsed = InputHelper.readInt(scanner, "Prompt: ");
            assertEquals(42, parsed);
            String text = InputHelper.readNonEmptyString(scanner, "Text: ");
            assertEquals("Valid Title", text);
            assertEquals(0, InputHelper.readInt(new Scanner(""), "EOF: "));
        } finally {
            System.setOut(originalOut);
        }
    }

    @Test
    void musicApiRejectsInvalidAndOverlongInputsWithoutNetworkCall() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream originalOut = System.out;
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        try {
            assertTrue(MusicAPI.searchSongs(null, 1).isEmpty());
            assertTrue(MusicAPI.searchSongs("   ", 2).isEmpty());
            assertTrue(MusicAPI.searchSongs("Believer", 99).isEmpty());
            assertTrue(MusicAPI.searchSongs("a".repeat(201), 1).isEmpty());
        } finally {
            System.setOut(originalOut);
        }
    }

    @Test
    void sqlScriptContainsSafeNonDestructiveSchemaAndSampleData() throws IOException {
        Path sqlPath = DatabaseInitializer.DEFAULT_SQL_SCRIPT_PATH;
        assertTrue(Files.exists(sqlPath), "Expected SQL script at " + sqlPath);

        String sql = Files.readString(sqlPath, StandardCharsets.UTF_8);
        String upper = sql.toUpperCase();

        assertFalse(upper.contains("DROP DATABASE"), "SQL script must not drop existing database");
        assertFalse(upper.contains("DROP TABLE"), "SQL script must not drop existing tables");
        assertFalse(upper.contains("TRUNCATE TABLE"), "SQL script must not truncate data");

        assertTrue(upper.contains("CREATE DATABASE IF NOT EXISTS MUSIC_PLAYLIST_ENGINE"));
        assertTrue(upper.contains("USE MUSIC_PLAYLIST_ENGINE"));
        assertTrue(upper.contains("CREATE TABLE IF NOT EXISTS SONGS"));
        assertTrue(upper.contains("CREATE TABLE IF NOT EXISTS PLAYLISTS"));
        assertTrue(upper.contains("CREATE TABLE IF NOT EXISTS PLAYLIST_SONGS"));
        assertTrue(upper.contains("CREATE TABLE IF NOT EXISTS RECENTLY_PLAYED"));
        assertTrue(upper.contains("FOREIGN KEY (PLAYLIST_ID) REFERENCES PLAYLISTS"));
        assertTrue(upper.contains("FOREIGN KEY (SONG_ID) REFERENCES SONGS"));

        List<String> statements = DatabaseInitializer.parseSqlStatements(sql);
        assertTrue(statements.size() >= 10, "Expected schema + sample INSERT statements");
    }

    @Test
    void databaseConfigSupportsExternalPropertiesAndRejectsInvalidSettings(@TempDir Path tempDir) throws Exception {
        Path configFile = tempDir.resolve("db.properties");
        Files.writeString(configFile, """
                db.url=jdbc:mysql://localhost:3306/music_playlist_engine
                db.user=file_user
                db.password=file_pass
                db.autoInit=true
                """, StandardCharsets.UTF_8);

        String prevConfigProp = System.getProperty("music.db.config");
        String prevUserProp = System.getProperty("music.db.user");
        String prevPassProp = System.getProperty("music.db.password");
        String prevUrlProp = System.getProperty("music.db.url");
        String prevAutoInitProp = System.getProperty("music.db.autoInit");
        try {
            System.setProperty("music.db.config", configFile.toString());
            if (System.getenv("MUSIC_DB_USER") == null && System.getenv("DB_USER") == null) {
                DatabaseConfig loaded = DatabaseConfig.loadDefault();
                assertEquals("jdbc:mysql://localhost:3306/music_playlist_engine", loaded.getUrl());
                assertEquals("file_user", loaded.getUsername());
                assertEquals("file_pass", loaded.getPassword());
                assertTrue(loaded.isAutoInit());
                assertFalse(loaded.toString().contains("file_pass"), "Password must never appear in toString()");
            }

            // System properties take highest priority over properties file and env vars
            System.setProperty("music.db.url", "jdbc:mysql://localhost:3306/music_playlist_engine");
            System.setProperty("music.db.user", "sys_user");
            System.setProperty("music.db.password", "sys_secret");
            System.setProperty("music.db.autoInit", "false");
            DatabaseConfig overridden = DatabaseConfig.loadDefault();
            assertEquals("sys_user", overridden.getUsername());
            assertEquals("sys_secret", overridden.getPassword());
            assertFalse(overridden.isAutoInit());
            assertFalse(overridden.toString().contains("sys_secret"), "Password must never appear in toString()");

            DatabaseConfig testScoped = overridden.withDatabaseName("music_playlist_engine_test");
            assertEquals("jdbc:mysql://localhost:3306/music_playlist_engine_test", testScoped.getUrl());
        } finally {
            restoreSystemProperty("music.db.config", prevConfigProp);
            restoreSystemProperty("music.db.user", prevUserProp);
            restoreSystemProperty("music.db.password", prevPassProp);
            restoreSystemProperty("music.db.url", prevUrlProp);
            restoreSystemProperty("music.db.autoInit", prevAutoInitProp);
        }

        DatabaseException badDriver = assertThrows(DatabaseException.class,
                () -> DatabaseConfig.of("jdbc:sqlite:test.db", "user", "pass"));
        assertEquals(DatabaseException.ErrorType.CONFIGURATION_ERROR, badDriver.getErrorType());

        DatabaseException blankUser = assertThrows(DatabaseException.class,
                () -> DatabaseConfig.of("jdbc:mysql://localhost:3306/music_playlist_engine", " ", "pass"));
        assertEquals(DatabaseException.ErrorType.CONFIGURATION_ERROR, blankUser.getErrorType());

        DatabaseException nullPass = assertThrows(DatabaseException.class,
                () -> DatabaseConfig.of("jdbc:mysql://localhost:3306/music_playlist_engine", "user", null));
        assertEquals(DatabaseException.ErrorType.CONFIGURATION_ERROR, nullPass.getErrorType());
    }

    @Test
    void databaseInitializerProtectsPrimaryDatabaseFromTestReset() throws Exception {
        DatabaseConfig cfg = DatabaseConfig.of(
                "jdbc:mysql://localhost:3306/music_playlist_engine",
                "user",
                "pass"
        );
        DatabaseException ex = assertThrows(DatabaseException.class,
                () -> DatabaseInitializer.initializeIsolatedTestDatabase(
                        cfg, "music_playlist_engine", DatabaseInitializer.DEFAULT_SQL_SCRIPT_PATH));
        assertEquals(DatabaseException.ErrorType.VALIDATION_ERROR, ex.getErrorType());

        DatabaseException badName = assertThrows(DatabaseException.class,
                () -> DatabaseInitializer.initializeIsolatedTestDatabase(
                        cfg, "bad;db", DatabaseInitializer.DEFAULT_SQL_SCRIPT_PATH));
        assertEquals(DatabaseException.ErrorType.VALIDATION_ERROR, badName.getErrorType());
    }

    @Test
    void connectionManagerHandlesUnreachableMySqlServerGracefully() throws Exception {
        int unusedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            unusedPort = socket.getLocalPort();
        }

        DatabaseConfig unreachable = DatabaseConfig.of(
                "jdbc:mysql://127.0.0.1:" + unusedPort + "/music_playlist_engine?connectTimeout=1000",
                "test_user",
                "test_pass"
        );
        DatabaseConnectionManager manager = new DatabaseConnectionManager(unreachable);

        DatabaseException ex = assertThrows(DatabaseException.class, manager::verifyConnection);
        assertEquals(DatabaseException.ErrorType.CONNECTION_ERROR, ex.getErrorType());
        assertNotNull(ex.getCause());
    }

    @Test
    void sqlExceptionClassifierMapsMySqlErrorCodesAccurately() {
        assertEquals(DatabaseException.ErrorType.DUPLICATE_ENTRY,
                DatabaseException.fromSqlException("dup", new SQLException("Duplicate entry", "23000", 1062)).getErrorType());
        assertEquals(DatabaseException.ErrorType.CONSTRAINT_VIOLATION,
                DatabaseException.fromSqlException("fk", new SQLException("FK fail", "23000", 1452)).getErrorType());
        assertEquals(DatabaseException.ErrorType.SCHEMA_MISSING,
                DatabaseException.fromSqlException("schema", new SQLException("Unknown db", "42000", 1049)).getErrorType());
        assertEquals(DatabaseException.ErrorType.SCHEMA_MISSING,
                DatabaseException.fromSqlException("table", new SQLException("No table", "42S02", 1146)).getErrorType());
        assertEquals(DatabaseException.ErrorType.CONNECTION_ERROR,
                DatabaseException.fromSqlException("auth", new SQLException("Access denied", "28000", 1045)).getErrorType());
    }

    @Test
    void sqlStatementParserPreservesQuotedSemicolonsAndStripsComments() {
        String script = """
                -- Leading comment
                CREATE TABLE example (name VARCHAR(50));
                /* Block comment with ; semicolon */
                INSERT INTO example VALUES ('a;b''c');
                INSERT INTO example VALUES ('escaped\\';quote');
                """;
        List<String> statements = DatabaseInitializer.parseSqlStatements(script);
        assertEquals(3, statements.size());
        assertEquals("CREATE TABLE example (name VARCHAR(50))", statements.get(0));
        assertEquals("INSERT INTO example VALUES ('a;b''c')", statements.get(1));
        assertEquals("INSERT INTO example VALUES ('escaped\\';quote')", statements.get(2));
    }

    @Test
    void daoValidationRejectsInvalidInputsBeforeOpeningConnections() throws Exception {
        DatabaseConfig cfg = DatabaseConfig.of("jdbc:mysql://localhost:3306/music_playlist_engine", "u", "p");
        DatabaseConnectionManager manager = new DatabaseConnectionManager(cfg);
        SongDao songDao = new SongDao(manager);
        PlaylistDao playlistDao = new PlaylistDao(manager);
        RecentlyPlayedDao recentDao = new RecentlyPlayedDao(manager);

        assertEquals(DatabaseException.ErrorType.VALIDATION_ERROR,
                assertThrows(DatabaseException.class, () -> songDao.insertSong(null)).getErrorType());
        assertEquals(DatabaseException.ErrorType.VALIDATION_ERROR,
                assertThrows(DatabaseException.class, () -> songDao.updateSong(0, "T", "A", "3:00")).getErrorType());
        assertEquals(DatabaseException.ErrorType.VALIDATION_ERROR,
                assertThrows(DatabaseException.class, () -> songDao.deleteSong(-5)).getErrorType());
        assertEquals(DatabaseException.ErrorType.VALIDATION_ERROR,
                assertThrows(DatabaseException.class, () -> playlistDao.createPlaylist("   ", "")).getErrorType());
        assertEquals(DatabaseException.ErrorType.VALIDATION_ERROR,
                assertThrows(DatabaseException.class, () -> playlistDao.addSongToPlaylist(0, 1)).getErrorType());
        assertEquals(DatabaseException.ErrorType.VALIDATION_ERROR,
                assertThrows(DatabaseException.class, () -> recentDao.getRecentlyPlayed(0)).getErrorType());
    }

    @Test
    void playlistDisplayAndStatisticsOutputCorrectFormatting() {
        Playlist playlist = new Playlist(1, "Mix", "Test");
        playlist.addSong(new Song(1, "Short", "Artist A", "1:30"));
        playlist.addSong(new Song(2, "Long", "Artist B", "4:15"));
        playlist.addSong(new Song(3, "Live", "Artist C", "Unknown"));
        playlist.playSong(2);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream originalOut = System.out;
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        try {
            playlist.displayPlaylist();
            playlist.displayStatistics();
        } finally {
            System.setOut(originalOut);
        }

        String text = out.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("LOCAL PLAYLIST: Mix"));
        assertTrue(text.contains("2. Long - Artist B [4:15]  <-- Now Playing"));
        assertTrue(text.contains("Total Songs: 3"));
        assertTrue(text.contains("Longest Song: Long - Artist B [4:15]"));
        assertTrue(text.contains("Shortest Song: Short - Artist A [1:30]"));
        assertTrue(text.contains("Total Duration: 5:45"));
    }

    @Test
    void mainHandlesDatabaseStartupFailureGracefully() throws Exception {
        int unusedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            unusedPort = socket.getLocalPort();
        }

        String prevUrl = System.getProperty("music.db.url");
        String prevUser = System.getProperty("music.db.user");
        String prevPass = System.getProperty("music.db.password");

        ByteArrayOutputStream err = new ByteArrayOutputStream();
        PrintStream originalErr = System.err;
        System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
        System.setProperty("music.db.url",
                "jdbc:mysql://127.0.0.1:" + unusedPort + "/music_playlist_engine?connectTimeout=1000");
        System.setProperty("music.db.user", "test_user");
        System.setProperty("music.db.password", "test_pass");
        try {
            Main.main(new String[0]);
        } finally {
            System.setErr(originalErr);
            restoreSystemProperty("music.db.url", prevUrl);
            restoreSystemProperty("music.db.user", prevUser);
            restoreSystemProperty("music.db.password", prevPass);
        }

        String errorOutput = err.toString(StandardCharsets.UTF_8);
        assertTrue(errorOutput.contains("Database startup error (CONNECTION_ERROR)"));
    }

    private static void restoreSystemProperty(String key, String previousValue) {
        if (previousValue == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, previousValue);
        }
    }
}
