package com.jover.alarm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.jover.alarm.core.alarm.AlarmOwner
import com.jover.alarm.core.alarm.AlarmState
import com.jover.alarm.core.designsystem.JoverTheme
import com.jover.alarm.feature.alarms.RingingScreen

class RingingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val alarms = (application as AlarmOwner).alarms
        val expected = intent.data?.lastPathSegment?.toLongOrNull()
        setContent {
            val state by alarms.state.collectAsState()
            val ringing = state as? AlarmState.Ringing
            if (ringing == null || ringing.at != expected) {
                LaunchedEffect(Unit) { finish() }
            } else {
                JoverTheme { RingingScreen(ringing, { alarms.snooze(ringing.at) }) { alarms.stop(ringing.at) } }
            }
        }
    }
}
