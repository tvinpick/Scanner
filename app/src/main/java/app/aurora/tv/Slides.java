package app.aurora.tv;

import android.os.Handler;
import android.os.Looper;

import java.util.*;

/** Фото с флешки в арт-режиме: одно за другим, в случайном порядке. */
final class Slides {
    private static final long STAY = 30_000;
    private final Dashboard screen;
    private final Media media;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable next = this::next;
    private List<Media.Entry> photos = new ArrayList<>();
    private int index, ticket;

    Slides(Dashboard screen, Media media) {
        this.screen = screen;
        this.media = media;
    }

    void start(Runnable empty) {
        stop();
        int now = ++ticket;
        media.photos(
                found -> {
                    if (now != ticket) return;
                    photos = new ArrayList<>(found);
                    Collections.shuffle(photos);
                    index = 0;
                    if (photos.isEmpty()) empty.run();
                    else next();
                });
    }

    private void next() {
        if (photos.isEmpty()) return;
        int now = ticket;
        index %= photos.size();
        Media.Entry entry = photos.get(index);
        media.picture(
                entry.uri,
                image -> {
                    if (now != ticket) return;
                    if (image == null) {
                        photos.remove(entry);
                        next();
                        return;
                    }
                    index++;
                    screen.slide(image);
                    if (photos.size() > 1) ui.postDelayed(next, STAY);
                });
    }

    void stop() {
        ticket++;
        ui.removeCallbacks(next);
        photos = new ArrayList<>();
        screen.slide(null);
    }
}
