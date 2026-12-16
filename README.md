# Music Playlist Engine

A terminal-based Java application for discovering, organizing, playing, and persisting music playlists, integrated with **MySQL** via **JDBC (MySQL Connector/J)** and online song discovery via the **MusicBrainz REST API**.

---

## 1. Project Overview

Originally, the Music Playlist Engine managed a single in-memory `Playlist`, an in-memory `RecentlyPlayedManager`, and four hardcoded demo songs that reset on every launch.

With MySQL JDBC integration:
- Songs, multiple playlists, track ordering, per-playlist favorites, and playback history persist across application restarts in a relational MySQL database (`music_playlist_engine`).
- All database access is separated into the `org.example.db` package (`DatabaseConfig`, `DatabaseConnectionManager`, `DatabaseException`, `DatabaseInitializer`, `SongDao`, `PlaylistDao`, `RecentlyPlayedDao`).
- All queries use `PreparedStatement`, `try-with-resources`, and explicit JDBC transactions (`setAutoCommit(false)`, `commit()`, `rollback()`).
- Existing menu workflows (`0`–`16`) remain preserved while adding multi-playlist and song library CRUD features (`17`–`23`).

---

## 2. Features of the Music Playlist Engine

### Original Features Preserved & Enhanced with MySQL Persistence
- **Online Song Search & Import (`MusicAPI`):** Search MusicBrainz recordings by title or artist with HTTP timeouts, rate-limit error handling, Lucene query escaping, and direct persistence into MySQL when added to a playlist.
- **Playlist Viewing & Playback:** View numbered tracks with `<-- Now Playing` marker, select songs to play, and traverse tracks circularly (`Next Song` / `Previous Song`).
- **Shuffle Playlist:** Randomly permutes tracks while preserving the active song cursor and saving the new track positions to MySQL inside a transaction.
- **Recently Played History:** Tracks the 10 most recently played songs in newest-first order (allowing repeated plays as distinct events) and restores history from MySQL on startup.
- **Manual Song Entry & Removal:** Validates non-blank title/artist and `m:ss` duration, persists added tracks to `songs` and `playlist_songs`, and compacts track positions upon removal from a playlist.
- **Local Playlist Search:** Case-insensitive partial substring search within the active playlist by title or artist.
- **Favorites Tracking:** Mark songs as favorites within a playlist, persisted via `playlist_songs.is_favorite`.
- **5-Song Quick Create:** Prompt for 5 songs and persist the batch atomically to MySQL in a single transaction.
- **Playlist Statistics:** Displays total song count, longest song, shortest song, and formatted total playlist duration.

### Newly Introduced Multi-Playlist & Library Features
- **Multi-Playlist Management:** View all playlists with song counts, switch the active playlist, create new playlists with descriptions, rename/update playlists, and delete playlists safely (with confirmation).
- **Shared Song Library CRUD:** Browse all persisted songs across the `songs` catalog, add existing catalog songs to the active playlist, edit song title/artist/duration (`m:ss`), and delete songs permanently from the catalog (cascading via foreign keys).
- **Externalized DB Configuration & Startup Verification:** Loads MySQL credentials from environment variables, JVM properties, or an external properties file without hardcoded secrets, and reports connection/schema errors gracefully.

---

## 3. Complete Terminal Menu Functionality

| Option | Exact Menu Label | Description |
|---|---|---|
| `1` | `Search Song Online by Title` | Queries MusicBrainz by recording title and optionally imports a result into the active playlist (`songs` + `playlist_songs`). |
| `2` | `Search Song Online by Artist` | Queries MusicBrainz by artist and optionally imports a result into the active playlist (`songs` + `playlist_songs`). |
| `3` | `View Local Playlist` | Refreshes from MySQL and displays the active playlist tracks with `<-- Now Playing` indicator. |
| `4` | `Play a Song` | Selects a 1-based song number from the active playlist, updates playback cursor, and records play in `recently_played`. |
| `5` | `Shuffle Playlist` | Shuffles tracks while preserving the current song and persists new positions to `playlist_songs`. |
| `6` | `View Recently Played` | Refreshes from `recently_played` and displays up to 10 most recently played songs (newest first). |
| `7` | `Add Song Manually` | Prompts for title, artist, and `m:ss` duration; saves song and links it to the active playlist atomically. |
| `8` | `Remove Song` | Removes the chosen track from the active playlist (`playlist_songs`) and compacts positions while keeping the song in `songs`. |
| `9` | `Search Playlist By Title` | Performs a case-insensitive partial title search on the active playlist. |
| `10` | `Search Playlist By Artist` | Performs a case-insensitive partial artist search on the active playlist. |
| `11` | `Next Song` | Advances playback circularly and records the play in `recently_played`. |
| `12` | `Previous Song` | Moves playback backward circularly and records the play in `recently_played`. |
| `13` | `Mark Song as Favorite` | Marks the selected track in the active playlist as favorite and updates `playlist_songs.is_favorite`. |
| `14` | `View Favorites` | Refreshes and lists all favorite tracks in the active playlist. |
| `15` | `Create My 5-Song Playlist` | Collects 5 songs with `m:ss` validation, rejects duplicates, and saves all 5 inside one transaction. |
| `16` | `Playlist Statistics` | Displays song count, longest/shortest tracks, and total duration for the active playlist. |
| `17` | `View & Switch Playlists` | Lists all playlists in MySQL (`playlists`) with song counts and switches the active playlist. |
| `18` | `Create New Playlist` | Prompts for a unique playlist name and optional description, creates it in MySQL, and activates it. |
| `19` | `Update Playlist Details` | Edits a selected playlist's name and/or description in `playlists`. |
| `20` | `Delete Playlist` | Confirms and deletes a playlist from `playlists` (cascades to `playlist_songs`, leaves `songs` intact). |
| `21` | `View Song Library & Add to Playlist` | Lists all songs in `songs` and adds a chosen song to the active playlist. |
| `22` | `Update Song Details` | Updates title, artist, and/or `m:ss` duration for a song in `songs` and refreshes views. |
| `23` | `Delete Song from Library` | Confirms and permanently deletes a song from `songs` (cascades to `playlist_songs` and `recently_played`). |
| `0` | `Exit` | Exits the terminal application cleanly. |

---

## 4. MySQL Database Design

- **RDBMS:** MySQL 8.0+ (`InnoDB`, `utf8mb4` / `utf8mb4_unicode_ci`).
- **Database Name:** `music_playlist_engine` (production/app), `music_playlist_engine_test` (dedicated isolated test database).
- **SQL Script:** [`database/music_playlist_engine.sql`](database/music_playlist_engine.sql) — safe and idempotent (`CREATE DATABASE IF NOT EXISTS`, `CREATE TABLE IF NOT EXISTS`, `INSERT IGNORE`, and guarded history seeding; contains zero destructive `DROP` or `TRUNCATE` statements).

---

## 5. Database Schema & Relationships

### Tables

1. **`songs`**
   - `song_id` (`INT AUTO_INCREMENT PRIMARY KEY`)
   - `title` (`VARCHAR(255) NOT NULL`)
   - `artist` (`VARCHAR(255) NOT NULL`)
   - `duration` (`VARCHAR(20) NOT NULL`) — stores `m:ss` (e.g., `4:23`) or `"Unknown"` for MusicBrainz tracks without length metadata.
   - `created_at`, `updated_at` (`TIMESTAMP`)
   - Constraints & indexes: `CHECK` constraints requiring non-blank `title`, `artist`, and `duration`; `UNIQUE KEY uq_songs_identity (title, artist, duration)`; `idx_songs_title`; `idx_songs_artist`.

2. **`playlists`**
   - `playlist_id` (`INT AUTO_INCREMENT PRIMARY KEY`)
   - `name` (`VARCHAR(150) NOT NULL`)
   - `description` (`VARCHAR(500) NOT NULL DEFAULT ''`)
   - `created_at`, `updated_at` (`TIMESTAMP`)
   - Constraints: `CHECK` constraint requiring non-blank `name`; `UNIQUE KEY uq_playlists_name (name)`.

3. **`playlist_songs`** (M:N Junction Table)
   - `playlist_id` (`INT NOT NULL`), `song_id` (`INT NOT NULL`) — composite `PRIMARY KEY (playlist_id, song_id)`.
   - `position` (`INT NOT NULL`, `CHECK (position >= 1)`).
   - `is_favorite` (`BOOLEAN NOT NULL DEFAULT FALSE`).
   - `added_at` (`TIMESTAMP`).
   - Foreign keys:
     - `fk_playlist_songs_playlist`: `playlist_id` -> `playlists(playlist_id)` (`ON DELETE CASCADE ON UPDATE CASCADE`).
     - `fk_playlist_songs_song`: `song_id` -> `songs(song_id)` (`ON DELETE CASCADE ON UPDATE CASCADE`).
   - Indexes: `idx_playlist_songs_song (song_id)`, `idx_playlist_songs_order (playlist_id, position)`.

4. **`recently_played`** (Event Log)
   - `play_id` (`BIGINT AUTO_INCREMENT PRIMARY KEY`)
   - `song_id` (`INT NOT NULL`) — `fk_recently_played_song` referencing `songs(song_id)` (`ON DELETE CASCADE ON UPDATE CASCADE`).
   - `playlist_id` (`INT NULL`) — `fk_recently_played_playlist` referencing `playlists(playlist_id)` (`ON DELETE SET NULL ON UPDATE CASCADE`).
   - `played_at` (`TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP`).
   - Indexes: `idx_recently_played_lookup (played_at DESC, play_id DESC)`, `idx_recently_played_song (song_id)`.

### Seeded Sample Data

Executing `database/music_playlist_engine.sql` seeds:
- **8 sample songs:** *Perfect*, *Shape of You*, *Believer*, *Blinding Lights*, *Bohemian Rhapsody*, *Levitating*, *Viva La Vida*, *Starboy*.
- **3 sample playlists:** `My Playlist` (5 songs, 2 favorites), `Workout Energy` (4 songs, 1 favorite), and `Classic & Chill` (3 songs, 1 favorite).
- **2 initial `recently_played` rows** (inserted only when `recently_played` is empty).

---

## 6. SQL File Execution Instructions

Execute [`database/music_playlist_engine.sql`](database/music_playlist_engine.sql) before launching the application for the first time.

**MySQL CLI (password-authenticated user):**
```bash
mysql -u root -p < database/music_playlist_engine.sql
```

**Ubuntu MySQL (`auth_socket` for `root@localhost`):**
```bash
sudo mysql < database/music_playlist_engine.sql
```

**MySQL Workbench:** Open `database/music_playlist_engine.sql` (`File -> Open SQL Script`) and execute it.

**Create Dedicated Application & Test User (Recommended):**
```sql
CREATE DATABASE IF NOT EXISTS music_playlist_engine_test
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

CREATE USER IF NOT EXISTS 'music_user'@'localhost' IDENTIFIED BY 'YourStrongPassword!';
GRANT ALL PRIVILEGES ON music_playlist_engine.* TO 'music_user'@'localhost';
GRANT ALL PRIVILEGES ON music_playlist_engine_test.* TO 'music_user'@'localhost';
FLUSH PRIVILEGES;
```

---

## 7. Database Configuration

Credentials are never hardcoded in Java source code. [`DatabaseConfig`](src/main/java/org/example/db/DatabaseConfig.java) resolves settings in priority order (highest to lowest):

1. **JVM System Properties:** `-Dmusic.db.url`, `-Dmusic.db.user`, `-Dmusic.db.password`, `-Dmusic.db.host`, `-Dmusic.db.port`, `-Dmusic.db.name`, `-Dmusic.db.autoInit`
2. **Environment Variables:** `MUSIC_DB_URL` / `DB_URL`, `MUSIC_DB_USER` / `DB_USER`, `MUSIC_DB_PASSWORD` / `DB_PASSWORD`, `MUSIC_DB_HOST` / `DB_HOST`, `MUSIC_DB_PORT` / `DB_PORT`, `MUSIC_DB_NAME` / `DB_NAME`, `MUSIC_DB_AUTO_INIT` / `DB_AUTO_INIT`
3. **External Properties File:** File path in `music.db.config` / `MUSIC_DB_CONFIG`, `./config/db.properties` (git-ignored), or `db.properties` on the classpath.

Default JDBC URL format (when `DB_URL` is omitted):
```text
jdbc:mysql://localhost:3306/music_playlist_engine?sslMode=PREFERRED&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=UTF-8
```

### Option A: Environment Variables
```bash
export DB_USER="music_user"
export DB_PASSWORD="YourStrongPassword!"
```

### Option B: Properties File
```bash
cp config/db.properties.example config/db.properties
# Edit config/db.properties with your MySQL username and password
```

> **Startup Safety:** On launch, [`DatabaseInitializer.verifyDatabaseReady`](src/main/java/org/example/db/DatabaseInitializer.java) checks connectivity and ensures all 4 tables exist. By default (`db.autoInit=false`), it never silently modifies or seeds tables on startup.

---

## 8. JDBC Architecture

- **Configuration & Connection Layer:**
  - `DatabaseConfig`: External config loading, validation, password masking (`toString()`), and isolated test-DB URL rewriting (`withDatabaseName`).
  - `DatabaseConnectionManager`: Opens MySQL Connector/J connections via `DriverManager` with a 5-second login timeout and `verifyConnection()`.
  - `DatabaseException`: Checked exception translating SQL states and MySQL vendor codes (`1062` duplicate, `1451`/`1452`/`3819` constraints, `1049`/`1146` missing schema/tables, `1045`/`1698`/`2002`/`2003` connection/auth failures).
  - `DatabaseInitializer`: Verifies schema presence via `DatabaseMetaData`, parses SQL scripts safely, and provisions `music_playlist_engine_test` for isolated integration testing without modifying `music_playlist_engine`.
- **DAO Layer (`PreparedStatement` + `try-with-resources` + Transactions):**
  - `SongDao`: CRUD and `LIKE`-escaped search on `songs`, plus transactional `findOrInsertSong`.
  - `PlaylistDao`: CRUD on `playlists` plus transactional `addSongToPlaylist`, `addNewOrExistingSongToPlaylist`, `addSongsToPlaylistBatch`, `removeSongFromPlaylist` (with contiguous position compaction), `updatePlaylistOrder`, and `markFavorite`.
  - `RecentlyPlayedDao`: Inserts and retrieves newest-first playback events in `recently_played`.
- **Terminal Coordination (`Main`):** Delegates all persistence calls to the DAOs, refreshes active in-memory `Playlist` / `RecentlyPlayedManager` state cleanly, and keeps domain logic decoupled from SQL.

---

## 9. Build & Execution Commands

### Prerequisites
- **Java:** JDK 22+ (configured in [`pom.xml`](pom.xml); compiled and verified on OpenJDK 25.0.5.1).
- **Maven:** Apache Maven 3.9+. (If `mvn` is not on your `PATH`, use the bundled Maven script `/home/jagrit/.vscode/extensions/oracle.oracle-java-27.0.1/nbcode/java/maven/bin/mvn.sh`.)
- **Dependencies:** `com.mysql:mysql-connector-j:8.3.0`, `com.google.code.gson:gson:2.11.0`, `org.junit.jupiter:junit-jupiter:5.10.2` (`test`).

### Build
```bash
mvn clean package
```

### Run the Terminal Application
```bash
mvn -q dependency:build-classpath -DincludeScope=runtime -Dmdep.outputFile=target/classpath.txt
java -cp "target/classes:$(cat target/classpath.txt)" org.example.Main
```

---

## 10. Automated Testing Instructions

Tests are divided into:
- [`PlaylistEngineUnitTest`](src/test/java/org/example/PlaylistEngineUnitTest.java) (15 independent unit/component tests: domain models, compatibility, SQL parser/safety checks, `DatabaseConfig`, `DatabaseException` classification, DAO input guards, and unreachable-server connection handling).
- [`MySqlIntegrationTest`](src/test/java/org/example/MySqlIntegrationTest.java) (8 end-to-end MySQL JDBC tests against `music_playlist_engine_test` covering CRUD, transactions/rollbacks, FK cascades, duplicates, SQL injection safety, connection failure against MySQL, and restart persistence).

### Run Independent Unit Tests Only (When No MySQL Credentials Are Configured)
```bash
mvn clean test
```
> Without MySQL test credentials configured, the 15 tests in `PlaylistEngineUnitTest` execute and the 8 tests in `MySqlIntegrationTest` are skipped via `@EnabledIf("isMySqlTestConfigured")`.

### Run Full Suite Including Live MySQL Integration Tests
```bash
MUSIC_TEST_DB_USER="music_user" \
MUSIC_TEST_DB_PASSWORD="YourStrongPassword!" \
MUSIC_TEST_DB_NAME="music_playlist_engine_test" \
mvn clean test
```
Or via JVM system properties:
```bash
mvn clean test -Dmusic.test.db.user="music_user" -Dmusic.test.db.password="YourStrongPassword!"
```
