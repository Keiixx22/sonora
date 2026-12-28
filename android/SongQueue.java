package id.keii.sonora;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class SongQueue {
    static final class Song {
        final long id;
        final String title, artist, genre, album;

        Song(long id, String title, String artist, String genre, String album) {
            this.id = id;
            this.title = title;
            this.artist = clean(artist);
            this.genre = clean(genre);
            this.album = clean(album);
        }

        private static String clean(String value) {
            return value == null || value.equals("<unknown>") ? "" : value.trim();
        }

        private int distance(Song other) {
            boolean sameArtist = !artist.isEmpty() && artist.equalsIgnoreCase(other.artist);
            boolean sameGenre = !genre.isEmpty() && genre.equalsIgnoreCase(other.genre);
            return (sameGenre ? 0 : 2) + (sameArtist ? 0 : 1);
        }
    }

    final List<Song> songs = new ArrayList<>();
    int index;

    void start(List<Song> library, Song seed, boolean shuffle) {
        songs.clear();
        index = 0;
        int start = library.indexOf(seed);
        if (start < 0) return;
        songs.addAll(library.subList(start, library.size()));
        songs.addAll(library.subList(0, start));
        if (shuffle) shuffleRest();
    }

    void shuffleRest() {
        if (index + 1 >= songs.size()) return;
        Collections.shuffle(songs.subList(index + 1, songs.size()));
        for (int i = index + 1; i < songs.size(); i++) {
            Song previous = songs.get(i - 1);
            int best = i;
            int end = Math.min(i + 64, songs.size());
            for (int j = i + 1; j < end; j++) {
                if (previous.distance(songs.get(j)) < previous.distance(songs.get(best))) {
                    best = j;
                }
            }
            Collections.swap(songs, i, best);
        }
    }
}
