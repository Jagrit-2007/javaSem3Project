package org.example;

import org.example.db.DatabaseConfig;
import org.example.db.DatabaseConnectionManager;
import org.example.db.DatabaseException;
import org.example.db.DatabaseInitializer;
import org.example.db.PlaylistDao;
import org.example.db.RecentlyPlayedDao;
import org.example.db.SongDao;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Scanner;

/**
 * Main application coordinator and terminal interface for the Music Playlist Engine.
 */
public class Main {

    private static final int RECENTLY_PLAYED_LIMIT = 10;

    /**
     * Holds active session state across terminal menu actions.
     */
    private static final class AppSession {
        Playlist activePlaylist;
        final RecentlyPlayedManager recentlyPlayedManager;
        final SongDao songDao;
        final PlaylistDao playlistDao;
        final RecentlyPlayedDao recentlyPlayedDao;

        AppSession(
                Playlist activePlaylist,
                RecentlyPlayedManager recentlyPlayedManager,
                SongDao songDao,
                PlaylistDao playlistDao,
                RecentlyPlayedDao recentlyPlayedDao) {
            this.activePlaylist = activePlaylist;
            this.recentlyPlayedManager = recentlyPlayedManager;
            this.songDao = songDao;
            this.playlistDao = playlistDao;
            this.recentlyPlayedDao = recentlyPlayedDao;
        }
    }

    public static void main(String[] args) {
        try {
            DatabaseConfig config = DatabaseConfig.loadDefault();
            DatabaseConnectionManager connectionManager = new DatabaseConnectionManager(config);
            DatabaseInitializer.verifyDatabaseReady(connectionManager);

            try (Scanner scanner = new Scanner(System.in)) {
                runApplication(scanner, connectionManager);
            }
        } catch (DatabaseException e) {
            System.err.println("Database startup error (" + e.getErrorType() + "): " + e.getMessage());
            System.err.println("Please verify MySQL is running, credentials are configured, and "
                    + DatabaseInitializer.DEFAULT_SQL_SCRIPT_PATH + " has been executed.");
        }
    }

    /**
     * Runs the interactive menu loop using the provided Scanner and MySQL connection manager.
     *
     * @param scanner input scanner
     * @param connectionManager initialized MySQL connection manager
     * @throws DatabaseException if initial data load fails
     */
    public static void runApplication(Scanner scanner, DatabaseConnectionManager connectionManager)
            throws DatabaseException {
        SongDao songDao = new SongDao(connectionManager);
        PlaylistDao playlistDao = new PlaylistDao(connectionManager);
        RecentlyPlayedDao recentlyPlayedDao = new RecentlyPlayedDao(connectionManager);
        RecentlyPlayedManager recentlyPlayedManager = new RecentlyPlayedManager(RECENTLY_PLAYED_LIMIT);

        Playlist initialPlaylist = selectInitialPlaylist(playlistDao);
        recentlyPlayedManager.replaceHistoryNewestFirst(recentlyPlayedDao.getRecentlyPlayed(RECENTLY_PLAYED_LIMIT));

        AppSession session = new AppSession(
                initialPlaylist,
                recentlyPlayedManager,
                songDao,
                playlistDao,
                recentlyPlayedDao
        );

        int choice;
        do {
            printMainMenu(session.activePlaylist);
            choice = InputHelper.readInt(scanner, "Enter your choice: ");

            switch (choice) {
                case 1 -> handleOnlineSearch(scanner, session, 1);
                case 2 -> handleOnlineSearch(scanner, session, 2);
                case 3 -> handleViewPlaylist(session);
                case 4 -> handlePlaySong(scanner, session);
                case 5 -> handleShufflePlaylist(session);
                case 6 -> handleViewRecentlyPlayed(session);
                case 7 -> handleManualAddSong(scanner, session);
                case 8 -> handleRemoveSong(scanner, session);
                case 9 -> handleLocalSearchByTitle(scanner, session);
                case 10 -> handleLocalSearchByArtist(scanner, session);
                case 11 -> handlePlayNext(session);
                case 12 -> handlePlayPrevious(session);
                case 13 -> handleMarkFavorite(scanner, session);
                case 14 -> handleViewFavorites(session);
                case 15 -> handleQuickCreatePlaylist(scanner, session);
                case 16 -> handlePlaylistStatistics(session);
                case 17 -> handleViewAndSwitchPlaylists(scanner, session);
                case 18 -> handleCreatePlaylist(scanner, session);
                case 19 -> handleUpdatePlaylist(scanner, session);
                case 20 -> handleDeletePlaylist(scanner, session);
                case 21 -> handleViewLibraryAndAddSong(scanner, session);
                case 22 -> handleUpdateSong(scanner, session);
                case 23 -> handleDeleteSongFromLibrary(scanner, session);
                case 0 -> System.out.println("Thank you for using Music Playlist Engine!");
                default -> System.out.println("Invalid choice! Please select an option from the menu.");
            }
        } while (choice != 0);
    }

    private static void printMainMenu(Playlist activePlaylist) {
        System.out.println("\n================================");
        System.out.println("      MUSIC PLAYLIST ENGINE     ");
        System.out.println("================================");
        if (activePlaylist != null && activePlaylist.getId() != null) {
            System.out.println("Active Playlist: " + activePlaylist.getName()
                    + " (" + activePlaylist.size() + " songs)");
        } else {
            System.out.println("Active Playlist: None (create or select a playlist)");
        }
        System.out.println("--------------------------------");
        System.out.println("1. Search Song Online by Title");
        System.out.println("2. Search Song Online by Artist");
        System.out.println("3. View Local Playlist");
        System.out.println("4. Play a Song");
        System.out.println("5. Shuffle Playlist");
        System.out.println("6. View Recently Played");
        System.out.println("7. Add Song Manually");
        System.out.println("8. Remove Song");
        System.out.println("9. Search Playlist By Title");
        System.out.println("10. Search Playlist By Artist");
        System.out.println("11. Next Song");
        System.out.println("12. Previous Song");
        System.out.println("13. Mark Song as Favorite");
        System.out.println("14. View Favorites");
        System.out.println("15. Create My 5-Song Playlist");
        System.out.println("16. Playlist Statistics");
        System.out.println("17. View & Switch Playlists");
        System.out.println("18. Create New Playlist");
        System.out.println("19. Update Playlist Details");
        System.out.println("20. Delete Playlist");
        System.out.println("21. View Song Library & Add to Playlist");
        System.out.println("22. Update Song Details");
        System.out.println("23. Delete Song from Library");
        System.out.println("0. Exit");
        System.out.println("================================");
    }

    private static Playlist selectInitialPlaylist(PlaylistDao playlistDao) throws DatabaseException {
        List<Playlist> playlists = playlistDao.findAllPlaylists();
        if (playlists.isEmpty()) {
            return null;
        }
        for (Playlist playlist : playlists) {
            if ("My Playlist".equalsIgnoreCase(playlist.getName())) {
                return playlist;
            }
        }
        return playlists.get(0);
    }

    private static boolean hasActivePlaylist(AppSession session) {
        if (session.activePlaylist == null || session.activePlaylist.getId() == null) {
            System.out.println("No active playlist selected. Use option 18 to create one or option 17 to switch.");
            return false;
        }
        return true;
    }

    private static void refreshActivePlaylist(AppSession session) {
        if (session.activePlaylist == null || session.activePlaylist.getId() == null) {
            return;
        }
        try {
            Optional<Playlist> latest = session.playlistDao.findPlaylistById(session.activePlaylist.getId());
            if (latest.isPresent()) {
                Playlist fresh = latest.get();
                session.activePlaylist.setName(fresh.getName());
                session.activePlaylist.setDescription(fresh.getDescription());
                session.activePlaylist.syncWithDatabase(fresh.getSongs(), fresh.getFavorites());
            } else {
                session.activePlaylist = selectInitialPlaylist(session.playlistDao);
            }
        } catch (DatabaseException e) {
            System.out.println("Warning: Could not refresh playlist from database: " + e.getMessage());
        }
    }

    private static void refreshRecentlyPlayed(AppSession session) {
        try {
            List<Song> recent = session.recentlyPlayedDao.getRecentlyPlayed(RECENTLY_PLAYED_LIMIT);
            session.recentlyPlayedManager.replaceHistoryNewestFirst(recent);
        } catch (DatabaseException e) {
            System.out.println("Warning: Could not refresh recently played history: " + e.getMessage());
        }
    }

    private static void handleViewPlaylist(AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        refreshActivePlaylist(session);
        if (session.activePlaylist != null) {
            session.activePlaylist.displayPlaylist();
        }
    }

    private static void handlePlaySong(Scanner scanner, AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        Playlist playlist = session.activePlaylist;
        if (playlist.isEmpty()) {
            System.out.println("Playlist is empty.");
            return;
        }

        playlist.displayPlaylist();
        int songNumber = InputHelper.readInt(scanner, "Enter song number to play: ");
        Song playedSong = playlist.playSong(songNumber);

        if (playedSong == null) {
            System.out.println("Invalid song number.");
        } else {
            System.out.println("Now Playing: " + playedSong);
            recordPlayback(session, playedSong);
        }
    }

    private static void handleShufflePlaylist(AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        Playlist playlist = session.activePlaylist;
        if (playlist.isEmpty()) {
            System.out.println("Cannot shuffle an empty playlist.");
            return;
        }
        if (playlist.size() == 1) {
            System.out.println("At least two songs are required to shuffle.");
            return;
        }

        boolean success = playlist.shufflePlaylist();
        if (success) {
            try {
                session.playlistDao.updatePlaylistOrder(playlist.getId(), playlist.getSongs());
                System.out.println("Playlist shuffled successfully.");
                playlist.displayPlaylist();
            } catch (DatabaseException e) {
                System.out.println("Failed to save shuffled order to database: " + e.getMessage());
                refreshActivePlaylist(session);
            }
        }
    }

    private static void handleViewRecentlyPlayed(AppSession session) {
        refreshRecentlyPlayed(session);
        session.recentlyPlayedManager.displayRecentlyPlayed();
    }

    private static void handleLocalSearchByTitle(Scanner scanner, AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        String keyword = InputHelper.readString(scanner, "Enter search text: ");
        List<Song> results = session.activePlaylist.searchByTitle(keyword);
        displayLocalSearchResults(results);
    }

    private static void handleLocalSearchByArtist(Scanner scanner, AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        String keyword = InputHelper.readString(scanner, "Enter search text: ");
        List<Song> results = session.activePlaylist.searchByArtist(keyword);
        displayLocalSearchResults(results);
    }

    private static void displayLocalSearchResults(List<Song> results) {
        if (results.isEmpty()) {
            System.out.println("No matching songs found in the local playlist.");
        } else {
            System.out.println("\n===== SEARCH RESULTS =====");
            for (int i = 0; i < results.size(); i++) {
                System.out.println((i + 1) + ". " + results.get(i));
            }
            System.out.println("==========================");
        }
    }

    private static void handleOnlineSearch(Scanner scanner, AppSession session, int searchType) {
        String keyword = InputHelper.readNonEmptyString(scanner, "Enter search keyword: ");

        System.out.println("\nSearching online...");
        List<Song> results = MusicAPI.searchSongs(keyword, searchType);

        if (results.isEmpty()) {
            return;
        }

        System.out.println("\n===== SEARCH RESULTS =====");
        for (int i = 0; i < results.size(); i++) {
            System.out.println((i + 1) + ". " + results.get(i));
        }

        int selection = InputHelper.readInt(scanner, "\nEnter song number to add (0 to cancel): ");

        if (selection == 0) {
            System.out.println("Song not added.");
            return;
        }
        if (selection < 1 || selection > results.size()) {
            System.out.println("Invalid song number! Selection cancelled.");
            return;
        }
        if (!hasActivePlaylist(session)) {
            return;
        }

        Song selected = results.get(selection - 1);
        try {
            Song persisted = session.playlistDao.addNewOrExistingSongToPlaylist(
                    session.activePlaylist.getId(), selected
            );
            session.activePlaylist.addSong(persisted);
            System.out.println("\nSong added to your playlist: " + persisted);
        } catch (DatabaseException e) {
            printDatabaseOperationError("Could not add song to playlist", e);
        }
    }

    private static void handleManualAddSong(Scanner scanner, AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }

        String title = InputHelper.readString(scanner, "Enter song title: ");
        String artist = InputHelper.readString(scanner, "Enter artist name: ");
        String duration = InputHelper.readString(scanner, "Enter duration (m:ss): ");

        if (title.trim().isEmpty() || artist.trim().isEmpty() || !isValidDuration(duration.trim())) {
            System.out.println("Failed to add song. Title and artist cannot be blank, and duration must be in m:ss format.");
            return;
        }

        Song song = new Song(title.trim(), artist.trim(), duration.trim());
        try {
            Song persisted = session.playlistDao.addNewOrExistingSongToPlaylist(
                    session.activePlaylist.getId(), song
            );
            session.activePlaylist.addSong(persisted);
            System.out.println("Song added successfully: " + persisted);
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to add song", e);
        }
    }

    private static boolean isValidDuration(String duration) {
        if (duration == null) {
            return false;
        }
        return duration.matches("^\\d+:[0-5]\\d$");
    }

    private static void handleRemoveSong(Scanner scanner, AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        Playlist playlist = session.activePlaylist;
        if (playlist.isEmpty()) {
            System.out.println("Playlist is empty.");
            return;
        }

        playlist.displayPlaylist();
        int songNumber = InputHelper.readInt(scanner, "Enter song number to remove: ");
        if (songNumber < 1 || songNumber > playlist.size()) {
            System.out.println("Invalid song number.");
            return;
        }

        Song target = playlist.getSongs().get(songNumber - 1);
        try {
            boolean removedFromDb = session.playlistDao.removeSongFromPlaylist(playlist.getId(), target.getId());
            if (!removedFromDb) {
                System.out.println("Song was no longer present in the database playlist.");
                refreshActivePlaylist(session);
                return;
            }
            Song removedSong = playlist.removeSong(songNumber);
            System.out.println("Removed: " + removedSong);
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to remove song", e);
        }
    }

    private static void handlePlayNext(AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        Song nextSong = session.activePlaylist.playNext();
        if (nextSong == null) {
            System.out.println("Playlist is empty.");
        } else {
            System.out.println("Now Playing: " + nextSong);
            recordPlayback(session, nextSong);
        }
    }

    private static void handlePlayPrevious(AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        Song previousSong = session.activePlaylist.playPrevious();
        if (previousSong == null) {
            System.out.println("Playlist is empty.");
        } else {
            System.out.println("Now Playing: " + previousSong);
            recordPlayback(session, previousSong);
        }
    }

    private static void recordPlayback(AppSession session, Song song) {
        session.recentlyPlayedManager.recordPlay(song);
        if (song.getId() != null) {
            try {
                Integer playlistId = session.activePlaylist != null ? session.activePlaylist.getId() : null;
                session.recentlyPlayedDao.recordPlay(song.getId(), playlistId);
            } catch (DatabaseException e) {
                System.out.println("Warning: Playback was not saved to database history: " + e.getMessage());
            }
        }
    }

    private static void handleMarkFavorite(Scanner scanner, AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        Playlist playlist = session.activePlaylist;
        if (playlist.isEmpty()) {
            System.out.println("Playlist is empty.");
            return;
        }

        playlist.displayPlaylist();
        int songNumber = InputHelper.readInt(scanner, "Enter song number to mark as favorite: ");
        if (songNumber < 1 || songNumber > playlist.size()) {
            System.out.println("Invalid song number or already a favorite.");
            return;
        }

        Song song = playlist.getSongs().get(songNumber - 1);
        for (Song existingFav : playlist.getFavorites()) {
            if (existingFav == song) {
                System.out.println("Invalid song number or already a favorite.");
                return;
            }
        }

        try {
            boolean updated = session.playlistDao.markFavorite(playlist.getId(), song.getId(), true);
            if (!updated) {
                System.out.println("Song was no longer present in the database playlist.");
                refreshActivePlaylist(session);
                return;
            }
            playlist.addFavorite(songNumber);
            System.out.println("Added to favorites: " + song);
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to mark favorite in database", e);
            refreshActivePlaylist(session);
        }
    }

    private static void handleViewFavorites(AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        refreshActivePlaylist(session);
        List<Song> favorites = session.activePlaylist.getFavorites();
        System.out.println("\n===== FAVORITE SONGS =====");
        if (favorites.isEmpty()) {
            System.out.println("No favorite songs yet.");
        } else {
            for (int i = 0; i < favorites.size(); i++) {
                System.out.println((i + 1) + ". " + favorites.get(i));
            }
        }
        System.out.println("==========================");
    }

    private static void handleQuickCreatePlaylist(Scanner scanner, AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        Playlist playlist = session.activePlaylist;
        System.out.println("\n===== CREATE MY 5-SONG PLAYLIST =====");
        List<Song> batch = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            System.out.println("Song " + i + " of 5:");
            while (true) {
                String title = InputHelper.readNonEmptyString(scanner, "Enter song title: ");
                String artist = InputHelper.readNonEmptyString(scanner, "Enter artist name: ");
                String duration;
                while (true) {
                    duration = InputHelper.readString(scanner, "Enter duration (m:ss): ").trim();
                    if (isValidDuration(duration)) {
                        break;
                    }
                    System.out.println("Invalid duration format! Please use m:ss format (e.g., 3:45).");
                }
                Song candidate = new Song(title, artist, duration);
                if (playlist.getSongs().contains(candidate) || batch.contains(candidate)) {
                    System.out.println("This song is already in the playlist or batch. Please enter a different song.");
                    continue;
                }
                batch.add(candidate);
                break;
            }
        }

        try {
            List<Song> persistedSongs = session.playlistDao.addSongsToPlaylistBatch(playlist.getId(), batch);
            for (Song saved : persistedSongs) {
                playlist.addSong(saved);
            }
            System.out.println("5 songs added.");
            playlist.displayPlaylist();
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to save 5-song batch", e);
        }
    }

    private static void handlePlaylistStatistics(AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        refreshActivePlaylist(session);
        session.activePlaylist.displayStatistics();
    }

    private static void handleViewAndSwitchPlaylists(Scanner scanner, AppSession session) {
        try {
            List<Playlist> playlists = session.playlistDao.findAllPlaylists();
            if (playlists.isEmpty()) {
                System.out.println("No playlists found in database. Use option 18 to create one.");
                return;
            }

            displayPlaylistDirectory(playlists, session.activePlaylist);
            int selection = InputHelper.readInt(scanner, "Enter playlist number to switch (0 to cancel): ");
            if (selection == 0) {
                return;
            }
            if (selection < 1 || selection > playlists.size()) {
                System.out.println("Invalid playlist number.");
                return;
            }

            session.activePlaylist = playlists.get(selection - 1);
            System.out.println("Switched active playlist to: " + session.activePlaylist.getName());
            session.activePlaylist.displayPlaylist();
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to retrieve playlists", e);
        }
    }

    private static void handleCreatePlaylist(Scanner scanner, AppSession session) {
        String name = InputHelper.readNonEmptyString(scanner, "Enter new playlist name: ");
        String description = InputHelper.readString(scanner, "Enter playlist description (optional): ");

        try {
            Playlist created = session.playlistDao.createPlaylist(name, description);
            session.activePlaylist = created;
            System.out.println("Created and activated playlist: " + created.getName()
                    + " (ID: " + created.getId() + ")");
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to create playlist", e);
        }
    }

    private static void handleUpdatePlaylist(Scanner scanner, AppSession session) {
        try {
            List<Playlist> playlists = session.playlistDao.findAllPlaylists();
            if (playlists.isEmpty()) {
                System.out.println("No playlists found to update.");
                return;
            }

            displayPlaylistDirectory(playlists, session.activePlaylist);
            int selection = InputHelper.readInt(scanner, "Enter playlist number to update (0 to cancel): ");
            if (selection == 0) {
                return;
            }
            if (selection < 1 || selection > playlists.size()) {
                System.out.println("Invalid playlist number.");
                return;
            }

            Playlist target = playlists.get(selection - 1);
            String newNameInput = InputHelper.readString(
                    scanner, "Enter new name (leave blank to keep '" + target.getName() + "'): "
            ).trim();
            String newDescInput = InputHelper.readString(
                    scanner, "Enter new description (leave blank to keep current): "
            ).trim();

            String finalName = newNameInput.isEmpty() ? target.getName() : newNameInput;
            String finalDesc = newDescInput.isEmpty() ? target.getDescription() : newDescInput;

            boolean updated = session.playlistDao.updatePlaylist(target.getId(), finalName, finalDesc);
            if (updated) {
                System.out.println("Playlist updated successfully.");
                if (session.activePlaylist != null && target.getId().equals(session.activePlaylist.getId())) {
                    refreshActivePlaylist(session);
                }
            } else {
                System.out.println("Playlist could not be found.");
            }
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to update playlist", e);
        }
    }

    private static void handleDeletePlaylist(Scanner scanner, AppSession session) {
        try {
            List<Playlist> playlists = session.playlistDao.findAllPlaylists();
            if (playlists.isEmpty()) {
                System.out.println("No playlists found to delete.");
                return;
            }

            displayPlaylistDirectory(playlists, session.activePlaylist);
            int selection = InputHelper.readInt(scanner, "Enter playlist number to delete (0 to cancel): ");
            if (selection == 0) {
                return;
            }
            if (selection < 1 || selection > playlists.size()) {
                System.out.println("Invalid playlist number.");
                return;
            }

            Playlist target = playlists.get(selection - 1);
            String confirm = InputHelper.readString(
                    scanner, "Delete playlist '" + target.getName() + "'? (yes/no): "
            ).trim();
            if (!"yes".equalsIgnoreCase(confirm) && !"y".equalsIgnoreCase(confirm)) {
                System.out.println("Deletion cancelled.");
                return;
            }

            boolean deleted = session.playlistDao.deletePlaylist(target.getId());
            if (deleted) {
                System.out.println("Deleted playlist: " + target.getName());
                if (session.activePlaylist != null && target.getId().equals(session.activePlaylist.getId())) {
                    session.activePlaylist = selectInitialPlaylist(session.playlistDao);
                    if (session.activePlaylist != null) {
                        System.out.println("Active playlist switched to: " + session.activePlaylist.getName());
                    } else {
                        System.out.println("No playlists remaining. Use option 18 to create a new playlist.");
                    }
                }
            } else {
                System.out.println("Playlist could not be found.");
            }
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to delete playlist", e);
        }
    }

    private static void handleViewLibraryAndAddSong(Scanner scanner, AppSession session) {
        try {
            List<Song> catalog = session.songDao.findAll();
            if (catalog.isEmpty()) {
                System.out.println("The song library is currently empty.");
                return;
            }

            displaySongCatalog(catalog);
            int selection = InputHelper.readInt(
                    scanner, "Enter song number to add to active playlist (0 to cancel): "
            );
            if (selection == 0) {
                return;
            }
            if (selection < 1 || selection > catalog.size()) {
                System.out.println("Invalid song number.");
                return;
            }
            if (!hasActivePlaylist(session)) {
                return;
            }

            Song chosen = catalog.get(selection - 1);
            session.playlistDao.addSongToPlaylist(session.activePlaylist.getId(), chosen.getId());
            session.activePlaylist.addSong(chosen);
            System.out.println("Added to '" + session.activePlaylist.getName() + "': " + chosen);
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to add song from library", e);
        }
    }

    private static void handleUpdateSong(Scanner scanner, AppSession session) {
        try {
            List<Song> catalog = session.songDao.findAll();
            if (catalog.isEmpty()) {
                System.out.println("The song library is currently empty.");
                return;
            }

            displaySongCatalog(catalog);
            int selection = InputHelper.readInt(scanner, "Enter song number to update (0 to cancel): ");
            if (selection == 0) {
                return;
            }
            if (selection < 1 || selection > catalog.size()) {
                System.out.println("Invalid song number.");
                return;
            }

            Song target = catalog.get(selection - 1);
            String newTitle = InputHelper.readString(
                    scanner, "Enter new title (leave blank to keep '" + target.getTitle() + "'): "
            ).trim();
            String newArtist = InputHelper.readString(
                    scanner, "Enter new artist (leave blank to keep '" + target.getArtist() + "'): "
            ).trim();
            String newDuration = InputHelper.readString(
                    scanner, "Enter new duration m:ss (leave blank to keep '" + target.getDuration() + "'): "
            ).trim();

            String finalTitle = newTitle.isEmpty() ? target.getTitle() : newTitle;
            String finalArtist = newArtist.isEmpty() ? target.getArtist() : newArtist;
            String finalDuration;
            if (newDuration.isEmpty()) {
                finalDuration = target.getDuration();
            } else if (!isValidDuration(newDuration)) {
                System.out.println("Invalid duration format! Update cancelled. Use m:ss format (e.g., 3:45).");
                return;
            } else {
                finalDuration = newDuration;
            }

            boolean updated = session.songDao.updateSong(target.getId(), finalTitle, finalArtist, finalDuration);
            if (updated) {
                System.out.println("Song updated successfully.");
                refreshActivePlaylist(session);
                refreshRecentlyPlayed(session);
            } else {
                System.out.println("Song could not be found.");
            }
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to update song", e);
        }
    }

    private static void handleDeleteSongFromLibrary(Scanner scanner, AppSession session) {
        try {
            List<Song> catalog = session.songDao.findAll();
            if (catalog.isEmpty()) {
                System.out.println("The song library is currently empty.");
                return;
            }

            displaySongCatalog(catalog);
            int selection = InputHelper.readInt(
                    scanner, "Enter song number to permanently delete from library (0 to cancel): "
            );
            if (selection == 0) {
                return;
            }
            if (selection < 1 || selection > catalog.size()) {
                System.out.println("Invalid song number.");
                return;
            }

            Song target = catalog.get(selection - 1);
            String confirm = InputHelper.readString(
                    scanner,
                    "Deleting '" + target + "' will remove it from all playlists and history. Continue? (yes/no): "
            ).trim();
            if (!"yes".equalsIgnoreCase(confirm) && !"y".equalsIgnoreCase(confirm)) {
                System.out.println("Deletion cancelled.");
                return;
            }

            boolean deleted = session.songDao.deleteSong(target.getId());
            if (deleted) {
                System.out.println("Deleted from song library: " + target);
                refreshActivePlaylist(session);
                refreshRecentlyPlayed(session);
            } else {
                System.out.println("Song could not be found.");
            }
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to delete song from library", e);
        }
    }

    private static void displayPlaylistDirectory(List<Playlist> playlists, Playlist activePlaylist) {
        System.out.println("\n===== ALL PLAYLISTS =====");
        Integer activeId = activePlaylist != null ? activePlaylist.getId() : null;
        for (int i = 0; i < playlists.size(); i++) {
            Playlist p = playlists.get(i);
            String marker = (activeId != null && activeId.equals(p.getId())) ? "  <-- Active" : "";
            String desc = p.getDescription().isEmpty() ? "" : " - " + p.getDescription();
            System.out.println((i + 1) + ". " + p.getName() + " (" + p.size() + " songs)" + desc + marker);
        }
        System.out.println("=========================");
    }

    private static void displaySongCatalog(List<Song> catalog) {
        System.out.println("\n===== SONG LIBRARY =====");
        for (int i = 0; i < catalog.size(); i++) {
            Song s = catalog.get(i);
            System.out.println((i + 1) + ". [ID " + s.getId() + "] " + s);
        }
        System.out.println("========================");
    }

    private static void printDatabaseOperationError(String actionMessage, DatabaseException e) {
        if (e.getErrorType() == DatabaseException.ErrorType.DUPLICATE_ENTRY) {
            System.out.println(actionMessage + ": " + e.getMessage());
        } else {
            System.out.println(actionMessage + " (" + e.getErrorType() + "): " + e.getMessage());
        }
    }
}
