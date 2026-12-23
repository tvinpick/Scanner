package app.aurora.tv;

import android.content.*;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Карточка с заметкой поверх видео в назначенное время. Живёт внутри AssistService. */
final class Reminders {
    static final int[] LEADS = {0, 15, 60, 24 * 60};
    static final String[] LEAD_NAMES = {"вовремя", "за 15 минут", "за час", "за сутки"};
    private static final long SHOW = 20_000;

    private final Context context;
    private final SharedPreferences prefs;
    private final Handler ui;
    private final Runnable check = this::check;
    private final Runnable hide = this::hide;
    private final BroadcastReceiver wake =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) {
                    // После сна таймер отстаёт, а пропущенное нужно показать при включении экрана
                    ui.removeCallbacks(check);
                    ui.postDelayed(check, 4000);
                }
            };
    private boolean running;
    private LinearLayout card;

    Reminders(Context context, SharedPreferences prefs, Handler ui) {
        this.context = context;
        this.prefs = prefs;
        this.ui = ui;
    }

    void start() {
        if (!running) {
            running = true;
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_TIME_CHANGED);
            filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            if (Build.VERSION.SDK_INT >= 33)
                context.registerReceiver(wake, filter, Context.RECEIVER_NOT_EXPORTED);
            else context.registerReceiver(wake, filter);
        }
        check();
    }

    void stop() {
        if (!running) return;
        running = false;
        context.unregisterReceiver(wake);
        ui.removeCallbacks(check);
        hide();
    }

    boolean running() {
        return running;
    }

    private long lead() {
        int i = prefs.getInt("reminderLead", 0);
        return LEADS[i >= 0 && i < LEADS.length ? i : 0] * 60_000L;
    }

    void check() {
        ui.removeCallbacks(check);
        if (!running) return;
        long now = System.currentTimeMillis();
        List<Planner.Note> notes = Planner.notes(prefs.getString("notes", "[]"));
        Set<String> shown = prefs.getStringSet("reminded", new HashSet<>());
        List<Planner.Note> due = Planner.due(notes, lead(), now, shown);
        if (!due.isEmpty() && context.getSystemService(PowerManager.class).isInteractive()) {
            Set<String> next = new HashSet<>();
            for (String mark : shown) if (Planner.recent(mark, now)) next.add(mark);
            for (Planner.Note note : due) next.add(note.mark());
            prefs.edit().putStringSet("reminded", next).apply();
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < Math.min(3, due.size()); i++) {
                if (i > 0) text.append('\n');
                text.append(Planner.when(due.get(i).at, now)).append("  ·  ").append(due.get(i).text);
            }
            if (due.size() > 3) text.append("\nи ещё ").append(due.size() - 3);
            show(text.toString());
        }
        long at = Planner.nextDue(notes, lead(), now);
        if (at > 0) ui.postDelayed(check, Math.max(1000, Math.min(at - now + 200, 6 * 3600_000L)));
    }

    void show(String text) {
        if (!Settings.canDrawOverlays(context)) {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show();
            return;
        }
        hide();
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(14), pad, dp(16));
        GradientDrawable back = new GradientDrawable();
        back.setColor(0xf00d1219);
        back.setCornerRadius(dp(18));
        back.setStroke(dp(1), 0x55ffffff);
        box.setBackground(back);
        TextView title = new TextView(context);
        title.setText("Напоминание");
        title.setTextColor(ThemeGallery.accent(ThemeGallery.effective(prefs, java.util.Calendar.getInstance())));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        TextView body = new TextView(context);
        body.setText(text);
        body.setTextColor(Color.WHITE);
        body.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 19);
        body.setMaxLines(6);
        body.setEllipsize(TextUtils.TruncateAt.END);
        body.setPadding(0, dp(5), 0, 0);
        box.addView(title);
        box.addView(body);
        int type =
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams place =
                new WindowManager.LayoutParams(
                        dp(360),
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        type,
                        // Пульт продолжает управлять фильмом: карточка не забирает кнопки
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                        PixelFormat.TRANSLUCENT);
        place.gravity = Gravity.TOP | Gravity.END;
        place.x = dp(36);
        place.y = dp(30);
        try {
            context.getSystemService(WindowManager.class).addView(box, place);
        } catch (RuntimeException denied) {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show();
            return;
        }
        card = box;
        box.setAlpha(0);
        box.animate().alpha(1).setDuration(300);
        ui.postDelayed(hide, SHOW);
    }

    private void hide() {
        ui.removeCallbacks(hide);
        if (card == null) return;
        try {
            context.getSystemService(WindowManager.class).removeViewImmediate(card);
        } catch (RuntimeException ignored) {
            // Окно уже убрала система.
        }
        card = null;
    }

    private int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
