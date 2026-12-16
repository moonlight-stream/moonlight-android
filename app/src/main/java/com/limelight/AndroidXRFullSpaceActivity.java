package com.limelight;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;

import androidx.activity.ComponentActivity;
import androidx.xr.runtime.AnchorPersistenceMode;
import androidx.xr.runtime.Config;
import androidx.xr.runtime.DepthEstimationMode;
import androidx.xr.runtime.DeviceTrackingMode;
import androidx.xr.runtime.FaceTrackingMode;
import androidx.xr.runtime.GeospatialMode;
import androidx.xr.runtime.HandTrackingMode;
import androidx.xr.runtime.PlaneTrackingMode;
import androidx.xr.runtime.Session;
import androidx.xr.runtime.SessionCreateResult;
import androidx.xr.runtime.SessionCreateSuccess;
import androidx.xr.runtime.math.FloatSize2d;
import androidx.xr.runtime.math.IntSize2d;
import androidx.xr.runtime.math.Pose;
import androidx.xr.runtime.math.Quaternion;
import androidx.xr.runtime.math.Vector3;
import androidx.xr.scenecore.ActivityPanelEntity;
import androidx.xr.scenecore.Scene;
import androidx.xr.scenecore.SessionExt;

/**
 * AndroidXRFullSpaceActivity — Android XR full-space host (launched for
 * displayMode=fullspace). Creates a SceneCore Session, suppresses the
 * system main panel, creates an ActivityPanelEntity and starts the
 * Moonlight Game Activity inside that panel. The XR system composites the
 * real-world passthrough around/behind the panel; the Activity never
 * captures camera frames. Panel aspect is taken from --ei panelWidth /
 * --ei panelHeight (default 1920x1080); all other intent extras are
 * forwarded to Game unchanged.
 */
public class AndroidXRFullSpaceActivity extends ComponentActivity {
    private Session xrSession;
    private ActivityPanelEntity panel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LimeLog.info("ANDROIDXR_FULLSPACE activity start");
        try {
            SessionCreateResult res = Session.create(this);
            if (!(res instanceof SessionCreateSuccess)) {
                LimeLog.severe("ANDROIDXR_FULLSPACE session create failed: " + res);
                finish();
                return;
            }
            xrSession = ((SessionCreateSuccess) res).getSession();
            final boolean wantHands = getIntent().getBooleanExtra("hands", false);
            final boolean wantHeadPose = getIntent().getBooleanExtra("headPose", true);
            final boolean wantDepth = getIntent().getBooleanExtra("depth", false);
            final int depthMaxWidth = getIntent().getIntExtra("depthMaxWidth", 128);
            final int depthFps = getIntent().getIntExtra("depthFps", 10);
            // Depth estimation can be rejected on runtimes without depth support
            // (the emulator rejects it with XR_ERROR_FEATURE_UNSUPPORTED). Configure
            // it first, then fall back to the base config so head/hand tracking and
            // the stream still work when depth is unavailable.
            boolean depthConfigured = false;
            if (wantDepth) {
                try {
                    xrSession.configure(new Config(PlaneTrackingMode.DISABLED,
                            wantHands ? HandTrackingMode.BOTH : HandTrackingMode.DISABLED,
                            DeviceTrackingMode.LAST_KNOWN, DepthEstimationMode.SMOOTH_ONLY,
                            AnchorPersistenceMode.DISABLED, FaceTrackingMode.DISABLED, GeospatialMode.DISABLED));
                    depthConfigured = true;
                } catch (Exception e) {
                    LimeLog.warning("ANDROIDXR_FULLSPACE depth unavailable: " + e);
                }
            }
            if (!depthConfigured) {
                try {
                    xrSession.configure(new Config(PlaneTrackingMode.DISABLED,
                            wantHands ? HandTrackingMode.BOTH : HandTrackingMode.DISABLED,
                            DeviceTrackingMode.LAST_KNOWN, DepthEstimationMode.DISABLED,
                            AnchorPersistenceMode.DISABLED, FaceTrackingMode.DISABLED, GeospatialMode.DISABLED));
                } catch (Exception e) {
                    LimeLog.warning("ANDROIDXR_FULLSPACE config: " + e);
                }
            }
            final boolean useDepth = wantDepth && depthConfigured;
            LimeLog.info("ANDROIDXR_FULLSPACE xrSensors headPose=" + wantHeadPose + " hands=" + wantHands
                    + " depth=" + useDepth + " (requested=" + wantDepth + ")"
                    + " depthMaxWidth=" + depthMaxWidth + " depthFps=" + depthFps);
            try {
                Scene scene = SessionExt.getScene(xrSession);
                if (scene != null) {
                    scene.getMainPanelEntity().setAlpha(0f);
                }
            } catch (Exception e) {
                LimeLog.warning("ANDROIDXR_FULLSPACE main panel: " + e);
            }
            int width = getIntent().getIntExtra("panelWidth", 1920);
            int height = getIntent().getIntExtra("panelHeight", 1080);
            final float panelDistanceM = getIntent().getFloatExtra("panelDistance", -1.6f);
            final float panelY = getIntent().getFloatExtra("panelY", -0.15f);
            final Pose pose = new Pose(new Vector3(0f, panelY, panelDistanceM), new Quaternion(0f, 0f, 0f, 1f));
            panel = ActivityPanelEntity.create(xrSession, new IntSize2d(width, height), "androidxr-game", pose);
            Intent game = new Intent(this, Game.class);
            Bundle extras = getIntent().getExtras();
            if (extras != null) {
                game.putExtras(extras);
            }
            panel.startActivity(game);
            LimeLog.info("ANDROIDXR_FULLSPACE panel " + width + "x" + height + " at y=" + panelY + " z=" + panelDistanceM
                    + " size=" + panel.getSize().getWidth() + "x" + panel.getSize().getHeight() + " launching Game");
            String sensorHost = getIntent().getStringExtra("sensorHost");
            if (sensorHost != null && !sensorHost.isEmpty()) {
                AndroidXRSensors.start(this, sensorHost, getIntent().getIntExtra("sensorPort", AndroidXRSensors.DEFAULT_PORT));
            }
            if (wantHands && checkSelfPermission("android.permission.HAND_TRACKING") != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[] { "android.permission.HAND_TRACKING" }, 4201);
            }
            if (wantHeadPose || wantHands || useDepth) {
                AndroidXRXrSensors.start(xrSession, wantHeadPose, wantHands, useDepth,
                        depthMaxWidth, depthFps, this);
            }
        } catch (Throwable t) {
            LimeLog.severe("ANDROIDXR_FULLSPACE error: " + t);
            t.printStackTrace();
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        AndroidXRXrSensors.stop();
        AndroidXRSensors.stop();
        super.onDestroy();
    }
}
