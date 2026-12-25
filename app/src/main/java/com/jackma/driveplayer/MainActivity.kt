package com.jackma.driveplayer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.jackma.driveplayer.ui.GDriveNavHost
import com.jackma.driveplayer.ui.theme.GDriveTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GDrivePlayerApp.instance.authManager.handleRedirectIntent(intent)
        setContent {
            GDriveTheme {
                GDriveNavHost()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        GDrivePlayerApp.instance.authManager.handleRedirectIntent(intent)
    }
}
