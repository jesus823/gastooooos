package com.example.ui.webapp

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.reminders.FixedExpenseItem
import com.example.reminders.QuincenaScheduleConfig
import com.example.reminders.QuincenaType
import com.example.reminders.ReminderLogic
import com.example.reminders.ReminderScheduler
import com.example.reminders.ReminderSettings
import com.example.reminders.ReminderStorage
import com.example.reminders.SupabaseAlarmSync
import com.example.reminders.SupabaseSession
import com.example.reminders.SupabaseSyncResult
import com.example.reminders.WhatsAppAutoSender
import com.example.reminders.WhatsAppProvider
import com.example.reminders.WhatsAppSendResult
import com.example.updater.AppUpdateUiState
import com.example.updater.CheckUpdateResult
import com.example.updater.GitHubAppUpdater
import com.example.updater.ReleaseInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Calendar
import java.util.Locale
import java.util.UUID

sealed interface JsDialogRequest {
  val message: String

  data class Alert(
    override val message: String,
    val onConfirm: () -> Unit,
    val onCancel: () -> Unit,
  ) : JsDialogRequest

  data class Confirm(
    override val message: String,
    val onConfirm: () -> Unit,
    val onCancel: () -> Unit,
  ) : JsDialogRequest

  data class Prompt(
    override val message: String,
    val defaultValue: String,
    val onConfirm: (String) -> Unit,
    val onCancel: () -> Unit,
  ) : JsDialogRequest
}

data class InAppAlarmAlert(
  val quincena: QuincenaType,
  val message: String,
  val isAggressive: Boolean,
)

data class WebAppUiState(
  val progress: Int = 0,
  val isLoading: Boolean = true,
  val hasError: Boolean = false,
  val errorDescription: String? = null,
  val canGoBack: Boolean = false,
  val activeDialog: JsDialogRequest? = null,
  val activeInAppAlarm: InAppAlarmAlert? = null,
  val snackbarMessage: String? = null,
  val isMenuExpanded: Boolean = false,
  val showPasswordDialog: Boolean = false,
  val passwordError: String? = null,
  val isEditarOpen: Boolean = false,
  val hasUnsavedEditarChanges: Boolean = false,
  val selectedQuincena: QuincenaType = QuincenaType.Q05,
  val reminderSettings: ReminderSettings = ReminderSettings(),
  val cloudEmail: String? = null,
  val cloudSyncStatus: String = "",
  val isCloudSyncing: Boolean = false,
  val sessionRefreshNonce: Int = 0,
  val adicionalesSyncNonce: Int = 0,
  val appUpdateState: AppUpdateUiState = AppUpdateUiState.Idle,
)

class WebAppViewModel(application: Application) : AndroidViewModel(application) {

  companion object {
    const val APP_URL = "https://gastos-leydy-html.vercel.app/"
  }

  private val storage = ReminderStorage(application)
  private var settingsBeforeEdit: ReminderSettings? = null
  private val cloudMutex = Mutex()
  private var debouncedPushJob: Job? = null
  private var updateJob: Job? = null
  private var latestSupabaseSession: SupabaseSession? = null
  private var initialPullCompletedForUserId: String? = null
  private var autoRefreshAttempts: Int = 0

  private val _uiState: MutableStateFlow<WebAppUiState>
  val uiState: StateFlow<WebAppUiState>

  init {
    val initialSettings = storage.loadSettings()
    val lastEmail = storage.getLastCloudEmail()?.takeIf { it.isNotBlank() }
    val initialCloudStatus =
      if (lastEmail != null) {
        "Nube Supabase: esperando sesión ($lastEmail)"
      } else {
        "Inicia sesión en la pantalla principal para sincronizar entre celulares"
      }
    _uiState =
      MutableStateFlow(
        WebAppUiState(
          reminderSettings = initialSettings,
          cloudEmail = lastEmail,
          cloudSyncStatus = initialCloudStatus,
        ),
      )
    uiState = _uiState.asStateFlow()

    ReminderScheduler.ensureNotificationChannel(application)
    ReminderScheduler.rescheduleAll(application)
    observeAlarmReceiverEvents()
    startForegroundAlarmWatcher()
    startForegroundCloudSyncWatcher()
  }

  private fun startForegroundCloudSyncWatcher() {
    viewModelScope.launch {
      while (isActive) {
        delay(12_000L)
        val session = latestSupabaseSession
        if (!_uiState.value.isEditarOpen && session != null && session.isValid()) {
          syncWithSupabase(forcePull = false)
        }
      }
    }
  }

  private fun observeAlarmReceiverEvents() {
    viewModelScope.launch {
      ReminderScheduler.alarmEvents.collect { event ->
        val latest = storage.loadSettings()
        _uiState.update { state ->
          val nextSettings =
            if (state.isEditarOpen) {
              state.reminderSettings.copy(lastWhatsappSendStatus = latest.lastWhatsappSendStatus)
            } else {
              latest
            }
          state.copy(
            activeInAppAlarm =
              InAppAlarmAlert(
                quincena = event.quincena,
                message = event.message,
                isAggressive = event.isAggressive,
              ),
            reminderSettings = nextSettings,
          )
        }
      }
    }
  }

  fun handleNotificationIntent(intent: Intent?) {
    if (intent == null) return
    if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
    val fromNotification = intent.getBooleanExtra(ReminderScheduler.EXTRA_OPEN_FROM_NOTIFICATION, false)
    if (!fromNotification) return
    intent.removeExtra(ReminderScheduler.EXTRA_OPEN_FROM_NOTIFICATION)

    val quincena = QuincenaType.fromId(intent.getStringExtra(ReminderScheduler.EXTRA_QUINCENA_ID))
    val rawMessage = intent.getStringExtra(ReminderScheduler.EXTRA_ALARM_MESSAGE).orEmpty()
    val settings = _uiState.value.reminderSettings
    val config = settings.configFor(quincena)
    val targetYm = settings.targetYearMonth()
    val now = Calendar.getInstance()
    val isAggressive =
      if (intent.hasExtra(ReminderScheduler.EXTRA_ALARM_IS_AGGRESSIVE)) {
        intent.getBooleanExtra(ReminderScheduler.EXTRA_ALARM_IS_AGGRESSIVE, false)
      } else {
        ReminderLogic.isAggressiveOnDate(now, config, targetYm)
      }
    val message =
      if (rawMessage.isNotBlank()) {
        rawMessage
      } else {
        val pending = ReminderLogic.unpaidMonitoredItems(config)
        val effectiveItems =
          pending.ifEmpty {
            config.items.filter { it.isMonitored }.ifEmpty {
              listOf(FixedExpenseItem(id = "sample", name = "Luz", valueText = "120.000"))
            }
          }
        val daysLeft = ReminderLogic.calculateDaysRemaining(now, config, targetYm)
        ReminderLogic.buildReminderMessage(
          quincena = quincena,
          pendingItems = effectiveItems,
          daysRemaining = daysLeft,
          dueDay = config.dueDay,
          targetYearMonth = targetYm,
        )
      }

    _uiState.update {
      it.copy(
        activeInAppAlarm =
          InAppAlarmAlert(
            quincena = quincena,
            message = message,
            isAggressive = isAggressive,
          ),
      )
    }
  }

  fun onAppResumed() {
    val app = getApplication<Application>()
    ReminderScheduler.ensureNotificationChannel(app)
    checkAlarmsNow()
    ReminderScheduler.rescheduleAll(app, force = false)
    syncWithSupabase(forcePull = false)
    val latest = storage.loadSettings()
    _uiState.update { state ->
      if (state.isEditarOpen) {
        state.copy(
          reminderSettings =
            state.reminderSettings.copy(lastWhatsappSendStatus = latest.lastWhatsappSendStatus),
        )
      } else {
        state.copy(reminderSettings = latest)
      }
    }
  }

  fun onPageStarted() {
    _uiState.update {
      it.copy(
        isLoading = true,
        hasError = false,
        errorDescription = null,
      )
    }
  }

  fun onProgressChanged(newProgress: Int) {
    _uiState.update { state ->
      state.copy(
        progress = newProgress,
        isLoading = newProgress < 100,
      )
    }
  }

  fun onPageFinished(canGoBack: Boolean) {
    _uiState.update {
      it.copy(
        isLoading = false,
        progress = 100,
        canGoBack = canGoBack,
      )
    }
  }

  fun updateCanGoBack(canGoBack: Boolean) {
    _uiState.update { it.copy(canGoBack = canGoBack) }
  }

  fun onMainFrameError(description: String?) {
    _uiState.update {
      it.copy(
        isLoading = false,
        hasError = true,
        errorDescription = description,
      )
    }
  }

  fun clearErrorForRetry() {
    _uiState.update {
      it.copy(
        isLoading = true,
        progress = 0,
        hasError = false,
        errorDescription = null,
      )
    }
  }

  fun showJsDialog(request: JsDialogRequest) {
    _uiState.value.activeDialog?.let { previous ->
      when (previous) {
        is JsDialogRequest.Alert -> previous.onCancel()
        is JsDialogRequest.Confirm -> previous.onCancel()
        is JsDialogRequest.Prompt -> previous.onCancel()
      }
    }
    _uiState.update { it.copy(activeDialog = request) }
  }

  fun resolveJsDialog(confirmed: Boolean, promptValue: String = "") {
    val dialog = _uiState.value.activeDialog ?: return
    _uiState.update { it.copy(activeDialog = null) }
    when (dialog) {
      is JsDialogRequest.Alert -> if (confirmed) dialog.onConfirm() else dialog.onCancel()
      is JsDialogRequest.Confirm -> if (confirmed) dialog.onConfirm() else dialog.onCancel()
      is JsDialogRequest.Prompt -> if (confirmed) dialog.onConfirm(promptValue) else dialog.onCancel()
    }
  }

  fun showSnackbar(message: String) {
    _uiState.update { it.copy(snackbarMessage = message) }
  }

  fun consumeSnackbar() {
    _uiState.update { it.copy(snackbarMessage = null) }
  }

  fun setMenuExpanded(expanded: Boolean) {
    _uiState.update { it.copy(isMenuExpanded = expanded) }
  }

  fun dismissInAppAlarm() {
    _uiState.update { it.copy(activeInAppAlarm = null) }
  }

  fun onWebSnapshotSynced(snapshot: SyncedWebSnapshot) {
    var updated = storage.loadSettings()
    val monthChanged =
      snapshot.selectedMonth != null &&
        snapshot.selectedYear != null &&
        (updated.syncedMonth != snapshot.selectedMonth || updated.syncedYear != snapshot.selectedYear)
    if (snapshot.selectedMonth != null && snapshot.selectedYear != null) {
      updated = storage.switchSyncedMonth(snapshot.selectedMonth, snapshot.selectedYear)
    }
    if (snapshot.q05Items.isNotEmpty()) {
      updated = storage.mergeWebItems(QuincenaType.Q05, snapshot.q05Items)
    }
    if (snapshot.q20Items.isNotEmpty()) {
      updated = storage.mergeWebItems(QuincenaType.Q20, snapshot.q20Items)
    }
    _uiState.update { state ->
      state.copy(
        reminderSettings = updated,
        selectedQuincena =
          if (!state.isEditarOpen && snapshot.activeQuincena != null) {
            snapshot.activeQuincena
          } else {
            state.selectedQuincena
          },
        adicionalesSyncNonce =
          if (monthChanged) state.adicionalesSyncNonce + 1 else state.adicionalesSyncNonce,
      )
    }
    ReminderScheduler.rescheduleAll(getApplication(), force = monthChanged)
  }

  fun getAdicionalesJson(monthKey: String): String = storage.loadAdditionalItemsJson(monthKey)

  fun saveAdicionalesJson(
    monthKey: String,
    itemsJson: String,
  ) {
    if (!storage.isValidMonthKey(monthKey)) return
    storage.saveAdditionalItemsJson(monthKey, itemsJson)
    scheduleCloudPush(immediate = false)
  }

  fun onSupabaseSessionSynced(session: SupabaseSession) {
    if (session.loggedOut) {
      latestSupabaseSession = null
      initialPullCompletedForUserId = null
      _uiState.update {
        it.copy(
          cloudSyncStatus = "Inicia sesión en la pantalla principal para sincronizar checks entre celulares",
        )
      }
      return
    }
    if (!session.isValid()) {
      val label = session.userEmail.ifBlank { "Supabase" }
      _uiState.update { state ->
        state.copy(
          cloudEmail = session.userEmail.ifBlank { state.cloudEmail },
          cloudSyncStatus = "Conectando sesión en nube ($label)...",
        )
      }
      return
    }

    val prev = latestSupabaseSession
    latestSupabaseSession = session
    val tokenChanged = prev?.accessToken != session.accessToken
    if (tokenChanged) {
      autoRefreshAttempts = 0
    }
    val switchedAccount = session.userId != storage.getLastCloudUserId()
    val shouldPull =
      switchedAccount || session.userId != initialPullCompletedForUserId || tokenChanged
    _uiState.update { state ->
      state.copy(
        cloudEmail = session.userEmail.ifBlank { state.cloudEmail },
      )
    }
    if (shouldPull) {
      syncWithSupabase(forcePull = switchedAccount)
    }
  }

  fun syncWithSupabase(forcePull: Boolean = false) {
    viewModelScope.launch {
      cloudMutex.withLock {
        val session = latestSupabaseSession
        if (session == null || !session.isValid()) return@withLock

        _uiState.update { it.copy(isCloudSyncing = true) }
        when (val result = SupabaseAlarmSync.fetchAlarmSettings(session)) {
          is SupabaseSyncResult.Unauthorized -> {
            handleCloudUnauthorized(result.message)
          }
          is SupabaseSyncResult.Failure -> {
            _uiState.update {
              it.copy(
                cloudSyncStatus = result.message,
                isCloudSyncing = false,
              )
            }
          }
          is SupabaseSyncResult.Success -> {
            autoRefreshAttempts = 0
            val record = result.data
            val localEditMs = storage.getLastUserEditAtMillis()
            val lastSyncedMs = storage.getLastCloudSyncedAtMillis()
            val lastPushedLocalMs = storage.getLastPushedLocalEditAtMillis()
            val switchedAccount = session.userId != storage.getLastCloudUserId()
            val hasLocalCust = storage.hasLocalUserCustomization()

            val hasPendingLocalPush = localEditMs > lastPushedLocalMs
            val cloudChangedSinceLastSync = record != null && record.updatedAtMillis != lastSyncedMs

            if (record == null) {
              if (hasLocalCust) {
                pushLocked(session)
              } else {
                initialPullCompletedForUserId = session.userId
                val emailLabel = session.userEmail.ifBlank { "cuenta activa" }
                _uiState.update { state ->
                  state.copy(
                    cloudEmail = session.userEmail.ifBlank { state.cloudEmail },
                    cloudSyncStatus = "Nube Supabase lista ($emailLabel) • sin checks guardados aún",
                  )
                }
              }
            } else if (
              !switchedAccount &&
              !forcePull &&
              hasPendingLocalPush &&
              (!cloudChangedSinceLastSync || localEditMs >= record.updatedAtMillis)
            ) {
              pushLocked(session)
            } else if (
              switchedAccount ||
              forcePull ||
              cloudChangedSinceLastSync ||
              record.updatedAtMillis > localEditMs ||
              (!hasLocalCust && localEditMs == 0L)
            ) {
              val merged = storage.applyCloudRecord(record, session.userEmail)
              initialPullCompletedForUserId = session.userId
              val emailLabel =
                (record.userEmail ?: session.userEmail).takeIf { it.isNotBlank() } ?: "cuenta activa"
              _uiState.update {
                it.copy(
                  reminderSettings = merged,
                  cloudEmail = emailLabel,
                  cloudSyncStatus = "Sincronizado con Supabase ($emailLabel)",
                  adicionalesSyncNonce = it.adicionalesSyncNonce + 1,
                )
              }
              ReminderScheduler.rescheduleAll(getApplication(), force = true)
            } else {
              initialPullCompletedForUserId = session.userId
              val emailLabel =
                (record.userEmail ?: session.userEmail).takeIf { it.isNotBlank() } ?: "cuenta activa"
              _uiState.update {
                it.copy(
                  cloudEmail = emailLabel,
                  cloudSyncStatus = "Sincronizado con Supabase ($emailLabel)",
                )
              }
            }
          }
        }
        _uiState.update { it.copy(isCloudSyncing = false) }
      }
    }
  }

  private suspend fun pushLocked(session: SupabaseSession) {
    val pushedLocalEditMs = storage.getLastUserEditAtMillis()
    val updatedAtMillis = maxOf(System.currentTimeMillis(), pushedLocalEditMs)
    val (settingsJson, monthlyJson) = storage.exportCloudPayload()
    when (
      val result =
        SupabaseAlarmSync.upsertAlarmSettings(
          session = session,
          settingsJson = settingsJson,
          monthlyItemsJson = monthlyJson,
          updatedAtMillis = updatedAtMillis,
        )
    ) {
      is SupabaseSyncResult.Success -> {
        autoRefreshAttempts = 0
        storage.markCloudPushSucceeded(
          userId = session.userId,
          userEmail = session.userEmail,
          updatedAtMillis = result.data,
          pushedLocalEditMillis = pushedLocalEditMs,
        )
        initialPullCompletedForUserId = session.userId
        val emailLabel = session.userEmail.ifBlank { "cuenta activa" }
        _uiState.update { state ->
          state.copy(
            cloudEmail = session.userEmail.ifBlank { state.cloudEmail },
            cloudSyncStatus = "Sincronizado con Supabase ($emailLabel)",
          )
        }
      }
      is SupabaseSyncResult.Unauthorized -> {
        handleCloudUnauthorized(result.message)
      }
      is SupabaseSyncResult.Failure -> {
        _uiState.update {
          it.copy(cloudSyncStatus = result.message)
        }
      }
    }
  }

  private fun handleCloudUnauthorized(detail: String?) {
    if (autoRefreshAttempts < 2) {
      autoRefreshAttempts++
      _uiState.update {
        it.copy(
          cloudSyncStatus = "Renovando sesión de Supabase...",
          sessionRefreshNonce = it.sessionRefreshNonce + 1,
        )
      }
    } else {
      val cleanDetail = detail?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
      _uiState.update {
        it.copy(
          cloudSyncStatus = "Sesión de nube vencida$cleanDetail • cierra y vuelve a iniciar sesión en la pantalla principal",
        )
      }
    }
  }

  private fun scheduleCloudPush(immediate: Boolean = false) {
    storage.markUserEdited()
    debouncedPushJob?.cancel()
    debouncedPushJob =
      viewModelScope.launch {
        if (!immediate) {
          delay(350L)
        }
        cloudMutex.withLock {
          val session = latestSupabaseSession ?: return@withLock
          if (!session.isValid()) return@withLock
          _uiState.update { it.copy(isCloudSyncing = true) }
          pushLocked(session)
          _uiState.update { it.copy(isCloudSyncing = false) }
        }
      }
  }

  fun checkAlarmsNow() {
    runCatching { checkAndTriggerForegroundAlarms() }
  }

  private fun startForegroundAlarmWatcher() {
    viewModelScope.launch {
      while (isActive) {
        runCatching { checkAndTriggerForegroundAlarms() }
        val millis = System.currentTimeMillis()
        val waitMs = (1_000L - (millis % 1_000L)).coerceIn(250L, 1_000L)
        delay(waitMs)
      }
    }
  }

  private fun checkAndTriggerForegroundAlarms() {
    val app = getApplication<Application>()
    val settings = _uiState.value.reminderSettings
    val targetYm = settings.targetYearMonth()
    val now = Calendar.getInstance()
    QuincenaType.entries.forEach { quincena ->
      val config = settings.configFor(quincena)
      val pendingItems = ReminderLogic.unpaidMonitoredItems(config)
      if (pendingItems.isEmpty()) return@forEach

      val matchedSlot = ReminderLogic.activeScheduledSlotForNow(config, now, targetYm)
      val triggerCal: Calendar? =
        if (matchedSlot != null) {
          (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, matchedSlot.first)
            set(Calendar.MINUTE, matchedSlot.second)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
          }
        } else {
          ReminderLogic.resolveOverdueScheduledCalendar(
            lastScheduledTriggerMillis = storage.getLastScheduledTrigger(quincena),
            nowMillis = now.timeInMillis,
          )
        }

      if (triggerCal != null) {
        val slotKey = ReminderLogic.buildSlotKey(quincena, triggerCal)
        if (storage.tryClaimFiredSlot(slotKey)) {
          val daysRemaining = ReminderLogic.calculateDaysRemaining(now, config, targetYm)
          val message =
            ReminderLogic.buildReminderMessage(
              quincena = quincena,
              pendingItems = pendingItems,
              daysRemaining = daysRemaining,
              dueDay = config.dueDay,
              targetYearMonth = targetYm,
            )
          val isAggressive = ReminderLogic.isAggressiveOnDate(now, config, targetYm)

          ReminderScheduler.showAlarmNotification(app, quincena, isTest = false)
          ReminderScheduler.scheduleForQuincena(
            context = app,
            quincena = quincena,
            settings = settings,
            force = true,
            minLeadMillis = 61_000L,
          )
          _uiState.update {
            it.copy(
              activeInAppAlarm =
                InAppAlarmAlert(
                  quincena = quincena,
                  message = message,
                  isAggressive = isAggressive,
                ),
            )
          }

          if (settings.whatsappAutoSendEnabled) {
            viewModelScope.launch {
              val result = WhatsAppAutoSender.sendReminderAutomatically(app, settings, message)
              val refreshed = storage.loadSettings()
              val feedback =
                when (result) {
                  is WhatsAppSendResult.Success -> result.statusText
                  is WhatsAppSendResult.Skipped -> result.reason
                  is WhatsAppSendResult.Failure -> result.reason
                }
              _uiState.update { state ->
                state.copy(
                  reminderSettings =
                    state.reminderSettings.copy(lastWhatsappSendStatus = refreshed.lastWhatsappSendStatus),
                  snackbarMessage = feedback,
                )
              }
            }
          }
        }
      }
    }
  }

  fun requestOpenEditar() {
    _uiState.update {
      it.copy(
        isMenuExpanded = false,
        showPasswordDialog = true,
        passwordError = null,
      )
    }
  }

  fun dismissPasswordDialog() {
    _uiState.update {
      it.copy(
        showPasswordDialog = false,
        passwordError = null,
      )
    }
  }

  fun submitCreatePassword(password: String, confirm: String) {
    val app = getApplication<Application>()
    val clean = password.trim()
    val cleanConfirm = confirm.trim()
    when {
      clean.isEmpty() -> {
        _uiState.update { it.copy(passwordError = app.getString(R.string.password_empty)) }
      }
      clean != cleanConfirm -> {
        _uiState.update { it.copy(passwordError = app.getString(R.string.password_mismatch)) }
      }
      else -> {
        val updated = _uiState.value.reminderSettings.copy(password = clean)
        storage.saveSettings(updated)
        scheduleCloudPush(immediate = true)
        settingsBeforeEdit = null
        _uiState.update {
          it.copy(
            reminderSettings = updated,
            showPasswordDialog = false,
            passwordError = null,
            isEditarOpen = true,
            hasUnsavedEditarChanges = false,
          )
        }
        syncWithSupabase(forcePull = false)
      }
    }
  }

  fun submitVerifyPassword(attempt: String) {
    val app = getApplication<Application>()
    val saved = _uiState.value.reminderSettings.password.orEmpty()
    if (attempt.trim() == saved) {
      settingsBeforeEdit = null
      _uiState.update {
        it.copy(
          showPasswordDialog = false,
          passwordError = null,
          isEditarOpen = true,
          hasUnsavedEditarChanges = false,
        )
      }
      syncWithSupabase(forcePull = false)
    } else {
      _uiState.update {
        it.copy(passwordError = app.getString(R.string.password_wrong))
      }
    }
  }

  fun closeEditar() {
    settingsBeforeEdit = null
    _uiState.update {
      it.copy(
        isEditarOpen = false,
        hasUnsavedEditarChanges = false,
      )
    }
  }

  fun markEditarDirty() {
    recordEditStart()
  }

  fun saveAndExitEditar(pendingPassword: String? = null) {
    val app = getApplication<Application>()
    val cleanPendingPassword = pendingPassword?.trim().orEmpty()
    val toSave =
      if (cleanPendingPassword.isNotEmpty()) {
        _uiState.value.reminderSettings.copy(password = cleanPendingPassword)
      } else {
        _uiState.value.reminderSettings
      }
    storage.saveSettings(toSave)
    scheduleCloudPush(immediate = true)
    ReminderScheduler.rescheduleAll(app, force = true)
    settingsBeforeEdit = null
    _uiState.update {
      it.copy(
        reminderSettings = toSave,
        isEditarOpen = false,
        hasUnsavedEditarChanges = false,
        snackbarMessage = app.getString(R.string.reminders_saved_message),
      )
    }
    checkAlarmsNow()
  }

  fun discardAndExitEditar() {
    closeEditar()
  }

  fun selectQuincena(quincena: QuincenaType) {
    _uiState.update { it.copy(selectedQuincena = quincena) }
  }

  fun toggleItemMonitored(
    quincena: QuincenaType,
    itemId: String,
    monitored: Boolean,
  ) {
    if (monitored) {
      val item = _uiState.value.reminderSettings.configFor(quincena).items.firstOrNull { it.id == itemId }
      if (item?.name.isNullOrBlank()) {
        showSnackbar("Debes asignar el nombre del gasto en la pantalla principal para activar su alarma.")
        return
      }
    }
    updateConfig(quincena, immediatePush = true) { cfg ->
      cfg.copy(
        items = cfg.items.map { item ->
          if (item.id == itemId) item.copy(isMonitored = monitored) else item
        },
      )
    }
  }

  fun addManualItem(
    quincena: QuincenaType,
    name: String,
    valueText: String,
  ) {
    val cleanName = name.trim()
    if (cleanName.isEmpty()) return
    val newItem =
      FixedExpenseItem(
        id = "${quincena.id}_manual_${UUID.randomUUID().toString().take(8)}",
        name = cleanName,
        valueText = valueText.trim(),
        isPaidInWeb = false,
        isMonitored = true,
        isManual = true,
      )
    updateConfig(quincena) { cfg ->
      cfg.copy(items = cfg.items + newItem)
    }
  }

  fun updateItemDetails(
    quincena: QuincenaType,
    itemId: String,
    newName: String,
    newValue: String,
  ) {
    val cleanName = newName.trim()
    if (cleanName.isEmpty()) return
    updateConfig(quincena) { cfg ->
      cfg.copy(
        items = cfg.items.map { item ->
          if (item.id == itemId) {
            item.copy(name = cleanName, valueText = newValue.trim())
          } else {
            item
          }
        },
      )
    }
  }

  fun deleteItem(quincena: QuincenaType, itemId: String) {
    updateConfig(quincena) { cfg ->
      cfg.copy(items = cfg.items.filterNot { it.id == itemId })
    }
  }

  fun updateScheduleDays(
    quincena: QuincenaType,
    dueDay: Int? = null,
    startNormalDay: Int? = null,
    startAggressiveDay: Int? = null,
    normalHour: Int? = null,
    normalMinute: Int? = null,
    aggressiveTimesPerDay: Int? = null,
    aggressiveHours: List<Int>? = null,
    aggressiveMinutes: List<Int>? = null,
  ) {
    val now = Calendar.getInstance()
    val currentSettings = _uiState.value.reminderSettings
    val currentCfg = currentSettings.configFor(quincena)
    ReminderLogic.activeScheduledSlotForNow(currentCfg, now, currentSettings.targetYearMonth())?.let {
      storage.clearFiredSlot(ReminderLogic.buildSlotKey(quincena, now))
    }

    updateConfig(quincena) { cfg ->
      val nextTimes = (aggressiveTimesPerDay ?: cfg.aggressiveTimesPerDay).coerceIn(3, 12)
      val nextSlots: List<Pair<Int, Int>> =
        when {
          aggressiveHours != null || aggressiveMinutes != null -> {
            val hList = aggressiveHours ?: cfg.aggressiveHours
            val mList = aggressiveMinutes ?: cfg.aggressiveMinutes
            hList.mapIndexed { idx, h ->
              h.coerceIn(0, 23) to mList.getOrElse(idx) { 0 }.coerceIn(0, 59)
            }.distinct().sortedBy { it.first * 60 + it.second }
          }
          aggressiveTimesPerDay != null && aggressiveTimesPerDay != cfg.aggressiveTimesPerDay -> {
            ReminderLogic.defaultAggressiveHours(nextTimes).map { it to 0 }
          }
          else -> cfg.aggressiveSlots()
        }
      cfg.copy(
        dueDay = (dueDay ?: cfg.dueDay).coerceIn(1, 31),
        startNormalDay = (startNormalDay ?: cfg.startNormalDay).coerceIn(1, 31),
        startAggressiveDay = (startAggressiveDay ?: cfg.startAggressiveDay).coerceIn(1, 31),
        normalHour = (normalHour ?: cfg.normalHour).coerceIn(0, 23),
        normalMinute = (normalMinute ?: cfg.normalMinute).coerceIn(0, 59),
        aggressiveTimesPerDay = nextTimes,
        aggressiveHours = nextSlots.map { it.first },
        aggressiveMinutes = nextSlots.map { it.second },
      )
    }
  }

  fun updateWhatsappNumber(number: String) {
    recordEditStart()
    val updated = _uiState.value.reminderSettings.copy(whatsappNumber = number)
    storage.saveSettings(updated)
    scheduleCloudPush(immediate = false)
    _uiState.update { it.copy(reminderSettings = updated) }
  }

  fun updateWhatsappConfig(
    autoSendEnabled: Boolean? = null,
    apiKey: String? = null,
    provider: WhatsAppProvider? = null,
    greenApiUrl: String? = null,
    greenApiInstanceId: String? = null,
    greenApiToken: String? = null,
  ) {
    recordEditStart()
    val current = _uiState.value.reminderSettings
    val updated =
      current.copy(
        whatsappProvider = provider ?: current.whatsappProvider,
        whatsappAutoSendEnabled = autoSendEnabled ?: current.whatsappAutoSendEnabled,
        whatsappApiKey = apiKey ?: current.whatsappApiKey,
        greenApiUrl = greenApiUrl ?: current.greenApiUrl,
        greenApiInstanceId = greenApiInstanceId ?: current.greenApiInstanceId,
        greenApiToken = greenApiToken ?: current.greenApiToken,
      )
    storage.saveSettings(updated)
    scheduleCloudPush(immediate = false)
    _uiState.update { it.copy(reminderSettings = updated) }
  }

  fun sendTestAutoWhatsApp(quincena: QuincenaType) {
    val app = getApplication<Application>()
    val settings = _uiState.value.reminderSettings
    val config = settings.configFor(quincena)
    val targetYm = settings.targetYearMonth()
    val pending = ReminderLogic.unpaidMonitoredItems(config)
    val effectiveItems =
      pending.ifEmpty {
        config.items.filter { it.isMonitored }.ifEmpty {
          config.items.take(1).ifEmpty {
            listOf(FixedExpenseItem(id = "preview", name = "Luz", valueText = "120.000"))
          }
        }
      }
    val daysLeft = ReminderLogic.calculateDaysRemaining(Calendar.getInstance(), config, targetYm)
    val message =
      ReminderLogic.buildReminderMessage(
        quincena = quincena,
        pendingItems = effectiveItems,
        daysRemaining = daysLeft,
        dueDay = config.dueDay,
        targetYearMonth = targetYm,
      )

    viewModelScope.launch {
      val result = WhatsAppAutoSender.sendReminderAutomatically(app, settings, message)
      val refreshed = storage.loadSettings()
      val feedback =
        when (result) {
          is WhatsAppSendResult.Success -> result.statusText
          is WhatsAppSendResult.Skipped -> result.reason
          is WhatsAppSendResult.Failure -> result.reason
        }
      _uiState.update {
        it.copy(
          reminderSettings = refreshed,
          snackbarMessage = feedback,
        )
      }
    }
  }

  fun updateEntryPassword(newPassword: String) {
    val clean = newPassword.trim()
    if (clean.isEmpty()) return
    recordEditStart()
    val updated = _uiState.value.reminderSettings.copy(password = clean)
    storage.saveSettings(updated)
    scheduleCloudPush(immediate = true)
    _uiState.update {
      it.copy(
        reminderSettings = updated,
        snackbarMessage = "Contraseña actualizada.",
      )
    }
  }

  fun saveAndReschedule() {
    val app = getApplication<Application>()
    val current = _uiState.value.reminderSettings
    storage.saveSettings(current)
    scheduleCloudPush(immediate = true)
    ReminderScheduler.rescheduleAll(app, force = true)
    settingsBeforeEdit = null
    _uiState.update {
      it.copy(
        hasUnsavedEditarChanges = false,
        snackbarMessage = app.getString(R.string.reminders_saved_message),
      )
    }
    checkAlarmsNow()
  }

  fun sendTestAlarm(quincena: QuincenaType) {
    ReminderScheduler.showAlarmNotification(getApplication(), quincena, isTest = true)
  }

  fun checkForAppUpdate() {
    if (_uiState.value.appUpdateState is AppUpdateUiState.Checking ||
      _uiState.value.appUpdateState is AppUpdateUiState.Downloading
    ) {
      return
    }
    updateJob?.cancel()
    _uiState.update { it.copy(appUpdateState = AppUpdateUiState.Checking) }
    updateJob =
      viewModelScope.launch {
        val result = GitHubAppUpdater.checkForUpdate()
        val nextState =
          when (result) {
            is CheckUpdateResult.UpdateAvailable -> AppUpdateUiState.UpdateAvailable(result.release)
            is CheckUpdateResult.UpToDate ->
              AppUpdateUiState.UpToDate(
                currentVersion = result.currentVersion,
                latestVersion = result.latestVersion,
              )
            is CheckUpdateResult.Error -> AppUpdateUiState.Error(result.message)
          }
        _uiState.update { it.copy(appUpdateState = nextState) }
      }
  }

  fun downloadAppUpdate(release: ReleaseInfo) {
    val app = getApplication<Application>()
    updateJob?.cancel()
    _uiState.update {
      it.copy(
        appUpdateState =
          AppUpdateUiState.Downloading(
            release = release,
            bytesDownloaded = 0L,
            totalBytes = release.apkSizeBytes,
          ),
      )
    }
    updateJob =
      viewModelScope.launch {
        val downloadResult =
          GitHubAppUpdater.downloadAndValidateApk(
            context = app,
            release = release,
          ) { downloaded, total ->
            _uiState.update { state ->
              if (state.appUpdateState is AppUpdateUiState.Downloading) {
                state.copy(
                  appUpdateState =
                    AppUpdateUiState.Downloading(
                      release = release,
                      bytesDownloaded = downloaded,
                      totalBytes = total,
                    ),
                )
              } else {
                state
              }
            }
          }
        downloadResult
          .onSuccess { apkFile ->
            val needsPermission = !GitHubAppUpdater.canRequestPackageInstalls(app)
            _uiState.update {
              it.copy(
                appUpdateState =
                  AppUpdateUiState.ReadyToInstall(
                    release = release,
                    apkFile = apkFile,
                    needsUnknownSourcesPermission = needsPermission,
                  ),
              )
            }
            if (!needsPermission) {
              installDownloadedUpdate()
            }
          }
          .onFailure { error ->
            _uiState.update {
              it.copy(
                appUpdateState =
                  AppUpdateUiState.Error(
                    error.message?.takeIf { msg -> msg.isNotBlank() }
                      ?: "No se pudo descargar la actualización.",
                  ),
              )
            }
          }
      }
  }

  fun cancelAppUpdateDownload() {
    updateJob?.cancel()
    updateJob = null
    _uiState.update { state ->
      val current = state.appUpdateState
      val next =
        if (current is AppUpdateUiState.Downloading) {
          AppUpdateUiState.UpdateAvailable(current.release)
        } else {
          AppUpdateUiState.Idle
        }
      state.copy(
        appUpdateState = next,
        snackbarMessage = "Descarga cancelada.",
      )
    }
  }

  fun refreshUnknownSourcesPermission() {
    val app = getApplication<Application>()
    _uiState.update { state ->
      val current = state.appUpdateState
      if (current is AppUpdateUiState.ReadyToInstall) {
        val needsPerm = !GitHubAppUpdater.canRequestPackageInstalls(app)
        if (needsPerm != current.needsUnknownSourcesPermission) {
          state.copy(
            appUpdateState = current.copy(needsUnknownSourcesPermission = needsPerm),
          )
        } else {
          state
        }
      } else {
        state
      }
    }
  }

  fun openUnknownSourcesPermissionSettings() {
    GitHubAppUpdater.openUnknownSourcesSettings(getApplication())
  }

  fun installDownloadedUpdate() {
    val app = getApplication<Application>()
    val current = _uiState.value.appUpdateState
    if (current !is AppUpdateUiState.ReadyToInstall) return
    if (!GitHubAppUpdater.canRequestPackageInstalls(app)) {
      _uiState.update {
        it.copy(appUpdateState = current.copy(needsUnknownSourcesPermission = true))
      }
      return
    }
    if (!current.apkFile.exists()) {
      _uiState.update {
        it.copy(
          appUpdateState = AppUpdateUiState.Error("El archivo descargado ya no existe. Vuelve a descargarlo."),
        )
      }
      return
    }
    GitHubAppUpdater.launchApkInstaller(app, current.apkFile).onFailure {
      _uiState.update {
        it.copy(snackbarMessage = app.getString(R.string.updates_install_error))
      }
    }
  }

  private fun recordEditStart() {
    if (settingsBeforeEdit == null) {
      settingsBeforeEdit = _uiState.value.reminderSettings
    }
    if (!_uiState.value.hasUnsavedEditarChanges) {
      _uiState.update { it.copy(hasUnsavedEditarChanges = true) }
    }
  }

  private fun updateConfig(
    quincena: QuincenaType,
    immediatePush: Boolean = false,
    transform: (QuincenaScheduleConfig) -> QuincenaScheduleConfig,
  ) {
    recordEditStart()
    val current = _uiState.value.reminderSettings
    val updated = current.withConfig(quincena, transform(current.configFor(quincena)))
    storage.saveSettings(updated)
    scheduleCloudPush(immediate = immediatePush)
    _uiState.update { it.copy(reminderSettings = updated) }
    ReminderScheduler.scheduleForQuincena(getApplication(), quincena, updated, force = true)
  }

  override fun onCleared() {
    updateJob?.cancel()
    _uiState.value.activeDialog?.let { pending ->
      when (pending) {
        is JsDialogRequest.Alert -> pending.onCancel()
        is JsDialogRequest.Confirm -> pending.onCancel()
        is JsDialogRequest.Prompt -> pending.onCancel()
      }
    }
    super.onCleared()
  }
}
