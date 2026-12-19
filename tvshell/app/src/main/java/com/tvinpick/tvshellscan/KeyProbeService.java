package com.tvinpick.tvshellscan;

import android.accessibilityservice.AccessibilityService;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Проверяет, доходят ли нажатия пульта (особенно Home) до сервиса спец. возможностей.
 * Именно так будущая оболочка сможет перехватывать Home на Google TV.
 * Ничего не блокирует: onKeyEvent всегда возвращает false.
 */
public class KeyProbeService extends AccessibilityService {

    @Override
    protected void onServiceConnected() {
        KeyLog.add(this, "сервис кнопок ВКЛЮЧЁН");
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            KeyLog.add(this, "сервис видит кнопку: " + KeyEvent.keyCodeToString(e.getKeyCode())
                    + " (код " + e.getKeyCode() + ", скан " + e.getScanCode() + ")");
        }
        return false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent ev) {
        if (ev.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = ev.getPackageName(), cls = ev.getClassName();
        if (pkg == null) return;
        KeyLog.window(this, pkg + (cls != null ? " / " + cls : ""));
    }

    @Override
    public void onInterrupt() {}
}
