package io.github.emptinessok.smena.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Держит общую очередь сообщений Android занятой столько-то секунд, как другие приложения сразу
 * после включения телефона. На Android 13 и раньше несрочный сигнал в это время ждёт.
 */
class BusyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) =
        Thread.sleep(intent.getIntExtra("seconds", 0) * 1000L)
}
