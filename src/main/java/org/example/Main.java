package org.example;

import org.example.db.DatabaseConfig;
import org.example.db.DatabaseConnectionManager;
import org.example.db.DatabaseException;
import org.example.db.DatabaseInitializer;
import org.example.db.PlaylistDao;
import org.example.db.RecentlyPlayedDao;
import org.example.db.SongDao;
import org.example.service.PlaylistService;
import org.example.service.RecentlyPlayedService;
import org.example.service.SongService;

import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * Lightweight application coordinator and terminal menu entry point
 * for the Music Playlist Engine.
 */
public class Main {

    private static final int RECENTLY_PLAYED_LIMIT = 10;

    /**
     * Holds active session state and service dependencies across menu actions.
     */
    private static final class AppSession {
        Playlist activePlaylist;
        final SongService songService;
        final PlaylistService playlistService;
        final RecentlyPlayedService recentlyPlayedService;

        AppSession(
                Playlist activePlaylist,
                SongService songService,
                PlaylistService playlistService,
                RecentlyPlayedService recentlyPlayedService) {
            this.activePlaylist = activePlaylist;
            this.songService = songService;
            this.playlistService = playlistService;
            this.recentlyPlayedService = recentlyPlayedService;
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
     * Initializes services from the MySQL connection manager and runs the interactive menu loop.
     *
     * @param scanner input scanner
     * @param connectionManager initialized MySQL connection manager
     * @throws DatabaseException if initial data load fails
     */
    public static void runApplication(Scanner scanner, DatabaseConnectionManager connectionManager)
            throws DatabaseException {
        SongService songService = new SongService(new SongDao(connectionManager));
        PlaylistService playlistService = new PlaylistService(new PlaylistDao(connectionManager));
        RecentlyPlayedService recentlyPlayedService = new RecentlyPlayedService(
                new RecentlyPlayedDao(connectionManager),
                new RecentlyPlayedManager(RECENTLY_PLAYED_LIMIT)
        );
        runApplication(scanner, songService, playlistService, recentlyPlayedService);
    }

    /**
     * Loads initial persisted state via services and runs the interactive menu loop.
     *
     * @param scanner input scanner
     * @param songService song service
     * @param playlistService playlist service
     * @param recentlyPlayedService recently played history service
     * @throws DatabaseException if initial data load fails
     */
    static void runApplication(
            Scanner scanner,
            SongService songService,
            PlaylistService playlistService,
            RecentlyPlayedService recentlyPlayedService) throws DatabaseException {
        Playlist initialPlaylist = playlistService.selectInitialPlaylist();
        recentlyPlayedService.refreshHistory();
        AppSession session = new AppSession(initialPlaylist, songService, playlistService, recentlyPlayedService);

        int choice;
        do {
            printMainMenu(session.activePlaylist);
            choice = InputHelper.readInt(scanner, "Enter your choice: ");
            routeMenuChoice(choice, scanner, session);
        } while (choice != 0);
    }

    private static void routeMenuChoice(int choice, Scanner scanner, AppSession session) {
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

    private static void handleOnlineSearch(Scanner scanner, AppSession session, int searchType) {
        String keyword = InputHelper.readNonEmptyString(scanner, "Enter search keyword: ");
        System.out.println("\nSearching online...");
        List<Song> results = session.songService.searchOnline(keyword, searchType);
        if (results.isEmpty()) {
            return;
        }

        printNumberedList("SEARCH RESULTS", results);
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

        try {
            Song persisted = session.playlistService.addSongToPlaylist(
                    session.activePlaylist, results.get(selection - 1));
            System.out.println("\nSong added to your playlist: " + persisted);
        } catch (DatabaseException e) {
            printDatabaseOperationError("Could not add song to playlist", e);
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
        if (!hasActivePlaylist(session) || isPlaylistEmpty(session.activePlaylist)) {
            return;
        }
        session.activePlaylist.displayPlaylist();
        int songNumber = InputHelper.readInt(scanner, "Enter song number to play: ");
        playSelectedSong(session, session.activePlaylist.playSong(songNumber), "Invalid song number.");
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

        try {
            if (session.playlistService.shufflePlaylist(playlist)) {
                System.out.println("Playlist shuffled successfully.");
                playlist.displayPlaylist();
            }
        } catch (DatabaseException e) {
            System.out.println("Failed to save shuffled order to database: " + e.getMessage());
        }
    }

    private static void handleViewRecentlyPlayed(AppSession session) {
        refreshRecentlyPlayed(session);
        session.recentlyPlayedService.getHistoryManager().displayRecentlyPlayed();
    }

    private static void handleManualAddSong(Scanner scanner, AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        String title = InputHelper.readString(scanner, "Enter song title: ");
        String artist = InputHelper.readString(scanner, "Enter artist name: ");
        String duration = InputHelper.readString(scanner, "Enter duration (m:ss): ");

        try {
            Song song = session.songService.createValidatedSong(title, artist, duration);
            Song persisted = session.playlistService.addSongToPlaylist(session.activePlaylist, song);
            System.out.println("Song added successfully: " + persisted);
        } catch (DatabaseException e) {
            if (e.getErrorType() == DatabaseException.ErrorType.VALIDATION_ERROR) {
                System.out.println("Failed to add song. " + e.getMessage());
            } else {
                printDatabaseOperationError("Failed to add song", e);
            }
        }
    }

    private static void handleRemoveSong(Scanner scanner, AppSession session) {
        if (!hasActivePlaylist(session) || isPlaylistEmpty(session.activePlaylist)) {
            return;
        }
        Playlist playlist = session.activePlaylist;
        playlist.displayPlaylist();
        int songNumber = InputHelper.readInt(scanner, "Enter song number to remove: ");
        if (songNumber < 1 || songNumber > playlist.size()) {
            System.out.println("Invalid song number.");
            return;
        }

        try {
            Song removedSong = session.playlistService.removeSongFromPlaylist(playlist, songNumber);
            if (removedSong == null) {
                System.out.println("Song was no longer present in the database playlist.");
            } else {
                System.out.println("Removed: " + removedSong);
            }
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to remove song", e);
        }
    }

    private static void handleLocalSearchByTitle(Scanner scanner, AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        String keyword = InputHelper.readString(scanner, "Enter search text: ");
        displayLocalSearchResults(session.activePlaylist.searchByTitle(keyword));
    }

    private static void handleLocalSearchByArtist(Scanner scanner, AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        String keyword = InputHelper.readString(scanner, "Enter search text: ");
        displayLocalSearchResults(session.activePlaylist.searchByArtist(keyword));
    }

    private static void handlePlayNext(AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        playSelectedSong(session, session.activePlaylist.playNext(), "Playlist is empty.");
    }

    private static void handlePlayPrevious(AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        playSelectedSong(session, session.activePlaylist.playPrevious(), "Playlist is empty.");
    }

    private static void handleMarkFavorite(Scanner scanner, AppSession session) {
        if (!hasActivePlaylist(session) || isPlaylistEmpty(session.activePlaylist)) {
            return;
        }
        Playlist playlist = session.activePlaylist;
        playlist.displayPlaylist();
        int songNumber = InputHelper.readInt(scanner, "Enter song number to mark as favorite: ");
        if (songNumber < 1 || songNumber > playlist.size() || playlist.isFavorite(songNumber)) {
            System.out.println("Invalid song number or already a favorite.");
            return;
        }

        try {
            if (session.playlistService.markSongAsFavorite(playlist, songNumber)) {
                System.out.println("Added to favorites: " + playlist.getSongs().get(songNumber - 1));
            } else {
                System.out.println("Song was no longer present in the database playlist.");
            }
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to mark favorite in database", e);
        }
    }

    private static void handleViewFavorites(AppSession session) {
        if (!hasActivePlaylist(session)) {
            return;
        }
        refreshActivePlaylist(session);
        if (!hasActivePlaylist(session)) {
            return;
        }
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
            batch.add(readUniqueBatchSong(scanner, session.songService, playlist, batch));
        }

        try {
            session.playlistService.addSongsBatch(playlist, batch);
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
        if (session.activePlaylist != null) {
            session.activePlaylist.displayStatistics();
        }
    }

    private static void handleViewAndSwitchPlaylists(Scanner scanner, AppSession session) {
        try {
            Playlist chosen = selectPlaylist(
                    scanner,
                    session,
                    "No playlists found in database. Use option 18 to create one.",
                    "Enter playlist number to switch (0 to cancel): "
            );
            if (chosen == null) {
                return;
            }
            session.activePlaylist = chosen;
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
            Playlist created = session.playlistService.createPlaylist(name, description);
            session.activePlaylist = created;
            System.out.println("Created and activated playlist: " + created.getName()
                    + " (ID: " + created.getId() + ")");
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to create playlist", e);
        }
    }

    private static void handleUpdatePlaylist(Scanner scanner, AppSession session) {
        try {
            Playlist target = selectPlaylist(
                    scanner,
                    session,
                    "No playlists found to update.",
                    "Enter playlist number to update (0 to cancel): "
            );
            if (target == null) {
                return;
            }

            String newName = InputHelper.readString(
                    scanner, "Enter new name (leave blank to keep '" + target.getName() + "'): ").trim();
            String newDesc = InputHelper.readString(
                    scanner, "Enter new description (leave blank to keep current): ").trim();

            String finalName = newName.isEmpty() ? target.getName() : newName;
            String finalDesc = newDesc.isEmpty() ? target.getDescription() : newDesc;

            if (session.playlistService.updatePlaylist(target.getId(), finalName, finalDesc)) {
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
            Playlist target = selectPlaylist(
                    scanner,
                    session,
                    "No playlists found to delete.",
                    "Enter playlist number to delete (0 to cancel): "
            );
            if (target == null) {
                return;
            }

            if (!confirmAction(scanner, "Delete playlist '" + target.getName() + "'? (yes/no): ")) {
                System.out.println("Deletion cancelled.");
                return;
            }

            if (session.playlistService.deletePlaylist(target.getId())) {
                System.out.println("Deleted playlist: " + target.getName());
                if (session.activePlaylist != null && target.getId().equals(session.activePlaylist.getId())) {
                    session.activePlaylist = session.playlistService.selectInitialPlaylist();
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
            Song chosen = selectSongFromLibrary(
                    scanner,
                    session.songService,
                    "Enter song number to add to active playlist (0 to cancel): "
            );
            if (chosen == null || !hasActivePlaylist(session)) {
                return;
            }
            session.playlistService.addSongToPlaylist(session.activePlaylist, chosen);
            System.out.println("Added to '" + session.activePlaylist.getName() + "': " + chosen);
        } catch (DatabaseException e) {
            printDatabaseOperationError("Failed to add song from library", e);
        }
    }

    private static void handleUpdateSong(Scanner scanner, AppSession session) {
        try {
            Song target = selectSongFromLibrary(
                    scanner, session.songService, "Enter song number to update (0 to cancel): ");
            if (target == null) {
                return;
            }

            String newTitle = InputHelper.readString(
                    scanner, "Enter new title (leave blank to keep '" + target.getTitle() + "'): ").trim();
            String newArtist = InputHelper.readString(
                    scanner, "Enter new artist (leave blank to keep '" + target.getArtist() + "'): ").trim();
            String newDuration = InputHelper.readString(
                    scanner, "Enter new duration m:ss (leave blank to keep '" + target.getDuration() + "'): ").trim();

            String finalTitle = newTitle.isEmpty() ? target.getTitle() : newTitle;
            String finalArtist = newArtist.isEmpty() ? target.getArtist() : newArtist;
            String finalDuration;
            if (newDuration.isEmpty()) {
                finalDuration = target.getDuration();
            } else if (!session.songService.isValidDuration(newDuration)) {
                System.out.println("Invalid duration format! Update cancelled. Use m:ss format (e.g., 3:45).");
                return;
            } else {
                finalDuration = newDuration;
            }

            if (session.songService.updateSong(target.getId(), finalTitle, finalArtist, finalDuration)) {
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
            Song target = selectSongFromLibrary(
                    scanner,
                    session.songService,
                    "Enter song number to permanently delete from library (0 to cancel): "
            );
            if (target == null) {
                return;
            }

            String prompt = "Deleting '" + target + "' will remove it from all playlists and history. Continue? (yes/no): ";
            if (!confirmAction(scanner, prompt)) {
                System.out.println("Deletion cancelled.");
                return;
            }

            if (session.songService.deleteSong(target.getId())) {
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

    private static boolean hasActivePlaylist(AppSession session) {
        if (session.activePlaylist == null || session.activePlaylist.getId() == null) {
            System.out.println("No active playlist selected. Use option 18 to create one or option 17 to switch.");
            return false;
        }
        return true;
    }

    private static boolean isPlaylistEmpty(Playlist playlist) {
        if (playlist.isEmpty()) {
            System.out.println("Playlist is empty.");
            return true;
        }
        return false;
    }

    private static void refreshActivePlaylist(AppSession session) {
        try {
            session.activePlaylist = session.playlistService.refreshPlaylist(session.activePlaylist);
        } catch (DatabaseException e) {
            System.out.println("Warning: Could not refresh playlist from database: " + e.getMessage());
        }
    }

    private static void refreshRecentlyPlayed(AppSession session) {
        try {
            session.recentlyPlayedService.refreshHistory();
        } catch (DatabaseException e) {
            System.out.println("Warning: Could not refresh recently played history: " + e.getMessage());
        }
    }

    private static void playSelectedSong(AppSession session, Song song, String emptyOrInvalidMessage) {
        if (song == null) {
            System.out.println(emptyOrInvalidMessage);
            return;
        }
        System.out.println("Now Playing: " + song);
        try {
            session.recentlyPlayedService.recordPlay(song, session.activePlaylist);
        } catch (DatabaseException e) {
            System.out.println("Warning: Playback was not saved to database history: " + e.getMessage());
        }
    }

    private static Song readUniqueBatchSong(
            Scanner scanner, SongService songService, Playlist playlist, List<Song> batch) {
        while (true) {
            String title = InputHelper.readNonEmptyString(scanner, "Enter song title: ");
            String artist = InputHelper.readNonEmptyString(scanner, "Enter artist name: ");
            String duration;
            while (true) {
                duration = InputHelper.readString(scanner, "Enter duration (m:ss): ").trim();
                if (songService.isValidDuration(duration)) {
                    break;
                }
                System.out.println("Invalid duration format! Please use m:ss format (e.g., 3:45).");
            }
            Song candidate = new Song(title, artist, duration);
            if (playlist.getSongs().contains(candidate) || batch.contains(candidate)) {
                System.out.println("This song is already in the playlist or batch. Please enter a different song.");
                continue;
            }
            return candidate;
        }
    }

    private static Playlist selectPlaylist(
            Scanner scanner, AppSession session, String emptyMessage, String promptMessage)
            throws DatabaseException {
        List<Playlist> playlists = session.playlistService.getAllPlaylists();
        if (playlists.isEmpty()) {
            System.out.println(emptyMessage);
            return null;
        }
        displayPlaylistDirectory(playlists, session.activePlaylist);
        int selection = InputHelper.readInt(scanner, promptMessage);
        if (selection == 0) {
            return null;
        }
        if (selection < 1 || selection > playlists.size()) {
            System.out.println("Invalid playlist number.");
            return null;
        }
        return playlists.get(selection - 1);
    }

    private static Song selectSongFromLibrary(
            Scanner scanner, SongService songService, String promptMessage) throws DatabaseException {
        List<Song> catalog = songService.getAllSongs();
        if (catalog.isEmpty()) {
            System.out.println("The song library is currently empty.");
            return null;
        }
        displaySongCatalog(catalog);
        int selection = InputHelper.readInt(scanner, promptMessage);
        if (selection == 0) {
            return null;
        }
        if (selection < 1 || selection > catalog.size()) {
            System.out.println("Invalid song number.");
            return null;
        }
        return catalog.get(selection - 1);
    }

    private static boolean confirmAction(Scanner scanner, String prompt) {
        String confirm = InputHelper.readString(scanner, prompt).trim();
        return "yes".equalsIgnoreCase(confirm) || "y".equalsIgnoreCase(confirm);
    }

    private static void displayLocalSearchResults(List<Song> results) {
        if (results.isEmpty()) {
            System.out.println("No matching songs found in the local playlist.");
        } else {
            printNumberedList("SEARCH RESULTS", results);
            System.out.println("==========================");
        }
    }

    private static void printNumberedList(String header, List<Song> songs) {
        System.out.println("\n===== " + header + " =====");
        for (int i = 0; i < songs.size(); i++) {
            System.out.println((i + 1) + ". " + songs.get(i));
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
