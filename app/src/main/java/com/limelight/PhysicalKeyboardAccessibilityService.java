package com.limelight;

import android.accessibilityservice.AccessibilityService;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

public class PhysicalKeyboardAccessibilityService extends AccessibilityService {
    @Override public void onServiceConnected() {}
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}
    @Override protected boolean onKeyEvent(KeyEvent event) { return false; }
}
