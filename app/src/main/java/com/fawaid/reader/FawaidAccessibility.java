package com.fawaid.reader;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.view.Display;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/** Preferred mode: Android keeps accessibility services alive, and they can take screenshots
 *  without asking for screen-capture consent each time (Android 11+). */
public class FawaidAccessibility extends AccessibilityService {
    static volatile FawaidAccessibility instance;
    Overlay overlay;

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        if (Build.VERSION.SDK_INT < 30) return;
        // the screen-capture mode is not needed while this one runs
        BubbleService.stop(this);
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        overlay = new Overlay(this, wm, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, this::shot);
        try { overlay.showBubble(); } catch (Exception e) { App.log(this, e); }
    }

    void shot(Overlay.Callback cb) {
        if (Build.VERSION.SDK_INT < 30) { cb.done(null); return; }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult r) {
                    Bitmap out = null;
                    try (HardwareBuffer hb = r.getHardwareBuffer()) {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                        if (hw != null) { out = hw.copy(Bitmap.Config.ARGB_8888, true); hw.recycle(); }
                    } catch (Exception e) { App.log(FawaidAccessibility.this, e); }
                    cb.done(out);
                }
                @Override public void onFailure(int code) {
                    App.logText(FawaidAccessibility.this, "takeScreenshot failed: " + code);
                    cb.done(null);
                }
            });
        } catch (Exception e) {
            App.log(this, e);
            cb.done(null);
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        instance = null;
        if (overlay != null) overlay.destroy();
        super.onDestroy();
    }
}
