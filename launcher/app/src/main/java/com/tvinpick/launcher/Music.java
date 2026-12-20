package com.tvinpick.launcher;

import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.audiofx.Visualizer;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Музыкальный режим: играет файлы с флешки и из «Загрузок», пока виден главный экран.
 * Громкость звука (для пульсации фона) берётся из Visualizer, если есть разрешение на запись звука.
 */
final class Music {
    interface Listener {
        void onTrack(String title, boolean playing);
        void onLevel(float level);
    }

    static final String[] EXT = {".mp3", ".m4a", ".aac", ".flac", ".ogg", ".opus", ".wav"};

    private final Listener l;
    final List<File> tracks = new ArrayList<>();
    private MediaPlayer mp;
    private Visualizer vis;
    int index = -1;
    boolean playing;
    boolean levelWanted = true;

    Music(Listener l) {
        this.l = l;
    }

    static boolean isAudio(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (String e : EXT) if (n.endsWith(e)) return true;
        return false;
    }

    /** Поиск треков (вызывать не в главном потоке). Глубина ограничена, чтобы флешка с фильмами не сканировалась вечно. */
    static List<File> scan(List<File> roots) {
        List<File> out = new ArrayList<>();
        for (File r : roots) walk(r, out, 0);
        Collections.sort(out, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return out;
    }

    private static void walk(File dir, List<File> out, int depth) {
        if (depth > 4 || out.size() >= 500) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) walk(f, out, depth + 1);
            else if (isAudio(f.getName())) out.add(f);
        }
    }

    static String title(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return (dot > 0 ? n.substring(0, dot) : n).replace('_', ' ');
    }

    String current() {
        return index >= 0 && index < tracks.size() ? title(tracks.get(index)) : null;
    }

    void play(int i) {
        if (tracks.isEmpty()) return;
        index = (i % tracks.size() + tracks.size()) % tracks.size();
        releasePlayer();
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setDataSource(tracks.get(index).getAbsolutePath());
            mp.setOnCompletionListener(m -> play(index + 1));
            mp.setOnErrorListener((m, w, e) -> { play(index + 1); return true; });
            mp.prepare();
            mp.start();
            playing = true;
            attachVisualizer();
        } catch (Exception e) {
            playing = false;
            releasePlayer();
        }
        l.onTrack(current(), playing);
    }

    void toggle() {
        if (mp == null) { play(Math.max(0, index)); return; }
        if (playing) { mp.pause(); playing = false; }
        else { mp.start(); playing = true; }
        if (vis != null) try { vis.setEnabled(playing); } catch (Exception ignored) {}
        l.onTrack(current(), playing);
    }

    void next() { play(index + 1); }

    void prev() { play(index - 1); }

    void stop() {
        releasePlayer();
        playing = false;
        l.onTrack(current(), false);
    }

    private void attachVisualizer() {
        if (!levelWanted || mp == null) return;
        try {
            vis = new Visualizer(mp.getAudioSessionId());
            vis.setCaptureSize(Visualizer.getCaptureSizeRange()[0]);
            vis.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override
                public void onWaveFormDataCapture(Visualizer v, byte[] w, int rate) {
                    long sum = 0;
                    for (byte b : w) {
                        int x = (b & 0xFF) - 128;
                        sum += x * x;
                    }
                    double rms = Math.sqrt(sum / (double) Math.max(1, w.length)) / 128.0;
                    l.onLevel((float) Math.min(1.0, rms * 2.2));
                }

                @Override
                public void onFftDataCapture(Visualizer v, byte[] f, int rate) {}
            }, Math.min(Visualizer.getMaxCaptureRate(), 20000), true, false);
            vis.setEnabled(true);
        } catch (Exception e) {
            // нет разрешения на запись звука или устройство не даёт — музыка играет без пульсации
            vis = null;
        }
    }

    private void releasePlayer() {
        if (vis != null) {
            try { vis.setEnabled(false); vis.release(); } catch (Exception ignored) {}
            vis = null;
        }
        if (mp != null) {
            try { mp.release(); } catch (Exception ignored) {}
            mp = null;
        }
    }
}
