package app.aurora.tv;

import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.os.storage.*;
import android.provider.MediaStore;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;

import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Consumer;

final class Media implements TextureView.SurfaceTextureListener {
    static final class Entry {
        final String name;
        final Uri uri;
        final boolean video;

        Entry(String name, Uri uri, boolean video) {
            this.name = name;
            this.uri = uri;
            this.video = video;
        }
    }

    private final Dashboard screen;
    private final TextureView movie;
    private final Context context;
    private final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Consumer<String> message;
    private MediaPlayer video, audio;
    private Surface surface;
    private boolean visible, destroyed;
    private volatile int request;
    private Uri pending;
    private Uri deferred;
    private boolean deferredMovie;
    private String current = "";
    private List<Entry> tracks = new ArrayList<>();
    private int song;
    private SoundPool sounds;
    private int click;
    private boolean loaded;

    Media(Dashboard screen, TextureView movie, SharedPreferences prefs, Consumer<String> message) {
        this.screen = screen;
        this.movie = movie;
        this.prefs = prefs;
        this.message = message;
        context = screen.getContext();
        screen.movie = movie;
        movie.setSurfaceTextureListener(this);
    }

    void visible(boolean shown) {
        visible = shown;
        if (shown) {
            if (deferred != null) {
                wallpaper(deferred, deferredMovie);
                return;
            }
            String uri = prefs.getString("wall", "");
            if (!uri.isEmpty() && !uri.equals(current))
                wallpaper(Uri.parse(uri), prefs.getBoolean("movie", false));
        } else {
            request++;
            endVideo();
            stopMusic();
        }
    }

    void destroy() {
        destroyed = true;
        visible(false);
        worker.shutdownNow();
        if (sounds != null) sounds.release();
    }

    void wallpaper(Uri uri, boolean moving) {
        // ACTION_OPEN_DOCUMENT normally delivers the selection just before onResume.
        // Keep it separate from the last working wallpaper until it can be opened.
        deferred = null;
        if (uri != null && !visible) {
            deferred = uri;
            deferredMovie = moving;
            return;
        }
        int ticket = ++request;
        endVideo();
        if (uri == null) {
            commitWallpaper(null, null);
            return;
        }
        if (moving) {
            pending = uri;
            movie.setVisibility(View.VISIBLE);
            if (movie.isAvailable()) startVideo();
        } else {
            worker.execute(
                    () -> {
                        if (ticket != request) return;
                        try {
                            Bitmap image = decode(uri);
                            ui.post(
                                    () -> {
                                        if (ticket != request) return;
                                        commitWallpaper(uri, image);
                                    });
                        } catch (IOException | RuntimeException | OutOfMemoryError e) {
                            ui.post(
                                    () -> {
                                        if (ticket == request) failed(uri);
                                    });
                        }
                    });
        }
    }

    private void commitWallpaper(Uri uri, Bitmap image) {
        String path = uri == null ? "" : uri.toString();
        boolean moving = uri != null && image == null;
        current = moving ? "" : path;
        screen.photo = image;
        screen.video = moving;
        prefs.edit().putString("wall", path).putBoolean("movie", moving).apply();
        screen.refreshFx();
        screen.animateFrame();
    }

    private Bitmap decode(Uri uri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(input, null, options);
        }
        if (options.outWidth <= 0 || options.outHeight <= 0) throw new IOException("Image size");
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while ((long) options.outWidth
                                * options.outHeight
                                / ((long) options.inSampleSize * options.inSampleSize)
                        > 3_000_000L
                || Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 4096)
            options.inSampleSize *= 2;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            Bitmap result = BitmapFactory.decodeStream(input, null, options);
            if (result == null) throw new IOException("Image");
            return result;
        }
    }

    private void startVideo() {
        if (pending == null || !visible || video != null || movie.getSurfaceTexture() == null)
            return;
        Uri source = pending;
        try {
            video = new MediaPlayer();
            surface = new Surface(movie.getSurfaceTexture());
            video.setSurface(surface);
            video.setDataSource(context, pending);
            video.setVolume(0, 0);
            video.setLooping(true);
            video.setOnVideoSizeChangedListener(
                    (mp, w, h) -> {
                        if (mp != video
                                || w == 0
                                || h == 0
                                || movie.getWidth() == 0
                                || movie.getHeight() == 0) return;
                        float ratio = w * (float) movie.getHeight() / h / movie.getWidth();
                        Matrix transform = new Matrix();
                        transform.setScale(
                                Math.max(1, ratio),
                                Math.max(1, 1 / ratio),
                                movie.getWidth() / 2f,
                                movie.getHeight() / 2f);
                        movie.setTransform(transform);
                    });
            video.setOnPreparedListener(
                    mp -> {
                        if (visible && mp == video) {
                            try {
                                mp.start();
                            } catch (IllegalStateException unavailable) {
                                failed(source);
                            }
                        }
                    });
            video.setOnInfoListener(
                    (mp, what, extra) -> {
                        if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && mp == video) {
                            commitWallpaper(source, null);
                        }
                        return false;
                    });
            video.setOnErrorListener(
                    (mp, what, extra) -> {
                        if (mp == video) failed(source);
                        return true;
                    });
            video.prepareAsync();
        } catch (RuntimeException | IOException e) {
            failed(source);
        }
    }

    private void failed(Uri source) {
        String last = prefs.getString("wall", "");
        if (last.isEmpty() || last.equals(source.toString())) {
            wallpaper(null, false);
            message.accept("Файл недоступен. Возвращён фон Авроры");
            return;
        }
        endVideo();
        if (!last.equals(current)) wallpaper(Uri.parse(last), prefs.getBoolean("movie", false));
        else screen.animateFrame();
        message.accept("Файл недоступен. Оставлен прежний фон");
    }

    private void releaseVideo() {
        if (video != null) video.release();
        video = null;
        if (surface != null) surface.release();
        surface = null;
        screen.video = false;
        screen.invalidate();
    }

    private void endVideo() {
        pending = null;
        releaseVideo();
        movie.setVisibility(View.GONE);
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) {
        startVideo();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
        releaseVideo();
        return true;
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {}

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture s) {}

    void scan(boolean music, Consumer<List<Entry>> callback) {
        worker.execute(
                () -> {
                    List<Entry> results = new ArrayList<>();
                    try {
                        if (music) {
                            StorageManager storage = context.getSystemService(StorageManager.class);
                            for (StorageVolume volume : storage.getStorageVolumes()) {
                                if (!Catalog.mounted(volume)) continue;
                                if (Build.VERSION.SDK_INT >= 30) {
                                    String name = volume.getMediaStoreVolumeName();
                                    int before = results.size();
                                    if (name != null) query(results, name, true);
                                    if (results.size() == before
                                            && before < 300
                                            && volume.getDirectory() != null) {
                                        scanFiles(
                                                results,
                                                volume.getDirectory(),
                                                0,
                                                new int[] {5000});
                                    }
                                } else {
                                    query(results, "external", true);
                                    break;
                                }
                            }
                        } else {
                            query(results, "external", false);
                        }
                    } catch (RuntimeException ignored) {
                        // Storage may disappear while MediaStore is answering.
                    }
                    ui.post(
                            () -> {
                                if (visible && !destroyed) callback.accept(results);
                            });
                });
    }

    /** Только снимки с подключённых носителей. */
    void photos(Consumer<List<Entry>> callback) {
        worker.execute(
                () -> {
                    List<Entry> results = new ArrayList<>();
                    try {
                        StorageManager storage = context.getSystemService(StorageManager.class);
                        for (StorageVolume volume : storage.getStorageVolumes()) {
                            if (!Catalog.mounted(volume) || Build.VERSION.SDK_INT < 30) continue;
                            String name = volume.getMediaStoreVolumeName();
                            List<Entry> found = new ArrayList<>();
                            if (name != null) query(found, name, false);
                            found.removeIf(entry -> entry.video);
                            if (found.isEmpty() && volume.getDirectory() != null)
                                walkPhotos(found, volume.getDirectory(), 0, new int[] {5000});
                            results.addAll(found);
                        }
                    } catch (RuntimeException ignored) {
                        // Флешку могли вынуть во время поиска.
                    }
                    ui.post(
                            () -> {
                                if (visible && !destroyed) callback.accept(results);
                            });
                });
    }

    private void walkPhotos(List<Entry> results, File folder, int depth, int[] budget) {
        File[] entries = depth > 7 ? null : folder.listFiles();
        if (entries == null) return;
        for (File file : entries) {
            if (--budget[0] <= 0 || results.size() >= 300) return;
            if (file.isDirectory()) walkPhotos(results, file, depth + 1, budget);
            else if (file.getName().matches("(?i)[^.].*\\.(jpe?g|png|webp|heic)"))
                results.add(new Entry(file.getName(), Uri.fromFile(file), false));
        }
    }

    /** Снимок, готовый к показу 1920×1080, или null. */
    void picture(Uri uri, Consumer<Bitmap> callback) {
        worker.execute(
                () -> {
                    Bitmap image;
                    try {
                        image = frame(decode(uri), turn(uri));
                    } catch (IOException | RuntimeException | OutOfMemoryError broken) {
                        image = null;
                    }
                    Bitmap done = image;
                    ui.post(
                            () -> {
                                if (visible && !destroyed) callback.accept(done);
                            });
                });
    }

    /** Телефон пишет поворот снимка отдельно от картинки. */
    private int turn(Uri uri) {
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            switch (new ExifInterface(input)
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    return 90;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    return 180;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    return 270;
                default:
                    return 0;
            }
        } catch (IOException | RuntimeException none) {
            return 0;
        }
    }

    /** Широкий снимок на весь экран; вертикальный целиком, а по бокам он же, размытый и тёмный. */
    static Bitmap frame(Bitmap source, int turn) {
        Bitmap out = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        boolean side = turn % 180 != 0;
        float w = side ? source.getHeight() : source.getWidth();
        float h = side ? source.getWidth() : source.getHeight();
        float cover = Math.max(1920 / w, 1080 / h), fit = Math.min(1920 / w, 1080 / h);
        if (w / h < 1.3f || w / h > 2.4f) {
            Bitmap small = Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888);
            place(new Canvas(small), source, turn, cover / 10, 96, 54, paint);
            Glass.blur(small);
            c.drawBitmap(small, null, new Rect(0, 0, 1920, 1080), paint);
            c.drawColor(0x80000000);
            place(c, source, turn, fit, 960, 540, paint);
        } else place(c, source, turn, cover, 960, 540, paint);
        return out;
    }

    private static void place(Canvas c, Bitmap b, int turn, float zoom, float x, float y, Paint paint) {
        Matrix m = new Matrix();
        m.postTranslate(-b.getWidth() / 2f, -b.getHeight() / 2f);
        m.postRotate(turn);
        m.postScale(zoom, zoom);
        m.postTranslate(x, y);
        c.drawBitmap(b, m, paint);
    }

    private void scanFiles(List<Entry> results, File folder, int depth, int[] budget) {
        if (depth > 7 || budget[0] <= 0) return;
        File[] entries = folder.listFiles();
        if (entries == null) return;
        for (File file : entries) {
            if (--budget[0] <= 0 || results.size() >= 300 || Thread.currentThread().isInterrupted())
                return;
            if (file.isDirectory()) scanFiles(results, file, depth + 1, budget);
            else if (file.getName().matches("(?i).+\\.(mp3|wav|flac|ogg|m4a|aac)"))
                results.add(new Entry(file.getName(), Uri.fromFile(file), false));
        }
    }

    private void query(List<Entry> results, String volume, boolean music) {
        Uri root = MediaStore.Files.getContentUri(volume);
        String where = music ? "media_type=2" : "media_type IN (1,3)";
        String[] fields = {"_id", "_display_name", "media_type"};
        try (Cursor cursor =
                context.getContentResolver().query(root, fields, where, null, "date_added DESC")) {
            if (cursor == null) return;
            while (cursor.moveToNext() && results.size() < 300) {
                int type = cursor.getInt(2);
                Uri collection =
                        music
                                ? MediaStore.Audio.Media.getContentUri(volume)
                                : type == 3
                                        ? MediaStore.Video.Media.getContentUri(volume)
                                        : MediaStore.Images.Media.getContentUri(volume);
                String name = cursor.getString(1);
                results.add(
                        new Entry(
                                name == null ? "Файл" : name,
                                ContentUris.withAppendedId(collection, cursor.getLong(0)),
                                type == 3));
            }
        }
    }

    boolean playing() {
        return audio != null;
    }

    void stopMusic() {
        if (audio != null) audio.release();
        audio = null;
        screen.playing("");
    }

    void play(List<Entry> list, int index) {
        stopMusic();
        tracks = list;
        song = index;
        try {
            audio = new MediaPlayer();
            audio.setDataSource(context, list.get(index).uri);
            audio.setOnPreparedListener(
                    mp -> {
                        if (mp == audio && visible) {
                            try {
                                mp.start();
                                screen.playing(list.get(index).name);
                            } catch (IllegalStateException unavailable) {
                                musicError();
                            }
                        }
                    });
            audio.setOnCompletionListener(
                    mp -> {
                        if (mp == audio) next();
                    });
            audio.setOnErrorListener(
                    (mp, w, e) -> {
                        if (mp == audio) musicError();
                        return true;
                    });
            audio.prepareAsync();
        } catch (RuntimeException | IOException e) {
            musicError();
        }
    }

    void next() {
        if (!tracks.isEmpty()) play(tracks, (song + 1) % tracks.size());
    }

    private void musicError() {
        stopMusic();
        message.accept("Не удалось прочитать трек с флешки");
    }

    void sound() {
        if (!screen.isEditing() && !prefs.getBoolean("sounds", false)) return;
        if (sounds == null) {
            sounds =
                    new SoundPool.Builder()
                            .setMaxStreams(2)
                            .setAudioAttributes(
                                    new AudioAttributes.Builder()
                                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                            .build())
                            .build();
            sounds.setOnLoadCompleteListener(
                    (pool, id, status) -> {
                        loaded = status == 0;
                        if (loaded && !destroyed && screen.isEditing()) tick();
                    });
            worker.execute(
                    () -> {
                        File file = new File(context.getCacheDir(), "tick.wav");
                        try (DataOutputStream out =
                                new DataOutputStream(new FileOutputStream(file))) {
                            int n = 1440;
                            out.writeBytes("RIFF");
                            out.writeInt(Integer.reverseBytes(36 + n * 2));
                            out.writeBytes("WAVEfmt ");
                            out.writeInt(Integer.reverseBytes(16));
                            out.writeInt(Integer.reverseBytes(65537));
                            out.writeInt(Integer.reverseBytes(24000));
                            out.writeInt(Integer.reverseBytes(48000));
                            out.writeInt(Integer.reverseBytes(16 * 65536 + 2));
                            out.writeBytes("data");
                            out.writeInt(Integer.reverseBytes(n * 2));
                            for (int i = 0; i < n; i++) {
                                double tone =
                                        Math.sin(2 * Math.PI * 620 * i / 24000)
                                                * Math.exp(-i / 205.0);
                                out.writeShort(Short.reverseBytes((short) (tone * 9000)));
                            }
                        } catch (IOException ignored) {
                            return;
                        }
                        ui.post(
                                () -> {
                                    if (!destroyed) click = sounds.load(file.getPath(), 1);
                                });
                    });
        } else if (loaded) tick();
    }

    private void tick() {
        float level = screen.isEditing() ? .22f : .4f;
        sounds.play(click, level, level, 1, 0, 1);
    }
}
