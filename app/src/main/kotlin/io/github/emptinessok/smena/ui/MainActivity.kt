package io.github.emptinessok.smena.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.emptinessok.smena.alarm.AlarmSound
import io.github.emptinessok.smena.alarm.Notifications
import io.github.emptinessok.smena.alarm.RingService
import io.github.emptinessok.smena.alarm.Scheduler
import io.github.emptinessok.smena.ring.RingActivity
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val requested = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Notifications.ensureChannels(this)
        if (savedInstanceState == null) requested.value = debugScreen(intent)
        setContent { App(requested.value) { requested.value = null } }
        // Пока приложение открыто, Android показывает только всплывающее уведомление,
        // поэтому экран сигнала открываем сами: и если звонит уже, и если зазвонило при нас.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                RingService.ringing.collect { if (it != null) startActivity(RingActivity.intent(this@MainActivity, it)) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        debugScreen(intent)?.let { requested.value = it }
    }

    override fun onResume() {
        super.onResume()
        // Страховка: если система потеряла будильник, открытие приложения ставит его заново.
        AlarmSound.restoreInterrupted(this)
        Scheduler.sync(this)
    }

    /**
     * Только в отладочной сборке: открыть нужный экран из adb, для снимков на эмуляторе.
     * Сначала сборка, потом intent: на Android 12 и раньше чужой, с непонятными данными, при чтении роняет приложение.
     */
    private fun debugScreen(intent: Intent): String? =
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) intent.getStringExtra("screen") else null
}
