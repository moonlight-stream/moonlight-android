package com.limelight.nvstream.http;

import android.net.http.X509TrustManagerExtensions;
import android.os.Build;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyManagementException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.LinkedList;
import java.util.List;
import java.util.Stack;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSessionContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509KeyManager;
import javax.net.ssl.X509TrustManager;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;
import org.xmlpull.v1.XmlPullParserFactory;

import com.limelight.BuildConfig;
import com.limelight.LimeLog;
import com.limelight.nvstream.ConnectionContext;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.nvstream.jni.MoonBridge;

import okhttp3.ConnectionPool;
import okhttp3.Handshake;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;


public class NvHTTP {
    private String uniqueId;
    private PairingManager pm;

    private static final int DEFAULT_HTTPS_PORT = 47984;
    public static final int DEFAULT_HTTP_PORT = 47989;
    public static final int SHORT_CONNECTION_TIMEOUT = 3000;
    public static final int LONG_CONNECTION_TIMEOUT = 5000;
    public static final int READ_TIMEOUT = 7000;
    private static final int MAX_HTTP_RESPONSE_BYTES = 16 * 1024 * 1024;
    private static final int MAX_SERVERINFO_RESPONSE_BYTES = 256 * 1024;
    private static final int MAX_XML_DEPTH = 64;

    // Print URL and content to logcat on debug builds
    private static boolean verbose = BuildConfig.DEBUG;

    private ComputerDetails.AddressTuple address;
    private HttpUrl baseUrlHttp;

    private int httpsPort;
    
    private OkHttpClient httpClientLongConnectTimeout;
    private OkHttpClient httpClientLongConnectNoReadTimeout;
    private OkHttpClient httpClientShortConnectTimeout;

    private X509TrustManager defaultTrustManager;
    private X509TrustManager trustManager;
    private X509KeyManager keyManager;
    private X509Certificate serverCert;
    private boolean preferHttps;

    private static class ServerInfoResponse {
        final String xml;
        final boolean overHttps;

        ServerInfoResponse(String xml, boolean overHttps) {
            this.xml = xml;
            this.overHttps = overHttps;
        }
    }

    public void setServerCert(X509Certificate serverCert) {
        this.serverCert = serverCert;
    }

    public void setPreferHttps(boolean preferHttps) {
        this.preferHttps = preferHttps;
    }

    public int getHttpsPort() {
        return httpsPort;
    }

    public void setHttpsPort(int httpsPort) {
        this.httpsPort = httpsPort;
    }

    public ComputerDetails.AddressTuple getAddress() {
        return address;
    }

    String getUniqueId() {
        return uniqueId;
    }

    X509Certificate getServerCert() {
        return serverCert;
    }

    public static boolean verifyCaCertChain(String certChainPem, final String hostAddress) {
        if (certChainPem == null || certChainPem.isEmpty() || hostAddress == null || hostAddress.isEmpty()) {
            return false;
        }

        final X509Certificate[] chain;
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            Collection<? extends Certificate> certs = cf.generateCertificates(
                    new ByteArrayInputStream(certChainPem.getBytes(StandardCharsets.UTF_8)));
            if (certs == null || certs.isEmpty()) {
                return false;
            }
            chain = new X509Certificate[certs.size()];
            int i = 0;
            for (Certificate cert : certs) {
                if (!(cert instanceof X509Certificate)) {
                    return false;
                }
                chain[i++] = (X509Certificate) cert;
            }
        } catch (CertificateException e) {
            LimeLog.warning("Failed to parse peer certificate chain for " + hostAddress + ": " + e.getMessage());
            return false;
        }

        String keyAlgo = chain[0].getPublicKey().getAlgorithm();
        String authType;
        if ("EC".equalsIgnoreCase(keyAlgo)) {
            authType = "ECDHE_ECDSA";
        }
        else if ("RSA".equalsIgnoreCase(keyAlgo)) {
            authType = "ECDHE_RSA";
        }
        else {
            authType = "GENERIC";
        }

        try {
            X509TrustManagerExtensions trustManagerExtensions = new X509TrustManagerExtensions(getDefaultTrustManager());
            trustManagerExtensions.checkServerTrusted(chain, authType, hostAddress);
        } catch (CertificateException | IllegalArgumentException e) {
            LimeLog.warning("CA trust verification failed for " + hostAddress + ": " + e.getMessage());
            return false;
        }

        SSLSession certSession = new SSLSession() {
            @Override
            public byte[] getId() { return new byte[0]; }
            @Override
            public SSLSessionContext getSessionContext() { return null; }
            @Override
            public long getCreationTime() { return 0; }
            @Override
            public long getLastAccessedTime() { return 0; }
            @Override
            public void invalidate() {}
            @Override
            public boolean isValid() { return true; }
            @Override
            public void putValue(String name, Object value) {}
            @Override
            public Object getValue(String name) { return null; }
            @Override
            public void removeValue(String name) {}
            @Override
            public String[] getValueNames() { return new String[0]; }
            @Override
            public Certificate[] getPeerCertificates() { return chain.clone(); }
            @Override
            public Certificate[] getLocalCertificates() { return null; }
            @Override
            public javax.security.cert.X509Certificate[] getPeerCertificateChain() throws SSLPeerUnverifiedException {
                throw new SSLPeerUnverifiedException("Unsupported");
            }
            @Override
            public Principal getPeerPrincipal() { return chain[0].getSubjectX500Principal(); }
            @Override
            public Principal getLocalPrincipal() { return null; }
            @Override
            public String getCipherSuite() { return ""; }
            @Override
            public String getProtocol() { return ""; }
            @Override
            public String getPeerHost() { return hostAddress; }
            @Override
            public int getPeerPort() { return -1; }
            @Override
            public int getPacketBufferSize() { return 0; }
            @Override
            public int getApplicationBufferSize() { return 0; }
        };

        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(hostAddress, certSession)) {
            LimeLog.warning("Hostname verification failed for " + hostAddress);
            return false;
        }

        return true;
    }

    private static X509TrustManager getDefaultTrustManager() {
        try {
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init((KeyStore) null);

            for (TrustManager tm : tmf.getTrustManagers()) {
                if (tm instanceof X509TrustManager) {
                    return (X509TrustManager) tm;
                }
            }
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        } catch (KeyStoreException e) {
            throw new RuntimeException(e);
        }

        throw new IllegalStateException("No X509 trust manager found");
    }

    private static boolean certMatchesPinnedSpki(Certificate peerCert, X509Certificate pinnedCert) {
        if (!(peerCert instanceof X509Certificate) || pinnedCert == null) {
            return false;
        }
        if (peerCert.equals(pinnedCert)) {
            return true;
        }

        PublicKey peerKey = peerCert.getPublicKey();
        PublicKey pinnedKey = pinnedCert.getPublicKey();
        if (peerKey == null || pinnedKey == null) {
            return false;
        }

        byte[] peerSpki = peerKey.getEncoded();
        byte[] pinnedSpki = pinnedKey.getEncoded();
        if (peerSpki == null || pinnedSpki == null || !MessageDigest.isEqual(peerSpki, pinnedSpki)) {
            return false;
        }

        // Only allow SPKI fallback when the peer certificate is self-signed by that key
        X509Certificate peerX509 = (X509Certificate) peerCert;
        if (!peerX509.getSubjectX500Principal().equals(peerX509.getIssuerX500Principal())) {
            return false;
        }

        try {
            peerX509.verify(peerKey);
            return true;
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    private void initializeHttpState(final LimelightCryptoProvider cryptoProvider) {
        keyManager = new X509KeyManager() {
            public String chooseClientAlias(String[] keyTypes,
                    Principal[] issuers, Socket socket) { return "Limelight-RSA"; }
            public String chooseServerAlias(String keyType, Principal[] issuers,
                    Socket socket) { return null; }
            public X509Certificate[] getCertificateChain(String alias) {
                return new X509Certificate[] {cryptoProvider.getClientCertificate()};
            }
            public String[] getClientAliases(String keyType, Principal[] issuers) { return null; }
            public PrivateKey getPrivateKey(String alias) {
                return cryptoProvider.getClientPrivateKey();
            }
            public String[] getServerAliases(String keyType, Principal[] issuers) { return null; }
        };

        defaultTrustManager = getDefaultTrustManager();
        trustManager = new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
            public void checkClientTrusted(X509Certificate[] certs, String authType) {
                throw new IllegalStateException("Should never be called");
            }
            public void checkServerTrusted(X509Certificate[] certs, String authType) throws CertificateException {
                try {
                    // Try the default trust manager first to allow pairing with certificates
                    // that chain up to a trusted root CA. This will raise CertificateException
                    // if the certificate is not trusted (expected for GFE's self-signed certs).
                    defaultTrustManager.checkServerTrusted(certs, authType);
                } catch (CertificateException e) {
                    // Check the server certificate/SPKI if we've paired to this host
                    if (certs.length == 1 && NvHTTP.this.serverCert != null) {
                        if (!certMatchesPinnedSpki(certs[0], NvHTTP.this.serverCert)) {
                            throw new CertificateException("Certificate mismatch");
                        }
                    }
                    else {
                        // The cert chain doesn't look like a self-signed cert or we don't have
                        // a certificate pinned, so re-throw the original validation error.
                        throw e;
                    }
                }
            }
        };

        HostnameVerifier hv = new HostnameVerifier() {
            public boolean verify(String hostname, SSLSession session) {
                try {
                    Certificate[] certificates = session.getPeerCertificates();
                    if (certificates.length == 1 && certMatchesPinnedSpki(certificates[0], NvHTTP.this.serverCert)) {
                        // Allow any hostname if it matches our pinned cert or SPKI
                        return true;
                    }
                } catch (SSLPeerUnverifiedException e) {
                    e.printStackTrace();
                }

                // Fall back to default HostnameVerifier for validating CA-issued certs
                return HttpsURLConnection.getDefaultHostnameVerifier().verify(hostname, session);
            }
        };

        httpClientLongConnectTimeout = new OkHttpClient.Builder()
                .connectionPool(new ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
                .hostnameVerifier(hv)
                .readTimeout(READ_TIMEOUT, TimeUnit.MILLISECONDS)
                .connectTimeout(LONG_CONNECTION_TIMEOUT, TimeUnit.MILLISECONDS)
                .callTimeout(LONG_CONNECTION_TIMEOUT + READ_TIMEOUT, TimeUnit.MILLISECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .proxy(Proxy.NO_PROXY)
                .fastFallback(false)
                .build();

        httpClientShortConnectTimeout = httpClientLongConnectTimeout.newBuilder()
                .connectTimeout(SHORT_CONNECTION_TIMEOUT, TimeUnit.MILLISECONDS)
                .callTimeout(SHORT_CONNECTION_TIMEOUT + READ_TIMEOUT, TimeUnit.MILLISECONDS)
                .build();

        httpClientLongConnectNoReadTimeout = httpClientLongConnectTimeout.newBuilder()
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .build();
    }

    public HttpUrl getHttpsUrl(boolean likelyOnline) throws IOException {
        if (httpsPort == 0) {
            // Fetch the HTTPS port if we don't have it already
            try {
                httpsPort = getHttpsPort(openHttpConnectionToString(likelyOnline ? httpClientLongConnectTimeout : httpClientShortConnectTimeout,
                        baseUrlHttp, "serverinfo"));
            } catch (XmlPullParserException e) {
                throw new IOException(e);
            }
        }

        return new HttpUrl.Builder().scheme("https").host(baseUrlHttp.host()).port(httpsPort).build();
    }
    
    public NvHTTP(ComputerDetails.AddressTuple address, int httpsPort, String uniqueId, X509Certificate serverCert, LimelightCryptoProvider cryptoProvider) throws IOException {
        this(address, httpsPort, uniqueId, serverCert, cryptoProvider, false);
    }

    public NvHTTP(ComputerDetails.AddressTuple address, int httpsPort, String uniqueId, X509Certificate serverCert, LimelightCryptoProvider cryptoProvider, boolean preferHttps) throws IOException {
        // Use the same UID for all Moonlight clients so we can quit games
        // started by other Moonlight clients.
        this.uniqueId = "0123456789ABCDEF";

        this.address = address;
        this.serverCert = serverCert;
        this.preferHttps = preferHttps;

        initializeHttpState(cryptoProvider);

        this.httpsPort = httpsPort;

        try {
            // If this is an IPv4-mapped IPv6 address, OkHTTP will choke on it if it's
            // in IPv6 form, because InetAddress.getByName() will return an Inet4Address
            // for what OkHTTP thinks is an IPv6 address. Normalize it into IPv4 form
            // to avoid triggering this bug.
            String addressString = address.address;
            if (addressString.contains(":") && addressString.contains(".")) {
                InetAddress addr = InetAddress.getByName(addressString);
                if (addr instanceof Inet4Address) {
                    addressString = ((Inet4Address)addr).getHostAddress();
                }
            }

            this.baseUrlHttp = new HttpUrl.Builder()
                    .scheme("http")
                    .host(addressString)
                    .port(address.port)
                    .build();
        } catch (IllegalArgumentException e) {
            // Encapsulate IllegalArgumentException into IOException for callers to handle more easily
            throw new IOException(e);
        }

        this.pm = new PairingManager(this, cryptoProvider);
    }

    private static XmlPullParser createXmlPullParser() throws XmlPullParserException {
        XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setValidating(false);
        XmlPullParser xpp = factory.newPullParser();
        if (xpp.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) {
            xpp.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        }
        return xpp;
    }

    static String getXmlString(Reader r, String tagname, boolean throwIfMissing) throws XmlPullParserException, IOException {
        XmlPullParser xpp = createXmlPullParser();
        Stack<String> currentTag = new Stack<>();
        boolean sawRoot = false;
        boolean rootTerminated = false;
        String result = null;
        boolean found = false;
        int capturingDepth = -1;
        StringBuilder tagText = null;

        try {
            xpp.setInput(r);
            int eventType = xpp.getEventType();

            while (eventType != XmlPullParser.END_DOCUMENT) {
                switch (eventType) {
                case (XmlPullParser.START_TAG): {
                    String name = xpp.getName();
                    if (currentTag.size() >= MAX_XML_DEPTH) {
                        throw new XmlPullParserException("Malformed XML: Maximum nesting depth exceeded");
                    }
                    if (currentTag.isEmpty()) {
                        if (sawRoot || !"root".equals(name)) {
                            throw new XmlPullParserException("Malformed XML: Unexpected root element: " + name);
                        }
                        verifyResponseStatus(xpp);
                        sawRoot = true;
                    }
                    currentTag.push(name);
                    if (!found && capturingDepth == -1 && name.equals(tagname)) {
                        capturingDepth = currentTag.size();
                        tagText = new StringBuilder();
                    }
                    break;
                }
                case (XmlPullParser.END_TAG): {
                    if (capturingDepth == currentTag.size()) {
                        if (tagText.length() > 0) {
                            result = tagText.toString();
                            found = true;
                        }
                        capturingDepth = -1;
                        tagText = null;
                    }
                    String popped = currentTag.pop();
                    if (currentTag.isEmpty() && "root".equals(popped)) {
                        rootTerminated = true;
                    }
                    break;
                }
                case (XmlPullParser.TEXT):
                    if (capturingDepth == currentTag.size()) {
                        tagText.append(xpp.getText());
                    }
                    break;
                }
                eventType = xpp.next();
            }
        } catch (RuntimeException e) {
            throw new XmlPullParserException("Malformed XML: " + e.getMessage(), xpp, e);
        }

        if (!rootTerminated) {
            throw new XmlPullParserException("Malformed XML: Root tag was not terminated");
        }

        if (found) {
            return result;
        }

        if (throwIfMissing) {
            // We throw an XmlPullParserException here for ease of handling in all the various callers.
            // We could also throw an IOException, but some callers expect those in cases where the
            // host may not be reachable. We want to distinguish unreachable hosts vs. hosts that
            // are returning garbage XML to us, so we use XmlPullParserException instead.
            throw new XmlPullParserException("Missing mandatory field in host response: "+tagname);
        }

        return null;
    }

    static String getXmlString(String str, String tagname, boolean throwIfMissing) throws XmlPullParserException, IOException {
        return getXmlString(new StringReader(str), tagname, throwIfMissing);
    }
    
    private static void verifyResponseStatus(XmlPullParser xpp) throws HostHttpResponseException, XmlPullParserException {
        // We use Long.parseLong() because in rare cases GFE can send back a status code of
        // 0xFFFFFFFF, which will cause Integer.parseInt() to throw a NumberFormatException due
        // to exceeding Integer.MAX_VALUE. We'll get the desired error code of -1 by just casting
        // the resulting long into an int.
        String statusCodeStr = xpp.getAttributeValue(XmlPullParser.NO_NAMESPACE, "status_code");
        if (statusCodeStr == null) {
            throw new XmlPullParserException("Missing status_code attribute in root element");
        }

        int statusCode;
        try {
            statusCode = (int) Long.parseLong(statusCodeStr);
        } catch (NumberFormatException e) {
            throw new XmlPullParserException("Malformed status_code attribute: " + statusCodeStr);
        }

        if (statusCode != 200) {
            String statusMsg = xpp.getAttributeValue(XmlPullParser.NO_NAMESPACE, "status_message");
            if (statusCode == -1 && "Invalid".equals(statusMsg)) {
                // Special case handling an audio capture error which GFE doesn't
                // provide any useful status message for.
                statusCode = 418;
                statusMsg = "Missing audio capture device. Reinstall GeForce Experience.";
            }
            throw new HostHttpResponseException(statusCode, statusMsg);
        }
    }
    
    private ServerInfoResponse getServerInfoResponse(boolean likelyOnline) throws IOException, XmlPullParserException {
        String resp;

        // If we believe the PC is online, give it a little extra time to respond
        OkHttpClient client = likelyOnline ? httpClientLongConnectTimeout : httpClientShortConnectTimeout;
        
        //
        // TODO: Shield Hub uses HTTP for this and is able to get an accurate PairStatus with HTTP.
        // For some reason, we always see PairStatus is 0 over HTTP and only 1 over HTTPS. It looks
        // like there are extra request headers required to make this stuff work over HTTP.
        //

        // When we have a CA-trusted host or a pinned cert, use HTTPS to fetch serverinfo
        if (preferHttps || serverCert != null) {
            try {
                resp = openHttpConnectionToString(client, getHttpsUrl(likelyOnline), "serverinfo");

                // This will throw an exception if the request came back with a failure status.
                // We want this because it will throw us into the HTTP case if the client is unpaired.
                getServerVersion(resp);
            }
            catch (HostHttpResponseException e) {
                if (e.getErrorCode() == 401) {
                    // Client is not paired (TLS succeeded, HTTP returned 401), fallback to HTTP
                    return new ServerInfoResponse(openHttpConnectionToString(client, baseUrlHttp, "serverinfo"), false);
                }

                // If it's not an auth error, throw it
                throw e;
            }

            return new ServerInfoResponse(resp, true);
        }
        else {
            // No pinned cert and not CA-trusted, so use HTTP
            resp = openHttpConnectionToString(client, baseUrlHttp, "serverinfo");
            if (httpsPort == 0) {
                httpsPort = getHttpsPort(resp);
            }
            return new ServerInfoResponse(resp, false);
        }
    }

    public String getServerInfo(boolean likelyOnline) throws IOException, XmlPullParserException {
        return getServerInfoResponse(likelyOnline).xml;
    }

    private static final Pattern IPV4_LITERAL_PATTERN = Pattern.compile(
            "((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)");

    static String parseHostIpLiteral(String ipStr) {
        if (ipStr == null || ipStr.isEmpty() || ipStr.indexOf('%') != -1 ||
                ipStr.indexOf('[') != -1 || ipStr.indexOf(']') != -1) {
            return null;
        }

        // Validate syntax as a numeric IP literal before calling InetAddress.getByName()
        // so host-supplied strings can never trigger DNS resolution.
        String canonicalHost;
        if (ipStr.indexOf(':') != -1) {
            try {
                canonicalHost = new HttpUrl.Builder()
                        .scheme("http")
                        .host(ipStr)
                        .build()
                        .host();
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        else if (IPV4_LITERAL_PATTERN.matcher(ipStr).matches()) {
            canonicalHost = ipStr;
        }
        else {
            return null;
        }

        InetAddress addr;
        try {
            addr = InetAddress.getByName(canonicalHost);
        } catch (UnknownHostException e) {
            return null;
        }

        if (addr.isLoopbackAddress() || addr.isMulticastAddress() || addr.isAnyLocalAddress()) {
            return null;
        }

        if (addr instanceof Inet4Address) {
            byte[] v4Bytes = addr.getAddress();
            if (v4Bytes[0] == (byte) 0xFF && v4Bytes[1] == (byte) 0xFF &&
                    v4Bytes[2] == (byte) 0xFF && v4Bytes[3] == (byte) 0xFF) {
                return null;
            }
        }
        else if (!(addr instanceof Inet6Address) || ((Inet6Address) addr).getScopeId() != 0) {
            return null;
        }

        return addr.getHostAddress();
    }

    private static ComputerDetails.AddressTuple makeTuple(String address, int port) {
        if (address == null) {
            return null;
        }

        return new ComputerDetails.AddressTuple(address, port);
    }

    public ComputerDetails getComputerDetails(String serverInfo) throws IOException, XmlPullParserException {
        ComputerDetails details = new ComputerDetails();

        // Validate mandatory appversion field is present
        getServerVersion(serverInfo);

        details.name = getXmlString(serverInfo, "hostname", false);
        if (details.name == null || details.name.trim().isEmpty()) {
            details.name = "UNKNOWN";
        }

        // Legacy uniqueid is only used for migrating pre-existing hosts
        details.legacyUniqueId = getXmlString(serverInfo, "uniqueid", false);

        details.httpsPort = getHttpsPort(serverInfo);
        this.httpsPort = details.httpsPort;
        details.serverCert = this.serverCert;

        details.macAddress = getXmlString(serverInfo, "mac", false);

        // FIXME: Do we want to use the current port?
        String localIp = getXmlString(serverInfo, "LocalIP", false);
        String parsedLocalIp = parseHostIpLiteral(localIp);
        if (parsedLocalIp != null) {
            details.localAddress = makeTuple(parsedLocalIp, baseUrlHttp.port());
        }
        else if (localIp != null && !localIp.isEmpty() && !localIp.startsWith("127.")) {
            LimeLog.warning("Ignoring invalid LocalIP from serverinfo: " + localIp);
        }

        // This is missing on recent GFE versions, but it's present on Sunshine
        details.externalPort = getExternalPort(serverInfo);
        String externalIp = getXmlString(serverInfo, "ExternalIP", false);
        String parsedExternalIp = parseHostIpLiteral(externalIp);
        if (parsedExternalIp != null) {
            details.remoteAddress = makeTuple(parsedExternalIp, details.externalPort);
        }
        else if (externalIp != null && !externalIp.isEmpty()) {
            LimeLog.warning("Ignoring invalid ExternalIP from serverinfo: " + externalIp);
        }

        details.pairState = getPairState(serverInfo);
        details.runningGameId = getCurrentGame(serverInfo);

        // The MJOLNIR codename was used by GFE but never by any third-party server
        details.nvidiaServer = getXmlString(serverInfo, "state", true).contains("MJOLNIR");

        // We could reach it so it's online
        details.state = ComputerDetails.State.ONLINE;

        return details;
    }
    
    public ComputerDetails getComputerDetails(boolean likelyOnline) throws IOException, XmlPullParserException {
        ServerInfoResponse resp = getServerInfoResponse(likelyOnline);
        ComputerDetails details = getComputerDetails(resp.xml);
        if (!resp.overHttps) {
            details.pairState = PairState.NOT_PAIRED;
        }
        return details;
    }

    // This hack is Android-specific but we do it on all platforms
    // because it doesn't really matter
    private OkHttpClient performAndroidTlsHack(OkHttpClient client) {
        // Doing this each time we create a socket is required
        // to avoid the SSLv3 fallback that causes connection failures
        try {
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(new KeyManager[] { keyManager }, new TrustManager[] { trustManager }, new SecureRandom());
            return client.newBuilder().sslSocketFactory(sc.getSocketFactory(), trustManager).build();
        } catch (NoSuchAlgorithmException | KeyManagementException e) {
            throw new RuntimeException(e);
        }
    }

    private HttpUrl.Builder createUrlBuilder(HttpUrl baseUrl, String path) {
        return baseUrl.newBuilder()
                .addPathSegment(path)
                .addQueryParameter("uniqueid", uniqueId)
                .addQueryParameter("uuid", UUID.randomUUID().toString());
    }

    private static byte[] readResponseBodyBytes(ResponseBody body, int maxBytes) throws IOException {
        long contentLength = body.contentLength();
        if (contentLength > maxBytes) {
            throw new IOException("HTTP response body too large: " + contentLength);
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream(
                contentLength > 0 ? (int) Math.min(contentLength, 64 * 1024) : 4096);
        byte[] buffer = new byte[8192];
        int total = 0;
        try (InputStream in = body.byteStream()) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("HTTP response body exceeded maximum size");
                }
                out.write(buffer, 0, read);
            }
        }
        return out.toByteArray();
    }

    private static String readResponseBodyString(ResponseBody body, int maxBytes) throws IOException {
        byte[] bytes = readResponseBodyBytes(body, maxBytes);
        try (ResponseBody boundedBody = ResponseBody.create(bytes, body.contentType())) {
            return boundedBody.string();
        }
    }

    // Read timeout should be enabled for any HTTP query that requires no outside action
    // on the GFE server. Examples of queries that DO require outside action are launch, resume, and quit.
    // The initial pair query does require outside action (user entering a PIN) but subsequent pairing
    // queries do not.
    private ResponseBody openHttpConnection(OkHttpClient client, HttpUrl baseUrl, String path) throws IOException {
        return openHttpConnection(client, createUrlBuilder(baseUrl, path).build(), (byte[]) null, null);
    }

    private ResponseBody openHttpConnection(OkHttpClient client, HttpUrl completeUrl, byte[] postBody, String contentType) throws IOException {
        Request.Builder requestBuilder = new Request.Builder().url(completeUrl);
        if (postBody != null) {
            MediaType mediaType = (contentType != null && !contentType.isEmpty()) ? MediaType.parse(contentType) : null;
            requestBuilder.post(RequestBody.create(postBody, mediaType));
        }
        else {
            requestBuilder.get();
        }
        Request request = requestBuilder.build();
        Response response = performAndroidTlsHack(client).newCall(request).execute();

        ResponseBody body = response.body();
        
        if (response.isSuccessful()) {
            // If a self-signed server renewed its certificate using the same keypair,
            // update serverCert so callers (such as ComputerManagerService) persist the new cert.
            if (this.serverCert != null && completeUrl.isHttps()) {
                Handshake handshake = response.handshake();
                if (handshake != null) {
                    List<Certificate> peerCerts = handshake.peerCertificates();
                    if (peerCerts.size() == 1 && peerCerts.get(0) instanceof X509Certificate) {
                        X509Certificate peerCert = (X509Certificate) peerCerts.get(0);
                        if (!peerCert.equals(this.serverCert) && certMatchesPinnedSpki(peerCert, this.serverCert)) {
                            LimeLog.info("Updating pinned server certificate after same-key renewal for " + address);
                            this.serverCert = peerCert;
                        }
                    }
                }
            }
            return body;
        }
        
        // Unsuccessful, so close the response body
        if (body != null) {
            body.close();
        }
        
        if (response.code() == 404) {
            throw new FileNotFoundException(completeUrl.toString());
        }
        else {
            throw new HostHttpResponseException(response.code(), response.message());
        }
    }

    byte[] openHttpConnectionToByteArray(boolean useHttps, String path, String query, byte[] postBody, String contentType, long timeoutMs) throws IOException {
        HttpUrl baseUrl = useHttps ? getHttpsUrl(true) : baseUrlHttp;
        HttpUrl completeUrl;
        try {
            HttpUrl.Builder urlBuilder = baseUrl.newBuilder();
            if (path != null && !path.isEmpty()) {
                urlBuilder.encodedPath(path.startsWith("/") ? path : "/" + path);
            }
            if (query != null && !query.isEmpty()) {
                urlBuilder.encodedQuery(query);
            }
            completeUrl = urlBuilder.build();
        } catch (IllegalArgumentException e) {
            throw new IOException(e);
        }

        OkHttpClient client = (timeoutMs == 0)
                ? httpClientLongConnectNoReadTimeout
                : httpClientLongConnectTimeout.newBuilder()
                        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                        .callTimeout(LONG_CONNECTION_TIMEOUT + timeoutMs, TimeUnit.MILLISECONDS)
                        .build();

        boolean isServerInfo = "/serverinfo".equals(path) || "serverinfo".equals(path);
        try (ResponseBody resp = openHttpConnection(client, completeUrl, postBody, contentType)) {
            byte[] respBytes = readResponseBodyBytes(resp, isServerInfo ? MAX_SERVERINFO_RESPONSE_BYTES : MAX_HTTP_RESPONSE_BYTES);

            if (verbose && !isServerInfo) {
                LimeLog.info(completeUrl + " -> " + new String(respBytes, StandardCharsets.UTF_8));
            }

            return respBytes;
        } catch (IOException e) {
            if (verbose && !isServerInfo) {
                LimeLog.warning(completeUrl + " -> " + e.getMessage());
                e.printStackTrace();
            }

            throw e;
        }
    }

    private String openHttpConnectionToString(OkHttpClient client, HttpUrl baseUrl, String path) throws IOException {
        return openHttpConnectionToString(client, createUrlBuilder(baseUrl, path).build());
    }

    private String openHttpConnectionToString(OkHttpClient client, HttpUrl completeUrl) throws IOException {
        boolean isServerInfo = "/serverinfo".equals(completeUrl.encodedPath());
        try (ResponseBody resp = openHttpConnection(client, completeUrl, (byte[]) null, null)) {
            String respString = readResponseBodyString(resp, isServerInfo ? MAX_SERVERINFO_RESPONSE_BYTES : MAX_HTTP_RESPONSE_BYTES);

            if (verbose && !isServerInfo) {
                LimeLog.info(completeUrl + " -> " + respString);
            }

            return respString;
        } catch (IOException e) {
            if (verbose && !isServerInfo) {
                LimeLog.warning(completeUrl + " -> " + e.getMessage());
                e.printStackTrace();
            }

            throw e;
        }
    }

    public String getServerVersion(String serverInfo) throws XmlPullParserException, IOException {
        // appversion is present in all supported GFE versions
        return getXmlString(serverInfo, "appversion", true);
    }

    public PairingManager.PairState getPairState() throws IOException, XmlPullParserException {
        ServerInfoResponse resp = getServerInfoResponse(true);
        PairState pairState = getPairState(resp.xml);
        return resp.overHttps ? pairState : PairState.NOT_PAIRED;
    }

    public PairingManager.PairState getPairState(String serverInfo) throws IOException, XmlPullParserException {
        String pairStatus = NvHTTP.getXmlString(serverInfo, "PairStatus", true);
        if ("1".equals(pairStatus)) {
            return PairState.PAIRED;
        }
        else if ("0".equals(pairStatus)) {
            return PairState.NOT_PAIRED;
        }
        else {
            throw new XmlPullParserException("Malformed PairStatus field: " + pairStatus);
        }
    }
    
    public long getMaxLumaPixelsH264(String serverInfo) throws XmlPullParserException, IOException {
        // MaxLumaPixelsH264 wasn't present on old GFE versions
        String str = getXmlString(serverInfo, "MaxLumaPixelsH264", false);
        if (str != null) {
            try {
                return Long.parseLong(str);
            } catch (NumberFormatException e) {
                throw new XmlPullParserException("Malformed MaxLumaPixelsH264 field: " + str);
            }
        } else {
            return 0;
        }
    }
    
    public long getMaxLumaPixelsHEVC(String serverInfo) throws XmlPullParserException, IOException {
        // MaxLumaPixelsHEVC wasn't present on old GFE versions
        String str = getXmlString(serverInfo, "MaxLumaPixelsHEVC", false);
        if (str != null) {
            try {
                return Long.parseLong(str);
            } catch (NumberFormatException e) {
                throw new XmlPullParserException("Malformed MaxLumaPixelsHEVC field: " + str);
            }
        } else {
            return 0;
        }
    }

    // Possible meaning of bits
    // Bit 0: H.264 Baseline
    // Bit 1: H.264 High
    // ----
    // Bit 8: HEVC Main
    // Bit 9: HEVC Main10
    // Bit 10: HEVC Main10 4:4:4
    // Bit 11: ???
    public long getServerCodecModeSupport(String serverInfo) throws XmlPullParserException, IOException {
        // ServerCodecModeSupport wasn't present on old GFE versions
        String str = getXmlString(serverInfo, "ServerCodecModeSupport", false);
        if (str != null) {
            try {
                return Long.parseLong(str);
            } catch (NumberFormatException e) {
                throw new XmlPullParserException("Malformed ServerCodecModeSupport field: " + str);
            }
        } else {
            return 0;
        }
    }
    
    public String getGpuType(String serverInfo) throws XmlPullParserException, IOException {
        // ServerCodecModeSupport wasn't present on old GFE versions
        return getXmlString(serverInfo, "gputype", false);
    }

    public String getGfeVersion(String serverInfo) throws XmlPullParserException, IOException {
        // ServerCodecModeSupport wasn't present on old GFE versions
        return getXmlString(serverInfo, "GfeVersion", false);
    }
    
    public boolean supports4K(String serverInfo) throws XmlPullParserException, IOException {
        // Only allow 4K on GFE 3.x. GfeVersion wasn't present on very old versions of GFE.
        String gfeVersionStr = getXmlString(serverInfo, "GfeVersion", false);
        if (gfeVersionStr == null || gfeVersionStr.startsWith("2.")) {
            return false;
        }

        return true;
    }

    public int getCurrentGame(String serverInfo) throws IOException, XmlPullParserException {
        // GFE 2.8 started keeping currentgame set to the last game played. As a result, it no longer
        // has the semantics that its name would indicate. To contain the effects of this change as much
        // as possible, we'll force the current game to zero if the server isn't in a streaming session.
        if (getXmlString(serverInfo, "state", true).endsWith("_SERVER_BUSY")) {
            String currentGameStr = getXmlString(serverInfo, "currentgame", true);
            try {
                return Integer.parseInt(currentGameStr);
            } catch (NumberFormatException e) {
                throw new XmlPullParserException("Malformed currentgame field: " + currentGameStr);
            }
        }
        else {
            return 0;
        }
    }

    public int getHttpsPort(String serverInfo) throws XmlPullParserException, IOException {
        String httpsPortStr = getXmlString(serverInfo, "HttpsPort", false);
        if (httpsPortStr == null) {
            return DEFAULT_HTTPS_PORT;
        }
        int port;
        try {
            port = Integer.parseInt(httpsPortStr);
        } catch (NumberFormatException e) {
            throw new XmlPullParserException("Malformed HttpsPort field: " + httpsPortStr);
        }
        if (port < 1 || port > 65535) {
            throw new XmlPullParserException("Malformed HttpsPort field: " + httpsPortStr);
        }
        return port;
    }

    public int getExternalPort(String serverInfo) throws XmlPullParserException, IOException {
        // This is an extension which is not present in GFE. It is present for Sunshine to be able
        // to support dynamic HTTP WAN ports without requiring the user to manually enter the port.
        String externalPortStr = getXmlString(serverInfo, "ExternalPort", false);
        if (externalPortStr == null) {
            return baseUrlHttp.port();
        }
        int port;
        try {
            port = Integer.parseInt(externalPortStr);
        } catch (NumberFormatException e) {
            throw new XmlPullParserException("Malformed ExternalPort field: " + externalPortStr);
        }
        if (port < 1 || port > 65535) {
            throw new XmlPullParserException("Malformed ExternalPort field: " + externalPortStr);
        }
        return port;
    }

    /**
     * Get an app by ID
     * @param appId The ID of the app
     * @see #getAppByName(String) for alternative.
     * @return app details, or null if no app with that ID exists
     */
    public NvApp getAppById(int appId) throws IOException, XmlPullParserException {
        LinkedList<NvApp> appList = getAppList();
        for (NvApp appFromList : appList) {
            if (appFromList.getAppId() == appId) {
                return appFromList;
            }
        }
        return null;
    }

    /**
     * Get an app by name
     * NOTE: It is perfectly valid for multiple apps to have the same name,
     * this function will only return the first one it finds.
     * Consider using getAppById instead.
     * @param appName The name of the app
     * @see #getAppById(int) for alternative.
     * @return app details, or null if no app with that name exists
     */
    public NvApp getAppByName(String appName) throws IOException, XmlPullParserException {
        LinkedList<NvApp> appList = getAppList();
        for (NvApp appFromList : appList) {
            if (appFromList.getAppName().equalsIgnoreCase(appName)) {
                return appFromList;
            }
        }
        return null;
    }

    public PairingManager getPairingManager() {
        return pm;
    }
    
    public static LinkedList<NvApp> getAppListByReader(Reader r) throws XmlPullParserException, IOException {
        XmlPullParser xpp = createXmlPullParser();
        LinkedList<NvApp> appList = new LinkedList<>();
        Stack<String> currentTag = new Stack<>();
        boolean sawRoot = false;
        boolean rootTerminated = false;
        NvApp currentApp = null;
        int appDepth = -1;
        String currentFieldName = null;
        StringBuilder currentFieldText = null;

        try {
            xpp.setInput(r);
            int eventType = xpp.getEventType();

            while (eventType != XmlPullParser.END_DOCUMENT) {
                switch (eventType) {
                case (XmlPullParser.START_TAG): {
                    String name = xpp.getName();
                    if (currentTag.size() >= MAX_XML_DEPTH) {
                        throw new XmlPullParserException("Malformed XML: Maximum nesting depth exceeded");
                    }
                    if (currentTag.isEmpty()) {
                        if (sawRoot || !"root".equals(name)) {
                            throw new XmlPullParserException("Malformed XML: Unexpected root element: " + name);
                        }
                        verifyResponseStatus(xpp);
                        sawRoot = true;
                    }
                    currentTag.push(name);
                    if ("App".equals(name)) {
                        if (currentApp != null) {
                            throw new XmlPullParserException("Malformed XML: Nested App element");
                        }
                        currentApp = new NvApp();
                        appDepth = currentTag.size();
                        appList.addLast(currentApp);
                    }
                    else if (currentApp != null && currentTag.size() == appDepth + 1 &&
                            ("AppTitle".equals(name) || "ID".equals(name) || "IsHdrSupported".equals(name))) {
                        currentFieldName = name;
                        currentFieldText = new StringBuilder();
                    }
                    break;
                }
                case (XmlPullParser.END_TAG): {
                    if (currentFieldText != null && currentTag.size() == appDepth + 1) {
                        String value = currentFieldText.toString();
                        if ("AppTitle".equals(currentFieldName)) {
                            if (currentFieldText.length() > 0) {
                                currentApp.setAppName(value);
                            }
                        } else if ("ID".equals(currentFieldName)) {
                            try {
                                currentApp.setAppId(Integer.parseInt(value));
                            } catch (NumberFormatException e) {
                                throw new XmlPullParserException("Malformed app ID: " + value);
                            }
                        } else if ("IsHdrSupported".equals(currentFieldName)) {
                            if (currentFieldText.length() > 0) {
                                if ("1".equals(value)) {
                                    currentApp.setHdrSupported(true);
                                } else if ("0".equals(value)) {
                                    currentApp.setHdrSupported(false);
                                } else {
                                    throw new XmlPullParserException("Malformed IsHdrSupported value: " + value);
                                }
                            }
                        }
                        currentFieldName = null;
                        currentFieldText = null;
                    }
                    if (currentApp != null && currentTag.size() == appDepth) {
                        if (!currentApp.isInitialized()) {
                            throw new XmlPullParserException("Malformed XML: App missing ID");
                        }
                        if (currentApp.getAppName().trim().isEmpty()) {
                            throw new XmlPullParserException("Malformed XML: App missing AppTitle");
                        }
                        currentApp = null;
                        appDepth = -1;
                    }
                    String popped = currentTag.pop();
                    if (currentTag.isEmpty() && "root".equals(popped)) {
                        rootTerminated = true;
                    }
                    break;
                }
                case (XmlPullParser.TEXT):
                    if (currentFieldText != null && currentTag.size() == appDepth + 1) {
                        currentFieldText.append(xpp.getText());
                    }
                    break;
                }
                eventType = xpp.next();
            }
        } catch (RuntimeException e) {
            throw new XmlPullParserException("Malformed XML: " + e.getMessage(), xpp, e);
        }

        // Throw a malformed XML exception if we've not seen the root tag ended
        if (!rootTerminated) {
            throw new XmlPullParserException("Malformed XML: Root tag was not terminated");
        }

        return appList;
    }
    
    public String getAppListRaw() throws IOException {
        return openHttpConnectionToString(httpClientLongConnectTimeout, getHttpsUrl(true), "applist");
    }
    
    public LinkedList<NvApp> getAppList() throws HostHttpResponseException, IOException, XmlPullParserException {
        if (verbose) {
            // Use the raw function so the app list is printed
            return getAppListByReader(new StringReader(getAppListRaw()));
        }
        else {
            try (final ResponseBody resp = openHttpConnection(httpClientLongConnectTimeout, getHttpsUrl(true), "applist")) {
                return getAppListByReader(new StringReader(readResponseBodyString(resp, MAX_HTTP_RESPONSE_BYTES)));
            }
        }
    }

    public void unpair() throws IOException {
        openHttpConnectionToString(httpClientLongConnectTimeout, baseUrlHttp, "unpair");
    }
    
    public InputStream getBoxArt(NvApp app) throws IOException {
        HttpUrl url = createUrlBuilder(getHttpsUrl(true), "appasset")
                .addQueryParameter("appid", Integer.toString(app.getAppId()))
                .addQueryParameter("AssetType", "2")
                .addQueryParameter("AssetIdx", "0")
                .build();
        ResponseBody resp = openHttpConnection(httpClientLongConnectTimeout, url, (byte[]) null, null);
        return resp.byteStream();
    }
    
    public int getServerMajorVersion(String serverInfo) throws XmlPullParserException, IOException {
        return getServerAppVersionQuad(serverInfo)[0];
    }
    
    public int[] getServerAppVersionQuad(String serverInfo) throws XmlPullParserException, IOException {
        String serverVersion = getServerVersion(serverInfo);
        String[] serverVersionSplit = serverVersion.split("\\.");
        if (serverVersionSplit.length != 4) {
            throw new XmlPullParserException("Malformed server version field: " + serverVersion);
        }
        int[] ret = new int[serverVersionSplit.length];
        for (int i = 0; i < ret.length; i++) {
            try {
                ret[i] = Integer.parseInt(serverVersionSplit[i]);
            } catch (NumberFormatException e) {
                throw new XmlPullParserException("Malformed server version field: " + serverVersion);
            }
        }
        return ret;
    }

    final private static char[] hexArray = "0123456789ABCDEF".toCharArray();
    private static String bytesToHex(byte[] bytes) {
        char[] hexChars = new char[bytes.length * 2];
        for ( int j = 0; j < bytes.length; j++ ) {
            int v = bytes[j] & 0xFF;
            hexChars[j * 2] = hexArray[v >>> 4];
            hexChars[j * 2 + 1] = hexArray[v & 0x0F];
        }
        return new String(hexChars);
    }
    
    public boolean launchApp(ConnectionContext context, String verb, int appId, boolean enableHdr) throws IOException, XmlPullParserException {
        // Using an FPS value over 60 causes SOPS to default to 720p60,
        // so force it to 0 to ensure the correct resolution is set. We
        // used to use 60 here but that locked the frame rate to 60 FPS
        // on GFE 3.20.3.
        int fps = context.isNvidiaServerSoftware && context.streamConfig.getLaunchRefreshRate() > 60 ?
                0 : context.streamConfig.getLaunchRefreshRate();

        boolean enableSops = context.streamConfig.getSops();
        if (context.isNvidiaServerSoftware) {
            // Using an unsupported resolution (not 720p, 1080p, or 4K) causes
            // GFE to force SOPS to 720p60. This is fine for < 720p resolutions like
            // 360p or 480p, but it is not ideal for 1440p and other resolutions.
            // When we detect an unsupported resolution, disable SOPS unless it's under 720p.
            // FIXME: Detect support resolutions using the serverinfo response, not a hardcoded list
            if (context.negotiatedWidth * context.negotiatedHeight > 1280 * 720 &&
                    context.negotiatedWidth * context.negotiatedHeight != 1920 * 1080 &&
                    context.negotiatedWidth * context.negotiatedHeight != 3840 * 2160) {
                LimeLog.info("Disabling SOPS due to non-standard resolution: "+context.negotiatedWidth+"x"+context.negotiatedHeight);
                enableSops = false;
            }
        }

        HttpUrl.Builder launchUrlBuilder = createUrlBuilder(getHttpsUrl(true), verb)
                .addQueryParameter("appid", Integer.toString(appId))
                .addQueryParameter("mode", context.negotiatedWidth + "x" + context.negotiatedHeight + "x" + fps)
                .addQueryParameter("additionalStates", "1")
                .addQueryParameter("sops", enableSops ? "1" : "0")
                .addQueryParameter("rikey", bytesToHex(context.riKey.getEncoded()))
                .addQueryParameter("rikeyid", Integer.toString(context.riKeyId));
        if (enableHdr) {
            launchUrlBuilder
                    .addQueryParameter("hdrMode", "1")
                    .addQueryParameter("clientHdrCapVersion", "0")
                    .addQueryParameter("clientHdrCapSupportedFlagsInUint32", "0")
                    .addQueryParameter("clientHdrCapMetaDataId", "NV_STATIC_METADATA_TYPE_1")
                    .addQueryParameter("clientHdrCapDisplayData", "0x0x0x0x0x0x0x0x0x0x0");
        }
        launchUrlBuilder
                .addQueryParameter("localAudioPlayMode", context.streamConfig.getPlayLocalAudio() ? "1" : "0")
                .addQueryParameter("surroundAudioInfo", Integer.toString(context.streamConfig.getAudioConfiguration().getSurroundAudioInfo()))
                .addQueryParameter("remoteControllersBitmap", Integer.toString(context.streamConfig.getAttachedGamepadMask()))
                .addQueryParameter("gcmap", Integer.toString(context.streamConfig.getAttachedGamepadMask()))
                .addQueryParameter("gcpersist", context.streamConfig.getPersistGamepadsAfterDisconnect() ? "1" : "0");

        String extraQueryParams = MoonBridge.getLaunchUrlQueryParameters();
        if (extraQueryParams != null && !extraQueryParams.isEmpty()) {
            String baseQuery = launchUrlBuilder.build().encodedQuery();
            if (baseQuery != null && !baseQuery.isEmpty()) {
                launchUrlBuilder.encodedQuery(baseQuery + (extraQueryParams.startsWith("&") ? extraQueryParams : "&" + extraQueryParams));
            }
            else {
                launchUrlBuilder.encodedQuery(extraQueryParams.startsWith("&") ? extraQueryParams.substring(1) : extraQueryParams);
            }
        }

        String xmlStr = openHttpConnectionToString(httpClientLongConnectNoReadTimeout, launchUrlBuilder.build());
        if ((verb.equals("launch") && !getXmlString(xmlStr, "gamesession", true).equals("0") ||
                (verb.equals("resume") && !getXmlString(xmlStr, "resume", true).equals("0")))) {
            // sessionUrl0 will be missing for older GFE versions
            context.rtspSessionUrl = getXmlString(xmlStr, "sessionUrl0", false);
            return true;
        }
        else {
            return false;
        }
    }
    
    public boolean quitApp() throws IOException, XmlPullParserException {
        String xmlStr = openHttpConnectionToString(httpClientLongConnectNoReadTimeout, getHttpsUrl(true), "cancel");
        if (getXmlString(xmlStr, "cancel", true).equals("0")) {
            return false;
        }

        // Newer GFE versions will just return success even if quitting fails
        // if we're not the original requestor.
        if (getCurrentGame(getServerInfo(true)) != 0) {
            // Generate a synthetic GfeResponseException letting the caller know
            // that they can't kill someone else's stream.
            throw new HostHttpResponseException(599, "");
        }

        return true;
    }
}
