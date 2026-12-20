package com.tvinpick.launcher;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Тихие мягкие звуки интерфейса. Звуки синтезируются при первом запуске, без файлов в APK. */
final class Sfx {
    private static final int RATE = 22050;
    private final SoundPool pool;
    private final int move, ok, back, warp;
    boolean enabled = true;

    Sfx(Context c) {
        AudioAttributes aa = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        pool = new SoundPool.Builder().setMaxStreams(3).setAudioAttributes(aa).build();
        File dir = c.getCacheDir();
        // мягкие короткие щелчки: чистый синус с быстрым затуханием
        move = load(dir, "sfx2_move", 880, 520, 90, 0.20f, 0);
        ok = load(dir, "sfx2_ok", 660, 990, 150, 0.24f, 0);
        back = load(dir, "sfx2_back", 700, 420, 120, 0.20f, 0);
        warp = load(dir, "sfx_warp", 120, 1800, 900, 0.30f, 1);
    }

    void move() { play(move); }
    void ok() { play(ok); }
    void back() { play(back); }
    void warp() { play(warp); }

    private void play(int id) {
        if (enabled && id > 0) pool.play(id, 1f, 1f, 1, 0, 1f);
    }

    /** wave: 0 — синус, 1 — пила, 2 — треугольник. Частота плавно скользит от f1 к f2. */
    private int load(File dir, String name, float f1, float f2, int ms, float vol, int wave) {
        File f = new File(dir, name + ".wav");
        try {
            if (!f.exists()) {
                int n = RATE * ms / 1000;
                ByteBuffer pcm = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN);
                double phase = 0;
                for (int i = 0; i < n; i++) {
                    double x = (double) i / n;
                    double freq = f1 * Math.pow(f2 / f1, x);
                    phase += freq / RATE;
                    double ph = phase - Math.floor(phase), v;
                    if (wave == 1) v = 2 * ph - 1;
                    else if (wave == 2) v = 1 - 4 * Math.abs(ph - 0.5);
                    else v = Math.sin(2 * Math.PI * ph);
                    double env = Math.exp(Math.log(1e-4) * x) * Math.min(1.0, i / (RATE * 0.003));
                    pcm.putShort((short) (v * env * vol * 32767));
                }
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(wavHeader(n * 2));
                    out.write(pcm.array());
                }
            }
            return pool.load(f.getAbsolutePath(), 1);
        } catch (Exception e) {
            return 0;
        }
    }

    private static byte[] wavHeader(int dataLen) {
        ByteBuffer b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + dataLen).put("WAVE".getBytes());
        b.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(RATE).putInt(RATE * 2).putShort((short) 2).putShort((short) 16);
        b.put("data".getBytes()).putInt(dataLen);
        return b.array();
    }
}
