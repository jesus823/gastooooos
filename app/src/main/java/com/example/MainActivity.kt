package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.ui.theme.GastosLeydyTheme
import com.example.ui.webapp.GastosWebAppScreen

class MainActivity : ComponentActivity() {
  private var pendingNotificationIntent by mutableStateOf<Intent?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    pendingNotificationIntent = intent
    enableEdgeToEdge()
    setContent {
      GastosLeydyTheme {
        GastosWebAppScreen(
          notificationIntent = pendingNotificationIntent,
          onNotificationIntentConsumed = { pendingNotificationIntent = null },
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    pendingNotificationIntent = intent
  }
}
