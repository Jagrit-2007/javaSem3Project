# Music Playlist Engine

A terminal-based Java application for discovering, organizing, playing, and persisting music playlists, integrated with **MySQL** via **JDBC (MySQL Connector/J)** and online song discovery via the **MusicBrainz REST API**.

---

## 1. Project Overview

Originally, the Music Playlist Engine managed a single in-memory `Playlist`, an in-memory `RecentlyPlayedManager`, and four hardcoded demo songs that reset on every launch.

With MySQL JDBC integration and a layered architecture (`Main → Services → DAOs → MySQL`):
- Songs, multiple playlists, track ordering, per-playlist favorites, and playback history persist across application restarts in a relational MySQL database (`music_playlist_engine`).
- [`Main`](src/main/java/org/example/Main.java) acts strictly as a lightweight terminal coordinator and menu router (`0`–`23`).
- Business coordination and in-memory/database state synchronization live in `org.example.service` (`SongService`, `PlaylistService`, `RecentlyPlayedService`).
- All JDBC persistence, SQL queries, transactions, and connection/schema management live in `org.example.db` (`DatabaseConfig`, `DatabaseConnectionManager`, `DatabaseException`, `DatabaseInitializer`, `SongDao`, `PlaylistDao`, `RecentlyPlayedDao`).
- All queries use `PreparedStatement`, `try-with-resources`, and explicit JDBC transactions (`setAutoCommit(false)`, `commit()`, `rollback()`).

---

## 2. Project Directory Structure

```text
javaSem3Project/
├── config/
│   └── db.properties.example                  # Sample external MySQL configuration
├── database/
│   └── music_playlist_engine.sql              # Single idempotent MySQL schema + seed script
├── pom.xml                                    # Maven configuration (Java 22, Gson, MySQL Connector/J, JUnit 5)
├── README.md
└── src/
    ├── main/java/org/example/
    │   ├── APITest.java                       # Manual MusicBrainz API test utility
    │   ├── InputHelper.java                   # Safe Scanner input parsing utilities
    │   ├── Main.java                          # Entry point, initialization, terminal menu loop, routing, shutdown
    │   ├── MusicAPI.java                      # MusicBrainz REST API client
    │   ├── Playlist.java                      # Playlist domain model, playback cursor, local search, stats
    │   ├── RecentlyPlayedManager.java         # Bounded newest-first playback history model
    │   ├── Song.java                          # Immutable Song domain model & m:ss duration format validator
    │   ├── db/
    │   │   ├── DatabaseConfig.java            # Externalized DB settings loader & validator
    │   │   ├── DatabaseConnectionManager.java # DriverManager connection factory & health check
    │   │   ├── DatabaseException.java         # Typed exception mapping SQL states & MySQL error codes
    │   │   ├── DatabaseInitializer.java       # Startup schema readiness check & isolated test DB helper
    │   │   ├── PlaylistDao.java               # Playlist & playlist_songs JDBC DAO + transactions
    │   │   ├── RecentlyPlayedDao.java         # recently_played JDBC DAO
    │   │   └── SongDao.java                   # songs catalog JDBC DAO
    │   └── service/
    │       ├── PlaylistService.java           # Playlist operations & DB/memory synchronization
    │       ├── RecentlyPlayedService.java     # Playback history persistence & memory sync
    │       └── SongService.java               # Song catalog validation, CRUD & online search delegation
    └── test/java/org/example/
        ├── MySqlIntegrationTest.java          # Live MySQL JDBC tests (against music_playlist_engine_test)
        ├── PlaylistEngineUnitTest.java        # Independent domain, config, SQL parser & DAO guard unit tests
        └── ServiceAndMenuWorkflowUnitTest.java# Unit tests for services & terminal menu workflows
```

---

## 3. Features of the Music Playlist Engine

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

### Multi-Playlist & Library Features
- **Multi-Playlist Management:** View all playlists with song counts, switch the active playlist, create new playlists with descriptions, rename/update playlists, and delete playlists safely (with confirmation).
- **Shared Song Library CRUD:** Browse all persisted songs across the `songs` catalog, add existing catalog songs to the active playlist, edit song title/artist/duration (`m:ss`), and delete songs permanently from the catalog (cascading via foreign keys).
- **Externalized DB Configuration & Startup Verification:** Loads MySQL credentials from environment variables, JVM properties, or an external properties file without hardcoded secrets, and reports connection/schema errors gracefully.

---

## 4. Complete Terminal Menu Functionality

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

## 5. MySQL Database Design & Single SQL File

- **RDBMS:** MySQL 8.0+ (`InnoDB`, `utf8mb4` / `utf8mb4_unicode_ci`).
- **Database Name:** `music_playlist_engine` (production/app), `music_playlist_engine_test` (dedicated isolated test database).
- **Single SQL Script:** [`database/music_playlist_engine.sql`](database/music_playlist_engine.sql) — safe and idempotent (`CREATE DATABASE IF NOT EXISTS`, `CREATE TABLE IF NOT EXISTS`, `INSERT IGNORE`, and guarded history seeding; contains zero destructive `DROP` or `TRUNCATE` statements).

### Tables

1. **`songs`** — `song_id` (PK), `title`, `artist`, `duration`, `created_at`, `updated_at`; non-blank `CHECK` constraints, `UNIQUE (title, artist, duration)`, and title/artist indexes.
2. **`playlists`** — `playlist_id` (PK), `name` (UNIQUE, non-blank `CHECK`), `description`, `created_at`, `updated_at`.
3. **`playlist_songs`** — composite PK `(playlist_id, song_id)`, `position` (`CHECK (position >= 1)`), `is_favorite`, `added_at`; cascading FKs to `playlists` and `songs`; order and song indexes.
4. **`recently_played`** — `play_id` (PK), `song_id` (FK `ON DELETE CASCADE`), `playlist_id` (FK `ON DELETE SET NULL`), `played_at`; lookup index on `(played_at DESC, play_id DESC)`.

### Seeded Sample Data
Executing `database/music_playlist_engine.sql` seeds 8 sample songs, 3 sample playlists (`My Playlist`, `Workout Energy`, `Classic & Chill`), playlist-song memberships with favorites, and 2 initial `recently_played` rows (inserted only when `recently_played` is empty).

---

## 6. SQL File Execution & MySQL Setup

Execute [`database/music_playlist_engine.sql`](database/music_playlist_engine.sql) before launching the application for the first time.

**MySQL CLI (password-authenticated user):**
```bash
mysql -u root -p < database/music_playlist_engine.sql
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

```bash
cp config/db.properties.example config/db.properties
# Edit config/db.properties with your MySQL username and password
```

> **Startup Safety:** On launch, [`DatabaseInitializer.verifyDatabaseReady`](src/main/java/org/example/db/DatabaseInitializer.java) checks connectivity and ensures all 4 tables exist. By default (`db.autoInit=false`), it never silently modifies or seeds tables on startup.

---

## 8. Application & JDBC Architecture

Dependency flow: **`Main` → `Service Layer` → `DAO Layer` → `MySQL`**

- **Coordinator Layer (`org.example.Main`):**
  - Application entry point (`main`), startup DB verification, service/session initialization, terminal menu loop, menu selection routing (`0`–`23`), terminal prompts/output formatting, and clean scanner shutdown.
- **Domain Models (`org.example`):**
  - `Song`: Immutable track model, case-insensitive identity equality, and `m:ss` duration format validation (`isValidDurationFormat`).
  - `Playlist`: Ordered songs, favorites tracking, playback cursor (`currentIndex`), circular navigation, shuffle, local search, statistics, and `syncWithDatabase`.
  - `RecentlyPlayedManager`: Bounded newest-first `ArrayDeque` playback history.
  - `MusicAPI` / `InputHelper`: MusicBrainz REST client and safe terminal input parsing.
- **Service Layer (`org.example.service`):**
  - `SongService`: Validates manual song input (`createValidatedSong`), delegates online search (`MusicAPI`), and coordinates catalog CRUD through `SongDao`.
  - `PlaylistService`: Selects the initial active playlist, refreshes in-memory `Playlist` state from MySQL, coordinates adding/batching/removing/shuffling/favoriting tracks across `Playlist` and `PlaylistDao`, and recovers in-memory state if persistence fails.
  - `RecentlyPlayedService`: Synchronizes `RecentlyPlayedManager` with `RecentlyPlayedDao` on startup/refresh and records playback events.
- **Database Layer (`org.example.db`):**
  - `DatabaseConfig`, `DatabaseConnectionManager`, `DatabaseException`, `DatabaseInitializer`: External configuration, `DriverManager` connections, SQL error translation, and schema verification.
  - `SongDao`, `PlaylistDao`, `RecentlyPlayedDao`: Parameterized `PreparedStatement` queries, `try-with-resources`, and explicit JDBC transactions (`setAutoCommit(false)`, `commit()`, `rollback()`).

### JDBC Workflow
1. `Main.main` loads `DatabaseConfig.loadDefault()`, initializes `DatabaseConnectionManager`, and verifies tables with `DatabaseInitializer.verifyDatabaseReady`.
2. `Main.runApplication` constructs DAOs and injects them into `SongService`, `PlaylistService`, and `RecentlyPlayedService`, loading the initial playlist and playback history.
3. Terminal menu actions prompt via `InputHelper` and invoke service methods, which coordinate domain objects and DAOs so MySQL and in-memory state remain synchronized.

---

## 9. Build & Execution Commands

### Prerequisites
- **Java:** JDK 22+ (configured in [`pom.xml`](pom.xml)).
- **Database:** MySQL 8.0+ (`mysql-connector-j:8.3.0`).
- **Libraries:** Google Gson (`2.11.0`), JUnit Jupiter (`5.10.2`, test scope).
- **Maven:** Apache Maven 3.9+ (or standard `javac`/`java` with `gson-2.11.0.jar` and `mysql-connector-j-8.3.0.jar` on the classpath).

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
- [`PlaylistEngineUnitTest`](src/test/java/org/example/PlaylistEngineUnitTest.java) (15 unit/component tests: domain models, compatibility, SQL parser/safety checks, `DatabaseConfig`, `DatabaseException` classification, DAO input guards, and unreachable-server connection handling).
- [`ServiceAndMenuWorkflowUnitTest`](src/test/java/org/example/ServiceAndMenuWorkflowUnitTest.java) (6 unit tests: `SongService`, `PlaylistService`, `RecentlyPlayedService`, duration/favorite domain helpers, online search options `1`–`2` routing/import, and end-to-end terminal menu workflows across options `0`–`23` using in-memory DAO stubs).
- [`MySqlIntegrationTest`](src/test/java/org/example/MySqlIntegrationTest.java) (8 end-to-end MySQL JDBC tests against `music_playlist_engine_test` covering CRUD, transactions/rollbacks, FK cascades, duplicates, SQL injection safety, connection failure against MySQL, and restart persistence).

### Run Independent Unit Tests Only (When No MySQL Credentials Are Configured)
```bash
mvn clean test
```
> Without MySQL test credentials configured, the 21 unit tests in `PlaylistEngineUnitTest` and `ServiceAndMenuWorkflowUnitTest` execute and the 8 tests in `MySqlIntegrationTest` are skipped via `@EnabledIf("isMySqlTestConfigured")`.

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
