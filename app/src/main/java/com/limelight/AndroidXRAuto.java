package com.limelight;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.preference.PreferenceManager;

import com.limelight.binding.PlatformBinding;
import com.limelight.computers.IdentityManager;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.LinkedList;

/**
 * AndroidXRAuto — headless entry point for the Android XR port.
 * am start -n com.limelight.debug/com.limelight.AndroidXRAuto \
 *   --es host <sunshine-host> --es appName Desktop
 * Pairs with Sunshine if needed (logs ANDROIDXR_PIN=<pin> so the host-side
 * pairing approval can complete it), persists the server cert in app
 * files, resolves the host's app-by-name id, then starts Game with the
 * normal Moonlight intent extras.
 * Optional extras:
 *   --ez androidXRCapture true               in-app screenshots (see AndroidXRCapture)
 *   --es scaleMode fit|fill|stretch          fit (letterbox), fill (center-crop), stretch
 *   --es displayMode window|full|fullspace|xr    full = fill + immersive surface; fullspace = ActivityPanelEntity; xr = SceneCore SurfaceEntity stream
 *   --es resolution WxH --ei fps N --ei bitrate KBPS
 *   --es videoFormat auto|forceh265|neverh265|forceav1
 *   --ez hdr true|false --ez perfOverlay true|false
 *   --es sensorHost <host> [--ei sensorPort 48020]  start AndroidXRSensors IMU stream
 *   --ez depth true --ez hands true --ez headPose true --ez depthCamera true
 *   --ei depthMaxWidth 320 --ei depthFps 10   forwarded to the full-space activity
 *     (depth needs SCENE_UNDERSTANDING_FINE + a depth Config; depthCamera runs the
 *      camera2 DEPTH16 fallback alongside XR depth, otherwise it is fallback-only)
 */
public class AndroidXRAuto extends Activity {
    private static final String CERT_FILE = "androidxr_auto_cert.der";
    private static final String PC_UUID = "androidxr-auto-host";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final String host = getIntent().getStringExtra("host");
        final int httpPort = getIntent().getIntExtra("httpPort", 47989);
        final int httpsPort = getIntent().getIntExtra("httpsPort", 47984);
        final int appId = getIntent().getIntExtra("appId", 2);
        final String appName = getIntent().getStringExtra("appName") != null
                ? getIntent().getStringExtra("appName") : "Desktop";
        final String pcName = getIntent().getStringExtra("pcName") != null
                ? getIntent().getStringExtra("pcName") : "Sunshine host";

        // Optional stream/prefs overrides + display mode + sensor channel.
        com.limelight.nvstream.NvConnection.ForceTcpRemote = getIntent().getBooleanExtra("forceTcp", false);
        // followView needs the head pose loop active
        if (getIntent().getBooleanExtra("followView", false)) {
            getIntent().putExtra("headPose", true);
        }

        final String displayMode = getIntent().getStringExtra("displayMode") != null
                ? getIntent().getStringExtra("displayMode") : "window";
        final boolean fullSpace = "fullspace".equalsIgnoreCase(displayMode) || getIntent().getBooleanExtra("fullSpace", false);
        final boolean xrSurface = "xr".equalsIgnoreCase(displayMode);
        final String scaleMode = getIntent().getStringExtra("scaleMode") != null
                ? getIntent().getStringExtra("scaleMode")
                : ("full".equalsIgnoreCase(displayMode) || fullSpace ? "fill" : "fit");
        final boolean fillCrop = "fill".equalsIgnoreCase(scaleMode);
        final boolean stretch = "stretch".equalsIgnoreCase(scaleMode);
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        SharedPreferences.Editor editor = prefs.edit();
        boolean prefsChanged = false;
        String resolution = getIntent().getStringExtra("resolution");
        if (resolution != null && !resolution.isEmpty()) { editor.putString("list_resolution", resolution); prefsChanged = true; }
        int fps = getIntent().getIntExtra("fps", 0);
        if (fps > 0) { editor.putString("list_fps", String.valueOf(fps)); prefsChanged = true; }
        int bitrate = getIntent().getIntExtra("bitrate", 0);
        if (bitrate > 0) { editor.putInt("seekbar_bitrate_kbps", bitrate); prefsChanged = true; }
        String videoFormat = getIntent().getStringExtra("videoFormat");
        if (videoFormat != null && !videoFormat.isEmpty()) { editor.putString("video_format", videoFormat); prefsChanged = true; }
        if (getIntent().hasExtra("hdr")) { editor.putBoolean("checkbox_enable_hdr", getIntent().getBooleanExtra("hdr", false)); prefsChanged = true; }
        if (getIntent().hasExtra("perfOverlay")) { editor.putBoolean("checkbox_enable_perf_overlay", getIntent().getBooleanExtra("perfOverlay", false)); prefsChanged = true; }
        editor.putBoolean("checkbox_stretch_video", stretch);
        editor.putBoolean("androidxr_fill_crop", fillCrop);
        editor.apply();
        LimeLog.info("ANDROIDXR_AUTO options displayMode=" + displayMode + " fullSpace=" + fullSpace + " scaleMode=" + scaleMode + " resolution=" + prefs.getString("list_resolution", "default")
                + " fps=" + prefs.getString("list_fps", "default") + " bitrate=" + prefs.getInt("seekbar_bitrate_kbps", -1)
                + " videoFormat=" + prefs.getString("video_format", "default") + " hdr=" + prefs.getBoolean("checkbox_enable_hdr", false)
                + " perfOverlay=" + prefs.getBoolean("checkbox_enable_perf_overlay", false) + " prefsChanged=" + prefsChanged);
        String sensorHost = getIntent().getStringExtra("sensorHost");
        if (sensorHost != null && !sensorHost.isEmpty()) {
            AndroidXRSensors.start(this, sensorHost, getIntent().getIntExtra("sensorPort", AndroidXRSensors.DEFAULT_PORT));
        } else if (getIntent().getBooleanExtra("sensors", false)) {
            LimeLog.warning("ANDROIDXR_AUTO sensors requested but no sensorHost extra supplied");
        }

        if (host == null || host.isEmpty()) {
            LimeLog.severe("ANDROIDXR_AUTO error: missing host extra (use --es host <sunshine-host>)");
            finish();
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    LimeLog.info("ANDROIDXR_AUTO start host=" + host + " appId=" + appId + " app=" + appName);
                    String uid = new IdentityManager(AndroidXRAuto.this).getUniqueId();
                    X509Certificate cert = loadCert();
                    NvHTTP http = new NvHTTP(new ComputerDetails.AddressTuple(host, httpPort),
                            httpsPort, uid, cert, PlatformBinding.getCryptoProvider(AndroidXRAuto.this));
                    PairingManager.PairState st = http.getPairState();
                    LimeLog.info("ANDROIDXR_AUTO pairState=" + st + " cert=" + (cert != null));
                    if (st != PairingManager.PairState.PAIRED) {
                        String pin = PairingManager.generatePinString();
                        LimeLog.info("ANDROIDXR_PIN=" + pin);
                        PairingManager pm = http.getPairingManager();
                        st = pm.pair(http.getServerInfo(true), pin);
                        LimeLog.info("ANDROIDXR_PAIR=" + st);
                        if (st == PairingManager.PairState.PAIRED) {
                            cert = pm.getPairedCert();
                            saveCert(cert);
                        } else {
                            throw new Exception("pair failed: " + st);
                        }
                    }
                    // Resolve the real Sunshine app id by name (ids are assigned by the host;
                    // don't trust a hard-coded appId extra).
                    int chosenId = appId;
                    String chosenName = appName;
                    boolean chosenHdr = false;
                    NvHTTP listHttp = new NvHTTP(new ComputerDetails.AddressTuple(host, httpPort),
                            httpsPort, uid, cert, PlatformBinding.getCryptoProvider(AndroidXRAuto.this));
                    LinkedList<NvApp> apps = listHttp.getAppList();
                    NvApp chosen = null;
                    for (NvApp a : apps) {
                        LimeLog.info("ANDROIDXR_APP id=" + a.getAppId() + " name=" + a.getAppName());
                        if (a.getAppName() != null && a.getAppName().equalsIgnoreCase(appName)) chosen = a;
                    }
                    if (chosen == null) {
                        for (NvApp a : apps) {
                            if (a.getAppName() != null && a.getAppName().toLowerCase().contains("gta")) { chosen = a; break; }
                        }
                    }
                    if (chosen == null && !apps.isEmpty()) chosen = apps.getFirst();
                    if (chosen != null) {
                        chosenId = chosen.getAppId();
                        chosenName = chosen.getAppName();
                        chosenHdr = chosen.isHdrSupported();
                    }
                    LimeLog.info("ANDROIDXR_AUTO chose app id=" + chosenId + " name=" + chosenName);
                    final Class<?> targetActivity = xrSurface ? XrGameActivity.class : (fullSpace ? AndroidXRFullSpaceActivity.class : Game.class);
                    final Intent game = new Intent(AndroidXRAuto.this, targetActivity);
                    game.putExtra(Game.EXTRA_HOST, host);
                    game.putExtra(Game.EXTRA_PORT, httpPort);
                    game.putExtra(Game.EXTRA_HTTPS_PORT, httpsPort);
                    game.putExtra(Game.EXTRA_APP_NAME, chosenName);
                    game.putExtra(Game.EXTRA_APP_ID, chosenId);
                    game.putExtra(Game.EXTRA_APP_HDR, chosenHdr);
                    game.putExtra(Game.EXTRA_UNIQUEID, uid);
                    game.putExtra(Game.EXTRA_PC_UUID, PC_UUID);
                    game.putExtra(Game.EXTRA_PC_NAME, pcName);
                    game.putExtra("androidXRCapture", getIntent().getBooleanExtra("androidXRCapture", false));
                    game.putExtra("androidxrFillCrop", fillCrop);
                    if (getIntent().getStringExtra("sensorHost") != null) {
                        game.putExtra("sensorHost", getIntent().getStringExtra("sensorHost"));
                        game.putExtra("sensorPort", getIntent().getIntExtra("sensorPort", AndroidXRSensors.DEFAULT_PORT));
                    }
                    if (getIntent().hasExtra("hands")) game.putExtra("hands", getIntent().getBooleanExtra("hands", false));
                    if (getIntent().hasExtra("headPose")) game.putExtra("headPose", getIntent().getBooleanExtra("headPose", true));
                    if (getIntent().hasExtra("depth")) game.putExtra("depth", getIntent().getBooleanExtra("depth", false));
                    if (getIntent().hasExtra("depthMaxWidth")) game.putExtra("depthMaxWidth", getIntent().getIntExtra("depthMaxWidth", 320));
                    if (getIntent().hasExtra("depthFps")) game.putExtra("depthFps", getIntent().getIntExtra("depthFps", 10));
                    if (getIntent().hasExtra("depthCamera")) game.putExtra("depthCamera", getIntent().getBooleanExtra("depthCamera", false));
                    // VR mode: opaque black environment for the XR surface
                    if (getIntent().getBooleanExtra("vr", false)) game.putExtra("vr", true);
                    if (getIntent().getBooleanExtra("headLook", false)) game.putExtra("headLook", true);
                    if (getIntent().hasExtra("surfaceShape")) game.putExtra("surfaceShape", getIntent().getStringExtra("surfaceShape"));
                    if (getIntent().hasExtra("stereo")) game.putExtra("stereo", getIntent().getStringExtra("stereo"));
                    if (getIntent().hasExtra("surfaceWidth")) game.putExtra("surfaceWidth", getIntent().getFloatExtra("surfaceWidth", 3.2f));
                    if (getIntent().hasExtra("surfaceDistance")) game.putExtra("surfaceDistance", getIntent().getFloatExtra("surfaceDistance", -2.0f));
                    if (getIntent().hasExtra("surfaceY")) game.putExtra("surfaceY", getIntent().getFloatExtra("surfaceY", -0.1f));
                    if (cert != null) {
                        game.putExtra(Game.EXTRA_SERVER_CERT, cert.getEncoded());
                    }
                    LimeLog.info("ANDROIDXR_AUTO launching Game");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            startActivity(game);
                            // Do not finish() here: Android XR rejects launching a
                            // full-space-managed activity from a finishing source
                            // activity that was not top-focus before finish. The
                            // target takes focus and this activity stops normally.
                        }
                    });
                } catch (Exception e) {
                    LimeLog.severe("ANDROIDXR_AUTO error: " + e);
                    e.printStackTrace();
                }
            }
        }, "AndroidXRAuto").start();
    }

    private X509Certificate loadCert() {
        File f = new File(getFilesDir(), CERT_FILE);
        if (!f.exists()) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
        } catch (Exception e) {
            LimeLog.warning("ANDROIDXR_AUTO loadCert: " + e);
            return null;
        }
    }

    private void saveCert(X509Certificate cert) {
        if (cert == null) return;
        try (FileOutputStream out = new FileOutputStream(new File(getFilesDir(), CERT_FILE))) {
            out.write(cert.getEncoded());
        } catch (Exception e) {
            LimeLog.warning("ANDROIDXR_AUTO saveCert: " + e);
        }
    }
}
