package com.limelight.nvstream.http;

import org.xmlpull.v1.XmlPullParserException;

import com.limelight.LimeLog;
import com.limelight.nvstream.jni.MoonBridge;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Locale;

public class PairingManager {

    private final NvHTTP http;
    private final LimelightCryptoProvider cryptoProvider;

    private X509Certificate serverCert;

    public enum PairState {
        NOT_PAIRED,
        PAIRED,
        PIN_WRONG,
        FAILED,
        ALREADY_IN_PROGRESS
    }

    public PairingManager(NvHTTP http, LimelightCryptoProvider cryptoProvider) {
        this.http = http;
        this.cryptoProvider = cryptoProvider;
    }

    private static X509Certificate parsePemCert(String certPem) {
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            return (X509Certificate) cf.generateCertificate(
                    new ByteArrayInputStream(certPem.getBytes(StandardCharsets.UTF_8)));
        } catch (CertificateException e) {
            e.printStackTrace();
            return null;
        }
    }

    public static String generatePinString() {
        SecureRandom r = new SecureRandom();
        return String.format((Locale) null, "%d%d%d%d",
                r.nextInt(10), r.nextInt(10),
                r.nextInt(10), r.nextInt(10));
    }

    public X509Certificate getPairedCert() {
        return serverCert;
    }

    public PairState pair(String serverInfo, String pin) throws IOException, XmlPullParserException {
        serverCert = null;

        byte[] pemCertBytes = cryptoProvider.getPemEncodedClientCertificate();
        byte[] pemKeyBytes = cryptoProvider.getPemEncodedClientPrivateKey();
        if (pemCertBytes == null || pemKeyBytes == null) {
            LimeLog.severe("Missing client certificate or private key for pairing");
            return PairState.FAILED;
        }

        String appVersion = (serverInfo != null) ? http.getServerVersion(serverInfo) : null;

        long ctx = MoonBridge.allocatePairingContext(
                pin,
                new String(pemCertBytes, StandardCharsets.UTF_8),
                new String(pemKeyBytes, StandardCharsets.UTF_8),
                http.getUniqueId(),
                null,
                appVersion);
        if (ctx == 0) {
            LimeLog.severe("Failed to allocate pairing context");
            return PairState.FAILED;
        }

        X509Certificate previousServerCert = http.getServerCert();
        X509Certificate unverifiedServerCert = null;
        boolean paired = false;
        byte[] prevBody = null;
        int status = MoonBridge.LI_PS_SEND_REQ;

        try {
            while (true) {
                MoonBridge.PairingStepResult stepResult = MoonBridge.nextPairingStep(ctx, prevBody);
                if (stepResult == null) {
                    return PairState.FAILED;
                }

                status = stepResult.status;
                if (status != MoonBridge.LI_PS_SEND_REQ || stepResult.nextRequest == null) {
                    break;
                }

                MoonBridge.PairingHttpRequest req = stepResult.nextRequest;
                if (req.unverifiedCertPem != null) {
                    unverifiedServerCert = parsePemCert(req.unverifiedCertPem);
                    if (unverifiedServerCert == null) {
                        LimeLog.severe("Failed to parse plaincert");
                        prevBody = null;
                        continue;
                    }

                    // Pin this cert for TLS until pairing completes.
                    http.setServerCert(unverifiedServerCert);
                }

                try {
                    prevBody = http.openHttpConnectionToByteArray(
                            req.useHttps,
                            req.path,
                            req.query,
                            req.postBody,
                            req.contentType,
                            req.timeoutMs);
                } catch (IOException e) {
                    MoonBridge.PairingStepResult errResult = MoonBridge.nextPairingStep(ctx, null);
                    if (errResult != null && errResult.status == MoonBridge.LI_PS_SEND_REQ && errResult.nextRequest != null) {
                        MoonBridge.PairingHttpRequest unpairReq = errResult.nextRequest;
                        try {
                            http.openHttpConnectionToByteArray(
                                    unpairReq.useHttps,
                                    unpairReq.path,
                                    unpairReq.query,
                                    unpairReq.postBody,
                                    unpairReq.contentType,
                                    unpairReq.timeoutMs);
                        } catch (IOException ignored) {
                        }
                        throw e;
                    }
                    else if (errResult != null && errResult.status != MoonBridge.LI_PS_MISSING_RESP) {
                        // If an /unpair cleanup request itself failed, preserve the underlying terminal error.
                        status = errResult.status;
                        break;
                    }
                    else {
                        throw e;
                    }
                }
            }
        } finally {
            MoonBridge.freePairingContext(ctx);
            if (!paired) {
                http.setServerCert(previousServerCert);
            }
        }

        switch (status) {
            case MoonBridge.LI_PS_OK:
                if (unverifiedServerCert == null) {
                    return PairState.FAILED;
                }
                serverCert = unverifiedServerCert;
                paired = true;
                return PairState.PAIRED;
            case MoonBridge.LI_PS_INCORRECT_PIN:
                return PairState.PIN_WRONG;
            case MoonBridge.LI_PS_ALREADY_IN_PROGRESS:
                return PairState.ALREADY_IN_PROGRESS;
            default:
                return PairState.FAILED;
        }
    }
}
