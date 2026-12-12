package com.freepodcast

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.freepodcast.core.settings.AppThemeMode
import com.freepodcast.ui.FreePodcastRoot
import com.freepodcast.ui.state.FreePodcastViewModel
import com.freepodcast.ui.theme.FreePodcastTheme

class MainActivity : ComponentActivity() {

    private val pendingExternalIntent = mutableStateOf<Intent?>(null)
    private var hasRequestedNotificationPermission = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Media playback continues regardless; permission only enables lockscreen media controls on Android 13+. */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            pendingExternalIntent.value = intent
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        setContent {
            val podcastViewModel: FreePodcastViewModel = viewModel()
            val settings by podcastViewModel.settings.collectAsStateWithLifecycle()
            val isDark = when (settings.themeMode) {
                AppThemeMode.OLED_BLACK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            LaunchedEffect(isDark) {
                val barStyle = if (isDark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }

            FreePodcastTheme(
                darkTheme = isDark,
                followSystemTheme = false,
            ) {
                val extIntent = pendingExternalIntent.value
                LaunchedEffect(extIntent) {
                    if (extIntent != null) {
                        podcastViewModel.handleExternalIntent(extIntent)
                        pendingExternalIntent.value = null
                    }
                }
                FreePodcastRoot(
                    viewModel = podcastViewModel,
                    onRequestNotificationPermission = ::requestNotificationPermissionIfNeeded,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingExternalIntent.value = intent
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (hasRequestedNotificationPermission) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            hasRequestedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
