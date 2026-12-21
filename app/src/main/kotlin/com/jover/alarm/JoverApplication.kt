package com.jover.alarm

import android.app.Application
import com.jover.alarm.core.alarm.AlarmEngine
import com.jover.alarm.core.alarm.AlarmOwner

class JoverApplication : Application(), AlarmOwner {
    override val alarms by lazy {
        AlarmEngine(this, MainActivity::class.java, RingingActivity::class.java)
    }
}
