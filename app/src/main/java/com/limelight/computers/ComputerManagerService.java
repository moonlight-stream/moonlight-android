package com.limelight.computers;

import java.io.IOException;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import com.limelight.LimeLog;
import com.limelight.binding.PlatformBinding;
import com.limelight.discovery.DiscoveryService;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.LimelightCryptoProvider;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.nvstream.mdns.MdnsComputer;
import com.limelight.nvstream.mdns.MdnsDiscoveryListener;
import com.limelight.utils.CacheHelper;
import com.limelight.utils.NetHelper;
import com.limelight.utils.ServerHelper;

import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Base64;

import org.xmlpull.v1.XmlPullParserException;

public class ComputerManagerService extends Service {
    private static final int SERVERINFO_POLLING_PERIOD_MS = 1500;
    private static final int APPLIST_POLLING_PERIOD_MS = 30000;
    private static final int APPLIST_FAILED_POLLING_RETRY_MS = 2000;
    private static final int MDNS_QUERY_PERIOD_MS = 1000;
    private static final int OFFLINE_POLL_TRIES = 3;
    private static final int INITIAL_POLL_TRIES = 2;
    private static final int EMPTY_LIST_THRESHOLD = 3;
    private static final int POLL_DATA_TTL_MS = 30000;
    private static final int IDENTITY_POLL_TIMEOUT_MS = 2000;
    private static final int IDENTITY_ADD_TIMEOUT_MS = 5000;

    private static class VerifiedServerIdentity {
        final String serverId;
        final boolean valid;
        final int status;

        VerifiedServerIdentity(String serverId, boolean valid, int status) {
            this.serverId = serverId;
            this.valid = valid;
            this.status = status;
        }
    }

    private static String encodeCertToPem(X509Certificate cert) {
        if (cert == null) {
            return null;
        }
        try {
            String base64 = Base64.encodeToString(cert.getEncoded(), Base64.NO_WRAP);
            StringBuilder sb = new StringBuilder();
            sb.append("-----BEGIN CERTIFICATE-----\n");
            for (int i = 0; i < base64.length(); i += 64) {
                sb.append(base64, i, Math.min(i + 64, base64.length())).append('\n');
            }
            sb.append("-----END CERTIFICATE-----\n");
            return sb.toString();
        } catch (CertificateEncodingException e) {
            e.printStackTrace();
            return null;
        }
    }

    private static VerifiedServerIdentity fetchVerifiedServerIdentity(LimelightCryptoProvider cryptoProvider,
                                                                      ComputerDetails.AddressTuple address,
                                                                      int httpsPort,
                                                                      int timeoutMs) {
        byte[] pemCertBytes = cryptoProvider.getPemEncodedClientCertificate();
        byte[] pemKeyBytes = cryptoProvider.getPemEncodedClientPrivateKey();
        if (pemCertBytes == null || pemKeyBytes == null) {
            LimeLog.severe("Missing client certificate or private key for server identity verification");
            return new VerifiedServerIdentity(null, false, MoonBridge.LI_SID_FAILED);
        }

        MoonBridge.ServerIdentityResult id = MoonBridge.fetchServerIdentity(
                address.address,
                httpsPort,
                timeoutMs,
                new String(pemCertBytes, StandardCharsets.UTF_8),
                new String(pemKeyBytes, StandardCharsets.UTF_8));
        if (id == null) {
            return new VerifiedServerIdentity(null, false, MoonBridge.LI_SID_FAILED);
        }

        if (id.status == MoonBridge.LI_SID_OK && id.serverId != null && !id.serverId.isEmpty()) {
            return new VerifiedServerIdentity(id.serverId, true, id.status);
        }

        if (id.status == MoonBridge.LI_SID_VERIFY_TRUST &&
                id.serverId != null && !id.serverId.isEmpty() &&
                id.peerCertChainPem != null && !id.peerCertChainPem.isEmpty()) {
            if (NvHTTP.verifyCaCertChain(id.peerCertChainPem, address.address)) {
                return new VerifiedServerIdentity(id.serverId, true, id.status);
            }
        }

        return new VerifiedServerIdentity(null, false, id.status);
    }

    private static boolean legacyPairedCertMatchesIdentity(X509Certificate savedCert,
                                                           ComputerDetails.AddressTuple address,
                                                           int httpsPort,
                                                           String verifiedServerId) {
        if (savedCert == null) {
            return true;
        }

        String certPem = encodeCertToPem(savedCert);
        if (certPem == null) {
            return false;
        }

        MoonBridge.ServerIdentityResult legacyId = MoonBridge.computeServerIdentityFromCert(
                certPem, address.address, httpsPort);
        return legacyId != null &&
                (legacyId.status == MoonBridge.LI_SID_OK || legacyId.status == MoonBridge.LI_SID_VERIFY_TRUST) &&
                verifiedServerId.equals(legacyId.serverId);
    }

    private final ComputerManagerBinder binder = new ComputerManagerBinder();

    private ComputerDatabaseManager dbManager;
    private final AtomicInteger dbRefCount = new AtomicInteger(0);

    private IdentityManager idManager;
    private LimelightCryptoProvider cryptoProvider;
    private final LinkedList<PollingTuple> pollingTuples = new LinkedList<>();
    private ComputerManagerListener listener = null;
    private final AtomicInteger activePolls = new AtomicInteger(0);
    private boolean pollingActive = false;
    private final Lock defaultNetworkLock = new ReentrantLock();

    private ConnectivityManager.NetworkCallback networkCallback;

    private DiscoveryService.DiscoveryBinder discoveryBinder;
    private final ServiceConnection discoveryServiceConnection = new ServiceConnection() {
        public void onServiceConnected(ComponentName className, IBinder binder) {
            synchronized (discoveryServiceConnection) {
                DiscoveryService.DiscoveryBinder privateBinder = ((DiscoveryService.DiscoveryBinder)binder);

                // Set us as the event listener
                privateBinder.setListener(createDiscoveryListener());

                // Signal a possible waiter that we're all setup
                discoveryBinder = privateBinder;
                discoveryServiceConnection.notifyAll();
            }
        }

        public void onServiceDisconnected(ComponentName className) {
            discoveryBinder = null;
        }
    };

    // Returns true if the details object was modified
    private boolean runPoll(ComputerDetails details, int offlineCount) throws InterruptedException {
        if (!getLocalDatabaseReference()) {
            return false;
        }

        final int pollTriesBeforeOffline = details.state == ComputerDetails.State.UNKNOWN ?
                INITIAL_POLL_TRIES : OFFLINE_POLL_TRIES;

        activePolls.incrementAndGet();

        // Poll the machine
        try {
            if (!pollComputer(details)) {
                if (offlineCount < pollTriesBeforeOffline) {
                    // Return without calling the listener
                    releaseLocalDatabaseReference();
                    return false;
                }

                details.state = ComputerDetails.State.OFFLINE;
            }
        } catch (InterruptedException e) {
            releaseLocalDatabaseReference();
            throw e;
        } finally {
            activePolls.decrementAndGet();
        }

        // If it's online, update our persistent state
        if (details.state == ComputerDetails.State.ONLINE) {
            ComputerDetails existingComputer = dbManager.getComputerByUUID(details.uuid);

            // Check if it's in the database because it could have been
            // removed after this was issued
            if (existingComputer == null) {
                // It's gone
                releaseLocalDatabaseReference();
                return false;
            }

            // Combine the existing DB entry with the newly polled data so we don't
            // overwrite persisted fields that weren't present in this poll.
            existingComputer.update(details);
            dbManager.updateComputer(existingComputer);
        }

        if (listener != null) {
            listener.notifyComputerUpdated(details);
        }

        releaseLocalDatabaseReference();
        return true;
    }

    private Thread createPollingThread(final PollingTuple tuple) {
        Thread t = new Thread() {
            @Override
            public void run() {

                int offlineCount = 0;
                while (!isInterrupted() && pollingActive && tuple.thread == this) {
                    try {
                        // Only allow one request to the machine at a time
                        synchronized (tuple.networkLock) {
                            // Check if this poll has modified the details
                            if (!runPoll(tuple.computer, offlineCount)) {
                                LimeLog.warning(tuple.computer.name + " is offline (try " + offlineCount + ")");
                                offlineCount++;
                            } else {
                                tuple.lastSuccessfulPollMs = SystemClock.elapsedRealtime();
                                offlineCount = 0;
                            }
                        }

                        // Wait until the next polling interval
                        Thread.sleep(SERVERINFO_POLLING_PERIOD_MS);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
            }
        };
        t.setName("Polling thread for " + tuple.computer.name);
        return t;
    }

    public class ComputerManagerBinder extends Binder {
        public void startPolling(ComputerManagerListener listener) {
            // Polling is active
            pollingActive = true;

            // Set the listener
            ComputerManagerService.this.listener = listener;

            // Start mDNS autodiscovery too
            discoveryBinder.startDiscovery(MDNS_QUERY_PERIOD_MS);

            synchronized (pollingTuples) {
                for (PollingTuple tuple : pollingTuples) {
                    // Enforce the poll data TTL
                    if (SystemClock.elapsedRealtime() - tuple.lastSuccessfulPollMs > POLL_DATA_TTL_MS) {
                        LimeLog.info("Timing out polled state for "+tuple.computer.name);
                        tuple.computer.state = ComputerDetails.State.UNKNOWN;
                    }

                    // Report this computer initially
                    listener.notifyComputerUpdated(tuple.computer);

                    // This polling thread might already be there
                    if (tuple.thread == null) {
                        tuple.thread = createPollingThread(tuple);
                        tuple.thread.start();
                    }
                }
            }
        }

        public void waitForReady() {
            synchronized (discoveryServiceConnection) {
                try {
                    while (discoveryBinder == null) {
                        // Wait for the bind notification
                        discoveryServiceConnection.wait(1000);
                    }
                } catch (InterruptedException e) {
                    e.printStackTrace();

                    // InterruptedException clears the thread's interrupt status. Since we can't
                    // handle that here, we will re-interrupt the thread to set the interrupt
                    // status back to true.
                    Thread.currentThread().interrupt();
                }
            }
        }

        public void waitForPollingStopped() {
            while (activePolls.get() != 0) {
                try {
                    Thread.sleep(250);
                } catch (InterruptedException e) {
                    e.printStackTrace();

                    // InterruptedException clears the thread's interrupt status. Since we can't
                    // handle that here, we will re-interrupt the thread to set the interrupt
                    // status back to true.
                    Thread.currentThread().interrupt();
                }
            }
        }

        public boolean addComputerBlocking(ComputerDetails fakeDetails) throws InterruptedException {
            return ComputerManagerService.this.addComputerBlocking(fakeDetails);
        }

        public void removeComputer(ComputerDetails computer) {
            ComputerManagerService.this.removeComputer(computer);
        }

        public void stopPolling() {
            // Just call the unbind handler to cleanup
            ComputerManagerService.this.onUnbind(null);
        }

        public ApplistPoller createAppListPoller(ComputerDetails computer) {
            return new ApplistPoller(computer);
        }

        public String getUniqueId() {
            return idManager.getUniqueId();
        }

        public ComputerDetails getComputer(String uuid) {
            if (uuid == null) {
                return null;
            }
            synchronized (pollingTuples) {
                for (PollingTuple tuple : pollingTuples) {
                    if (uuid.equalsIgnoreCase(tuple.computer.uuid) ||
                            (tuple.computer.serverId != null && uuid.equalsIgnoreCase(tuple.computer.serverId))) {
                        return tuple.computer;
                    }
                }
            }

            return null;
        }

        public void invalidateStateForComputer(String uuid) {
            if (uuid == null) {
                return;
            }
            PollingTuple targetTuple = null;
            synchronized (pollingTuples) {
                for (PollingTuple tuple : pollingTuples) {
                    if (uuid.equalsIgnoreCase(tuple.computer.uuid) ||
                            (tuple.computer.serverId != null && uuid.equalsIgnoreCase(tuple.computer.serverId))) {
                        targetTuple = tuple;
                        break;
                    }
                }
            }

            if (targetTuple != null) {
                // We need the network lock to prevent a concurrent poll
                // from wiping this change out
                synchronized (targetTuple.networkLock) {
                    targetTuple.computer.state = ComputerDetails.State.UNKNOWN;
                }
            }
        }
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (discoveryBinder != null) {
            // Stop mDNS autodiscovery
            discoveryBinder.stopDiscovery();
        }

        // Stop polling
        pollingActive = false;
        synchronized (pollingTuples) {
            for (PollingTuple tuple : pollingTuples) {
                if (tuple.thread != null) {
                    // Interrupt and remove the thread
                    tuple.thread.interrupt();
                    tuple.thread = null;
                }
            }
        }

        // Remove the listener
        listener = null;

        return false;
    }

    private void populateExternalAddress(ComputerDetails details) {
        boolean boundToNetwork = false;
        boolean activeNetworkIsVpn = NetHelper.isActiveNetworkVpn(this);
        ConnectivityManager connMgr = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);

        // Check if we're currently connected to a VPN which may send our
        // STUN request from an unexpected interface
        if (activeNetworkIsVpn) {
            // Acquire the default network lock since we could be changing global process state
            defaultNetworkLock.lock();

            // On Lollipop or later, we can bind our process to the underlying interface
            // to ensure our STUN request goes out on that interface or not at all (which is
            // preferable to getting a VPN endpoint address back).
            Network[] networks = connMgr.getAllNetworks();
            for (Network net : networks) {
                NetworkCapabilities netCaps = connMgr.getNetworkCapabilities(net);
                if (netCaps != null) {
                    if (!netCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                            !netCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        // This network looks like an underlying multicast-capable transport,
                        // so let's guess that it's probably where our mDNS response came from.
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            if (connMgr.bindProcessToNetwork(net)) {
                                boundToNetwork = true;
                                break;
                            }
                        } else if (ConnectivityManager.setProcessDefaultNetwork(net)) {
                            boundToNetwork = true;
                            break;
                        }
                    }
                }
            }
        }

        // Perform the STUN request if we're not on a VPN or if we bound to a network
        if (!activeNetworkIsVpn || boundToNetwork) {
            String stunResolvedAddress = NvConnection.findExternalAddressForMdns("stun.moonlight-stream.org", 3478);
            if (stunResolvedAddress != null) {
                // We don't know for sure what the external port is, so we will have to guess.
                // When we contact the PC (if we haven't already), it will update the port.
                details.remoteAddress = new ComputerDetails.AddressTuple(stunResolvedAddress, details.guessExternalPort());
            }
        }

        // Unbind from the network
        if (boundToNetwork) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                connMgr.bindProcessToNetwork(null);
            } else {
                ConnectivityManager.setProcessDefaultNetwork(null);
            }
        }

        // Unlock the network state
        if (activeNetworkIsVpn) {
            defaultNetworkLock.unlock();
        }
    }

    private MdnsDiscoveryListener createDiscoveryListener() {
        return new MdnsDiscoveryListener() {
            @Override
            public void notifyComputerAdded(MdnsComputer computer) {
                ComputerDetails details = new ComputerDetails();

                // Populate the computer template with mDNS info
                if (computer.getLocalAddress() != null) {
                    details.localAddress = new ComputerDetails.AddressTuple(computer.getLocalAddress().getHostAddress(), computer.getPort());

                    // Since we're on the same network, we can use STUN to find
                    // our WAN address, which is also very likely the WAN address
                    // of the PC. We can use this later to connect remotely.
                    if (computer.getLocalAddress() instanceof Inet4Address) {
                        populateExternalAddress(details);
                    }
                }
                if (computer.getIpv6Address() != null) {
                    details.ipv6Address = new ComputerDetails.AddressTuple(computer.getIpv6Address().getHostAddress(), computer.getPort());
                }

                try {
                    // Kick off a blocking serverinfo poll on this machine
                    if (!addComputerBlocking(details)) {
                        LimeLog.warning("Auto-discovered PC failed to respond: "+details);
                    }
                } catch (InterruptedException e) {
                    e.printStackTrace();

                    // InterruptedException clears the thread's interrupt status. Since we can't
                    // handle that here, we will re-interrupt the thread to set the interrupt
                    // status back to true.
                    Thread.currentThread().interrupt();
                }
            }

            @Override
            public void notifyDiscoveryFailure(Exception e) {
                LimeLog.severe("mDNS discovery failed");
                e.printStackTrace();
            }
        };
    }

    // Caller must hold synchronized (pollingTuples)
    private PollingTuple findTupleByServerIdLocked(String serverId) {
        if (serverId == null || serverId.isEmpty()) {
            return null;
        }

        for (PollingTuple tuple : pollingTuples) {
            if (serverId.equals(tuple.computer.serverId)) {
                return tuple;
            }
        }

        return null;
    }

    // Caller must hold synchronized (pollingTuples)
    private PollingTuple findMatchingLegacyTupleLocked(String legacyUniqueId,
                                                       ComputerDetails.AddressTuple address,
                                                       int httpsPort,
                                                       String verifiedServerId) {
        if (legacyUniqueId == null || legacyUniqueId.isEmpty()) {
            return null;
        }

        for (PollingTuple tuple : pollingTuples) {
            if (legacyUniqueId.equals(tuple.computer.uuid)) {
                if (tuple.computer.serverId != null && !tuple.computer.serverId.isEmpty()) {
                    return null;
                }
                if (!legacyPairedCertMatchesIdentity(tuple.computer.serverCert, address, httpsPort, verifiedServerId)) {
                    return null;
                }
                return tuple;
            }
        }

        return null;
    }

    private ComputerDetails addTuple(ComputerDetails details) {
        synchronized (pollingTuples) {
            for (PollingTuple tuple : pollingTuples) {
                // Check if this is the same computer
                if (tuple.computer.uuid.equals(details.uuid) ||
                        (details.serverId != null && !details.serverId.isEmpty() &&
                                details.serverId.equals(tuple.computer.serverId))) {
                    // Update the saved computer with potentially new details
                    tuple.computer.update(details);

                    // Start a polling thread if polling is active
                    if (pollingActive && tuple.thread == null) {
                        tuple.thread = createPollingThread(tuple);
                        tuple.thread.start();
                    }

                    // Found an entry so we're done
                    return tuple.computer;
                }
            }

            // If we got here, we didn't find an entry
            PollingTuple tuple = new PollingTuple(details, null);
            if (pollingActive) {
                tuple.thread = createPollingThread(tuple);
            }
            pollingTuples.add(tuple);
            if (tuple.thread != null) {
                tuple.thread.start();
            }
            return tuple.computer;
        }
    }

    public boolean addComputerBlocking(ComputerDetails fakeDetails) throws InterruptedException {
        // Perform initial HTTP serverinfo fetch and cryptographic TLS identity verification
        if (!pollComputer(fakeDetails)) {
            return false;
        }

        String verifiedServerId = fakeDetails.serverId;
        if (verifiedServerId == null || verifiedServerId.isEmpty()) {
            return false;
        }
        int verifiedHttpsPort = fakeDetails.httpsPort;

        boolean isCaTrusted = ComputerDetails.isCaTrustedServerId(verifiedServerId);
        boolean needsHttpsServerInfo = isCaTrusted;
        X509Certificate existingCert = null;

        // Check if we already know this host (or an unmigrated legacy entry for it)
        synchronized (pollingTuples) {
            PollingTuple existingTuple = findTupleByServerIdLocked(verifiedServerId);
            if (existingTuple == null) {
                existingTuple = findMatchingLegacyTupleLocked(
                        fakeDetails.legacyUniqueId,
                        fakeDetails.activeAddress,
                        verifiedHttpsPort,
                        verifiedServerId);
            }

            if (existingTuple != null) {
                if (isCaTrusted) {
                    needsHttpsServerInfo = true;
                    existingCert = null;
                }
                else if (existingTuple.computer.serverCert != null) {
                    needsHttpsServerInfo = true;
                    existingCert = existingTuple.computer.serverCert;
                }
            }
        }

        fakeDetails.serverCert = existingCert;

        // Fetch serverinfo again over HTTPS to verify pairing state (and confirm GameStream HTTPS endpoint for CA hosts)
        if (needsHttpsServerInfo) {
            try {
                NvHTTP http = new NvHTTP(fakeDetails.activeAddress, verifiedHttpsPort,
                        idManager.getUniqueId(), existingCert,
                        cryptoProvider, isCaTrusted);
                ComputerDetails httpsDetails = http.getComputerDetails(true);
                if (!Objects.equals(httpsDetails.legacyUniqueId, fakeDetails.legacyUniqueId)) {
                    LimeLog.warning("HTTPS serverinfo uniqueid mismatch: " + httpsDetails.legacyUniqueId +
                            " != " + fakeDetails.legacyUniqueId);
                    return false;
                }
                if (isCaTrusted && httpsDetails.httpsPort != verifiedHttpsPort) {
                    LimeLog.warning("HTTPS serverinfo reported unexpected HttpsPort " + httpsDetails.httpsPort +
                            " for CA-trusted host " + fakeDetails.activeAddress + " (expected " + verifiedHttpsPort + ")");
                    return false;
                }
                httpsDetails.activeAddress = fakeDetails.activeAddress;
                httpsDetails.serverId = verifiedServerId;
                fakeDetails.update(httpsDetails);
            } catch (IOException | XmlPullParserException e) {
                e.printStackTrace();
                return false;
            }
        }

        if (fakeDetails.state != ComputerDetails.State.ONLINE) {
            return false;
        }

        if (!getLocalDatabaseReference()) {
            return false;
        }

        ComputerDetails committedDetails;
        try {
            boolean likelyNewHost;
            synchronized (pollingTuples) {
                likelyNewHost = findTupleByServerIdLocked(verifiedServerId) == null &&
                        findMatchingLegacyTupleLocked(
                                fakeDetails.legacyUniqueId,
                                fakeDetails.activeAddress,
                                verifiedHttpsPort,
                                verifiedServerId) == null;
            }

            if (likelyNewHost && fakeDetails.remoteAddress == null) {
                try {
                    // If the active address is a site-local address (RFC 1918),
                    // then use STUN to populate the external address field if
                    // it's not set already.
                    InetAddress addr = InetAddress.getByName(fakeDetails.activeAddress.address);
                    if (addr.isSiteLocalAddress()) {
                        populateExternalAddress(fakeDetails);
                    }
                } catch (UnknownHostException ignored) {}
            }

            // Commit while maintaining global lock order (networkLock -> pollingTuples)
            // so we never mutate an existing tuple concurrently with its polling thread.
            while (true) {
                PollingTuple candidateTuple;
                synchronized (pollingTuples) {
                    candidateTuple = findTupleByServerIdLocked(verifiedServerId);
                    if (candidateTuple == null) {
                        candidateTuple = findMatchingLegacyTupleLocked(
                                fakeDetails.legacyUniqueId,
                                fakeDetails.activeAddress,
                                verifiedHttpsPort,
                                verifiedServerId);
                    }

                    if (candidateTuple == null) {
                        dbManager.updateComputer(fakeDetails);
                        committedDetails = addTuple(fakeDetails);
                        break;
                    }
                }

                X509Certificate certToVerify = null;
                synchronized (candidateTuple.networkLock) {
                    synchronized (pollingTuples) {
                        if (!pollingTuples.contains(candidateTuple)) {
                            // Tuple was removed while we were waiting for its network lock
                            continue;
                        }

                        boolean stillMatches = verifiedServerId.equals(candidateTuple.computer.serverId) ||
                                ((candidateTuple.computer.serverId == null || candidateTuple.computer.serverId.isEmpty()) &&
                                        fakeDetails.legacyUniqueId != null &&
                                        fakeDetails.legacyUniqueId.equals(candidateTuple.computer.uuid) &&
                                        legacyPairedCertMatchesIdentity(candidateTuple.computer.serverCert,
                                                fakeDetails.activeAddress, verifiedHttpsPort, verifiedServerId));
                        if (!stillMatches) {
                            // Legacy tuple migrated to another serverId or no longer matches
                            continue;
                        }

                        PollingTuple owner = findTupleByServerIdLocked(verifiedServerId);
                        if (owner != null && owner != candidateTuple) {
                            // Another tuple claimed this serverId in the meantime
                            continue;
                        }

                        if (!isCaTrusted && candidateTuple.computer.serverCert != null &&
                                !candidateTuple.computer.serverCert.equals(existingCert)) {
                            // Host acquired a pinned cert after our initial check; verify over HTTPS
                            // before merging so we don't overwrite pairState with HTTP-only state.
                            certToVerify = candidateTuple.computer.serverCert;
                        }
                        else {
                            candidateTuple.computer.update(fakeDetails);
                            dbManager.updateComputer(candidateTuple.computer);
                            if (pollingActive && candidateTuple.thread == null) {
                                candidateTuple.thread = createPollingThread(candidateTuple);
                                candidateTuple.thread.start();
                            }
                            committedDetails = candidateTuple.computer;
                            break;
                        }
                    }
                }

                if (certToVerify != null) {
                    existingCert = certToVerify;
                    fakeDetails.serverCert = existingCert;
                    try {
                        NvHTTP http = new NvHTTP(fakeDetails.activeAddress, verifiedHttpsPort,
                                idManager.getUniqueId(), existingCert,
                                cryptoProvider, false);
                        ComputerDetails httpsDetails = http.getComputerDetails(true);
                        if (!Objects.equals(httpsDetails.legacyUniqueId, fakeDetails.legacyUniqueId)) {
                            LimeLog.warning("HTTPS serverinfo uniqueid mismatch: " + httpsDetails.legacyUniqueId +
                                    " != " + fakeDetails.legacyUniqueId);
                            return false;
                        }
                        httpsDetails.activeAddress = fakeDetails.activeAddress;
                        httpsDetails.serverId = verifiedServerId;
                        fakeDetails.update(httpsDetails);
                    } catch (IOException | XmlPullParserException e) {
                        e.printStackTrace();
                        return false;
                    }
                }
            }

            LimeLog.info("New PC ("+committedDetails.name+") is server ID "+committedDetails.serverId);

            if (listener != null) {
                listener.notifyComputerUpdated(committedDetails);
            }
        } finally {
            releaseLocalDatabaseReference();
        }

        return true;
    }

    public void removeComputer(ComputerDetails computer) {
        if (!getLocalDatabaseReference()) {
            return;
        }

        synchronized (pollingTuples) {
            // Remove the computer from the computer list
            for (PollingTuple tuple : pollingTuples) {
                if (tuple.computer.uuid.equals(computer.uuid)) {
                    if (tuple.thread != null) {
                        // Interrupt the thread on this entry
                        tuple.thread.interrupt();
                        tuple.thread = null;
                    }
                    pollingTuples.remove(tuple);
                    break;
                }
            }

            // Remove it from the database while holding pollingTuples so a concurrent
            // addComputerBlocking() commit cannot re-insert the row before removal.
            dbManager.deleteComputer(computer);
        }

        releaseLocalDatabaseReference();
    }

    private boolean getLocalDatabaseReference() {
        if (dbRefCount.get() == 0) {
            return false;
        }

        dbRefCount.incrementAndGet();
        return true;
    }

    private void releaseLocalDatabaseReference() {
        if (dbRefCount.decrementAndGet() == 0) {
            dbManager.close();
        }
    }

    private ComputerDetails tryPollIp(ComputerDetails details, ComputerDetails.AddressTuple address) {
        try {
            if (details.uuid == null) {
                // Initial discovery/add: fetch HTTP serverinfo to discover HttpsPort, then verify TLS identity
                NvHTTP http = new NvHTTP(address, 0, idManager.getUniqueId(), null,
                        cryptoProvider, false);

                ComputerDetails newDetails = http.getComputerDetails(false);

                VerifiedServerIdentity verified = fetchVerifiedServerIdentity(
                        cryptoProvider, address, newDetails.httpsPort, IDENTITY_ADD_TIMEOUT_MS);
                if (!verified.valid) {
                    LimeLog.warning("Failed to verify server identity for " + address +
                            " HTTPS port " + newDetails.httpsPort + " (status " + verified.status + ")");
                    return null;
                }

                newDetails.uuid = verified.serverId;
                newDetails.serverId = verified.serverId;
                return newDetails;
            }

            boolean isCaTrusted = details.isCaTrustedIdentity();
            int httpsPort = (details.state == ComputerDetails.State.ONLINE && address.equals(details.activeAddress))
                    ? details.httpsPort : 0;

            NvHTTP http = new NvHTTP(address, httpsPort, idManager.getUniqueId(), details.serverCert,
                    cryptoProvider, isCaTrusted);

            // If this PC is currently online at this address, extend the timeouts to allow more time for the PC to respond.
            boolean isLikelyOnline = details.state == ComputerDetails.State.ONLINE && address.equals(details.activeAddress);

            ComputerDetails newDetails = http.getComputerDetails(isLikelyOnline);

            if (details.serverId == null || details.serverId.isEmpty()) {
                // Unmigrated legacy host: verify legacy uniqueid once, then migrate to the new identity
                if (newDetails.legacyUniqueId == null || !newDetails.legacyUniqueId.equals(details.uuid)) {
                    LimeLog.info("Found unexpected PC " + newDetails.name + " looking for " + details.name);
                    return null;
                }

                int verifiedHttpsPort = newDetails.httpsPort;
                VerifiedServerIdentity verified = fetchVerifiedServerIdentity(
                        cryptoProvider, address, verifiedHttpsPort, IDENTITY_POLL_TIMEOUT_MS);
                if (!verified.valid) {
                    return null;
                }

                if (!legacyPairedCertMatchesIdentity(details.serverCert, address, verifiedHttpsPort, verified.serverId)) {
                    LimeLog.warning("Saved legacy certificate for " + details.name +
                            " does not match verified identity at " + address);
                    return null;
                }

                synchronized (pollingTuples) {
                    PollingTuple owner = findTupleByServerIdLocked(verified.serverId);
                    if (owner != null && !owner.computer.uuid.equals(details.uuid)) {
                        LimeLog.warning("Refusing to migrate " + details.name +
                                " to server ID already owned by " + owner.computer.name);
                        return null;
                    }
                }

                if (ComputerDetails.isCaTrustedServerId(verified.serverId)) {
                    // Re-verify over OS-CA-trusted HTTPS so we don't accept stale pinned-cert or HTTP-only state
                    http.setPreferHttps(true);
                    http.setServerCert(null);
                    newDetails = http.getComputerDetails(true);
                    if (newDetails.legacyUniqueId == null || !newDetails.legacyUniqueId.equals(details.uuid)) {
                        return null;
                    }
                    if (newDetails.httpsPort != verifiedHttpsPort) {
                        LimeLog.warning("HTTPS serverinfo reported unexpected HttpsPort " + newDetails.httpsPort +
                                " while migrating CA-trusted host " + details.name + " (expected " + verifiedHttpsPort + ")");
                        return null;
                    }
                }

                newDetails.serverId = verified.serverId;
                LimeLog.info("Migrated host " + details.name + " to server ID " + verified.serverId);
            }
            else if (isCaTrusted) {
                if (httpsPort == 0) {
                    // For CA-trusted hosts, verify the CA identity whenever we rediscovered the HTTPS port
                    // (startup, offline->online, or switching addresses).
                    VerifiedServerIdentity verified = fetchVerifiedServerIdentity(
                            cryptoProvider, address, newDetails.httpsPort, IDENTITY_POLL_TIMEOUT_MS);
                    if (!verified.valid || !verified.serverId.equals(details.serverId)) {
                        LimeLog.info("Found unexpected PC " + newDetails.name + " looking for " + details.name);
                        return null;
                    }
                }
                else if (newDetails.httpsPort != httpsPort) {
                    // Steady-state poll returned a different HTTPS port than the one bound to this CA identity
                    LimeLog.warning("Unexpected HttpsPort change for CA-trusted host " + details.name +
                            " (" + httpsPort + " -> " + newDetails.httpsPort + ")");
                    return null;
                }

                newDetails.serverId = details.serverId;
            }
            else if (details.serverCert == null) {
                // Unpaired self-signed host: prove private-key possession matches our stored SPKI serverId
                VerifiedServerIdentity verified = fetchVerifiedServerIdentity(
                        cryptoProvider, address, newDetails.httpsPort, IDENTITY_POLL_TIMEOUT_MS);
                if (!verified.valid || !verified.serverId.equals(details.serverId)) {
                    LimeLog.info("Found unexpected PC " + newDetails.name + " looking for " + details.name);
                    return null;
                }

                newDetails.serverId = details.serverId;
            }
            else {
                // Paired self-signed host: NvHTTP enforced pinned serverCert over HTTPS (no HTTP fallback on TLS error)
                newDetails.serverId = details.serverId;
            }

            return newDetails;
        } catch (XmlPullParserException e) {
            e.printStackTrace();
            return null;
        } catch (IOException e) {
            return null;
        }
    }

    private static class ParallelPollTuple {
        public ComputerDetails.AddressTuple address;
        public ComputerDetails existingDetails;

        public boolean complete;
        public Thread pollingThread;
        public ComputerDetails returnedDetails;

        public ParallelPollTuple(ComputerDetails.AddressTuple address, ComputerDetails existingDetails) {
            this.address = address;
            this.existingDetails = existingDetails;
        }

        public void interrupt() {
            if (pollingThread != null) {
                pollingThread.interrupt();
            }
        }
    }

    private void startParallelPollThread(ParallelPollTuple tuple, HashSet<ComputerDetails.AddressTuple> uniqueAddresses) {
        // Don't bother starting a polling thread for an address that doesn't exist
        // or if the address has already been polled with an earlier tuple
        if (tuple.address == null || !uniqueAddresses.add(tuple.address)) {
            tuple.complete = true;
            tuple.returnedDetails = null;
            return;
        }

        tuple.pollingThread = new Thread() {
            @Override
            public void run() {
                ComputerDetails details = tryPollIp(tuple.existingDetails, tuple.address);

                synchronized (tuple) {
                    tuple.complete = true; // Done
                    tuple.returnedDetails = details; // Polling result

                    tuple.notify();
                }
            }
        };
        tuple.pollingThread.setName("Parallel Poll - "+tuple.address+" - "+tuple.existingDetails.name);
        tuple.pollingThread.start();
    }

    private ComputerDetails parallelPollPc(ComputerDetails details) throws InterruptedException {
        ParallelPollTuple localInfo = new ParallelPollTuple(details.localAddress, details);
        ParallelPollTuple manualInfo = new ParallelPollTuple(details.manualAddress, details);
        ParallelPollTuple remoteInfo = new ParallelPollTuple(details.remoteAddress, details);
        ParallelPollTuple ipv6Info = new ParallelPollTuple(details.ipv6Address, details);

        // For CA-trusted hosts, try manualAddress (the verified DNS hostname) ahead
        // of IP literals so startup polling hits it first.
        ParallelPollTuple[] orderedTuples;
        if (details.isCaTrustedIdentity()) {
            orderedTuples = new ParallelPollTuple[] { manualInfo, localInfo, remoteInfo, ipv6Info };
        }
        else {
            orderedTuples = new ParallelPollTuple[] { localInfo, manualInfo, remoteInfo, ipv6Info };
        }

        // These must be started in order of precedence for the deduplication algorithm
        // to result in the correct behavior.
        HashSet<ComputerDetails.AddressTuple> uniqueAddresses = new HashSet<>();
        for (ParallelPollTuple tuple : orderedTuples) {
            startParallelPollThread(tuple, uniqueAddresses);
        }

        try {
            for (ParallelPollTuple tuple : orderedTuples) {
                synchronized (tuple) {
                    while (!tuple.complete) {
                        tuple.wait();
                    }

                    if (tuple.returnedDetails != null) {
                        tuple.returnedDetails.activeAddress = tuple.address;
                        return tuple.returnedDetails;
                    }
                }
            }
        } finally {
            // Stop any further polling if we've found a working address or we've been
            // interrupted by an attempt to stop polling.
            for (ParallelPollTuple tuple : orderedTuples) {
                tuple.interrupt();
            }
        }

        return null;
    }

    private boolean pollComputer(ComputerDetails details) throws InterruptedException {
        // Poll all addresses in parallel to speed up the process
        LimeLog.info("Starting parallel poll for "+details.name+" ("+details.localAddress +", "+details.remoteAddress +", "+details.manualAddress+", "+details.ipv6Address+")");
        ComputerDetails polledDetails = parallelPollPc(details);
        LimeLog.info("Parallel poll for "+details.name+" returned address: "+details.activeAddress);

        if (polledDetails != null) {
            if (details.uuid != null) {
                synchronized (pollingTuples) {
                    // Atomically claim serverId when migrating a legacy host so concurrent
                    // polling threads cannot assign the same serverId to two tuples.
                    if ((details.serverId == null || details.serverId.isEmpty()) &&
                            polledDetails.serverId != null && !polledDetails.serverId.isEmpty()) {
                        PollingTuple owner = findTupleByServerIdLocked(polledDetails.serverId);
                        if (owner != null && !owner.computer.uuid.equals(details.uuid)) {
                            LimeLog.warning("Refusing to migrate " + details.name +
                                    " to server ID already owned by " + owner.computer.name);
                            return false;
                        }
                    }
                    details.update(polledDetails);
                }
            }
            else {
                details.update(polledDetails);
            }
            return true;
        }
        else {
            return false;
        }
    }

    @Override
    public void onCreate() {
        // Bind to the discovery service
        bindService(new Intent(this, DiscoveryService.class),
                discoveryServiceConnection, Service.BIND_AUTO_CREATE);

        // Lookup or generate this device's UID
        idManager = new IdentityManager(this);
        cryptoProvider = PlatformBinding.getCryptoProvider(this);

        // Initialize the DB
        dbManager = new ComputerDatabaseManager(this);
        dbRefCount.set(1);

        // Grab known machines into our computer list
        if (!getLocalDatabaseReference()) {
            return;
        }

        List<ComputerDetails> knownComputers = dbManager.getAllComputers();
        HashSet<String> claimedServerIds = new HashSet<>();
        for (ComputerDetails computer : knownComputers) {
            if (computer.serverId != null && !computer.serverId.isEmpty()) {
                claimedServerIds.add(computer.serverId);
            }
        }

        for (ComputerDetails computer : knownComputers) {
            if ((computer.serverId == null || computer.serverId.isEmpty()) && computer.serverCert != null) {
                // Eagerly migrate single self-signed pinned certificates offline.
                // CA-issued certificates and unpaired hosts will be migrated lazily when next online.
                String certPem = encodeCertToPem(computer.serverCert);
                if (certPem != null) {
                    MoonBridge.ServerIdentityResult id = MoonBridge.computeServerIdentityFromCert(certPem, null, 0);
                    if (id != null && id.status == MoonBridge.LI_SID_OK &&
                            id.serverId != null && !id.serverId.isEmpty()) {
                        if (!claimedServerIds.contains(id.serverId)) {
                            computer.serverId = id.serverId;
                            claimedServerIds.add(id.serverId);
                            dbManager.updateComputer(computer);
                            LimeLog.info("Migrated host " + computer.name + " offline to server ID " + id.serverId);
                        }
                        else {
                            LimeLog.warning("Skipping duplicate offline migration for " + computer.name +
                                    " with server ID " + id.serverId);
                        }
                    }
                }
            }

            // Add tuples for each computer
            addTuple(computer);
        }

        releaseLocalDatabaseReference();

        // Monitor for network changes to invalidate our PC state
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    LimeLog.info("Resetting PC state for new available network");
                    synchronized (pollingTuples) {
                        for (PollingTuple tuple : pollingTuples) {
                            tuple.computer.state = ComputerDetails.State.UNKNOWN;
                            if (listener != null) {
                                listener.notifyComputerUpdated(tuple.computer);
                            }
                        }
                    }
                }

                @Override
                public void onLost(Network network) {
                    LimeLog.info("Offlining PCs due to network loss");
                    synchronized (pollingTuples) {
                        for (PollingTuple tuple : pollingTuples) {
                            tuple.computer.state = ComputerDetails.State.OFFLINE;
                            if (listener != null) {
                                listener.notifyComputerUpdated(tuple.computer);
                            }
                        }
                    }
                }
            };

            ConnectivityManager connMgr = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            connMgr.registerDefaultNetworkCallback(networkCallback);
        }
    }

    @Override
    public void onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            ConnectivityManager connMgr = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            connMgr.unregisterNetworkCallback(networkCallback);
        }

        if (discoveryBinder != null) {
            // Unbind from the discovery service
            unbindService(discoveryServiceConnection);
        }

        // FIXME: Should await termination here but we have timeout issues in HttpURLConnection

        // Remove the initial DB reference
        releaseLocalDatabaseReference();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    public class ApplistPoller {
        private Thread thread;
        private final ComputerDetails computer;
        private final Object pollEvent = new Object();
        private boolean receivedAppList = false;

        public ApplistPoller(ComputerDetails computer) {
            this.computer = computer;
        }

        public void pollNow() {
            synchronized (pollEvent) {
                pollEvent.notify();
            }
        }

        private boolean waitPollingDelay() {
            try {
                synchronized (pollEvent) {
                    if (receivedAppList) {
                        // If we've already reported an app list successfully,
                        // wait the full polling period
                        pollEvent.wait(APPLIST_POLLING_PERIOD_MS);
                    }
                    else {
                        // If we've failed to get an app list so far, retry much earlier
                        pollEvent.wait(APPLIST_FAILED_POLLING_RETRY_MS);
                    }
                }
            } catch (InterruptedException e) {
                return false;
            }

            return thread != null && !thread.isInterrupted();
        }

        private PollingTuple getPollingTuple(ComputerDetails details) {
            synchronized (pollingTuples) {
                for (PollingTuple tuple : pollingTuples) {
                    if (details.uuid.equals(tuple.computer.uuid)) {
                        return tuple;
                    }
                }
            }

            return null;
        }

        public void start() {
            thread = new Thread() {
                @Override
                public void run() {
                    int emptyAppListResponses = 0;
                    do {
                        // Can't poll if it's not online or paired
                        if (computer.state != ComputerDetails.State.ONLINE ||
                                computer.pairState != PairingManager.PairState.PAIRED) {
                            if (listener != null) {
                                listener.notifyComputerUpdated(computer);
                            }
                            continue;
                        }

                        // Can't poll if there's no UUID yet
                        if (computer.uuid == null) {
                            continue;
                        }

                        PollingTuple tuple = getPollingTuple(computer);

                        try {
                            NvHTTP http = new NvHTTP(ServerHelper.getCurrentAddressFromComputer(computer), computer.httpsPort, idManager.getUniqueId(),
                                    computer.serverCert, cryptoProvider,
                                    computer.isCaTrustedIdentity());

                            String appList;
                            if (tuple != null) {
                                // If we're polling this machine too, grab the network lock
                                // while doing the app list request to prevent other requests
                                // from being issued in the meantime.
                                synchronized (tuple.networkLock) {
                                    appList = http.getAppListRaw();
                                }
                            }
                            else {
                                // No polling is happening now, so we just call it directly
                                appList = http.getAppListRaw();
                            }

                            List<NvApp> list = NvHTTP.getAppListByReader(new StringReader(appList));
                            if (list.isEmpty()) {
                                LimeLog.warning("Empty app list received from "+computer.uuid);

                                // The app list might actually be empty, so if we get an empty response a few times
                                // in a row, we'll go ahead and believe it.
                                emptyAppListResponses++;
                            }
                            if (!appList.isEmpty() &&
                                    (!list.isEmpty() || emptyAppListResponses >= EMPTY_LIST_THRESHOLD)) {
                                // Open the cache file
                                try (final OutputStream cacheOut = CacheHelper.openCacheFileForOutput(
                                        getCacheDir(), "applist", computer.uuid)
                                ) {
                                    CacheHelper.writeStringToOutputStream(cacheOut, appList);
                                } catch (IOException e) {
                                    e.printStackTrace();
                                }

                                // Reset empty count if it wasn't empty this time
                                if (!list.isEmpty()) {
                                    emptyAppListResponses = 0;
                                }

                                // Update the computer
                                computer.rawAppList = appList;
                                receivedAppList = true;

                                // Notify that the app list has been updated
                                // and ensure that the thread is still active
                                if (listener != null && thread != null) {
                                    listener.notifyComputerUpdated(computer);
                                }
                            }
                            else if (appList.isEmpty()) {
                                LimeLog.warning("Null app list received from "+computer.uuid);
                            }
                        } catch (IOException e) {
                            e.printStackTrace();
                        } catch (XmlPullParserException e) {
                            e.printStackTrace();
                        }
                    } while (waitPollingDelay());
                }
            };
            thread.setName("App list polling thread for " + computer.name);
            thread.start();
        }

        public void stop() {
            if (thread != null) {
                thread.interrupt();

                // Don't join here because we might be blocked on network I/O

                thread = null;
            }
        }
    }
}

class PollingTuple {
    public Thread thread;
    public final ComputerDetails computer;
    public final Object networkLock;
    public long lastSuccessfulPollMs;

    public PollingTuple(ComputerDetails computer, Thread thread) {
        this.computer = computer;
        this.thread = thread;
        this.networkLock = new Object();
    }
}

class ReachabilityTuple {
    public final String reachableAddress;
    public final ComputerDetails computer;

    public ReachabilityTuple(ComputerDetails computer, String reachableAddress) {
        this.computer = computer;
        this.reachableAddress = reachableAddress;
    }
}