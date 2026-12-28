package id.keii.sonora;

import android.app.Activity;
import android.content.ContentUris;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore.Audio.Media;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static id.keii.sonora.SongQueue.Song;

public class MainActivity extends Activity {
    private final SongQueue queue = new SongQueue();
    private final List<Song> library = new ArrayList<>();
    private final List<Song> matches = new ArrayList<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final String permission = Build.VERSION.SDK_INT >= 33
        ? "android.permission.READ_MEDIA_AUDIO" : "android.permission.READ_EXTERNAL_STORAGE";
    private MediaPlayer player;
    private TextView status, title, artist;
    private Button play, access;
    private ToggleButton shuffle;
    private SearchView search;
    private ArrayAdapter<Song> adapter;
    private boolean ready, isResumedForPlayback;
    private final Runnable playNext = this::open;

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView label(String text, int size, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(bold ? 0xfffaf9ff : 0xffc9c5dc);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setMaxLines(2);
        return view;
    }

    private Button button(String text, View.OnClickListener action) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setOnClickListener(action);
        return button;
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xff13121c);
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
            view.setPadding(dp(18) + bars.left, dp(16) + bars.top, dp(12) + bars.right, bars.bottom + dp(12));
            return insets;
        });
        LinearLayout header = new LinearLayout(this);
        ImageView logo = new ImageView(this);
        logo.setImageResource(getApplicationInfo().icon);
        header.addView(logo, dp(42), dp(42));
        TextView brand = label("  Sonora", 28, true);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        shuffle = new ToggleButton(this);
        shuffle.setTextOff("Shuffle");
        shuffle.setTextOn("Shuffle ✓");
        shuffle.setChecked(false);
        shuffle.setAllCaps(false);
        shuffle.setOnCheckedChangeListener((v, on) -> {
            if (queue.songs.isEmpty()) return;
            if (on) queue.shuffleRest();
            else queue.start(library, queue.songs.get(queue.index), false);
            showStatus();
        });
        header.addView(shuffle);
        page.addView(header);
        search = new SearchView(this);
        search.setIconifiedByDefault(false);
        search.setQueryHint("Cari judul, artis, atau album");
        page.addView(search);
        status = label("Pustaka lokal", 14, false);
        page.addView(status);
        access = button("Izinkan akses audio", v -> requestPermissions(new String[]{permission}, 1));
        page.addView(access);
        ListView list = new ListView(this);
        adapter = new ArrayAdapter<Song>(this, 0, matches) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                LinearLayout row = (LinearLayout) recycled;
                if (row == null) {
                    row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(0, dp(12), 0, dp(12));
                    row.addView(label("", 17, true));
                    row.addView(label("", 14, false));
                }
                Song song = getItem(position);
                ((TextView) row.getChildAt(0)).setText(song.title);
                ((TextView) row.getChildAt(1)).setText(song.artist.isEmpty() ? "Artis tidak diketahui" : song.artist);
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, row, position, id) -> {
            queue.start(library, matches.get(position), shuffle.isChecked());
            search.clearFocus();
            open();
        });
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            public boolean onQueryTextChange(String input) { filter(); return true; }
            public boolean onQueryTextSubmit(String input) { search.clearFocus(); return true; }
        });
        title = label("Pilih lagu", 19, true);
        artist = label("", 14, false);
        page.addView(title);
        page.addView(artist);
        LinearLayout controls = new LinearLayout(this);
        play = button("Putar", v -> {
            if (player == null) open();
            else if (ready && player.isPlaying()) pause();
            else if (ready) resumeSong();
        });
        controls.addView(button("Sebelumnya", v -> {
            if (!queue.songs.isEmpty()) {
                queue.index = Math.max(0, queue.index - 1);
                open();
            }
        }), new LinearLayout.LayoutParams(0, -2, 1));
        controls.addView(play, new LinearLayout.LayoutParams(0, -2, 1));
        controls.addView(button("Berikutnya", v -> advance(false)), new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(controls);
        setContentView(page);
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) scan();
        else access.performClick();
    }

    @Override public void onRequestPermissionsResult(int request, String[] names, int[] results) {
        super.onRequestPermissionsResult(request, names, results);
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) scan();
        else status.setText("Izinkan akses musik di Setelan aplikasi.");
    }

    private void scan() {
        access.setVisibility(View.GONE);
        status.setText("Membaca lagu…");
        worker.execute(() -> {
            List<Song> songs = new ArrayList<>();
            String[] columns = { Media._ID, Media.TITLE, Media.ARTIST, Media.GENRE, Media.ALBUM };
            try (Cursor rows = getContentResolver().query(Media.EXTERNAL_CONTENT_URI, columns,
                    Media.IS_MUSIC + " != 0", null, Media.TITLE + " COLLATE NOCASE")) {
                if (rows == null) throw new IllegalStateException();
                while (rows.moveToNext()) {
                    songs.add(new Song(rows.getLong(0), rows.getString(1), rows.getString(2),
                        rows.getString(3), rows.getString(4)));
                }
                runOnUiThread(() -> {
                    library.clear();
                    library.addAll(songs);
                    filter();
                });
            } catch (RuntimeException e) {
                runOnUiThread(() -> {
                    status.setText("Gagal membaca musik. Coba lagi.");
                    access.setText("Muat ulang");
                    access.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void filter() {
        String query = search.getQuery().toString().trim().toLowerCase(Locale.ROOT);
        matches.clear();
        for (Song song : library) {
            if ((song.title + " " + song.artist + " " + song.album).toLowerCase(Locale.ROOT).contains(query)) {
                matches.add(song);
            }
        }
        adapter.notifyDataSetChanged();
        showStatus();
    }

    private void showStatus() {
        String count = library.isEmpty() ? "Belum ada musik di perangkat" : matches.size() + " lagu";
        status.setText(count + (queue.songs.isEmpty() ? "" : "   ·   Antrean " + (queue.index + 1) + "/" + queue.songs.size()));
    }

    private void open() {
        if (queue.songs.isEmpty()) return;
        release();
        Song song = queue.songs.get(queue.index);
        title.setText(song.title);
        artist.setText(song.artist);
        showStatus();
        play.setText("Memuat…");
        MediaPlayer next = new MediaPlayer();
        player = next;
        next.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
        next.setOnPreparedListener(p -> {
            if (player == p) {
                ready = true;
                if (isResumedForPlayback) resumeSong();
                else play.setText("Putar");
            }
        });
        next.setOnCompletionListener(p -> { if (player == p) advance(false); });
        next.setOnErrorListener((p, what, extra) -> {
            if (player == p) advance(true);
            return true;
        });
        try {
            next.setDataSource(this, ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, song.id));
            next.prepareAsync();
        } catch (IOException | RuntimeException error) {
            advance(true);
        }
    }

    private void advance(boolean failed) {
        release();
        if (queue.index + 1 < queue.songs.size()) {
            queue.index++;
            title.post(playNext);
        } else if (!queue.songs.isEmpty()) {
            play.setText("Putar lagi");
            status.setText(failed ? "File tidak dapat diputar" : "Antrean selesai");
        }
    }

    private void resumeSong() {
        player.start();
        play.setText("Jeda");
    }

    private void pause() {
        player.pause();
        play.setText("Putar");
    }

    private void release() {
        title.removeCallbacks(playNext);
        ready = false;
        if (player != null) player.release();
        player = null;
    }

    @Override protected void onStart() {
        super.onStart();
        isResumedForPlayback = true;
    }

    @Override protected void onStop() {
        isResumedForPlayback = false;
        if (ready && player.isPlaying()) pause();
        super.onStop();
    }

    @Override protected void onDestroy() {
        release();
        worker.shutdownNow();
        super.onDestroy();
    }
}
