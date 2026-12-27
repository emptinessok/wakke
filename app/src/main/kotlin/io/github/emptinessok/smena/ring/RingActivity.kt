package io.github.emptinessok.smena.ring

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.emptinessok.smena.alarm.RingService
import io.github.emptinessok.smena.alarm.Ringing
import io.github.emptinessok.smena.data.Store
import io.github.emptinessok.smena.ui.SmenaTheme
import io.github.emptinessok.smena.ui.drawBehindBars
import io.github.emptinessok.smena.ui.isDark
import kotlinx.coroutines.launch

/** Экран сигнала. Открывается поверх блокировки и закрывается, когда сигнал замолкает. */
open class RingActivity : ComponentActivity() {
    /** Экран тихой музыки, см. [QuietActivity]. */
    protected open val quiet = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wakeUp()
        drawBehindBars()
        volumeControlStream = AudioManager.STREAM_ALARM
        // «Назад» ничего не делает: сигнал не должен пропасть от случайного жеста.
        onBackPressedDispatcher.addCallback(this) { }
        lifecycleScope.launch {
            RingService.ringing.collect { ringing ->
                if (ringing != null && (ringing.until != null) == quiet) return@collect
                // Музыка доиграла, пора звонить. Если этот экран не на виду, экран звонка откроет уведомление.
                if (ringing != null && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    startActivity(intent(this@RingActivity, ringing))
                }
                finishAndRemoveTask()
            }
        }

        setContent {
            val ringing by RingService.ringing.collectAsStateWithLifecycle()
            val state by Store.observe(this).collectAsStateWithLifecycle()
            SmenaTheme(state.settings.theme) {
                ringing?.let {
                    RingScreen(
                        ringing = it,
                        snoozeMinutes = state.settings.snoozeMinutes,
                        dark = isDark(state.settings.theme),
                        onSnooze = { send(if (it.until == null) RingService.ACTION_SNOOZE else RingService.ACTION_HUSH) },
                        onDismiss = { send(RingService.ACTION_DISMISS) },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        RingService.onRingScreen(this, true)
    }

    override fun onStop() {
        super.onStop()
        RingService.onRingScreen(this, false, recreating = isChangingConfigurations)
    }

    private fun send(action: String) {
        startService(RingService.actionIntent(this, action))
    }

    private fun wakeUp() {
        if (!quiet) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
    }

    companion object {
        fun intent(context: Context, ringing: Ringing): Intent =
            Intent(context, if (ringing.until == null) RingActivity::class.java else QuietActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/**
 * Экран тихой музыки перед звонком. Почти не светит, пока его не тронули, и гаснет, как обычно.
 * Отдельный от экрана звонка, чтобы тот открывался заново и включал погасший дисплей.
 */
class QuietActivity : RingActivity() {
    override val quiet = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shine(0.01f)
    }

    override fun onUserInteraction() = shine(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)

    override fun onRestart() {
        super.onRestart()
        // Включили дисплей сами: хотят посмотреть.
        shine(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
    }

    private fun shine(brightness: Float) {
        window.attributes = window.attributes.apply { screenBrightness = brightness }
    }
}
