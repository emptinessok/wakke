package io.github.emptinessok.smena.ui

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import android.widget.RemoteViews
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import io.github.emptinessok.smena.R
import io.github.emptinessok.smena.alarm.Notifications
import io.github.emptinessok.smena.alarm.RingService
import io.github.emptinessok.smena.alarm.TAG
import io.github.emptinessok.smena.core.ThemeMode
import io.github.emptinessok.smena.data.Store
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.concurrent.thread

/**
 * Виджет на рабочем столе: капибара и сколько осталось до звонка. Своих шрифтов в виджетах Android не даёт,
 * поэтому весь он одна картинка, и рисует её тот же код, что и экраны.
 */
class CapyWidget : BroadcastReceiver() {
    /** Виджет поставили, растянули или прошла минута. */
    override fun onReceive(context: Context, intent: Intent) = refresh(context)

    companion object {
        /**
         * Рисует виджет заново. В стороне и в последнюю очередь: рядом может начинаться звонок, и ошибка рисунка ему
         * не помешает. goAsync здесь нельзя: Android 14 и новее отдал бы нам звонок только после рисунка.
         */
        fun refresh(context: Context) {
            thread(priority = Thread.MIN_PRIORITY) {
                runCatching { redraw(context.applicationContext) }.onFailure { Log.w(TAG, "widget", it) }
            }
        }

        @Synchronized
        private fun redraw(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val widgets = manager.getAppWidgetIds(ComponentName(context, CapyWidget::class.java))
            if (widgets.isEmpty()) return
            // Сначала заводим следующую минуту: если рисунок не выйдет, через минуту будет новый.
            tick(context)

            // Пока сигнал звонит, за ним стоит запасной такой же, на случай сбоя. Следующим звонком он не считается.
            val ringing = RingService.ringing.value?.takeIf { it.until == null }
            val state = Store.read(context).let { if (ringing == null) it else it.withoutSnooze(ringing.alarmId) }
            val resources = context.resources
            val dark = when (state.settings.theme) {
                ThemeMode.SYSTEM -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val scene = widgetScene(state, Instant.now(), ZoneId.systemDefault(), dark) { ImageBitmap.imageResource(resources, it) }
            val density = Density(resources.displayMetrics.density)
            val text = TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr)
            for (widget in widgets) {
                val options = manager.getAppWidgetOptions(widget)
                // Размер сообщают не сразу и не все рабочие столы. Тогда рисуем квадрат, на место виджета его впишет ImageView.
                fun side(name: String) = options.getInt(name).let { if (it > 0) it else 160 }.toFloat()
                fun view(width: String, height: String) = RemoteViews(context.packageName, R.layout.widget).apply {
                    val picture = widgetPicture(scene, side(width), side(height), density, text)
                    setImageViewBitmap(android.R.id.background, picture.asAndroidBitmap())
                    setContentDescription(android.R.id.background, scene.spoken)
                    setOnClickPendingIntent(android.R.id.background, Notifications.openApp(context))
                }
                // Когда телефон лежит на боку, виджет шире и ниже. Рисуем оба вида сразу, нужный выберет система.
                val landscape = view(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                val portrait = view(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
                manager.updateAppWidget(widget, RemoteViews(landscape, portrait))
            }
        }

        /** Заводит следующую минуту. Спящий телефон это не будит: сработает, когда он проснётся сам. */
        private fun tick(context: Context) {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val at = Instant.now().truncatedTo(ChronoUnit.MINUTES).plusSeconds(60).toEpochMilli()
            val operation = PendingIntent.getBroadcast(
                context, 0, Intent(context, CapyWidget::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
            when {
                // До Android 12 те, что работают в энергосбережении, разрешены раз в 9 минут. Они нужны тихой музыке.
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> alarms.setExact(AlarmManager.RTC, at, operation)
                // Обычный setExact в энергосбережении ждал бы до его конца, и виджет показывал бы старое.
                alarms.canScheduleExactAlarms() -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC, at, operation)
                else -> alarms.set(AlarmManager.RTC, at, operation)
            }
        }
    }
}
