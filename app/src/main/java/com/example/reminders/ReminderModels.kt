package com.example.reminders

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class QuincenaType(val id: String, val label: String) {
  Q05("05", "Quincena 05"),
  Q20("20", "Quincena 20"),
  ;

  companion object {
    fun fromId(id: String?): QuincenaType = if (id == "20") Q20 else Q05
  }
}

enum class WhatsAppProvider(val id: String, val label: String) {
  WHATABOT("whatabot", "Whatabot"),
  CALLMEBOT("callmebot", "CallMeBot"),
  TEXTMEFLOW("textmeflow", "TextMeFlow"),
  GREEN_API("green_api", "Green-API"),
  ;

  companion object {
    fun fromId(id: String?): WhatsAppProvider =
      entries.firstOrNull { it.id == id } ?: WHATABOT
  }
}

data class FixedExpenseItem(
  val id: String,
  val name: String,
  val valueText: String = "",
  val isPaidInWeb: Boolean = false,
  val isMonitored: Boolean = false,
  val isManual: Boolean = false,
  val isFixed: Boolean = false,
) {
  fun hasValidGastoAndValor(): Boolean {
    if (name.isBlank()) return false
    val parsed = ReminderLogic.parseValorAmount(valueText) ?: 0.0
    return parsed > 0.0
  }
}

data class AdditionalExpenseItem(
  val id: String,
  val name: String = "",
  val valueText: String = "",
  val isPaid: Boolean = false,
)

data class QuincenaScheduleConfig(
  val dueDay: Int,
  val startNormalDay: Int,
  val startAggressiveDay: Int,
  val normalHour: Int = 9,
  val normalMinute: Int = 0,
  val aggressiveTimesPerDay: Int = 3,
  val aggressiveHours: List<Int> = listOf(8, 14, 20),
  val aggressiveMinutes: List<Int> = listOf(0, 0, 0),
  val items: List<FixedExpenseItem> = emptyList(),
) {
  fun aggressiveSlots(): List<Pair<Int, Int>> {
    val baseHours = aggressiveHours.ifEmpty { listOf(8, 14, 20) }
    return baseHours.mapIndexed { idx, hour ->
      hour.coerceIn(0, 23) to aggressiveMinutes.getOrElse(idx) { 0 }.coerceIn(0, 59)
    }.distinct().sortedBy { it.first * 60 + it.second }
  }
}

data class ReminderSettings(
  val password: String? = null,
  val whatsappProvider: WhatsAppProvider = WhatsAppProvider.WHATABOT,
  val whatsappNumber: String = DEFAULT_WHATSAPP_NUMBER,
  val whatsappAutoSendEnabled: Boolean = true,
  val whatsappApiKey: String = "",
  val greenApiUrl: String = DEFAULT_GREEN_API_URL,
  val greenApiInstanceId: String = "",
  val greenApiToken: String = "",
  val lastWhatsappSendStatus: String = "",
  val syncedMonth: Int? = null,
  val syncedYear: Int? = null,
  val q05: QuincenaScheduleConfig = defaultQ05Config(),
  val q20: QuincenaScheduleConfig = defaultQ20Config(),
) {
  fun configFor(quincena: QuincenaType): QuincenaScheduleConfig =
    when (quincena) {
      QuincenaType.Q05 -> q05
      QuincenaType.Q20 -> q20
    }

  fun withConfig(quincena: QuincenaType, config: QuincenaScheduleConfig): ReminderSettings =
    when (quincena) {
      QuincenaType.Q05 -> copy(q05 = config)
      QuincenaType.Q20 -> copy(q20 = config)
    }

  fun targetYearMonth(): Pair<Int, Int>? {
    val month = syncedMonth
    val year = syncedYear
    return if (month != null && month in 1..12 && year != null && year in 2000..2100) {
      year to (month - 1)
    } else {
      null
    }
  }

  companion object {
    const val DEFAULT_WHATSAPP_NUMBER = "3202244036"
    const val DEFAULT_GREEN_API_URL = "https://api.green-api.com"

    fun defaultQ05Config(): QuincenaScheduleConfig =
      QuincenaScheduleConfig(
        dueDay = 10,
        startNormalDay = 6,
        startAggressiveDay = 9,
        normalHour = 9,
        normalMinute = 0,
        aggressiveTimesPerDay = 3,
        aggressiveHours = listOf(8, 14, 20),
        items = emptyList(),
      )

    fun defaultQ20Config(): QuincenaScheduleConfig =
      QuincenaScheduleConfig(
        dueDay = 25,
        startNormalDay = 21,
        startAggressiveDay = 24,
        normalHour = 9,
        normalMinute = 0,
        aggressiveTimesPerDay = 3,
        aggressiveHours = listOf(8, 14, 20),
        items = emptyList(),
      )
  }
}

object ReminderLogic {
  const val OVERDUE_WINDOW_MILLIS = 43_200_000L

  fun defaultAggressiveHours(timesPerDay: Int): List<Int> {
    val count = timesPerDay.coerceIn(3, 12)
    if (count == 3) return listOf(8, 14, 20)
    val startHour = 7
    val endHour = 21
    val span = (endHour - startHour).toFloat()
    return (0 until count)
      .map { idx -> (startHour + (idx * span / (count - 1))).roundToInt().coerceIn(0, 23) }
      .distinct()
  }

  fun isDayInRange(day: Int, startDay: Int, endDay: Int): Boolean {
    return if (startDay <= endDay) {
      day in startDay..endDay
    } else {
      day >= startDay || day <= endDay
    }
  }

  private fun dateKey(cal: Calendar): Int {
    val year = cal.get(Calendar.YEAR)
    val month = cal.get(Calendar.MONTH) + 1
    val day = cal.get(Calendar.DAY_OF_MONTH)
    return year * 10000 + month * 100 + day
  }

  private fun midnightCopy(cal: Calendar): Calendar =
    (cal.clone() as Calendar).apply {
      set(Calendar.HOUR_OF_DAY, 0)
      set(Calendar.MINUTE, 0)
      set(Calendar.SECOND, 0)
      set(Calendar.MILLISECOND, 0)
    }

  private fun resolveScheduleDateRange(
    config: QuincenaScheduleConfig,
    yearMonth: Pair<Int, Int>,
  ): Triple<Calendar, Calendar, Calendar> {
    val (year, monthZeroBased) = yearMonth
    val monthStart = Calendar.getInstance().apply {
      set(Calendar.YEAR, year)
      set(Calendar.MONTH, monthZeroBased)
      set(Calendar.DAY_OF_MONTH, 1)
      set(Calendar.HOUR_OF_DAY, 0)
      set(Calendar.MINUTE, 0)
      set(Calendar.SECOND, 0)
      set(Calendar.MILLISECOND, 0)
    }
    val maxDay = monthStart.getActualMaximum(Calendar.DAY_OF_MONTH)
    val clampedDue = config.dueDay.coerceIn(1, maxDay)
    val dueCal = (monthStart.clone() as Calendar).apply {
      set(Calendar.DAY_OF_MONTH, clampedDue)
    }

    fun resolveStart(rawStartDay: Int): Calendar {
      return if (rawStartDay <= clampedDue) {
        (monthStart.clone() as Calendar).apply {
          set(Calendar.DAY_OF_MONTH, rawStartDay.coerceIn(1, maxDay))
        }
      } else {
        (monthStart.clone() as Calendar).apply {
          add(Calendar.MONTH, -1)
          val prevMax = getActualMaximum(Calendar.DAY_OF_MONTH)
          set(Calendar.DAY_OF_MONTH, rawStartDay.coerceIn(1, prevMax))
        }
      }
    }

    return Triple(
      resolveStart(config.startNormalDay),
      resolveStart(config.startAggressiveDay),
      dueCal,
    )
  }

  private fun buildTargetCalendar(
    dayOfMonth: Int,
    referenceNow: Calendar,
    yearMonth: Pair<Int, Int>?,
  ): Calendar {
    val cal = (referenceNow.clone() as Calendar)
    if (yearMonth != null) {
      cal.set(Calendar.DAY_OF_MONTH, 1)
      cal.set(Calendar.YEAR, yearMonth.first)
      cal.set(Calendar.MONTH, yearMonth.second)
    }
    val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    cal.set(Calendar.DAY_OF_MONTH, dayOfMonth.coerceIn(1, maxDay))
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal
  }

  fun calculateDaysRemaining(
    now: Calendar,
    config: QuincenaScheduleConfig,
    targetYearMonth: Pair<Int, Int>? = null,
  ): Int {
    if (targetYearMonth != null) {
      val dueCal = resolveScheduleDateRange(config, targetYearMonth).third
      val nowMid = midnightCopy(now)
      val diffMs = (dueCal.timeInMillis - nowMid.timeInMillis).toDouble()
      return round(diffMs / 86_400_000.0).toInt()
    }
    val today = now.get(Calendar.DAY_OF_MONTH)
    val maxDayInMonth = now.getActualMaximum(Calendar.DAY_OF_MONTH)
    val clampedDue = config.dueDay.coerceIn(1, maxDayInMonth)
    return if (config.startNormalDay > config.dueDay && today >= config.startNormalDay) {
      (maxDayInMonth - today) + clampedDue
    } else {
      clampedDue - today
    }
  }

  fun unpaidMonitoredItems(config: QuincenaScheduleConfig): List<FixedExpenseItem> =
    config.items.filter { it.isMonitored && !it.isPaidInWeb && it.name.isNotBlank() }

  fun isAggressiveDay(dayOfMonth: Int, config: QuincenaScheduleConfig): Boolean =
    isDayInRange(dayOfMonth, config.startAggressiveDay, config.dueDay)

  fun isNormalDay(dayOfMonth: Int, config: QuincenaScheduleConfig): Boolean =
    !isAggressiveDay(dayOfMonth, config) &&
      isDayInRange(dayOfMonth, config.startNormalDay, config.dueDay)

  fun isAggressiveOnDate(
    date: Calendar,
    config: QuincenaScheduleConfig,
    targetYearMonth: Pair<Int, Int>? = null,
  ): Boolean {
    if (targetYearMonth == null) {
      return isAggressiveDay(date.get(Calendar.DAY_OF_MONTH), config)
    }
    val (_, startAgg, due) = resolveScheduleDateRange(config, targetYearMonth)
    val k = dateKey(date)
    return k in dateKey(startAgg)..dateKey(due)
  }

  fun isNormalOnDate(
    date: Calendar,
    config: QuincenaScheduleConfig,
    targetYearMonth: Pair<Int, Int>? = null,
  ): Boolean {
    if (targetYearMonth == null) {
      return isNormalDay(date.get(Calendar.DAY_OF_MONTH), config)
    }
    if (isAggressiveOnDate(date, config, targetYearMonth)) return false
    val (startNormal, _, due) = resolveScheduleDateRange(config, targetYearMonth)
    val k = dateKey(date)
    return k in dateKey(startNormal)..dateKey(due)
  }

  fun activeScheduledSlotForNow(
    config: QuincenaScheduleConfig,
    now: Calendar = Calendar.getInstance(),
    targetYearMonth: Pair<Int, Int>? = null,
  ): Pair<Int, Int>? {
    if (unpaidMonitoredItems(config).isEmpty()) return null
    val nowHour = now.get(Calendar.HOUR_OF_DAY)
    val nowMinute = now.get(Calendar.MINUTE)
    val candidateTimes: List<Pair<Int, Int>> =
      if (targetYearMonth != null) {
        when {
          isAggressiveOnDate(now, config, targetYearMonth) ->
            config.aggressiveSlots().distinct().sortedBy { it.first * 60 + it.second }
          isNormalOnDate(now, config, targetYearMonth) ->
            listOf(config.normalHour.coerceIn(0, 23) to config.normalMinute.coerceIn(0, 59))
          else -> emptyList()
        }
      } else {
        val maxDay = now.getActualMaximum(Calendar.DAY_OF_MONTH)
        val dayOfMonth = now.get(Calendar.DAY_OF_MONTH)
        val effectiveConfig =
          config.copy(
            dueDay = config.dueDay.coerceIn(1, maxDay),
            startNormalDay = config.startNormalDay.coerceIn(1, maxDay),
            startAggressiveDay = config.startAggressiveDay.coerceIn(1, maxDay),
          )
        when {
          isAggressiveDay(dayOfMonth, effectiveConfig) ->
            effectiveConfig.aggressiveSlots().distinct().sortedBy { it.first * 60 + it.second }
          isNormalDay(dayOfMonth, effectiveConfig) ->
            listOf(effectiveConfig.normalHour.coerceIn(0, 23) to effectiveConfig.normalMinute.coerceIn(0, 59))
          else -> emptyList()
        }
      }
    return candidateTimes.firstOrNull { (h, m) -> h == nowHour && m == nowMinute }
  }

  fun buildSlotKey(
    quincena: QuincenaType,
    cal: Calendar,
  ): String {
    val year = cal.get(Calendar.YEAR)
    val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
    val hour = cal.get(Calendar.HOUR_OF_DAY)
    val minute = cal.get(Calendar.MINUTE)
    return "${quincena.id}_${year}_${dayOfYear}_${hour}_$minute"
  }

  fun computeNextTriggerMillis(
    config: QuincenaScheduleConfig,
    now: Calendar = Calendar.getInstance(),
    minLeadMillis: Long = 200L,
    targetYearMonth: Pair<Int, Int>? = null,
  ): Long? {
    if (unpaidMonitoredItems(config).isEmpty()) return null

    val nowMillis = now.timeInMillis
    val aggressiveSlots = config.aggressiveSlots()

    if (targetYearMonth != null) {
      val (startNormal, startAgg, dueCal) = resolveScheduleDateRange(config, targetYearMonth)
      val probe = if (dateKey(now) < dateKey(startNormal)) {
        midnightCopy(startNormal)
      } else {
        (now.clone() as Calendar).apply {
          set(Calendar.SECOND, 0)
          set(Calendar.MILLISECOND, 0)
        }
      }
      val dueKey = dateKey(dueCal)
      val aggStartKey = dateKey(startAgg)
      val normalStartKey = dateKey(startNormal)
      val dayCal = (probe.clone() as Calendar)
      while (dateKey(dayCal) <= dueKey) {
        val dk = dateKey(dayCal)
        val candidateTimes = when {
          dk in aggStartKey..dueKey -> aggressiveSlots
          dk in normalStartKey..dueKey ->
            listOf(config.normalHour.coerceIn(0, 23) to config.normalMinute.coerceIn(0, 59))
          else -> emptyList()
        }
        for ((hour, minute) in candidateTimes) {
          val candidate = (dayCal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
          }
          if (candidate.timeInMillis > nowMillis + minLeadMillis) {
            return candidate.timeInMillis
          }
        }
        dayCal.add(Calendar.DAY_OF_YEAR, 1)
      }
      return null
    }

    val probe = (now.clone() as Calendar).apply {
      set(Calendar.SECOND, 0)
      set(Calendar.MILLISECOND, 0)
    }

    for (dayOffset in 0..45) {
      val dayCal = (probe.clone() as Calendar).apply {
        add(Calendar.DAY_OF_YEAR, dayOffset)
      }
      val maxDay = dayCal.getActualMaximum(Calendar.DAY_OF_MONTH)
      val dayOfMonth = dayCal.get(Calendar.DAY_OF_MONTH)
      val effectiveConfig =
        config.copy(
          dueDay = config.dueDay.coerceIn(1, maxDay),
          startNormalDay = config.startNormalDay.coerceIn(1, maxDay),
          startAggressiveDay = config.startAggressiveDay.coerceIn(1, maxDay),
        )

      val candidateTimes: List<Pair<Int, Int>> =
        when {
          isAggressiveDay(dayOfMonth, effectiveConfig) -> aggressiveSlots
          isNormalDay(dayOfMonth, effectiveConfig) ->
            listOf(effectiveConfig.normalHour.coerceIn(0, 23) to effectiveConfig.normalMinute.coerceIn(0, 59))
          else -> emptyList()
        }

      for ((hour, minute) in candidateTimes) {
        val candidate = (dayCal.clone() as Calendar).apply {
          set(Calendar.HOUR_OF_DAY, hour)
          set(Calendar.MINUTE, minute)
          set(Calendar.SECOND, 0)
          set(Calendar.MILLISECOND, 0)
        }
        if (candidate.timeInMillis > nowMillis + minLeadMillis) {
          return candidate.timeInMillis
        }
      }
    }
    return null
  }

  fun nextScheduledAlarm(
    settings: ReminderSettings,
    now: Calendar = Calendar.getInstance(),
  ): Pair<QuincenaType, Long>? {
    val targetYm = settings.targetYearMonth()
    val q05Next = computeNextTriggerMillis(settings.q05, now, targetYearMonth = targetYm)
      ?.let { QuincenaType.Q05 to it }
    val q20Next = computeNextTriggerMillis(settings.q20, now, targetYearMonth = targetYm)
      ?.let { QuincenaType.Q20 to it }
    return listOfNotNull(q05Next, q20Next).minByOrNull { it.second }
  }

  fun resolveOverdueScheduledCalendar(
    lastScheduledTriggerMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
  ): Calendar? {
    if (lastScheduledTriggerMillis <= 0L) return null
    val elapsed = nowMillis - lastScheduledTriggerMillis
    if (elapsed < 0L || elapsed > OVERDUE_WINDOW_MILLIS) return null
    return Calendar.getInstance().apply {
      timeInMillis = lastScheduledTriggerMillis
    }
  }

  private fun spanishMonthName(monthZeroBased: Int): String =
    when (monthZeroBased) {
      Calendar.JANUARY -> "enero"
      Calendar.FEBRUARY -> "febrero"
      Calendar.MARCH -> "marzo"
      Calendar.APRIL -> "abril"
      Calendar.MAY -> "mayo"
      Calendar.JUNE -> "junio"
      Calendar.JULY -> "julio"
      Calendar.AUGUST -> "agosto"
      Calendar.SEPTEMBER -> "septiembre"
      Calendar.OCTOBER -> "octubre"
      Calendar.NOVEMBER -> "noviembre"
      Calendar.DECEMBER -> "diciembre"
      else -> ""
    }

  private fun spanishWeekdayName(dayOfWeek: Int): String =
    when (dayOfWeek) {
      Calendar.SUNDAY -> "domingo"
      Calendar.MONDAY -> "lunes"
      Calendar.TUESDAY -> "martes"
      Calendar.WEDNESDAY -> "miércoles"
      Calendar.THURSDAY -> "jueves"
      Calendar.FRIDAY -> "viernes"
      Calendar.SATURDAY -> "sábado"
      else -> ""
    }

  fun formatMonthYearLabel(
    targetYearMonth: Pair<Int, Int>?,
    referenceNow: Calendar = Calendar.getInstance(),
  ): String {
    val year = targetYearMonth?.first ?: referenceNow.get(Calendar.YEAR)
    val monthZero = targetYearMonth?.second ?: referenceNow.get(Calendar.MONTH)
    return "${spanishMonthName(monthZero)} de $year"
  }

  fun formatDueDateCalendarText(
    dueDay: Int,
    referenceNow: Calendar = Calendar.getInstance(),
    targetYearMonth: Pair<Int, Int>? = null,
  ): String {
    val cal = buildTargetCalendar(dueDay, referenceNow, targetYearMonth)
    val day = cal.get(Calendar.DAY_OF_MONTH)
    val weekday = spanishWeekdayName(cal.get(Calendar.DAY_OF_WEEK))
    val month = spanishMonthName(cal.get(Calendar.MONTH))
    val year = cal.get(Calendar.YEAR)
    return "Fecha límite: mes $month, día $day ($weekday), año $year"
  }

  fun formatStartDayCalendarText(
    startDay: Int,
    referenceNow: Calendar = Calendar.getInstance(),
    targetYearMonth: Pair<Int, Int>? = null,
    dueDay: Int? = null,
  ): String {
    val cal = buildTargetCalendar(startDay, referenceNow, targetYearMonth)
    val day = cal.get(Calendar.DAY_OF_MONTH)
    val weekday = spanishWeekdayName(cal.get(Calendar.DAY_OF_WEEK))
    val month = spanishMonthName(cal.get(Calendar.MONTH))
    val year = cal.get(Calendar.YEAR)
    val calKey = dateKey(cal)
    val nowKey = dateKey(referenceNow)
    val duePassed = dueDay != null &&
      dateKey(buildTargetCalendar(dueDay, referenceNow, targetYearMonth)) < nowKey

    return when {
      calKey > nowKey -> "Se activará el $weekday $day de $month de $year"
      calKey == nowKey -> "Se activa hoy $weekday $day de $month de $year"
      duePassed -> "Fecha pasada: $weekday $day de $month de $year"
      else -> "Se activó el $weekday $day de $month de $year (ya está activa)"
    }
  }

  fun formatHourMinute12h(hour24: Int, minute: Int): String {
    val h = hour24.coerceIn(0, 23)
    val m = minute.coerceIn(0, 59)
    val amPm = if (h < 12) "AM" else "PM"
    val h12 = when {
      h == 0 -> 12
      h > 12 -> h - 12
      else -> h
    }
    return String.format(Locale.ROOT, "%02d:%02d %s", h12, m, amPm)
  }

  fun formatNormalAlarmSubtitle(
    quincena: QuincenaType,
    config: QuincenaScheduleConfig,
    referenceNow: Calendar = Calendar.getInstance(),
    targetYearMonth: Pair<Int, Int>? = null,
  ): String {
    val timeLabel = formatHourMinute12h(config.normalHour, config.normalMinute)
    if (isNormalOnDate(referenceNow, config, targetYearMonth)) {
      return "${quincena.label} • ACTIVA HOY • $timeLabel (del día ${config.startNormalDay} al ${config.dueDay})"
    }
    val todayDay = referenceNow.get(Calendar.DAY_OF_MONTH)
    val todayMonthName = spanishMonthName(referenceNow.get(Calendar.MONTH))
    val targetLabel = formatMonthYearLabel(targetYearMonth, referenceNow)
    val isCurrentMonth = targetYearMonth == null ||
      (targetYearMonth.first == referenceNow.get(Calendar.YEAR) &&
        targetYearMonth.second == referenceNow.get(Calendar.MONTH))
    if (isCurrentMonth) {
      return "${quincena.label} • Inactiva hoy ($todayDay de $todayMonthName) • del día ${config.startNormalDay} al ${config.dueDay}"
    }
    val (startNormal, _, dueCal) = resolveScheduleDateRange(config, targetYearMonth!!)
    return if (dateKey(dueCal) < dateKey(referenceNow)) {
      "${quincena.label} • Mes finalizado ($targetLabel) • del día ${config.startNormalDay} al ${config.dueDay}"
    } else {
      "${quincena.label} • Programada del ${startNormal.get(Calendar.DAY_OF_MONTH)} al ${dueCal.get(Calendar.DAY_OF_MONTH)} de $targetLabel (hoy es $todayDay de $todayMonthName)"
    }
  }

  fun formatAggressiveAlarmSubtitle(
    quincena: QuincenaType,
    config: QuincenaScheduleConfig,
    referenceNow: Calendar = Calendar.getInstance(),
    targetYearMonth: Pair<Int, Int>? = null,
  ): String {
    if (isAggressiveOnDate(referenceNow, config, targetYearMonth)) {
      return "${quincena.label} • ACTIVA HOY • del día ${config.startAggressiveDay} al ${config.dueDay}"
    }
    val todayDay = referenceNow.get(Calendar.DAY_OF_MONTH)
    val todayMonthName = spanishMonthName(referenceNow.get(Calendar.MONTH))
    val targetLabel = formatMonthYearLabel(targetYearMonth, referenceNow)
    val isCurrentMonth = targetYearMonth == null ||
      (targetYearMonth.first == referenceNow.get(Calendar.YEAR) &&
        targetYearMonth.second == referenceNow.get(Calendar.MONTH))
    if (isCurrentMonth) {
      return "${quincena.label} • Inactiva hoy ($todayDay de $todayMonthName) • del día ${config.startAggressiveDay} al ${config.dueDay}"
    }
    val (_, startAgg, dueCal) = resolveScheduleDateRange(config, targetYearMonth!!)
    return if (dateKey(dueCal) < dateKey(referenceNow)) {
      "${quincena.label} • Mes finalizado ($targetLabel) • del día ${config.startAggressiveDay} al ${config.dueDay}"
    } else {
      "${quincena.label} • Programada del ${startAgg.get(Calendar.DAY_OF_MONTH)} al ${dueCal.get(Calendar.DAY_OF_MONTH)} de $targetLabel (hoy es $todayDay de $todayMonthName)"
    }
  }

  internal fun parseValorAmount(rawValue: String): Double? {
    val cleaned = rawValue.replace(Regex("[^0-9.,]"), "").trim()
    if (cleaned.isEmpty()) return null
    val lastDot = cleaned.lastIndexOf('.')
    val lastComma = cleaned.lastIndexOf(',')
    val normalized =
      when {
        lastDot >= 0 && lastComma >= 0 -> {
          if (lastDot > lastComma) {
            cleaned.replace(",", "")
          } else {
            cleaned.replace(".", "").replace(',', '.')
          }
        }
        lastDot >= 0 -> {
          val dotCount = cleaned.count { it == '.' }
          val decimals = cleaned.length - lastDot - 1
          if (dotCount <= 1 && decimals != 3) {
            cleaned
          } else {
            cleaned.replace(".", "")
          }
        }
        lastComma >= 0 -> {
          val commaCount = cleaned.count { it == ',' }
          val decimals = cleaned.length - lastComma - 1
          if (commaCount <= 1 && decimals != 3) {
            cleaned.replace(',', '.')
          } else {
            cleaned.replace(",", "")
          }
        }
        else -> cleaned
      }
    return normalized.toDoubleOrNull()
  }

  internal fun formatTotalAmount(amount: Double): String {
    val symbols = DecimalFormatSymbols(Locale.ROOT).apply {
      groupingSeparator = '.'
      decimalSeparator = ','
    }
    val isWhole = abs(amount - amount.roundToLong().toDouble()) < 0.005
    val pattern = if (isWhole) "#,##0" else "#,##0.##"
    val df = DecimalFormat(pattern, symbols)
    val formatted = if (isWhole) df.format(amount.roundToLong()) else df.format(amount)
    return "$ $formatted"
  }

  fun findTotalSpanRange(message: String): IntRange? {
    val start = message.indexOf("Total:")
    if (start < 0) return null
    val starIdx = message.indexOf('*', startIndex = start)
    val newlineIdx = message.indexOf('\n', startIndex = start)
    val lineEnd = if (newlineIdx >= 0) newlineIdx else message.length
    val end = if (starIdx in (start + 1) until lineEnd) starIdx else lineEnd
    return if (end > start) start until end else null
  }

  private fun expenseEmoji(name: String): String {
    val n = name.lowercase(Locale.ROOT)
    return when {
      n.contains("luz") || n.contains("energ") || n.contains("electr") -> "💡"
      n.contains("agua") || n.contains("acued") -> "💧"
      n.contains("gas") -> "🔥"
      n.contains("cel") || n.contains("inter") || n.contains("wifi") || n.contains("plan") -> "📱"
      n.contains("arriend") || n.contains("casa") || n.contains("alquil") -> "🏠"
      n.contains("almuerz") || n.contains("comida") || n.contains("mercad") -> "🍽️"
      n.contains("prest") || n.contains("cuota") || n.contains("tarjet") || n.contains("banco") -> "💳"
      else -> "📌"
    }
  }

  private fun formatValorText(rawValue: String): String {
    val clean = rawValue.trim()
    if (clean.isEmpty()) return "sin valor"
    return if (clean.startsWith("$")) clean else "$$clean"
  }

  fun buildReminderMessage(
    quincena: QuincenaType,
    pendingItems: List<FixedExpenseItem>,
    daysRemaining: Int,
    dueDay: Int,
    targetYearMonth: Pair<Int, Int>? = null,
  ): String {
    val activeItems = pendingItems.filter { it.name.isNotBlank() }

    val daysNote =
      when {
        daysRemaining > 1 -> "faltan $daysRemaining días"
        daysRemaining == 1 -> "falta 1 día"
        daysRemaining == 0 -> "¡hoy es el último día!"
        else -> "¡vencido hace ${-daysRemaining} día(s)!"
      }

    val bodyBlock =
      when (activeItems.size) {
        0 -> "⚠️ *¡RECUERDA PAGAR TUS GASTOS!*"
        1 -> {
          val item = activeItems.first()
          val emoji = expenseEmoji(item.name)
          val upperName = item.name.trim().uppercase(Locale.getDefault())
          val valor = formatValorText(item.valueText)
          "$emoji⚠️ *¡RECUERDA PAGAR $upperName, valor: $valor!* $emoji"
        }
        else -> {
          val lines =
            activeItems.joinToString("\n") { item ->
              val emoji = expenseEmoji(item.name)
              val upperName = item.name.trim().uppercase(Locale.getDefault())
              val valor = formatValorText(item.valueText)
              "$emoji *$upperName*, valor: $valor"
            }
          "⚠️ *¡RECUERDA PAGAR ESTOS GASTOS!*\n\n$lines"
        }
      }

    val amounts = activeItems.mapNotNull { parseValorAmount(it.valueText) }
    val totalLine =
      if (amounts.isNotEmpty()) {
        "\n\n💰 Total: ${formatTotalAmount(amounts.sum())}"
      } else {
        ""
      }

    val dueDateLabel =
      if (targetYearMonth != null) {
        "día $dueDay de ${spanishMonthName(targetYearMonth.second)} de ${targetYearMonth.first}"
      } else {
        "día $dueDay"
      }

    return "🚨⏰ *¡ALARMA!* ⏰🚨\n\n$bodyBlock\n\n📅 Fecha límite: $dueDateLabel (${quincena.label} • $daysNote)$totalLine"
  }

  fun normalizeWhatsAppDigits(rawPhone: String): String {
    val digits = rawPhone.filter { it.isDigit() }
    if (digits.isBlank()) return "57${ReminderSettings.DEFAULT_WHATSAPP_NUMBER}"
    return if (digits.length == 10 && digits.startsWith("3")) {
      "57$digits"
    } else {
      digits
    }
  }
}
