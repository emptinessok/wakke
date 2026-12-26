package io.github.emptinessok.smena.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.util.TimeZone

/**
 * Система забывает будильники при перезагрузке, а смена времени или пояса сдвигает их.
 * Во всех этих случаях ставим заново.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "resync after ${intent.action}")
        // Сообщение о новом поясе бывает у приложения раньше самого пояса, и звонок встал бы по прежнему: перечитываем.
        TimeZone.setDefault(null)
        // Телефон выключили посреди сигнала: поднятую громкость возвращаем.
        AlarmSound.restoreInterrupted(context)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Scheduler.disarm(context)
        Scheduler.sync(context)
    }
}
