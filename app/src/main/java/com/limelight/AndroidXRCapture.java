package com.limelight;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;

/**
 * AndroidXRCapture — in-app screenshots for the Android XR emulator port (the XR
 * home-space composition is not exposed on any adb display, so capture the app's
 * own rendered views / SurfaceView video surface instead).
 */
public class AndroidXRCapture {
    public static File dir(Context c) {
        File d = new File(c.getExternalFilesDir(null), "androidxr-capture");
        if (!d.exists()) d.mkdirs();
        LimeLog.info("ANDROIDXR_CAPTURE dir=" + d.getAbsolutePath());
        return d;
    }

    private static void save(Bitmap bmp, File out, String tag) {
        try (FileOutputStream os = new FileOutputStream(out)) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
            LimeLog.info("ANDROIDXR_CAPTURE " + tag + " saved " + out.getAbsolutePath() + " " + bmp.getWidth() + "x" + bmp.getHeight());
        } catch (Exception e) {
            LimeLog.warning("ANDROIDXR_CAPTURE " + tag + " save failed: " + e);
        }
    }

    /** Draw an Android View hierarchy (PcView UI) into a PNG. */
    public static void captureView(final View v, final File out) {
        int w = v.getWidth(), h = v.getHeight();
        if (w <= 0 || h <= 0) { LimeLog.warning("ANDROIDXR_CAPTURE view not laid out: " + w + "x" + h); return; }
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        v.draw(c);
        save(bmp, out, "view");
    }

    /** Copy a SurfaceView's video surface (Moonlight StreamView) into a PNG via PixelCopy. */
    public static void captureSurface(final SurfaceView sv, final File out) {
        if (Build.VERSION.SDK_INT < 24) return;
        int w = sv.getWidth(), h = sv.getHeight();
        if (w <= 0 || h <= 0) { LimeLog.warning("ANDROIDXR_CAPTURE surface not laid out: " + w + "x" + h); return; }
        final Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(sv, bmp, new PixelCopy.OnPixelCopyFinishedListener() {
                @Override public void onPixelCopyFinished(int result) {
                    if (result == PixelCopy.SUCCESS) save(bmp, out, "surface");
                    else LimeLog.warning("ANDROIDXR_CAPTURE pixelcopy result=" + result);
                }
            }, new Handler(Looper.getMainLooper()));
        } catch (Exception e) {
            LimeLog.warning("ANDROIDXR_CAPTURE pixelcopy: " + e);
        }
    }
}
