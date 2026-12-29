package io.github.emptinessok.smena.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Process
import io.github.emptinessok.smena.R
import io.github.emptinessok.smena.core.Firing
import io.github.emptinessok.smena.core.Snooze
import io.github.emptinessok.smena.core.hhmm
import io.github.emptinessok.smena.core.missedText
import io.github.emptinessok.smena.data.Store
import io.github.emptinessok.smena.ring.RingActivity
import io.github.emptinessok.smena.ui.MainActivity
import java.time.LocalDate
import java.time.LocalTime

object Notifications {
    /**
     * У каждого запуска приложения свой. Упало оно посреди звонка: Android сам вернёт прежнее уведомление,
     * тихое, а экран звонка откроет только по новому. Меняет его и [renewRinging].
     */
    private var ringId = Process.myPid()
    private const val SNOOZED_ID = 2
    private const val MISSED_ID = 3
    private const val FALLBACK_ID = 4
    private const val NOT_RUNG_ID = 5
    private const val MUSIC_ID = 6
    private const val RING_GROUP_ID = 7
    private const val RING_GROUP = "ring"
    const val CHANNEL_RING = "ring"
    private const val CHANNEL_STATUS = "status"
    private const val CHANNEL_FALLBACK = "fallback"

    /**
     * Android 16 складывает наши уведомления без группы вместе и новое при этом глушит: висело «Отложен до…»,
     * и второй будильник звонил при погасшем экране. Группу со сводкой он не трогает. Исправлено в 16 QPR2 и в 17.
     */
    private val needsGroup = Build.VERSION.SDK_INT == Build.VERSION_CODES.BAKLAVA

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    fun ensureChannels(context: Context) {
        val ring = NotificationChannel(
            CHANNEL_RING, context.getString(R.string.channel_ring), NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            // Звук и вибрацию ведёт служба сигнала, чтобы громкость росла плавно.
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val status = NotificationChannel(
            CHANNEL_STATUS, context.getString(R.string.channel_status), NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { setSound(null, null) }
        manager(context).createNotificationChannels(listOf(ring, status))
    }

    /** Уведомление о звонке не выключили и не приглушили отдельно от остальных: без него экран сигнала сам не откроется. */
    fun ringAllowed(context: Context): Boolean =
        manager(context).getNotificationChannel(CHANNEL_RING).let {
            it == null || it.importance >= NotificationManager.IMPORTANCE_HIGH
        }

    /** Разрешено ли открывать сигнал поверх экрана блокировки (Android 14+). */
    fun screenAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || manager(context).canUseFullScreenIntent()

    /** У тихой музыки свой номер: тогда уведомление звонка новое, и Android откроет по нему экран. */
    fun id(ringing: Ringing): Int = if (ringing.until == null) ringId else MUSIC_ID

    /** quiet: экран сигнала уже открыт, уведомление остаётся только в шторке. */
    fun ringing(context: Context, ringing: Ringing, quiet: Boolean = false): Notification {
        ensureChannels(context)
        val screen = screenIntent(context, ringing)
        return Notification.Builder(context, CHANNEL_RING)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(screen)
            .apply {
                if (ringing.until == null) {
                    val minutes = Store.read(context).settings.snoozeMinutes
                    setContentTitle(ringing.label)
                    setContentText(hhmm(ringing.since))
                    addAction(action("Отложить на $minutes мин", serviceIntent(context, 11, RingService.ACTION_SNOOZE)))
                    addAction(action("Выключить", serviceIntent(context, 12, RingService.ACTION_DISMISS)))
                } else {
                    setContentTitle("Зазвонит в ${hhmm(ringing.until)}")
                    setContentText("А пока тихая музыка")
                    addAction(action("Ещё посплю", serviceIntent(context, 13, RingService.ACTION_HUSH)))
                    addAction(action("Не звонить", serviceIntent(context, 12, RingService.ACTION_DISMISS)))
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
                if (quiet || needsGroup) setGroup(RING_GROUP)
                if (quiet) {
                    // Такого участника группы Android не показывает всплывающим и убирает, если уже показал.
                    setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                } else {
                    setFullScreenIntent(screen, true)
                }
            }
            .build()
    }

    /** Сводка к уведомлению звонка: без неё Android 16 заглушил бы его через три секунды. Убирает её [cancelRinging]. */
    fun showRingGroup(context: Context) {
        if (!needsGroup) return
        val summary = Notification.Builder(context, CHANNEL_RING)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setOngoing(true)
            .setGroup(RING_GROUP)
            .setGroupSummary(true)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
        manager(context).notify(RING_GROUP_ID, summary.build())
    }

    /** Меняет уведомление идущего сигнала, не трогая звук. */
    fun updateRinging(context: Context, ringing: Ringing, quiet: Boolean) {
        manager(context).notify(id(ringing), this.ringing(context, ringing, quiet))
    }

    /** Следующее уведомление звонка будет для Android новым, и экран по нему он откроет ещё раз. */
    fun renewRinging(context: Context) {
        manager(context).cancel(ringId)
        ringId = -ringId
    }

    /** Уведомление звонка, показанное без службы (см. RingService.show), и его сводку система вместе с ней не уберёт. */
    fun cancelRinging(context: Context) = manager(context).activeNotifications
        .filter { it.notification.channelId == CHANNEL_RING }
        .forEach { manager(context).cancel(it.id) }

    private fun status(context: Context, title: String, text: String): Notification.Builder =
        Notification.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp(context))
            .setVisibility(Notification.VISIBILITY_PUBLIC)

    /** У каждого будильника своё уведомление: отложенных и невыключенных может быть несколько. */
    private fun tag(alarmId: Int?) = "${alarmId ?: 0}"

    fun showSnoozed(context: Context, snooze: Snooze) {
        ensureChannels(context)
        val notification = status(context, "Отложен до ${hhmm(snooze.at)}", snooze.label)
            .addAction(action("Не звонить", cancelSnooze(context, snooze.alarmId)))
        manager(context).notify(tag(snooze.alarmId), SNOOZED_ID, notification.build())
    }

    private fun cancelSnooze(context: Context, alarmId: Int?): PendingIntent = PendingIntent.getBroadcast(
        context, alarmId ?: 0,
        Intent(context, AlarmReceiver::class.java)
            .setAction(AlarmReceiver.ACTION_CANCEL_SNOOZE)
            .putExtra(AlarmReceiver.EXTRA_ALARM, alarmId ?: 0),
        PendingIntent.FLAG_IMMUTABLE,
    )

    /** «Отложен до…» и запасное уведомление живут столько же, сколько сам отложенный сигнал: лишние убираем. */
    fun keepSnoozed(context: Context, snoozes: List<Snooze>) {
        val tags = snoozes.map { tag(it.alarmId) }
        manager(context).activeNotifications
            .filter { (it.id == SNOOZED_ID || it.id == FALLBACK_ID) && it.tag !in tags }
            .forEach { manager(context).cancel(it.tag, it.id) }
    }

    /** Сигнал звонил, но его так и не выключили. */
    fun showMissed(context: Context, missed: Ringing) {
        ensureChannels(context)
        val text = "${missed.label}, звонил до ${hhmm(LocalTime.now())}"
        val notification = status(context, "Будильник не выключили", text).setAutoCancel(true)
        manager(context).notify(tag(missed.alarmId), MISSED_ID, notification.build())
    }

    /** Сигнала не было вовсе: телефон не работал, приложение остановили или часы перескочили через звонок. */
    fun showNotRung(context: Context, missed: List<Firing>, zoneChanged: Boolean) {
        ensureChannels(context)
        val today = LocalDate.now()
        // Будильник на каждый день мог промолчать много раз: хватит последнего.
        val lines = missed.reversed().distinctBy { it.alarmId }.map { missedText(it, today) }
        val reason = if (zoneChanged) {
            "Сменился часовой пояс, и это время уже прошло."
        } else {
            "Телефон был выключен или приложение остановили."
        }
        val title = if (lines.size == 1) "Будильник не прозвенел" else "Будильники не прозвенели"
        val notification = status(context, title, lines.first())
            .setStyle(Notification.BigTextStyle().bigText((lines + reason).joinToString("\n")))
            .setAutoCancel(true)
        manager(context).notify(NOT_RUNG_ID, notification.build())
    }

    fun cancelNotRung(context: Context) = manager(context).cancel(NOT_RUNG_ID)

    /**
     * Запасной путь, если службу сигнала запустить не дали: обычное уведомление с будильничным звуком.
     * Звучит, пока не выключат или пока его не сменит настоящий сигнал, см. backedUp в NextAlarm.kt.
     */
    fun showFallback(context: Context, ringing: Ringing) {
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val channel = NotificationChannel(
            CHANNEL_FALLBACK, context.getString(R.string.channel_ring), NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setSound(
                sound,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
            )
            enableVibration(true)
        }
        manager(context).createNotificationChannel(channel)
        val off = cancelSnooze(context, ringing.alarmId)
        val notification = Notification.Builder(context, CHANNEL_FALLBACK)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(ringing.label)
            .setContentText(hhmm(LocalTime.now()))
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .addAction(action("Выключить", off))
            .setDeleteIntent(off)
            .apply { if (needsGroup) setGroup(CHANNEL_FALLBACK) }
            .build()
        // Повторять звук по кругу, а не один раз.
        notification.flags = notification.flags or Notification.FLAG_INSISTENT
        manager(context).notify(tag(ringing.alarmId), FALLBACK_ID, notification)
    }

    private fun screenIntent(context: Context, ringing: Ringing): PendingIntent = PendingIntent.getActivity(
        context, 10,
        RingActivity.intent(context, ringing).addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun serviceIntent(context: Context, request: Int, action: String): PendingIntent =
        PendingIntent.getService(context, request, RingService.actionIntent(context, action), PendingIntent.FLAG_IMMUTABLE)

    fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 14, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun action(title: String, intent: PendingIntent): Notification.Action =
        Notification.Action.Builder(null as Icon?, title, intent).build()
}
