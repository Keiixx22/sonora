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
        view.setTextColor(bold ? 0xfffafafa : 0xffa9a9a9);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setSingleLine();
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return view;
    }

    private Button button(String text, View.OnClickListener action) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setOnClickListener(action);
        return button;
    }

    private android.graphics.drawable.GradientDrawable surface(int color, int radius) {
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int icon(String name) {
        return getResources().getIdentifier(name, "drawable", getPackageName());
    }

    private void glyph(TextView view, String name, int tint) {
        android.graphics.drawable.Drawable image = getDrawable(icon(name)).mutate();
        image.setBounds(0, 0, dp(23), dp(23));
        image.setTint(tint);
        view.setCompoundDrawables(image, null, null, null);
        view.setPadding(dp(13), 0, dp(12), 0);
    }

    private Button control(String description, String name, View.OnClickListener click) {
        Button key = button("", click);
        key.setContentDescription(description);
        key.setBackground(surface(0xff262626, 24));
        glyph(key, name, 0xffffffff);
        return key;
    }

    private void playIcon(String description) {
        play.setContentDescription(description);
        glyph(play, description.equals("Jeda") ? "pause" : "play", 0xff101010);
    }

    private final android.util.LruCache<Long, android.graphics.Bitmap> covers = new android.util.LruCache<>(64);

    private void cover(ImageView image, Song song) {
        image.setTag(song.id);
        android.graphics.Bitmap cached = covers.get(song.id);
        if (cached != null) {
            image.setImageBitmap(cached);
            return;
        }
        image.setImageResource(icon("music"));
        worker.execute(() -> {
            if (isDestroyed()) return;
            try {
                android.graphics.Bitmap bitmap = getContentResolver().loadThumbnail(
                    ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, song.id),
                    new android.util.Size(160, 160), null);
                covers.put(song.id, bitmap);
                runOnUiThread(() -> {
                    if (Long.valueOf(song.id).equals(image.getTag())) image.setImageBitmap(bitmap);
                });
            } catch (IOException | RuntimeException ignored) {
                // Tracks without embedded art keep their note icon.
            }
        });
    }

    private ImageView artwork(int size) {
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackground(surface(0xff303030, 8));
        image.setClipToOutline(true);
        image.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return image;
    }

    private ImageView now;
    private ListView songs;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xff0b0b0b);
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
            view.setPadding(dp(18) + bars.left, dp(16) + bars.top, dp(18) + bars.right, bars.bottom + dp(12));
            return insets;
        });
        LinearLayout header = new LinearLayout(this);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(getApplicationInfo().icon);
        header.addView(logo, dp(34), dp(34));
        TextView brand = label("  Sonora", 24, true);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        shuffle = new ToggleButton(this);
        shuffle.setTextOff("");
        shuffle.setTextOn("");
        shuffle.setText("");
        shuffle.setContentDescription("Acak lagu");
        shuffle.setBackground(surface(0xff262626, 24));
        glyph(shuffle, "shuffle", 0xffdddddd);
        shuffle.setAllCaps(false);
        shuffle.setOnCheckedChangeListener((v, on) -> {
            shuffle.setBackground(surface(on ? 0xfffafafa : 0xff262626, 24));
            glyph(shuffle, "shuffle", on ? 0xff111111 : 0xffdddddd);
            if (queue.songs.isEmpty()) return;
            if (on) queue.shuffleRest();
            else queue.start(library, queue.songs.get(queue.index), false);
            showStatus();
        });
        header.addView(shuffle, dp(48), dp(48));
        page.addView(header);
        search = new SearchView(this);
        search.setIconifiedByDefault(false);
        search.setQueryHint("Cari judul, artis, atau album");
        search.setBackground(surface(0xff202020, 24));
        LinearLayout.LayoutParams field = new LinearLayout.LayoutParams(-1, dp(48));
        field.setMargins(0, dp(16), 0, dp(20));
        page.addView(search, field);
        search.clearFocus();
        page.addView(label("Lagu lokal", 24, true));
        status = label("Pustaka lokal", 14, false);
        status.setPadding(0, dp(4), 0, dp(12));
        page.addView(status);
        access = button("Izinkan akses audio", v -> requestPermissions(new String[]{permission}, 1));
        page.addView(access);
        ListView list = new ListView(this);
        songs = list;
        list.setDivider(null);
        adapter = new ArrayAdapter<Song>(this, 0, matches) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                LinearLayout row = (LinearLayout) recycled;
                if (row == null) {
                    row = new LinearLayout(MainActivity.this);
                    row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                    row.setPadding(0, dp(8), 0, dp(8));
                    row.addView(artwork(50));
                    LinearLayout meta = new LinearLayout(MainActivity.this);
                    meta.setOrientation(LinearLayout.VERTICAL);
                    meta.setPadding(dp(14), 0, dp(8), 0);
                    meta.addView(label("", 16, true));
                    meta.addView(label("", 14, false));
                    row.addView(meta, new LinearLayout.LayoutParams(0, -2, 1));
                    ImageView active = new ImageView(MainActivity.this);
                    active.setImageResource(icon("list_music"));
                    row.addView(active, dp(22), dp(22));
                }
                Song song = getItem(position);
                cover((ImageView) row.getChildAt(0), song);
                LinearLayout meta = (LinearLayout) row.getChildAt(1);
                ((TextView) meta.getChildAt(0)).setText(song.title);
                ((TextView) meta.getChildAt(1)).setText(song.artist.isEmpty() ? "Artis tidak diketahui" : song.artist);
                boolean selected = !queue.songs.isEmpty() && queue.songs.get(queue.index).id == song.id;
                row.getChildAt(2).setVisibility(selected ? View.VISIBLE : View.GONE);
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
        LinearLayout dock = new LinearLayout(this);
        dock.setBackground(surface(0xff202020, 20));
        dock.setGravity(android.view.Gravity.CENTER_VERTICAL);
        dock.setPadding(dp(10), dp(12), dp(6), dp(12));
        now = artwork(42);
        now.setImageResource(getApplicationInfo().icon);
        dock.addView(now);
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(10), 0, 0, 0);
        title.setTextSize(15);
        artist.setTextSize(12);
        artist.setText("Sonora");
        info.addView(title);
        info.addView(artist);
        dock.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        info.setOnClickListener(v -> {
            if (queue.songs.isEmpty()) return;
            search.setQuery("", false);
            search.clearFocus();
            songs.smoothScrollToPosition(matches.indexOf(queue.songs.get(queue.index)));
        });
        play = control("Putar", "play", v -> {
            if (player == null) open();
            else if (ready && player.isPlaying()) pause();
            else if (ready) resumeSong();
        });
        play.setBackground(surface(0xfffafafa, 24));
        playIcon("Putar");
        dock.addView(control("Sebelumnya", "skip_back", v -> {
            if (!queue.songs.isEmpty()) {
                queue.index = Math.max(0, queue.index - 1);
                open();
            }
        }), dp(48), dp(48));
        dock.addView(play, dp(48), dp(48));
        dock.addView(control("Berikutnya", "skip_forward", v -> advance(false)), dp(48), dp(48));
        page.addView(dock);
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
        cover(now, song);
        adapter.notifyDataSetChanged();
        title.setText(song.title);
        artist.setText(song.artist);
        showStatus();
        playIcon("Memuat…");
        MediaPlayer next = new MediaPlayer();
        player = next;
        next.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
        next.setOnPreparedListener(p -> {
            if (player == p) {
                ready = true;
                if (isResumedForPlayback) resumeSong();
                else playIcon("Putar");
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
            playIcon("Putar lagi");
            status.setText(failed ? "File tidak dapat diputar" : "Antrean selesai");
        }
    }

    private void resumeSong() {
        player.start();
        playIcon("Jeda");
    }

    private void pause() {
        player.pause();
        playIcon("Putar");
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
