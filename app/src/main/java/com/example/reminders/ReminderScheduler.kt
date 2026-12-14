package com.example.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.Calendar

data class AlarmFiredEvent(
  val quincena: QuincenaType,
  val message: String,
  val isAggressive: Boolean,
)

object ReminderScheduler {

  const val CHANNEL_ID = "gastos_alarm_channel_v2"
  private const val LEGACY_CHANNEL_ID = "gastos_alarm_channel_v1"
  const val EXTRA_QUINCENA_ID = "extra_quincena_id"
  const val EXTRA_OPEN_FROM_NOTIFICATION = "extra_open_from_notification"
  const val EXTRA_ALARM_MESSAGE = "extra_alarm_message"
  const val EXTRA_ALARM_IS_AGGRESSIVE = "extra_alarm_is_aggressive"
  private const val REQUEST_CODE_Q05 = 5005
  private const val REQUEST_CODE_Q20 = 5020

  private val _alarmEvents = MutableSharedFlow<AlarmFiredEvent>(extraBufferCapacity = 8)
  val alarmEvents: SharedFlow<AlarmFiredEvent> = _alarmEvents.asSharedFlow()

  fun emitInAppAlarm(
    quincena: QuincenaType,
    message: String,
    isAggressive: Boolean,
  ) {
    _alarmEvents.tryEmit(AlarmFiredEvent(quincena = quincena, message = message, isAggressive = isAggressive))
  }

  fun ensureNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
    if (manager.getNotificationChannel(CHANNEL_ID) != null) return

    val alarmSound =
      RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

    val audioAttributes =
      AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    val channel =
      NotificationChannel(
        CHANNEL_ID,
        context.getString(R.string.notification_channel_name),
        NotificationManager.IMPORTANCE_HIGH,
      ).apply {
        description = context.getString(R.string.notification_channel_desc)
        enableVibration(true)
        vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 500)
        setSound(alarmSound, audioAttributes)
      }

    manager.createNotificationChannel(channel)
  }

  fun areNotificationsEnabled(context: Context): Boolean {
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
      return false
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      ensureNotificationChannel(context)
      val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
      val channel = manager?.getNotificationChannel(CHANNEL_ID)
      if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) {
        return false
      }
    }
    return true
  }

  fun canUseExactAlarms(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
    return alarmManager.canScheduleExactAlarms()
  }

  fun rescheduleAll(
    context: Context,
    force: Boolean = false,
  ) {
    val settings = ReminderStorage(context).loadSettings()
    scheduleForQuincena(context, QuincenaType.Q05, settings, force = force)
    scheduleForQuincena(context, QuincenaType.Q20, settings, force = force)
  }

  fun scheduleForQuincena(
    context: Context,
    quincena: QuincenaType,
    settings: ReminderSettings = ReminderStorage(context).loadSettings(),
    force: Boolean = false,
    minLeadMillis: Long = 200L,
  ) {
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
    val storage = ReminderStorage(context)
    val pendingIntent = buildAlarmPendingIntent(context, quincena)

    val config = settings.configFor(quincena)
    val targetYearMonth = settings.targetYearMonth()
    val triggerAt =
      ReminderLogic.computeNextTriggerMillis(
        config = config,
        now = Calendar.getInstance(),
        minLeadMillis = minLeadMillis,
        targetYearMonth = targetYearMonth,
      )
    if (triggerAt == null) {
      alarmManager.cancel(pendingIntent)
      storage.setLastScheduledTrigger(quincena, -1L)
      return
    }

    val previousTrigger = storage.getLastScheduledTrigger(quincena)
    if (!force && previousTrigger == triggerAt && triggerAt > System.currentTimeMillis()) {
      return
    }

    alarmManager.cancel(pendingIntent)

    val showIntent =
      PendingIntent.getActivity(
        context,
        requestCodeFor(quincena) + 300,
        Intent(context, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    runCatching {
      val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
      if (canExact) {
        alarmManager.setAlarmClock(
          AlarmManager.AlarmClockInfo(triggerAt, showIntent),
          pendingIntent,
        )
      } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
      } else {
        alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
      }
      storage.setLastScheduledTrigger(quincena, triggerAt)
    }
  }

  fun showAlarmNotification(
    context: Context,
    quincena: QuincenaType,
    isTest: Boolean = false,
  ): Boolean {
    ensureNotificationChannel(context)
    if (!areNotificationsEnabled(context)) return false

    val settings = ReminderStorage(context).loadSettings()
    val config = settings.configFor(quincena)
    val targetYearMonth = settings.targetYearMonth()
    val pendingItems = ReminderLogic.unpaidMonitoredItems(config)
    val now = Calendar.getInstance()
    val daysRemaining = ReminderLogic.calculateDaysRemaining(now, config, targetYearMonth)

    val effectiveItems =
      if (pendingItems.isNotEmpty()) {
        pendingItems
      } else if (isTest) {
        listOf(FixedExpenseItem(id = "sample", name = "Luz", valueText = "120.000", isPaidInWeb = false, isMonitored = true))
      } else {
        return false
      }

    val message =
      ReminderLogic.buildReminderMessage(
        quincena = quincena,
        pendingItems = effectiveItems,
        daysRemaining = daysRemaining,
        dueDay = config.dueDay,
        targetYearMonth = targetYearMonth,
      )
    val isAggressive = ReminderLogic.isAggressiveOnDate(now, config, targetYearMonth)

    val openAppIntent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(EXTRA_OPEN_FROM_NOTIFICATION, true)
        putExtra(EXTRA_QUINCENA_ID, quincena.id)
        putExtra(EXTRA_ALARM_MESSAGE, message)
        putExtra(EXTRA_ALARM_IS_AGGRESSIVE, isAggressive)
      }
    val contentPendingIntent =
      PendingIntent.getActivity(
        context,
        requestCodeFor(quincena) + 100,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val title =
      if (isAggressive) {
        "¡Alarma urgente! • ${quincena.label}"
      } else {
        "Recordatorio de pago • ${quincena.label}"
      }
    val styledMessage = formatNotificationTotalStyle(message)

    val notification =
      NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification_wallet)
        .setContentTitle(title)
        .setContentText(styledMessage)
        .setStyle(NotificationCompat.BigTextStyle().bigText(styledMessage))
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setOnlyAlertOnce(false)
        .setAutoCancel(true)
        .setDefaults(NotificationCompat.DEFAULT_ALL)
        .setContentIntent(contentPendingIntent)
        .build()

    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
    return runCatching {
      manager.notify(requestCodeFor(quincena), notification)
      true
    }.getOrDefault(false)
  }

  private fun formatNotificationTotalStyle(message: String): CharSequence {
    val spanRange = ReminderLogic.findTotalSpanRange(message) ?: return message
    return SpannableStringBuilder(message).apply {
      setSpan(
        BackgroundColorSpan(0xFFFECACA.toInt()),
        spanRange.first,
        spanRange.last + 1,
        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
      )
      setSpan(
        ForegroundColorSpan(0xFF1E293B.toInt()),
        spanRange.first,
        spanRange.last + 1,
        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
      )
      setSpan(
        StyleSpan(Typeface.BOLD),
        spanRange.first,
        spanRange.last + 1,
        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
      )
    }
  }

  private fun buildAlarmPendingIntent(
    context: Context,
    quincena: QuincenaType,
  ): PendingIntent {
    val intent =
      Intent(context, AlarmReceiver::class.java).apply {
        putExtra(EXTRA_QUINCENA_ID, quincena.id)
      }
    return PendingIntent.getBroadcast(
      context,
      requestCodeFor(quincena),
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  private fun requestCodeFor(quincena: QuincenaType): Int =
    when (quincena) {
      QuincenaType.Q05 -> REQUEST_CODE_Q05
      QuincenaType.Q20 -> REQUEST_CODE_Q20
    }
}
