package com.limelight.ui

import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.IBinder
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.limelight.R
import com.limelight.binding.PlatformBinding
import com.limelight.binding.crypto.AndroidCryptoProvider
import com.limelight.computers.ComputerManagerListener
import com.limelight.computers.ComputerManagerService
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvApp
import com.limelight.nvstream.http.NvHTTP
import com.limelight.nvstream.http.PairingManager
import com.limelight.nvstream.http.PairingManager.PairState
import com.limelight.preferences.AddComputerManually
import com.limelight.rust.OperatingMode
import com.limelight.ui.controller.LiveStreamOverlayHost
import com.limelight.ui.screens.HostAppSummary
import com.limelight.ui.screens.PairedHostSummary
import com.limelight.utils.Dialog
import com.limelight.utils.ServerHelper
import java.io.StringReader

class MoonlightComposeActivity : ComponentActivity() {
    private var managerBinder: ComputerManagerService.ComputerManagerBinder? = null
    private var serviceBound = false
    private var runningPolling = false

    private val discoveredComputers = linkedMapOf<String, ComputerDetails>()
    private val hostSummaries = mutableStateListOf<PairedHostSummary>()
    private val selectedHostName = mutableStateOf("No Host Selected")
    private var selectedComputerUuid: String? = null
    private val hostApps = mutableStateListOf<HostAppSummary>()
    private val hostNvApps = linkedMapOf<String, NvApp>()

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(className: ComponentName, binder: IBinder) {
            val localBinder = binder as ComputerManagerService.ComputerManagerBinder
            Thread {
                localBinder.waitForReady()
                managerBinder = localBinder
                startComputerUpdates()
                AndroidCryptoProvider(this@MoonlightComposeActivity).clientCertificate
            }.start()
        }

        override fun onServiceDisconnected(className: ComponentName) {
            managerBinder = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        serviceBound = bindService(
            Intent(this, ComputerManagerService::class.java),
            serviceConnection,
            BIND_AUTO_CREATE,
        )

        setContent {
            MoonlightRootApp(
                hosts = hostSummaries,
                apps = hostApps,
                activeHostName = selectedHostName.value,
                onAddHostManually = {
                    startActivity(Intent(this, AddComputerManually::class.java))
                },
                onSelectHost = { summary, onReadyForLibrary ->
                    val details = discoveredComputers[summary.id]
                    if (details != null) {
                        handleHostClick(details, onReadyForLibrary)
                    }
                },
                onLaunchApp = { appSummary ->
                    launchAppOnSelectedHost(appSummary, LiveStreamOverlayHost.MODE_GAME_STREAMING)
                },
                onLaunchModeSession = { mode ->
                    launchModeOnPairedHost(mode)
                },
                onLandscapeModeChanged = { landscape ->
                    applyOrientationAndFullscreen(landscape)
                },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        startComputerUpdates()
    }

    override fun onPause() {
        super.onPause()
        stopComputerUpdates(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (serviceBound) {
            stopComputerUpdates(false)
            unbindService(serviceConnection)
            serviceBound = false
        }
    }

    private fun startComputerUpdates() {
        val binder = managerBinder ?: return
        if (runningPolling) return
        runningPolling = true
        binder.startPolling(object : ComputerManagerListener {
            override fun notifyComputerUpdated(details: ComputerDetails) {
                runOnUiThread {
                    if (details.uuid == null) return@runOnUiThread
                    discoveredComputers[details.uuid] = details
                    rebuildHostSummaries()
                }
            }
        })
    }

    private fun stopComputerUpdates(wait: Boolean) {
        val binder = managerBinder ?: return
        if (!runningPolling) return
        runningPolling = false
        binder.stopPolling()
        if (wait) {
            binder.waitForPollingStopped()
        }
    }

    private fun rebuildHostSummaries() {
        hostSummaries.clear()
        for (details in discoveredComputers.values) {
            val online = details.state == ComputerDetails.State.ONLINE
            val paired = details.pairState == PairState.PAIRED
            val statusText = when {
                !online -> "Offline"
                paired -> "Online · Paired"
                else -> "Online · Tap to Pair"
            }
            val addr = details.activeAddress?.address
                ?: details.localAddress?.address
                ?: details.manualAddress?.address
                ?: "Discovering..."
            hostSummaries.add(
                PairedHostSummary(
                    id = details.uuid,
                    name = details.name ?: "Sunshine Host",
                    address = addr,
                    online = online,
                    activeModeLabel = statusText,
                )
            )
        }
    }

    private fun handleHostClick(details: ComputerDetails, onReadyForLibrary: () -> Unit) {
        if (details.state != ComputerDetails.State.ONLINE || details.activeAddress == null) {
            Toast.makeText(this, getString(R.string.pair_pc_offline), Toast.LENGTH_SHORT).show()
            return
        }
        if (details.pairState != PairState.PAIRED) {
            doPair(details, onReadyForLibrary)
        } else {
            loadAppsForHost(details, onReadyForLibrary)
        }
    }

    private fun doPair(computer: ComputerDetails, onPaired: () -> Unit) {
        val binder = managerBinder ?: return
        Toast.makeText(this, getString(R.string.pairing), Toast.LENGTH_SHORT).show()
        Thread {
            var message: String? = null
            var success = false
            try {
                stopComputerUpdates(true)
                val httpConn = NvHTTP(
                    ServerHelper.getCurrentAddressFromComputer(computer),
                    computer.httpsPort,
                    binder.uniqueId,
                    computer.serverCert,
                    PlatformBinding.getCryptoProvider(this),
                )
                if (httpConn.pairState == PairState.PAIRED) {
                    success = true
                } else {
                    val pinStr = PairingManager.generatePinString()
                    Dialog.displayDialog(
                        this,
                        getString(R.string.pair_pairing_title),
                        "${getString(R.string.pair_pairing_msg)} $pinStr\n\n${getString(R.string.pair_pairing_help)}",
                        false,
                    )
                    val pm = httpConn.pairingManager
                    when (pm.pair(httpConn.getServerInfo(true), pinStr)) {
                        PairState.PIN_WRONG -> message = getString(R.string.pair_incorrect_pin)
                        PairState.FAILED -> message = getString(R.string.pair_fail)
                        PairState.ALREADY_IN_PROGRESS -> message = getString(R.string.pair_already_in_progress)
                        PairState.PAIRED -> {
                            success = true
                            binder.getComputer(computer.uuid)?.serverCert = pm.pairedCert
                            computer.serverCert = pm.pairedCert
                            computer.pairState = PairState.PAIRED
                            binder.invalidateStateForComputer(computer.uuid)
                        }
                        else -> message = getString(R.string.pair_fail)
                    }
                }
            } catch (e: Exception) {
                message = e.message ?: getString(R.string.pair_fail)
            } finally {
                Dialog.closeDialogs()
                startComputerUpdates()
            }

            runOnUiThread {
                if (message != null) {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                }
                if (success) {
                    loadAppsForHost(computer, onPaired)
                }
            }
        }.start()
    }

    private fun loadAppsForHost(computer: ComputerDetails, onLoaded: () -> Unit) {
        val binder = managerBinder ?: return
        selectedComputerUuid = computer.uuid
        selectedHostName.value = computer.name ?: "Sunshine Host"
        Thread {
            try {
                val rawList = if (!computer.rawAppList.isNullOrBlank()) {
                    computer.rawAppList
                } else {
                    val httpConn = NvHTTP(
                        ServerHelper.getCurrentAddressFromComputer(computer),
                        computer.httpsPort,
                        binder.uniqueId,
                        computer.serverCert,
                        PlatformBinding.getCryptoProvider(this),
                    )
                    httpConn.appListRaw
                }
                val parsed = NvHTTP.getAppListByReader(StringReader(rawList))
                runOnUiThread {
                    hostApps.clear()
                    hostNvApps.clear()
                    for (app in parsed) {
                        val idStr = app.appId.toString()
                        hostNvApps[idStr] = app
                        hostApps.add(
                            HostAppSummary(
                                id = idStr,
                                title = app.appName,
                                category = if (app.appName.contains("Desktop", ignoreCase = true)) "Remote Desktop" else "Sunshine App",
                            )
                        )
                    }
                    onLoaded()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Failed to load apps: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun launchAppOnSelectedHost(appSummary: HostAppSummary, operatingMode: String) {
        val binder = managerBinder ?: return
        val uuid = selectedComputerUuid ?: return
        val computer = discoveredComputers[uuid] ?: return
        val nvApp = hostNvApps[appSummary.id] ?: return
        val intent = ServerHelper.createStartIntent(this, nvApp, computer, binder)
        intent.putExtra(LiveStreamOverlayHost.EXTRA_OPERATING_MODE, operatingMode)
        startActivity(intent)
    }

    private fun launchModeOnPairedHost(mode: OperatingMode) {
        val onlinePaired = discoveredComputers.values.firstOrNull {
            it.state == ComputerDetails.State.ONLINE && it.pairState == PairState.PAIRED
        }
        if (onlinePaired == null) {
            Toast.makeText(this, "Pair an online Sunshine host first (tap + or tap a discovered PC)", Toast.LENGTH_LONG).show()
            return
        }
        val modeExtra = when (mode) {
            OperatingMode.GameStreaming -> LiveStreamOverlayHost.MODE_GAME_STREAMING
            OperatingMode.RemoteDesktop -> LiveStreamOverlayHost.MODE_REMOTE_DESKTOP
            OperatingMode.ControllerOnly -> LiveStreamOverlayHost.MODE_CONTROLLER_ONLY
        }
        loadAppsForHost(onlinePaired) {
            val desktop = hostApps.firstOrNull { it.title.contains("Desktop", ignoreCase = true) }
                ?: hostApps.firstOrNull()
            if (desktop != null) {
                launchAppOnSelectedHost(desktop, modeExtra)
            } else {
                Toast.makeText(this, "No apps returned by ${onlinePaired.name}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun applyOrientationAndFullscreen(landscape: Boolean) {
        requestedOrientation = if (landscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (landscape) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}
