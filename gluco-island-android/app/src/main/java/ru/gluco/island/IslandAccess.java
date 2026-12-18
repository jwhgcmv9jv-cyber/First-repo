package ru.gluco.island;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Служба специальных возможностей нужна только ради окна TYPE_ACCESSIBILITY_OVERLAY:
 * оно лежит выше строки состояния, поэтому капсула у камеры получает нажатия.
 * Обычный оверлей (TYPE_APPLICATION_OVERLAY) находится под строкой состояния,
 * и она забирает касания в своей зоне. Содержимое экрана служба не читает.
 */
public class IslandAccess extends AccessibilityService {
    static volatile IslandAccess instance;

    @Override
    protected void onServiceConnected() {
        instance = this;
        if (Store.enabled(this)) {
            if (IslandService.running) IslandService.rebuildNow();
            else IslandService.start(this);
        }
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        IslandService.rebuildNow();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}
}
