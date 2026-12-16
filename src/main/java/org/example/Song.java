package org.example;

import java.util.Locale;
import java.util.Objects;

/**
 * Represents a single song in the music playlist engine.
 */
public class Song {

    private final Integer id;
    private final String title;
    private final String artist;
    private final String duration;

    public Song(String title, String artist, String duration) {
        this((Integer) null, title, artist, duration);
    }

    public Song(int id, String title, String artist, String duration) {
        this(Integer.valueOf(validateId(id)), title, artist, duration);
    }

    private Song(Integer id, String title, String artist, String duration) {
        Objects.requireNonNull(title, "Title cannot be null");
        Objects.requireNonNull(artist, "Artist cannot be null");
        Objects.requireNonNull(duration, "Duration cannot be null");

        String trimmedTitle = title.trim();
        String trimmedArtist = artist.trim();
        String trimmedDuration = duration.trim();

        if (trimmedTitle.isEmpty()) {
            throw new IllegalArgumentException("Title cannot be blank");
        }
        if (trimmedArtist.isEmpty()) {
            throw new IllegalArgumentException("Artist cannot be blank");
        }
        if (trimmedDuration.isEmpty()) {
            throw new IllegalArgumentException("Duration cannot be blank");
        }

        this.id = id;
        this.title = trimmedTitle;
        this.artist = trimmedArtist;
        this.duration = trimmedDuration;
    }

    private static int validateId(int id) {
        if (id <= 0) {
            throw new IllegalArgumentException("Song ID must be greater than 0");
        }
        return id;
    }

    public Integer getId() {
        return id;
    }

    public boolean hasId() {
        return id != null;
    }

    public Song withId(int id) {
        return new Song(id, title, artist, duration);
    }

    public String getTitle() {
        return title;
    }

    public String getArtist() {
        return artist;
    }

    public String getDuration() {
        return duration;
    }

    /**
     * Checks whether a duration string matches the standard {@code m:ss} format.
     *
     * @param duration duration text to validate
     * @return true if non-null and formatted as {@code m:ss} with seconds in 00..59
     */
    public static boolean isValidDurationFormat(String duration) {
        return duration != null && duration.trim().matches("^\\d+:[0-5]\\d$");
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Song other)) {
            return false;
        }
        return title.equalsIgnoreCase(other.title)
                && artist.equalsIgnoreCase(other.artist)
                && duration.equalsIgnoreCase(other.duration);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                title.toLowerCase(Locale.ROOT),
                artist.toLowerCase(Locale.ROOT),
                duration.toLowerCase(Locale.ROOT)
        );
    }

    @Override
    public String toString() {
        return title + " - " + artist + " [" + duration + "]";
    }
}
