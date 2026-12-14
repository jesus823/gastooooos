package com.example.reminders

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class WebScrapedItem(
  val name: String,
  val valueText: String,
  val isPaid: Boolean,
  val isFixed: Boolean = false,
)

class ReminderStorage(context: Context) {

  private val prefs =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun loadSettings(): ReminderSettings {
    ensureCleanSchema()
    val raw = prefs.getString(KEY_SETTINGS_JSON, null) ?: return ReminderSettings()
    return runCatching { decodeSettings(JSONObject(raw)) }
      .getOrDefault(ReminderSettings())
  }

  private fun ensureCleanSchema() {
    val version = prefs.getInt(KEY_SCHEMA_VERSION, 1)
    if (version < CURRENT_SCHEMA_VERSION) {
      val raw = prefs.getString(KEY_SETTINGS_JSON, null)
      val current =
        raw?.let { runCatching { decodeSettings(JSONObject(it)) }.getOrNull() }
          ?: ReminderSettings()
      val sanitized =
        current.copy(
          q05 = current.q05.copy(items = current.q05.items.filter { it.name.isNotBlank() }),
          q20 = current.q20.copy(items = current.q20.items.filter { it.name.isNotBlank() }),
        )
      saveSettings(sanitized)
      prefs.edit().putInt(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION).apply()
    }
  }

  fun saveSettings(settings: ReminderSettings) {
    val json = encodeSettings(settings).toString()
    prefs.edit().putString(KEY_SETTINGS_JSON, json).apply()
    val key = monthKey(settings.syncedYear, settings.syncedMonth)
    if (key != null) {
      saveMonthlyItems(key, settings.q05.items, settings.q20.items)
    }
  }

  fun switchSyncedMonth(
    targetMonth: Int,
    targetYear: Int,
  ): ReminderSettings {
    val current = loadSettings()
    val oldKey = monthKey(current.syncedYear, current.syncedMonth)
    val newKey = monthKey(targetYear, targetMonth)
    if (oldKey == newKey) {
      return current
    }
    if (oldKey != null) {
      saveMonthlyItems(oldKey, current.q05.items, current.q20.items)
    }
    val savedForNewMonth = newKey?.let { loadMonthlyItems(it) }
    val nextQ05Items = savedForNewMonth?.first ?: if (oldKey == null) current.q05.items else emptyList()
    val nextQ20Items = savedForNewMonth?.second ?: if (oldKey == null) current.q20.items else emptyList()
    val updated =
      current.copy(
        syncedMonth = targetMonth,
        syncedYear = targetYear,
        q05 = current.q05.copy(items = nextQ05Items),
        q20 = current.q20.copy(items = nextQ20Items),
      )
    saveSettings(updated)
    return updated
  }

  fun getLastUserEditAtMillis(): Long = prefs.getLong(KEY_LAST_USER_EDIT_MS, 0L)

  fun markUserEdited(timestampMillis: Long = System.currentTimeMillis()): Long {
    prefs.edit().putLong(KEY_LAST_USER_EDIT_MS, timestampMillis).apply()
    return timestampMillis
  }

  fun getLastCloudSyncedAtMillis(): Long = prefs.getLong(KEY_LAST_CLOUD_SYNC_MS, 0L)

  fun getLastPushedLocalEditAtMillis(): Long =
    prefs.getLong(KEY_LAST_PUSHED_LOCAL_EDIT_MS, getLastCloudSyncedAtMillis())

  fun getLastCloudUserId(): String? = prefs.getString(KEY_LAST_CLOUD_USER_ID, null)

  fun getLastCloudEmail(): String? = prefs.getString(KEY_LAST_CLOUD_EMAIL, null)

  fun markCloudPushSucceeded(
    userId: String,
    userEmail: String?,
    updatedAtMillis: Long,
    pushedLocalEditMillis: Long = getLastUserEditAtMillis(),
  ) {
    val editor = prefs.edit()
      .putString(KEY_LAST_CLOUD_USER_ID, userId)
      .putLong(KEY_LAST_CLOUD_SYNC_MS, updatedAtMillis)
      .putLong(KEY_LAST_PUSHED_LOCAL_EDIT_MS, pushedLocalEditMillis)
    if (!userEmail.isNullOrBlank()) {
      editor.putString(KEY_LAST_CLOUD_EMAIL, userEmail)
    }
    editor.apply()
  }

  fun hasLocalUserCustomization(): Boolean {
    val current = loadSettings()
    val defaults = ReminderSettings()
    if (!current.password.isNullOrBlank()) return true
    if (getLastUserEditAtMillis() > 0L) return true
    if (current.whatsappNumber != defaults.whatsappNumber) return true
    if (current.whatsappProvider != defaults.whatsappProvider) return true
    if (!current.whatsappAutoSendEnabled) return true
    if (configScheduleDiffers(current.q05, defaults.q05)) return true
    if (configScheduleDiffers(current.q20, defaults.q20)) return true
    if (current.q05.items.any { it.isMonitored }) return true
    if (current.q20.items.any { it.isMonitored }) return true

    val rawMonthly = prefs.getString(KEY_MONTHLY_ITEMS_JSON, null)
    val monthlyRoot =
      rawMonthly?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return false
    val keys = monthlyRoot.keys()
    while (keys.hasNext()) {
      val mObj = monthlyRoot.optJSONObject(keys.next()) ?: continue
      val q05 = decodeItemsArray(mObj.optJSONArray("q05"))
      val q20 = decodeItemsArray(mObj.optJSONArray("q20"))
      val adicionales = decodeAdditionalItemsArray(mObj.optJSONArray("adicionales"))
      if (q05.any { it.isMonitored } || q20.any { it.isMonitored } || adicionales.isNotEmpty()) {
        return true
      }
    }
    return false
  }

  private fun configScheduleDiffers(
    a: QuincenaScheduleConfig,
    b: QuincenaScheduleConfig,
  ): Boolean =
    a.dueDay != b.dueDay ||
      a.startNormalDay != b.startNormalDay ||
      a.startAggressiveDay != b.startAggressiveDay ||
      a.normalHour != b.normalHour ||
      a.normalMinute != b.normalMinute ||
      a.aggressiveTimesPerDay != b.aggressiveTimesPerDay ||
      a.aggressiveHours != b.aggressiveHours ||
      a.aggressiveMinutes != b.aggressiveMinutes

  fun exportCloudPayload(): Pair<JSONObject, JSONObject> {
    val current = loadSettings()
    val settingsJson =
      encodeSettings(current).apply {
        remove("lastWhatsappSendStatus")
      }
    val monthlyRoot =
      runCatching {
        val raw = prefs.getString(KEY_MONTHLY_ITEMS_JSON, null)
        if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
      }.getOrElse { JSONObject() }

    val activeKey = monthKey(current.syncedYear, current.syncedMonth)
    if (activeKey != null) {
      val existingObj = monthlyRoot.optJSONObject(activeKey)
      val updatedObj =
        JSONObject().apply {
          put("q05", encodeItemsArray(current.q05.items))
          put("q20", encodeItemsArray(current.q20.items))
          if (existingObj != null && existingObj.has("adicionales")) {
            put("adicionales", existingObj.optJSONArray("adicionales") ?: JSONArray())
            val ts = existingObj.optLong("adicionalesUpdatedAt", 0L)
            if (ts > 0L) put("adicionalesUpdatedAt", ts)
          }
        }
      monthlyRoot.put(activeKey, updatedObj)
    }
    return settingsJson to monthlyRoot
  }

  fun applyCloudRecord(
    record: CloudAlarmRecord,
    fallbackEmail: String = "",
  ): ReminderSettings {
    val local = loadSettings()
    val decodedCloud =
      runCatching { decodeSettings(record.settingsJson) }.getOrElse { local }

    val targetMonth = local.syncedMonth ?: decodedCloud.syncedMonth
    val targetYear = local.syncedYear ?: decodedCloud.syncedYear
    val targetKey = monthKey(targetYear, targetMonth)

    val localMonthlyObj =
      runCatching {
        val raw = prefs.getString(KEY_MONTHLY_ITEMS_JSON, null)
        if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
      }.getOrElse { JSONObject() }

    if (targetKey != null && !localMonthlyObj.has(targetKey)) {
      localMonthlyObj.put(
        targetKey,
        JSONObject().apply {
          put("q05", encodeItemsArray(local.q05.items))
          put("q20", encodeItemsArray(local.q20.items))
        },
      )
    }

    val lastPushedLocalEditMs = getLastPushedLocalEditAtMillis()
    val cloudKeys = record.monthlyItemsJson.keys()
    while (cloudKeys.hasNext()) {
      val mKey = cloudKeys.next()
      val cloudMonthObj = record.monthlyItemsJson.optJSONObject(mKey) ?: continue
      val localMonthObj = localMonthlyObj.optJSONObject(mKey)

      val cloudQ05 = decodeItemsArray(cloudMonthObj.optJSONArray("q05"))
      val cloudQ20 = decodeItemsArray(cloudMonthObj.optJSONArray("q20"))
      val localQ05 = decodeItemsArray(localMonthObj?.optJSONArray("q05"))
      val localQ20 = decodeItemsArray(localMonthObj?.optJSONArray("q20"))

      val preferLocalPaidAndValue = mKey == targetKey
      val mergedQ05 = mergeCloudItemsOverLocal(cloudQ05, localQ05, preferLocalPaidAndValue)
      val mergedQ20 = mergeCloudItemsOverLocal(cloudQ20, localQ20, preferLocalPaidAndValue)

      val hasCloudAdic = cloudMonthObj.has("adicionales")
      val cloudAdic = decodeAdditionalItemsArray(cloudMonthObj.optJSONArray("adicionales"))
      val localAdic = decodeAdditionalItemsArray(localMonthObj?.optJSONArray("adicionales"))
      val cloudAdicTs = cloudMonthObj.optLong("adicionalesUpdatedAt", record.updatedAtMillis)
      val localAdicTs = localMonthObj?.optLong("adicionalesUpdatedAt", 0L) ?: 0L
      val localMonthHasPending = localAdicTs > lastPushedLocalEditMs
      val (mergedAdic, mergedAdicTs) =
        when {
          localMonthHasPending && (!hasCloudAdic || localAdicTs > cloudAdicTs) -> localAdic to localAdicTs
          hasCloudAdic -> cloudAdic to cloudAdicTs
          else -> localAdic to localAdicTs
        }

      localMonthlyObj.put(
        mKey,
        JSONObject().apply {
          put("q05", encodeItemsArray(mergedQ05))
          put("q20", encodeItemsArray(mergedQ20))
          if (hasCloudAdic || mergedAdic.isNotEmpty() || mergedAdicTs > 0L) {
            put("adicionales", encodeAdditionalItemsArray(mergedAdic))
            if (mergedAdicTs > 0L) put("adicionalesUpdatedAt", mergedAdicTs)
          }
        },
      )
    }

    val targetMonthObj = targetKey?.let { localMonthlyObj.optJSONObject(it) }
    val finalQ05Items: List<FixedExpenseItem>
    val finalQ20Items: List<FixedExpenseItem>
    if (targetMonthObj != null) {
      finalQ05Items = decodeItemsArray(targetMonthObj.optJSONArray("q05"))
      finalQ20Items = decodeItemsArray(targetMonthObj.optJSONArray("q20"))
    } else {
      finalQ05Items =
        mergeCloudItemsOverLocal(
          decodedCloud.q05.items,
          local.q05.items,
          preferLocalPaidAndValue = true,
        )
      finalQ20Items =
        mergeCloudItemsOverLocal(
          decodedCloud.q20.items,
          local.q20.items,
          preferLocalPaidAndValue = true,
        )
    }

    val updated =
      decodedCloud.copy(
        password = decodedCloud.password ?: local.password,
        lastWhatsappSendStatus = local.lastWhatsappSendStatus,
        syncedMonth = targetMonth,
        syncedYear = targetYear,
        q05 = decodedCloud.q05.copy(items = finalQ05Items),
        q20 = decodedCloud.q20.copy(items = finalQ20Items),
      )

    prefs.edit()
      .putString(KEY_SETTINGS_JSON, encodeSettings(updated).toString())
      .putString(KEY_MONTHLY_ITEMS_JSON, localMonthlyObj.toString())
      .putString(KEY_LAST_CLOUD_USER_ID, record.userId)
      .putString(KEY_LAST_CLOUD_EMAIL, record.userEmail ?: fallbackEmail)
      .putLong(KEY_LAST_CLOUD_SYNC_MS, record.updatedAtMillis)
      .putLong(KEY_LAST_PUSHED_LOCAL_EDIT_MS, maxOf(lastPushedLocalEditMs, getLastUserEditAtMillis()))
      .apply()

    return updated
  }

  private fun mergeCloudItemsOverLocal(
    cloudItems: List<FixedExpenseItem>,
    localItems: List<FixedExpenseItem>,
    preferLocalPaidAndValue: Boolean,
  ): List<FixedExpenseItem> {
    if (cloudItems.isEmpty()) return localItems
    if (localItems.isEmpty()) return cloudItems

    val localByKey = localItems.associateBy { normalizeKey(it.name) }
    val seenKeys = mutableSetOf<String>()
    val result = mutableListOf<FixedExpenseItem>()

    for (cloudItem in cloudItems) {
      val key = normalizeKey(cloudItem.name)
      if (!seenKeys.add(key)) continue
      val localItem = localByKey[key]
      if (localItem != null) {
        val mergedValue =
          if (preferLocalPaidAndValue && localItem.valueText.isNotBlank()) {
            localItem.valueText
          } else {
            cloudItem.valueText.ifBlank { localItem.valueText }
          }
        val mergedPaid =
          if (preferLocalPaidAndValue) {
            localItem.isPaidInWeb
          } else {
            cloudItem.isPaidInWeb
          }
        result.add(
          localItem.copy(
            valueText = mergedValue,
            isPaidInWeb = mergedPaid,
            isMonitored = cloudItem.isMonitored && localItem.name.isNotBlank(),
            isFixed = localItem.isFixed || cloudItem.isFixed,
          ),
        )
      } else {
        result.add(cloudItem)
      }
    }

    for (localItem in localItems) {
      val key = normalizeKey(localItem.name)
      if (seenKeys.add(key)) {
        result.add(localItem)
      }
    }
    return result
  }

  fun updateLastWhatsappStatus(status: String): ReminderSettings {
    val updated = loadSettings().copy(lastWhatsappSendStatus = status)
    saveSettings(updated)
    return updated
  }

  fun mergeWebItems(
    quincena: QuincenaType,
    scrapedItems: List<WebScrapedItem>,
  ): ReminderSettings {
    val current = loadSettings()
    val existingConfig = current.configFor(quincena)
    val existingByKey = existingConfig.items.associateBy { normalizeKey(it.name) }

    val mergedSynced =
      scrapedItems
        .filter { it.name.isNotBlank() }
        .distinctBy { normalizeKey(it.name) }
        .map { scraped ->
          val key = normalizeKey(scraped.name)
          val prev = existingByKey[key]
          val candidate =
            FixedExpenseItem(
              id = prev?.id ?: "${quincena.id}_$key",
              name = scraped.name.trim(),
              valueText = scraped.valueText.trim(),
              isPaidInWeb = scraped.isPaid,
              isMonitored = false,
              isManual = false,
              isFixed = scraped.isFixed,
            )
          candidate.copy(
            isMonitored = (prev?.isMonitored == true) && candidate.name.isNotBlank(),
          )
        }

    val updatedConfig = existingConfig.copy(items = mergedSynced)
    val updatedSettings = current.withConfig(quincena, updatedConfig)
    saveSettings(updatedSettings)
    return updatedSettings
  }

  private fun normalizeKey(name: String): String =
    name.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

  private fun encodeSettings(settings: ReminderSettings): JSONObject {
    return JSONObject().apply {
      if (settings.password != null) {
        put("password", settings.password)
      }
      put("whatsappProvider", settings.whatsappProvider.id)
      put("whatsappNumber", settings.whatsappNumber)
      put("whatsappAutoSendEnabled", settings.whatsappAutoSendEnabled)
      put("whatsappApiKey", settings.whatsappApiKey)
      put("greenApiUrl", settings.greenApiUrl)
      put("greenApiInstanceId", settings.greenApiInstanceId)
      put("greenApiToken", settings.greenApiToken)
      put("lastWhatsappSendStatus", settings.lastWhatsappSendStatus)
      settings.syncedMonth?.let { put("syncedMonth", it) }
      settings.syncedYear?.let { put("syncedYear", it) }
      put("q05", encodeConfig(settings.q05))
      put("q20", encodeConfig(settings.q20))
    }
  }

  private fun encodeConfig(config: QuincenaScheduleConfig): JSONObject {
    return JSONObject().apply {
      put("dueDay", config.dueDay)
      put("startNormalDay", config.startNormalDay)
      put("startAggressiveDay", config.startAggressiveDay)
      put("normalHour", config.normalHour)
      put("normalMinute", config.normalMinute)
      put("aggressiveTimesPerDay", config.aggressiveTimesPerDay)
      put("aggressiveHours", JSONArray(config.aggressiveHours))
      put("aggressiveMinutes", JSONArray(config.aggressiveMinutes))
      put("items", encodeItemsArray(config.items))
    }
  }

  private fun encodeItemsArray(items: List<FixedExpenseItem>): JSONArray {
    return JSONArray().apply {
      items.forEach { item ->
        put(
          JSONObject().apply {
            put("id", item.id)
            put("name", item.name)
            put("valueText", item.valueText)
            put("isPaidInWeb", item.isPaidInWeb)
            put("isMonitored", item.isMonitored)
            put("isManual", item.isManual)
            put("isFixed", item.isFixed)
          },
        )
      }
    }
  }

  private fun decodeSettings(obj: JSONObject): ReminderSettings {
    val defaultQ05 = ReminderSettings.defaultQ05Config()
    val defaultQ20 = ReminderSettings.defaultQ20Config()
    val providerId =
      if (obj.has("whatsappProvider") && !obj.isNull("whatsappProvider")) {
        obj.optString("whatsappProvider", WhatsAppProvider.WHATABOT.id)
      } else {
        null
      }
    val password =
      if (obj.has("password") && !obj.isNull("password")) {
        obj.getString("password")
      } else {
        null
      }
    val syncedMonth =
      if (obj.has("syncedMonth") && !obj.isNull("syncedMonth")) {
        obj.optInt("syncedMonth").takeIf { it in 1..12 }
      } else {
        null
      }
    val syncedYear =
      if (obj.has("syncedYear") && !obj.isNull("syncedYear")) {
        obj.optInt("syncedYear").takeIf { it in 2000..2100 }
      } else {
        null
      }

    return ReminderSettings(
      password = password,
      whatsappProvider = WhatsAppProvider.fromId(providerId),
      whatsappNumber = obj.optString("whatsappNumber", ReminderSettings.DEFAULT_WHATSAPP_NUMBER),
      whatsappAutoSendEnabled = obj.optBoolean("whatsappAutoSendEnabled", true),
      whatsappApiKey = obj.optString("whatsappApiKey", ""),
      greenApiUrl = obj.optString("greenApiUrl", ReminderSettings.DEFAULT_GREEN_API_URL),
      greenApiInstanceId = obj.optString("greenApiInstanceId", ""),
      greenApiToken = obj.optString("greenApiToken", ""),
      lastWhatsappSendStatus = obj.optString("lastWhatsappSendStatus", ""),
      syncedMonth = syncedMonth,
      syncedYear = syncedYear,
      q05 = obj.optJSONObject("q05")?.let { decodeConfig(it, defaultQ05) } ?: defaultQ05,
      q20 = obj.optJSONObject("q20")?.let { decodeConfig(it, defaultQ20) } ?: defaultQ20,
    )
  }

  private fun decodeConfig(
    obj: JSONObject,
    fallback: QuincenaScheduleConfig,
  ): QuincenaScheduleConfig {
    val hoursArray = obj.optJSONArray("aggressiveHours")
    val hours =
      if (hoursArray != null) {
        (0 until hoursArray.length()).map { hoursArray.optInt(it, 9).coerceIn(0, 23) }
      } else {
        fallback.aggressiveHours
      }
    val resolvedHours = hours.ifEmpty { fallback.aggressiveHours }

    val minsArray = obj.optJSONArray("aggressiveMinutes")
    val minutes =
      List(resolvedHours.size) { idx ->
        minsArray?.optInt(idx, 0)?.coerceIn(0, 59) ?: 0
      }

    val items = decodeItemsArray(obj.optJSONArray("items"))

    return QuincenaScheduleConfig(
      dueDay = obj.optInt("dueDay", fallback.dueDay).coerceIn(1, 31),
      startNormalDay = obj.optInt("startNormalDay", fallback.startNormalDay).coerceIn(1, 31),
      startAggressiveDay = obj.optInt("startAggressiveDay", fallback.startAggressiveDay).coerceIn(1, 31),
      normalHour = obj.optInt("normalHour", fallback.normalHour).coerceIn(0, 23),
      normalMinute = obj.optInt("normalMinute", fallback.normalMinute).coerceIn(0, 59),
      aggressiveTimesPerDay = obj.optInt("aggressiveTimesPerDay", fallback.aggressiveTimesPerDay).coerceIn(3, 12),
      aggressiveHours = resolvedHours,
      aggressiveMinutes = minutes,
      items = items,
    )
  }

  private fun decodeItemsArray(itemsArray: JSONArray?): List<FixedExpenseItem> {
    if (itemsArray == null) return emptyList()
    return (0 until itemsArray.length()).mapNotNull { idx ->
      val itemObj = itemsArray.optJSONObject(idx) ?: return@mapNotNull null
      val name = itemObj.optString("name", "").trim()
      if (name.isEmpty()) return@mapNotNull null
      FixedExpenseItem(
        id = itemObj.optString("id", "item_$idx"),
        name = name,
        valueText = itemObj.optString("valueText", ""),
        isPaidInWeb = itemObj.optBoolean("isPaidInWeb", false),
        isMonitored = itemObj.optBoolean("isMonitored", false),
        isManual = itemObj.optBoolean("isManual", false),
        isFixed = itemObj.optBoolean("isFixed", false),
      )
    }
  }

  fun tryClaimFiredSlot(slotKey: String): Boolean {
    synchronized(slotLock) {
      val raw = prefs.getString(KEY_FIRED_SLOTS, null)
      val list =
        runCatching {
          if (raw.isNullOrBlank()) {
            mutableListOf()
          } else {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { idx -> arr.optString(idx) }.filter { it.isNotBlank() }.toMutableList()
          }
        }.getOrDefault(mutableListOf())

      if (list.contains(slotKey)) {
        return false
      }
      list.add(slotKey)
      val trimmed = if (list.size > 30) list.takeLast(30) else list
      prefs.edit().putString(KEY_FIRED_SLOTS, JSONArray(trimmed).toString()).commit()
      return true
    }
  }

  fun clearFiredSlot(slotKey: String) {
    synchronized(slotLock) {
      val raw = prefs.getString(KEY_FIRED_SLOTS, null) ?: return
      val list =
        runCatching {
          val arr = JSONArray(raw)
          MutableList(arr.length()) { idx -> arr.optString(idx) }
            .filter { it.isNotBlank() && it != slotKey }
        }.getOrDefault(emptyList())
      prefs.edit().putString(KEY_FIRED_SLOTS, JSONArray(list).toString()).commit()
    }
  }

  fun getLastScheduledTrigger(quincena: QuincenaType): Long =
    prefs.getLong("${KEY_LAST_TRIGGER_PREFIX}${quincena.id}", -1L)

  fun setLastScheduledTrigger(
    quincena: QuincenaType,
    triggerMillis: Long,
  ) {
    prefs.edit().putLong("${KEY_LAST_TRIGGER_PREFIX}${quincena.id}", triggerMillis).apply()
  }

  private fun monthKey(
    year: Int?,
    month: Int?,
  ): String? {
    if (year == null || month == null) return null
    if (year !in 2000..2100 || month !in 1..12) return null
    return String.format(Locale.ROOT, "%04d-%02d", year, month)
  }

  private fun loadMonthlyItems(monthKey: String): Pair<List<FixedExpenseItem>, List<FixedExpenseItem>>? {
    val raw = prefs.getString(KEY_MONTHLY_ITEMS_JSON, null) ?: return null
    val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
    val monthObj = root.optJSONObject(monthKey) ?: return null
    val q05 = decodeItemsArray(monthObj.optJSONArray("q05"))
    val q20 = decodeItemsArray(monthObj.optJSONArray("q20"))
    return q05 to q20
  }

  private fun saveMonthlyItems(
    monthKey: String,
    q05Items: List<FixedExpenseItem>,
    q20Items: List<FixedExpenseItem>,
  ) {
    val root =
      runCatching {
        val raw = prefs.getString(KEY_MONTHLY_ITEMS_JSON, null)
        if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
      }.getOrElse { JSONObject() }

    val existingObj = root.optJSONObject(monthKey)
    val monthObj =
      JSONObject().apply {
        put("q05", encodeItemsArray(q05Items))
        put("q20", encodeItemsArray(q20Items))
        if (existingObj != null && existingObj.has("adicionales")) {
          put("adicionales", existingObj.optJSONArray("adicionales") ?: JSONArray())
          val ts = existingObj.optLong("adicionalesUpdatedAt", 0L)
          if (ts > 0L) put("adicionalesUpdatedAt", ts)
        }
      }
    root.put(monthKey, monthObj)
    prefs.edit().putString(KEY_MONTHLY_ITEMS_JSON, root.toString()).apply()
  }

  fun isValidMonthKey(monthKey: String): Boolean = MONTH_KEY_REGEX.matches(monthKey.trim())

  fun loadAdditionalItems(monthKey: String): List<AdditionalExpenseItem> {
    val cleanKey = monthKey.trim()
    if (!isValidMonthKey(cleanKey)) return emptyList()
    val raw = prefs.getString(KEY_MONTHLY_ITEMS_JSON, null) ?: return emptyList()
    val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
    val monthObj = root.optJSONObject(cleanKey) ?: return emptyList()
    return decodeAdditionalItemsArray(monthObj.optJSONArray("adicionales"))
  }

  fun loadAdditionalItemsJson(monthKey: String): String =
    encodeAdditionalItemsArray(loadAdditionalItems(monthKey)).toString()

  fun saveAdditionalItems(
    monthKey: String,
    items: List<AdditionalExpenseItem>,
  ) {
    val cleanKey = monthKey.trim()
    if (!isValidMonthKey(cleanKey)) return
    val root =
      runCatching {
        val raw = prefs.getString(KEY_MONTHLY_ITEMS_JSON, null)
        if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
      }.getOrElse { JSONObject() }

    val existingObj = root.optJSONObject(cleanKey) ?: JSONObject()
    existingObj.put("adicionales", encodeAdditionalItemsArray(items))
    existingObj.put("adicionalesUpdatedAt", System.currentTimeMillis())
    root.put(cleanKey, existingObj)
    prefs.edit().putString(KEY_MONTHLY_ITEMS_JSON, root.toString()).apply()
  }

  fun saveAdditionalItemsJson(
    monthKey: String,
    itemsJson: String,
  ): List<AdditionalExpenseItem> {
    val cleanKey = monthKey.trim()
    if (!isValidMonthKey(cleanKey)) return emptyList()
    val parsed =
      runCatching { decodeAdditionalItemsArray(JSONArray(itemsJson)) }
        .getOrElse { return loadAdditionalItems(cleanKey) }
    saveAdditionalItems(cleanKey, parsed)
    return parsed
  }

  private fun encodeAdditionalItemsArray(items: List<AdditionalExpenseItem>): JSONArray {
    return JSONArray().apply {
      items.forEachIndexed { idx, item ->
        val cleanId = item.id.ifBlank { "adic_$idx" }
        put(
          JSONObject().apply {
            put("id", cleanId)
            put("name", item.name)
            put("valueText", item.valueText)
            put("isPaid", item.isPaid)
          },
        )
      }
    }
  }

  private fun decodeAdditionalItemsArray(itemsArray: JSONArray?): List<AdditionalExpenseItem> {
    if (itemsArray == null) return emptyList()
    return (0 until itemsArray.length()).mapNotNull { idx ->
      val obj = itemsArray.optJSONObject(idx) ?: return@mapNotNull null
      val id = obj.optString("id", "adic_$idx").ifBlank { "adic_$idx" }
      val name = obj.optString("name", "")
      val valueText = obj.optString("valueText", "")
      val isPaid = obj.optBoolean("isPaid", false)
      AdditionalExpenseItem(
        id = id,
        name = name,
        valueText = valueText,
        isPaid = isPaid,
      )
    }
  }

  companion object {
    private val slotLock = Any()
    private const val PREFS_NAME = "gastos_leydy_reminders"
    private const val KEY_SETTINGS_JSON = "settings_json"
    private const val KEY_SCHEMA_VERSION = "schema_version"
    private const val KEY_FIRED_SLOTS = "fired_slots_json"
    private const val KEY_LAST_TRIGGER_PREFIX = "last_trigger_"
    private const val KEY_MONTHLY_ITEMS_JSON = "monthly_items_json"
    private const val KEY_LAST_CLOUD_USER_ID = "last_cloud_user_id"
    private const val KEY_LAST_CLOUD_EMAIL = "last_cloud_email"
    private const val KEY_LAST_CLOUD_SYNC_MS = "last_cloud_sync_ms"
    private const val KEY_LAST_PUSHED_LOCAL_EDIT_MS = "last_pushed_local_edit_ms"
    private const val KEY_LAST_USER_EDIT_MS = "last_user_edit_ms"
    private const val CURRENT_SCHEMA_VERSION = 3
    private val MONTH_KEY_REGEX = Regex("^\\d{4}-(?:0[1-9]|1[0-2])$")
  }
}
