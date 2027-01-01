package com.jover.alarm

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jover.alarm.core.alarm.AlarmOwner
import com.jover.alarm.core.alarm.AlarmState
import com.jover.alarm.core.designsystem.JoverTheme
import com.jover.alarm.core.schedule.AlarmAccess
import com.jover.alarm.feature.alarms.*

class MainActivity : ComponentActivity() {
    private val alarms get() = (application as AlarmOwner).alarms
    private val model by viewModels<HomeViewModel> {
        viewModelFactory { initializer { HomeViewModel(alarms) } }
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        model.refresh()
    }
    private val probePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.handle(HomeAction.StartProbe)
        model.refresh(deniedProbe = !granted)
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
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
                val home by model.home.collectAsStateWithLifecycle()
                val state by alarms.state.collectAsStateWithLifecycle()
                val ringing = state as? AlarmState.Ringing
                if (ringing != null) {
                    RingingScreen(ringing, { alarms.snooze(ringing.at) }) { alarms.stop(ringing.at) }
                } else {
                    home?.let {
                        AlarmsScreen(
                            title = getString(R.string.app_name),
                            state = it,
                            onAction = ::handle,
                            onSettings = ::openSettings,
                            onDemo = openDemo,
                        )
                    }
                }
            }
        }
    }

    private fun handle(action: HomeAction) {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val missing = checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED
        if (action == HomeAction.StartProbe && missing) {
            probePermission.launch(permission)
            return
        }
        model.handle(action)
        val enabling = (action is HomeAction.CreateSeries && model.home.value?.groups?.none {
            it.id == action.preview.series.groupId && !it.enabled
        } == true) || (action is HomeAction.Save && action.alarm.enabled) ||
            (action is HomeAction.Toggle && action.enabled) ||
            (action is HomeAction.SaveGroup && action.edit.group.enabled && (action.edit.additions.isNotEmpty() ||
                model.home.value?.alarms?.any { it.alarm.groupId == action.edit.group.id && it.alarm.enabled } == true))
        if (missing && enabling) notifications.launch(permission)
    }

    private fun openSettings(access: AlarmAccess) {
        val uri = Uri.fromParts("package", packageName, null)
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
        val target = when {
            access == AlarmAccess.NotificationsDisabled ->
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            access == AlarmAccess.ExactAlarmsDisabled ->
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, uri)
            Build.VERSION.SDK_INT >= 34 && !alarms.canShowFullScreen() ->
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, uri)
            else -> details
        }
        try {
            startActivity(target)
        } catch (_: ActivityNotFoundException) {
            startActivity(details)
        }
    }
}
