package id.keii.sonora;

import java.util.*;
import static id.keii.sonora.SongQueue.Song;

class QueueTest {
    public static void main(String[] args) {
        Song a = new Song(1, "A", "one", "pop", "");
        Song b = new Song(2, "B", "two", "rock", "");
        Song c = new Song(3, "C", "one", "pop", "");
        Song d = new Song(4, "D", "three", "pop", "");
        List<Song> library = Arrays.asList(a,b,c,d);
        SongQueue q = new SongQueue();
        q.start(library, d, false);
        assert q.songs.equals(Arrays.asList(d,a,b,c));
        for (int i = 0; i < 100; i++) {
            q.start(library, a, true);
            assert q.songs.equals(Arrays.asList(a,c,d,b));
        }
        q.start(Collections.singletonList(a), a, true);
        assert q.songs.size() == 1;
        System.out.println("Queue checks passed");
    }
}
