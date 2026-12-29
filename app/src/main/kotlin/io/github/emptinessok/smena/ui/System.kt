package io.github.emptinessok.smena.ui

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as SystemSettings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.emptinessok.smena.alarm.Notifications
import io.github.emptinessok.smena.alarm.Scheduler
import java.time.Instant
import kotlinx.coroutines.delay

/**
 * Текущий момент. Обновляется каждую минуту, при переводе часов или смене пояса
 * и при каждом возвращении на экран.
 */
@Composable
fun rememberNow(): Instant {
    var now by remember { mutableStateOf(Instant.now()) }
    val context = LocalContext.current
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                now = Instant.now()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { now = Instant.now() }
    }
    return now
}

/** Строки настроек, где сигналу может что-то мешать, сверху вниз. */
enum class Trouble { SILENCED, NOTIFICATIONS, FULL_SCREEN, EXACT_ALARMS, RESTRICTED }

/** То, без чего будильник может не сработать как надо. */
data class Reliability(
    val notifications: Boolean,
    /** Уведомление о звонке не выключили отдельно от остальных. */
    val ringNotification: Boolean,
    /** Разрешено ли открывать сигнал поверх экрана блокировки (Android 14+). */
    val fullScreen: Boolean,
    val exactAlarms: Boolean,
    /** «Не беспокоить» сейчас глушит и будильники. */
    val silenced: Boolean,
    /** Система не экономит батарею на этом приложении. */
    val unrestrictedBattery: Boolean,
    /** Работу в фоне запретили: после перезагрузки Android не даст поставить будильник заново. */
    val restricted: Boolean,
) {
    /** Первое, что мешает сигналу прозвучать или показаться; null: всё в порядке. */
    val trouble: Trouble?
        get() = when {
            silenced -> Trouble.SILENCED
            !notifications || !ringNotification -> Trouble.NOTIFICATIONS
            !fullScreen -> Trouble.FULL_SCREEN
            !exactAlarms -> Trouble.EXACT_ALARMS
            restricted -> Trouble.RESTRICTED
            else -> null
        }

    val warning: String?
        get() = when {
            trouble == null -> null
            silenced -> "Будильник заглушён. Исправить"
            !notifications -> "Уведомления выключены. Исправить"
            else -> "Сигнал под угрозой. Исправить"
        }
}

/** Полная тишина или «Не беспокоить», из которого убрали будильники. */
private fun alarmsSilenced(manager: NotificationManager): Boolean =
    when (manager.currentInterruptionFilter) {
        NotificationManager.INTERRUPTION_FILTER_NONE -> true
        NotificationManager.INTERRUPTION_FILTER_PRIORITY ->
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && runCatching {
                val allowed = manager.consolidatedNotificationPolicy.priorityCategories
                allowed and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS == 0
            }.getOrDefault(false)
        else -> false
    }

fun readReliability(context: Context): Reliability {
    val notifications = context.getSystemService(NotificationManager::class.java)
    return Reliability(
        notifications = notifications.areNotificationsEnabled(),
        ringNotification = Notifications.ringAllowed(context),
        fullScreen = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            notifications.canUseFullScreenIntent(),
        exactAlarms = Scheduler.canScheduleExact(context),
        silenced = alarmsSilenced(notifications),
        unrestrictedBattery = context.getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(context.packageName),
        restricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.getSystemService(ActivityManager::class.java).isBackgroundRestricted,
    )
}

/** Перечитывается при возвращении из настроек. */
@Composable
fun rememberReliability(): Reliability {
    val context = LocalContext.current
    var value by remember { mutableStateOf(readReliability(context)) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                value = readReliability(context)
                delay(1_500)
            }
        }
    }
    return value
}

/** Марка, которая сама останавливает приложения, если её не попросить; null: обычный телефон. */
val strictBrand: String? =
    listOf("Samsung", "Xiaomi", "Huawei", "Oppo", "Vivo").find { it.equals(Build.MANUFACTURER, ignoreCase = true) }

/** Системные экраны настроек. Не на каждом телефоне есть все, поэтому с запасным вариантом. */
object SystemScreens {
    private fun packageUri(context: Context) = Uri.fromParts("package", context.packageName, null)

    private fun open(context: Context, intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure { details(context) }
    }

    /** Сведения о приложении: отсюда можно дойти до любой его настройки. */
    fun details(context: Context) {
        runCatching {
            context.startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context)))
        }
    }

    fun notifications(context: Context) {
        // Выключили только уведомление о звонке: открываем сразу его.
        val onlyRing = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        val action =
            if (onlyRing) SystemSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
            else SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS
        open(
            context,
            Intent(action)
                .putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName)
                // Общему экрану канал не называем: иначе главный переключатель на нём включает только этот канал.
                .putExtra(SystemSettings.EXTRA_CHANNEL_ID, Notifications.CHANNEL_RING.takeIf { onlyRing }),
        )
    }

    fun fullScreen(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            open(context, Intent(SystemSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri(context)))
        }
    }

    fun exactAlarms(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            open(context, Intent(SystemSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri(context)))
        }
    }

    fun doNotDisturb(context: Context) = open(context, Intent("android.settings.ZEN_MODE_SETTINGS"))

    fun battery(context: Context) =
        open(context, Intent(SystemSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))

    /**
     * Список приложений, которые [strictBrand] не останавливает. Экран Samsung описала она сама:
     * https://developer.samsung.com/mobile/app-management.html. Остальные известны от других разработчиков,
     * на телефонах мы их не проверяли. Нет такого экрана: откроются сведения о приложении.
     */
    fun autostart(context: Context) = open(
        context,
        when (strictBrand) {
            "Samsung" -> Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY")
                .setPackage("com.samsung.android.lool")
                .putExtra("activity_type", 2)
            "Xiaomi" -> screen("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
            "Huawei" -> screen("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
            "Oppo" -> screen("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
            else -> screen("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
        },
    )

    private fun screen(app: String, name: String) = Intent().setClassName(app, name)

    /** Письмо с отзывом: отправляет его почта на телефоне, а без неё система сама скажет, что открыть нечем. */
    fun feedback(context: Context) {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        val phone = "Wakke $version, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}"
        val letter = "mailto:emptiness.ok@gmail.com?subject=${Uri.encode("Отзыв о Wakke")}&body=${Uri.encode("\n\n\n$phone")}"
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SENDTO, letter.toUri()), null))
    }
}
