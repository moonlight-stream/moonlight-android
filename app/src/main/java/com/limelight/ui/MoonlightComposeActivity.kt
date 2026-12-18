package com.limelight.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.limelight.ui.screens.HostAppSummary
import com.limelight.ui.screens.PairedHostSummary

class MoonlightComposeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MoonlightRootApp(
                hosts = listOf(
                    PairedHostSummary("sunshine-local", "Sunshine Workstation", "192.168.1.100", true, "Ready"),
                ),
                apps = listOf(
                    HostAppSummary("desktop", "Desktop", "Remote Desktop"),
                    HostAppSummary("steam", "Steam Big Picture", "Game Streaming"),
                ),
            )
        }
    }
}
