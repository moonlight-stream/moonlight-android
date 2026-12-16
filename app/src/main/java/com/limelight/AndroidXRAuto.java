package com.limelight;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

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
 * normal Moonlight intent extras. Optional: --ez androidXRCapture true.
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
                    final Intent game = new Intent(AndroidXRAuto.this, Game.class);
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
                    if (cert != null) {
                        game.putExtra(Game.EXTRA_SERVER_CERT, cert.getEncoded());
                    }
                    LimeLog.info("ANDROIDXR_AUTO launching Game");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            startActivity(game);
                            finish();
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
