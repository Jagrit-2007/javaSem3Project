-- ============================================================================
-- Music Playlist Engine - MySQL Schema and Sample Data Script
-- ============================================================================
-- Target RDBMS : MySQL 8.0+ (InnoDB, utf8mb4)
-- Safety       : Non-destructive and idempotent. Uses IF NOT EXISTS and
--                INSERT IGNORE / guarded inserts so existing data is preserved.
-- Execution    :
--   MySQL CLI      : mysql -u <username> -p < database/music_playlist_engine.sql
--   MySQL Workbench: File -> Open SQL Script -> Execute (Lightning icon)
-- ============================================================================

-- 1. Create database if it does not already exist
CREATE DATABASE IF NOT EXISTS music_playlist_engine
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

-- 2. Select the database
USE music_playlist_engine;

-- 3. Create tables
-- ----------------------------------------------------------------------------
-- Table: songs
-- Stores the persistent catalog of songs added manually, seeded, or imported
-- from the MusicBrainz online search API.
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS songs (
    song_id INT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(255) NOT NULL,
    artist VARCHAR(255) NOT NULL,
    duration VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT chk_songs_title_nonempty CHECK (CHAR_LENGTH(TRIM(title)) > 0),
    CONSTRAINT chk_songs_artist_nonempty CHECK (CHAR_LENGTH(TRIM(artist)) > 0),
    CONSTRAINT chk_songs_duration_nonempty CHECK (CHAR_LENGTH(TRIM(duration)) > 0),
    CONSTRAINT uq_songs_identity UNIQUE (title, artist, duration),
    INDEX idx_songs_title (title),
    INDEX idx_songs_artist (artist)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ----------------------------------------------------------------------------
-- Table: playlists
-- Stores user playlists managed in the terminal application.
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS playlists (
    playlist_id INT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(500) NOT NULL DEFAULT '',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT chk_playlists_name_nonempty CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    CONSTRAINT uq_playlists_name UNIQUE (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ----------------------------------------------------------------------------
-- Table: playlist_songs
-- Junction table managing the many-to-many relationship between playlists and
-- songs, including track order (position) and per-playlist favorite marking.
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS playlist_songs (
    playlist_id INT NOT NULL,
    song_id INT NOT NULL,
    position INT NOT NULL,
    is_favorite BOOLEAN NOT NULL DEFAULT FALSE,
    added_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (playlist_id, song_id),
    CONSTRAINT chk_playlist_songs_position CHECK (position >= 1),
    CONSTRAINT fk_playlist_songs_playlist
        FOREIGN KEY (playlist_id) REFERENCES playlists (playlist_id)
        ON DELETE CASCADE
        ON UPDATE CASCADE,
    CONSTRAINT fk_playlist_songs_song
        FOREIGN KEY (song_id) REFERENCES songs (song_id)
        ON DELETE CASCADE
        ON UPDATE CASCADE,
    INDEX idx_playlist_songs_song (song_id),
    INDEX idx_playlist_songs_order (playlist_id, position)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ----------------------------------------------------------------------------
-- Table: recently_played
-- Event log of played songs (newest first), matching RecentlyPlayedManager.
-- Repeated plays of the same song are recorded as distinct playback events.
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS recently_played (
    play_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    song_id INT NOT NULL,
    playlist_id INT NULL,
    played_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_recently_played_song
        FOREIGN KEY (song_id) REFERENCES songs (song_id)
        ON DELETE CASCADE
        ON UPDATE CASCADE,
    CONSTRAINT fk_recently_played_playlist
        FOREIGN KEY (playlist_id) REFERENCES playlists (playlist_id)
        ON DELETE SET NULL
        ON UPDATE CASCADE,
    INDEX idx_recently_played_lookup (played_at DESC, play_id DESC),
    INDEX idx_recently_played_song (song_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 4. Insert realistic initial sample data
-- ----------------------------------------------------------------------------
-- Sample Songs (8 tracks, preserving the original 4 demo songs plus 4 more)
-- ----------------------------------------------------------------------------
INSERT IGNORE INTO songs (title, artist, duration) VALUES
    ('Perfect', 'Ed Sheeran', '4:23'),
    ('Shape of You', 'Ed Sheeran', '3:53'),
    ('Believer', 'Imagine Dragons', '3:24'),
    ('Blinding Lights', 'The Weeknd', '3:20'),
    ('Bohemian Rhapsody', 'Queen', '5:55'),
    ('Levitating', 'Dua Lipa', '3:23'),
    ('Viva La Vida', 'Coldplay', '4:02'),
    ('Starboy', 'The Weeknd', '3:50');

-- ----------------------------------------------------------------------------
-- Sample Playlists (3 playlists)
-- ----------------------------------------------------------------------------
INSERT IGNORE INTO playlists (name, description) VALUES
    ('My Playlist', 'Default local playlist with popular pop and rock hits'),
    ('Workout Energy', 'High-tempo tracks for gym and running sessions'),
    ('Classic & Chill', 'Timeless anthems and relaxed evening favorites');

-- ----------------------------------------------------------------------------
-- Sample Playlist-Song Relationships (resolved dynamically by unique keys)
-- ----------------------------------------------------------------------------
-- My Playlist (5 songs, 2 marked as favorites)
INSERT IGNORE INTO playlist_songs (playlist_id, song_id, position, is_favorite)
SELECT p.playlist_id, s.song_id, 1, TRUE
FROM playlists p, songs s
WHERE p.name = 'My Playlist' AND s.title = 'Perfect' AND s.artist = 'Ed Sheeran' AND s.duration = '4:23';

INSERT IGNORE INTO playlist_songs (playlist_id, song_id, position, is_favorite)
SELECT p.playlist_id, s.song_id, 2, FALSE
FROM playlists p, songs s
WHERE p.name = 'My Playlist' AND s.title = 'Shape of You' AND s.artist = 'Ed Sheeran' AND s.duration = '3:53';

INSERT IGNORE INTO playlist_songs (playlist_id, song_id, position, is_favorite)
SELECT p.playlist_id, s.song_id, 3, FALSE
FROM playlists p, songs s
WHERE p.name = 'My Playlist' AND s.title = 'Believer' AND s.artist = 'Imagine Dragons' AND s.duration = '3:24';

INSERT IGNORE INTO playlist_songs (playlist_id, song_id, position, is_favorite)
SELECT p.playlist_id, s.song_id, 4, TRUE
FROM playlists p, songs s
WHERE p.name = 'My Playlist' AND s.title = 'Blinding Lights' AND s.artist = 'The Weeknd' AND s.duration = '3:20';

INSERT IGNORE INTO playlist_songs (playlist_id, song_id, position, is_favorite)
SELECT p.playlist_id, s.song_id, 5, FALSE
FROM playlists p, songs s
WHERE p.name = 'My Playlist' AND s.title = 'Viva La Vida' AND s.artist = 'Coldplay' AND s.duration = '4:02';

-- Workout Energy (4 songs, 1 marked as favorite)
INSERT IGNORE INTO playlist_songs (playlist_id, song_id, position, is_favorite)
SELECT p.playlist_id, s.song_id, 1, TRUE
FROM playlists p, songs s
WHERE p.name = 'Workout Energy' AND s.title = 'Believer' AND s.artist = 'Imagine Dragons' AND s.duration = '3:24';

INSERT IGNORE INTO playlist_songs (playlist_id, song_id, position, is_favorite)
SELECT p.playlist_id, s.song_id, 2, FALSE
FROM playlists p, songs s
WHERE p.name = 'Workout Energy' AND s.title = 'Blinding Lights' AND s.artist = 'The Weeknd' AND s.duration = '3:20';

INSERT IGNORE INTO playlist_songs (playlist_id, song_id, position, is_favorite)
SELECT p.playlist_id, s.song_id, 3, FALSE
FROM playlists p, songs s
WHERE p.name = 'Workout Energy' AND s.title = 'Levitating' AND s.artist = 'Dua Lipa' AND s.duration = '3:23';

INSERT IGNORE INTO playlist_songs (playlist_id, song_id, position, is_favorite)
SELECT p.playlist_id, s.song_id, 4, FALSE
FROM playlists p, songs s
WHERE p.name = 'Workout Energy' AND s.title = 'Starboy' AND s.artist = 'The Weeknd' AND s.duration = '3:50';

-- Classic & Chill (3 songs, 1 marked as favorite)
INSERT IGNORE INTO playlist_songs (playlist_id, song_id, position, is_favorite)
SELECT p.playlist_id, s.song_id, 1, TRUE
FROM playlists p, songs s
WHERE p.name = 'Classic & Chill' AND s.title = 'Bohemian Rhapsody' AND s.artist = 'Queen' AND s.duration = '5:55';

INSERT IGNORE INTO playlist_songs (playlist_id, song_id, position, is_favorite)
SELECT p.playlist_id, s.song_id, 2, FALSE
FROM playlists p, songs s
WHERE p.name = 'Classic & Chill' AND s.title = 'Perfect' AND s.artist = 'Ed Sheeran' AND s.duration = '4:23';

INSERT IGNORE INTO playlist_songs (playlist_id, song_id, position, is_favorite)
SELECT p.playlist_id, s.song_id, 3, FALSE
FROM playlists p, songs s
WHERE p.name = 'Classic & Chill' AND s.title = 'Viva La Vida' AND s.artist = 'Coldplay' AND s.duration = '4:02';

-- ----------------------------------------------------------------------------
-- Sample Recently Played History (inserted only if recently_played is empty)
-- ----------------------------------------------------------------------------
INSERT INTO recently_played (song_id, playlist_id)
SELECT s.song_id, p.playlist_id
FROM songs s
JOIN playlists p ON p.name = 'My Playlist'
WHERE (
    (s.title = 'Perfect' AND s.artist = 'Ed Sheeran' AND s.duration = '4:23')
    OR (s.title = 'Blinding Lights' AND s.artist = 'The Weeknd' AND s.duration = '3:20')
)
  AND NOT EXISTS (SELECT 1 FROM recently_played)
ORDER BY s.song_id ASC;
