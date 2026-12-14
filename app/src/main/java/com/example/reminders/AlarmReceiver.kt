package com.example.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar

class AlarmReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val appContext = context.applicationContext
    val storage = ReminderStorage(appContext)
    val quincena = QuincenaType.fromId(intent.getStringExtra(ReminderScheduler.EXTRA_QUINCENA_ID))
    val settings = storage.loadSettings()
    val config = settings.configFor(quincena)
    val targetYearMonth = settings.targetYearMonth()
    val pendingItems = ReminderLogic.unpaidMonitoredItems(config)

    val now = Calendar.getInstance()
    val overdueCal =
      ReminderLogic.resolveOverdueScheduledCalendar(
        lastScheduledTriggerMillis = storage.getLastScheduledTrigger(quincena),
        nowMillis = now.timeInMillis,
      )
    val effectiveNow = overdueCal ?: now
    val slotKey = ReminderLogic.buildSlotKey(quincena, effectiveNow)

    ReminderScheduler.scheduleForQuincena(appContext, quincena, settings, force = true)

    if (pendingItems.isNotEmpty() && storage.tryClaimFiredSlot(slotKey)) {
      val daysRemaining = ReminderLogic.calculateDaysRemaining(now, config, targetYearMonth)
      val message =
        ReminderLogic.buildReminderMessage(
          quincena = quincena,
          pendingItems = pendingItems,
          daysRemaining = daysRemaining,
          dueDay = config.dueDay,
          targetYearMonth = targetYearMonth,
        )
      val isAggressive = ReminderLogic.isAggressiveOnDate(now, config, targetYearMonth)

      ReminderScheduler.showAlarmNotification(appContext, quincena, isTest = false)
      ReminderScheduler.emitInAppAlarm(quincena, message, isAggressive)

      if (settings.whatsappAutoSendEnabled) {
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock =
          powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gastos:whatsapp_alarm")
        runCatching { wakeLock?.acquire(25_000L) }
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
          try {
            WhatsAppAutoSender.sendReminderAutomatically(appContext, settings, message)
          } finally {
            runCatching {
              if (wakeLock?.isHeld == true) wakeLock.release()
            }
            pendingResult.finish()
          }
        }
      }
    }
  }
}
