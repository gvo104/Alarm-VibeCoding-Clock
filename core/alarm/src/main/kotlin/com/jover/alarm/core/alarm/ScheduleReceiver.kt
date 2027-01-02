package com.jover.alarm.core.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val engine = (context.applicationContext as AlarmOwner).alarms
                val access = engine.restore(intent.action)
                Log.i("JoverAlarm", "Schedule restored after ${intent.action}: $access")
            } catch (e: Exception) {
                Log.e("JoverAlarm", "Schedule recovery failed after ${intent.action}", e)
            } finally {
                result.finish()
            }
        }
    }
}
