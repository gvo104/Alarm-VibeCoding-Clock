package com.jover.alarm

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.jover.alarm.core.alarm.AlarmOwner
import com.jover.alarm.core.alarm.AlarmState
import com.jover.alarm.core.designsystem.JoverTheme
import com.jover.alarm.core.schedule.AlarmAccess
import com.jover.alarm.feature.alarms.AlarmsScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val alarms get() = (application as AlarmOwner).alarms
    private var access by mutableStateOf(AlarmAccess.Ready)
    private var fullScreen by mutableStateOf(true)
    private val settingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { access = AlarmAccess.Ready }
    private val requestNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) scheduleProbe() else access = AlarmAccess.NotificationsDisabled
    }

    override fun onResume() {
        super.onResume()
        fullScreen = alarms.canShowFullScreen()
        lifecycleScope.launch {
            val result = alarms.repository.restore()
            if (result != AlarmAccess.Ready) access = result
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
        )
        val openDemo = demoAction()
        setContent {
            JoverTheme {
                val state by alarms.state.collectAsStateWithLifecycle()
                AlarmsScreen(
                    title = getString(R.string.app_name),
                    state = state,
                    access = access,
                    fullScreen = fullScreen,
                    onAction = {
                        when (val shown = state) {
                            AlarmState.Idle -> scheduleOrRequestAccess()
                            is AlarmState.Scheduled -> lifecycleScope.launch {
                                alarms.cancel()
                                access = AlarmAccess.Ready
                            }
                            is AlarmState.Ringing -> alarms.stop(shown.at)
                        }
                    },
                    onSettings = ::openSettings,
                    onMoveLater = { at -> lifecycleScope.launch { access = alarms.moveLater(at) } },
                    onDemo = openDemo,
                )
            }
        }
    }

    private fun scheduleOrRequestAccess() {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            scheduleProbe()
        }
    }

    private fun scheduleProbe() {
        lifecycleScope.launch { access = alarms.schedule() }
    }

    private fun openSettings() {
        val uri = Uri.fromParts("package", packageName, null)
        val settings = when {
            access == AlarmAccess.NotificationsDisabled ->
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            access == AlarmAccess.Ready && android.os.Build.VERSION.SDK_INT >= 34 ->
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, uri)
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
        }
        settingsLauncher.launch(settings)
    }
}
