package com.example.ui.webapp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.reminders.FixedExpenseItem
import com.example.reminders.QuincenaScheduleConfig
import com.example.reminders.QuincenaType
import com.example.reminders.ReminderLogic
import com.example.reminders.ReminderScheduler
import com.example.reminders.ReminderSettings
import com.example.reminders.WhatsAppAutoSender
import com.example.reminders.WhatsAppProvider
import com.example.updater.AppUpdateUiState
import com.example.updater.ReleaseInfo
import com.example.ui.theme.ActiveGreen
import com.example.ui.theme.AggressiveAlarmCardBg
import com.example.ui.theme.AggressiveAlarmCardBorder
import com.example.ui.theme.AlarmCardInk
import com.example.ui.theme.AlarmCardMutedInk
import com.example.ui.theme.AllClearGreenBg
import com.example.ui.theme.AllClearGreenBorder
import com.example.ui.theme.DiscardActionRed
import com.example.ui.theme.DueDateAccentOrange
import com.example.ui.theme.DueDateCardBg
import com.example.ui.theme.DueDateCardBorder
import com.example.ui.theme.ExpensePaidCheckboxDisabled
import com.example.ui.theme.ExpenseRowPaidBg
import com.example.ui.theme.ExpenseRowPaidBorder
import com.example.ui.theme.ExpenseRowPaidText
import com.example.ui.theme.ExpenseRowUnpaidBg
import com.example.ui.theme.ExpenseRowUnpaidBorder
import com.example.ui.theme.ExpenseRowUnpaidText
import com.example.ui.theme.ExpenseUncheckedBox
import com.example.ui.theme.NormalAlarmCardBg
import com.example.ui.theme.NormalAlarmCardBorder
import com.example.ui.theme.OnActiveGreen
import com.example.ui.theme.OnDiscardActionRed
import com.example.ui.theme.OnSaveActionBlue
import com.example.ui.theme.Q05CardBorder
import com.example.ui.theme.Q20CardBorder
import com.example.ui.theme.SaveActionBlue
import com.example.ui.theme.ValorPillBg
import com.example.ui.theme.ValorPillBorder
import com.example.ui.theme.ValorPlaceholderText
import com.example.ui.theme.WebCardMutedText
import com.example.ui.theme.WebCardOnSurface
import com.example.ui.theme.WebCardSurface
import java.util.Calendar

private fun openAppNotificationSettings(context: Context) {
  runCatching {
    val intent =
      Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    context.startActivity(intent)
  }.onFailure {
    runCatching {
      val fallback =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
          data = Uri.parse("package:${context.packageName}")
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      context.startActivity(fallback)
    }
  }
}

private fun openExactAlarmSettings(context: Context) {
  runCatching {
    val intent =
      Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
        data = Uri.parse("package:${context.packageName}")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    context.startActivity(intent)
  }.onFailure {
    runCatching {
      val fallback =
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      context.startActivity(fallback)
    }
  }
}

@Composable
fun PasswordGateDialog(
  isFirstSetup: Boolean,
  errorText: String?,
  onDismiss: () -> Unit,
  onCreatePassword: (String, String) -> Unit,
  onVerifyPassword: (String) -> Unit,
) {
  var password by remember(isFirstSetup) { mutableStateOf("") }
  var confirmPassword by remember(isFirstSetup) { mutableStateOf("") }
  var showPassword by remember { mutableStateOf(false) }
  val focusManager = LocalFocusManager.current
  val keyboardController = LocalSoftwareKeyboardController.current

  val submitAction = {
    focusManager.clearFocus()
    keyboardController?.hide()
    if (isFirstSetup) {
      onCreatePassword(password, confirmPassword)
    } else {
      onVerifyPassword(password)
    }
  }

  AlertDialog(
    onDismissRequest = {
      focusManager.clearFocus()
      keyboardController?.hide()
      onDismiss()
    },
    icon = {
      Icon(
        imageVector = Icons.Rounded.Lock,
        contentDescription = null,
      )
    },
    title = {
      Text(
        text =
          if (isFirstSetup) {
            stringResource(R.string.password_create_title)
          } else {
            stringResource(R.string.password_enter_title)
          },
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text =
            if (isFirstSetup) {
              stringResource(R.string.password_create_subtitle)
            } else {
              stringResource(R.string.password_enter_subtitle)
            },
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = password,
          onValueChange = { input -> password = input.filter { it.isDigit() } },
          label = { Text(stringResource(R.string.password_label)) },
          singleLine = true,
          keyboardOptions =
            KeyboardOptions(
              keyboardType = KeyboardType.NumberPassword,
              imeAction = if (isFirstSetup) ImeAction.Next else ImeAction.Done,
            ),
          keyboardActions =
            KeyboardActions(
              onDone = {
                if (!isFirstSetup) submitAction()
              },
            ),
          visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
          trailingIcon = {
            IconButton(onClick = { showPassword = !showPassword }) {
              Icon(
                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                contentDescription = null,
              )
            }
          },
          modifier = Modifier
            .fillMaxWidth()
            .testTag("password_input"),
        )
        if (isFirstSetup) {
          OutlinedTextField(
            value = confirmPassword,
            onValueChange = { input -> confirmPassword = input.filter { it.isDigit() } },
            label = { Text(stringResource(R.string.password_confirm_label)) },
            singleLine = true,
            keyboardOptions =
              KeyboardOptions(
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done,
              ),
            keyboardActions =
              KeyboardActions(
                onDone = { submitAction() },
              ),
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("password_confirm_input"),
          )
        }
        if (!errorText.isNullOrBlank()) {
          Text(
            text = errorText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = submitAction,
        modifier = Modifier
          .minimumInteractiveComponentSize()
          .testTag("password_submit_button"),
      ) {
        Text(
          text =
            if (isFirstSetup) {
              stringResource(R.string.action_save)
            } else {
              stringResource(R.string.action_enter)
            },
        )
      }
    },
    dismissButton = {
      TextButton(
        onClick = {
          focusManager.clearFocus()
          keyboardController?.hide()
          onDismiss()
        },
        modifier = Modifier.minimumInteractiveComponentSize(),
      ) {
        Text(text = stringResource(R.string.action_cancel))
      }
    },
  )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditarScreen(
  selectedQuincena: QuincenaType,
  settings: ReminderSettings,
  hasUnsavedChanges: Boolean,
  cloudSyncStatus: String,
  isCloudSyncing: Boolean,
  snackbarHostState: SnackbarHostState,
  onBack: () -> Unit,
  onMarkDirty: () -> Unit,
  onSaveAndExit: (pendingPassword: String?) -> Unit,
  onDiscardAndExit: () -> Unit,
  onSyncFromWeb: () -> Unit,
  onSelectQuincena: (QuincenaType) -> Unit,
  onToggleItemMonitored: (QuincenaType, String, Boolean) -> Unit,
  onUpdateSchedule: (
    quincena: QuincenaType,
    dueDay: Int?,
    startNormalDay: Int?,
    startAggressiveDay: Int?,
    normalHour: Int?,
    normalMinute: Int?,
    aggressiveTimesPerDay: Int?,
    aggressiveHours: List<Int>?,
    aggressiveMinutes: List<Int>?,
  ) -> Unit,
  onUpdateWhatsappNumber: (String) -> Unit,
  onUpdateWhatsappConfig: (
    autoSendEnabled: Boolean?,
    apiKey: String?,
    provider: WhatsAppProvider?,
    greenApiUrl: String?,
    greenApiInstanceId: String?,
    greenApiToken: String?,
  ) -> Unit,
  onUpdatePassword: (String) -> Unit,
  onSaveAndReschedule: () -> Unit,
  onShowMessage: (String) -> Unit,
  appUpdateState: AppUpdateUiState = AppUpdateUiState.Idle,
  onCheckAppUpdate: () -> Unit = {},
  onDownloadAppUpdate: (ReleaseInfo) -> Unit = {},
  onCancelAppUpdateDownload: () -> Unit = {},
  onAllowUnknownSources: () -> Unit = {},
  onInstallAppUpdate: () -> Unit = {},
  onRefreshUnknownSourcesPermission: () -> Unit = {},
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val focusManager = LocalFocusManager.current
  val targetYearMonth = settings.targetYearMonth()
  val config = settings.configFor(selectedQuincena)
  var showUnsavedExitDialog by remember { mutableStateOf(false) }

  var hasNotificationPermission by remember {
    mutableStateOf(
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      } else {
        true
      },
    )
  }
  var notificationsEnabled by remember {
    mutableStateOf(ReminderScheduler.areNotificationsEnabled(context))
  }
  var canUseExactAlarms by remember {
    mutableStateOf(ReminderScheduler.canUseExactAlarms(context))
  }
  var askedNotificationOnce by remember { mutableStateOf(false) }

  DisposableEffect(lifecycleOwner, context) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        hasNotificationPermission =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
              PackageManager.PERMISSION_GRANTED
          } else {
            true
          }
        notificationsEnabled = ReminderScheduler.areNotificationsEnabled(context)
        canUseExactAlarms = ReminderScheduler.canUseExactAlarms(context)
        onRefreshUnknownSourcesPermission()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
    }
  }

  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      hasNotificationPermission = granted
      notificationsEnabled = ReminderScheduler.areNotificationsEnabled(context)
      if (!granted) {
        onShowMessage("Activa el permiso de notificaciones en ajustes para recibir las alarmas.")
      }
    }

  var editingNormalTime by remember { mutableStateOf(false) }
  var editingAggressiveSlotIndex by remember { mutableStateOf<Int?>(null) }

  var dueDayText by remember(selectedQuincena, config.dueDay) {
    mutableStateOf(config.dueDay.toString())
  }
  var startNormalText by remember(selectedQuincena, config.startNormalDay) {
    mutableStateOf(config.startNormalDay.toString())
  }
  var startAggressiveText by remember(selectedQuincena, config.startAggressiveDay) {
    mutableStateOf(config.startAggressiveDay.toString())
  }
  var whatsappText by remember(settings.whatsappNumber) {
    mutableStateOf(settings.whatsappNumber)
  }
  var apiKeyText by remember(settings.whatsappApiKey) {
    mutableStateOf(settings.whatsappApiKey)
  }
  var greenApiUrlText by remember(settings.greenApiUrl) {
    mutableStateOf(settings.greenApiUrl)
  }
  var greenInstanceIdText by remember(settings.greenApiInstanceId) {
    mutableStateOf(settings.greenApiInstanceId)
  }
  var greenTokenText by remember(settings.greenApiToken) {
    mutableStateOf(settings.greenApiToken)
  }
  var newPasswordText by remember { mutableStateOf("") }

  val handleBackRequest = {
    focusManager.clearFocus()
    if (hasUnsavedChanges || newPasswordText.isNotBlank()) {
      showUnsavedExitDialog = true
    } else {
      onBack()
    }
  }

  BackHandler(onBack = handleBackRequest)

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    topBar = {
      TopAppBar(
        title = { Text(text = stringResource(R.string.editar_title)) },
        navigationIcon = {
          IconButton(
            onClick = handleBackRequest,
            modifier = Modifier.testTag("editar_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = stringResource(R.string.cd_back),
            )
          }
        },
        actions = {
          IconButton(
            onClick = {
              onSyncFromWeb()
              onShowMessage("Lista sincronizada con la pantalla principal.")
            },
            modifier = Modifier.testTag("editar_sync_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Sync,
              contentDescription = "Sincronizar con pantalla principal",
            )
          }
        },
      )
    },
  ) { innerPadding ->
    LazyColumn(
      modifier =
        Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(horizontal = 16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      item {
        Spacer(modifier = Modifier.height(4.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          QuincenaType.entries.forEachIndexed { index, quincena ->
            SegmentedButton(
              selected = selectedQuincena == quincena,
              onClick = {
                onSyncFromWeb()
                onSelectQuincena(quincena)
              },
              shape = SegmentedButtonDefaults.itemShape(index = index, count = QuincenaType.entries.size),
              colors =
                SegmentedButtonDefaults.colors(
                  activeContainerColor = ActiveGreen,
                  activeContentColor = OnActiveGreen,
                ),
              modifier =
                Modifier.testTag(
                  if (quincena == QuincenaType.Q05) "tab_quincena_05" else "tab_quincena_20",
                ),
            ) {
              Text(
                text = quincena.label,
                fontWeight = if (selectedQuincena == quincena) FontWeight.Bold else FontWeight.Medium,
              )
            }
          }
        }
      }

      if (!hasNotificationPermission || !notificationsEnabled) {
        item {
          Card(
            colors =
              CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
              ),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Notificaciones del teléfono desactivadas",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = "Necesario para mostrar las alarmas de pago en tu teléfono.",
                  style = MaterialTheme.typography.bodySmall,
                )
              }
              Spacer(modifier = Modifier.width(8.dp))
              Button(
                onClick = {
                  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !hasNotificationPermission &&
                    !askedNotificationOnce
                  ) {
                    askedNotificationOnce = true
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                  } else {
                    openAppNotificationSettings(context)
                  }
                },
                modifier = Modifier.minimumInteractiveComponentSize(),
              ) {
                Text("Permitir")
              }
            }
          }
        }
      }

      if (!canUseExactAlarms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        item {
          Card(
            colors =
              CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
              ),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Alarmas exactas desactivadas",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = "Actívalas para que las alarmas suenen a la hora exacta y envíen WhatsApp en segundo plano.",
                  style = MaterialTheme.typography.bodySmall,
                )
              }
              Spacer(modifier = Modifier.width(8.dp))
              OutlinedButton(
                onClick = { openExactAlarmSettings(context) },
                modifier = Modifier.minimumInteractiveComponentSize(),
              ) {
                Text("Activar")
              }
            }
          }
        }
      }

      item {
        val cardBorderColor =
          if (selectedQuincena == QuincenaType.Q05) Q05CardBorder else Q20CardBorder
        val monthYearLabel = ReminderLogic.formatMonthYearLabel(targetYearMonth)
        OutlinedCard(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.outlinedCardColors(containerColor = WebCardSurface),
          border = BorderStroke(1.5.dp, cardBorderColor),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = "${selectedQuincena.label} • $monthYearLabel",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = WebCardOnSurface,
              )
              Text(
                text = "Marca el check para activar alarma y recordatorio si sigue sin pagar en la pantalla principal.",
                style = MaterialTheme.typography.bodySmall,
                color = WebCardMutedText,
              )
              val statusLabel =
                if (isCloudSyncing) "Sincronizando checks con Supabase..." else cloudSyncStatus
              val isSyncedOk = !isCloudSyncing && cloudSyncStatus.startsWith("Sincronizado")
              Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = if (isSyncedOk) ActiveGreen else WebCardMutedText,
              )
            }

            if (config.items.isEmpty()) {
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = ExpenseRowUnpaidBg,
                border = BorderStroke(1.dp, ExpenseRowUnpaidBorder),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = "Sin gastos sincronizados para ${selectedQuincena.label}. Toca el botón Sincronizar arriba.",
                  style = MaterialTheme.typography.bodySmall,
                  color = ExpenseRowUnpaidText,
                  modifier = Modifier.padding(12.dp),
                )
              }
            } else {
              Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                config.items.forEach { expenseItem ->
                  FixedExpenseRowItem(
                    item = expenseItem,
                    onToggleMonitored = { checked ->
                      if (checked &&
                        !hasNotificationPermission &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                      ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                      }
                      onToggleItemMonitored(selectedQuincena, expenseItem.id, checked)
                    },
                    onMissingValueClick = {
                      onShowMessage("Este gasto ya está marcado como pagado en la pantalla principal.")
                    },
                  )
                }
              }
            }
          }
        }
      }

      item {
        DueDateCard(
          quincena = selectedQuincena,
          config = config,
          targetYearMonth = targetYearMonth,
          dueDayText = dueDayText,
          onDueDayChange = { input ->
            onMarkDirty()
            dueDayText = input.filter { it.isDigit() }.take(2)
            dueDayText.toIntOrNull()?.let { day ->
              if (day in 1..31) {
                onUpdateSchedule(selectedQuincena, day, null, null, null, null, null, null, null)
              }
            }
          },
          onDone = { focusManager.clearFocus() },
        )
      }

      item {
        NormalAlarmCard(
          quincena = selectedQuincena,
          config = config,
          targetYearMonth = targetYearMonth,
          startNormalText = startNormalText,
          onStartNormalChange = { input ->
            onMarkDirty()
            startNormalText = input.filter { it.isDigit() }.take(2)
            startNormalText.toIntOrNull()?.let { day ->
              if (day in 1..31) {
                onUpdateSchedule(selectedQuincena, null, day, null, null, null, null, null, null)
              }
            }
          },
          onDone = { focusManager.clearFocus() },
          onTapNormalTime = { editingNormalTime = true },
        )
      }

      item {
        AggressiveAlarmCard(
          quincena = selectedQuincena,
          config = config,
          targetYearMonth = targetYearMonth,
          startAggressiveText = startAggressiveText,
          onStartAggressiveChange = { input ->
            onMarkDirty()
            startAggressiveText = input.filter { it.isDigit() }.take(2)
            startAggressiveText.toIntOrNull()?.let { day ->
              if (day in 1..31) {
                onUpdateSchedule(selectedQuincena, null, null, day, null, null, null, null, null)
              }
            }
          },
          onDone = { focusManager.clearFocus() },
          onChangeAggressiveCount = { delta ->
            val nextCount = (config.aggressiveTimesPerDay + delta).coerceIn(3, 12)
            onUpdateSchedule(selectedQuincena, null, null, null, null, null, nextCount, null, null)
          },
          onTapAggressiveSlot = { index ->
            editingAggressiveSlotIndex = index
          },
        )
      }

      item {
        WhatsAppAndPreviewCard(
          quincena = selectedQuincena,
          config = config,
          targetYearMonth = targetYearMonth,
          provider = settings.whatsappProvider,
          autoSendEnabled = settings.whatsappAutoSendEnabled,
          whatsappText = whatsappText,
          apiKeyText = apiKeyText,
          greenApiUrlText = greenApiUrlText,
          greenInstanceIdText = greenInstanceIdText,
          greenTokenText = greenTokenText,
          lastSendStatus = settings.lastWhatsappSendStatus,
          onSelectProvider = { chosen ->
            onUpdateWhatsappConfig(null, null, chosen, null, null, null)
          },
          onToggleAutoSend = { enabled ->
            onUpdateWhatsappConfig(enabled, null, null, null, null, null)
          },
          onWhatsappChange = { value ->
            whatsappText = value.filter { it.isDigit() || it == '+' }
            onUpdateWhatsappNumber(whatsappText)
          },
          onApiKeyChange = { value ->
            apiKeyText = value.trim()
            onUpdateWhatsappConfig(null, apiKeyText, null, null, null, null)
          },
          onGreenApiUrlChange = { value ->
            greenApiUrlText = value.trim()
            onUpdateWhatsappConfig(null, null, null, greenApiUrlText, null, null)
          },
          onGreenInstanceIdChange = { value ->
            greenInstanceIdText = value.trim()
            onUpdateWhatsappConfig(null, null, null, null, greenInstanceIdText, null)
          },
          onGreenTokenChange = { value ->
            greenTokenText = value.trim()
            onUpdateWhatsappConfig(null, null, null, null, null, greenTokenText)
          },
          onOpenProviderGuide = {
            val url = WhatsAppAutoSender.guideUrlFor(settings.whatsappProvider)
            runCatching {
              context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                  addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
              )
            }.onFailure {
              onShowMessage("No se pudo abrir la página del servicio.")
            }
          },
        )
      }

      item {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = "Contraseña para entrar a Editar",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
              value = newPasswordText,
              onValueChange = { input -> newPasswordText = input.filter { it.isDigit() } },
              label = { Text("Nueva contraseña numérica") },
              singleLine = true,
              keyboardOptions =
                KeyboardOptions(
                  keyboardType = KeyboardType.NumberPassword,
                  imeAction = ImeAction.Done,
                ),
              keyboardActions =
                KeyboardActions(
                  onDone = {
                    if (newPasswordText.isNotBlank()) {
                      onUpdatePassword(newPasswordText)
                      newPasswordText = ""
                      focusManager.clearFocus()
                    }
                  },
                ),
              visualTransformation = PasswordVisualTransformation(),
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
              onClick = {
                if (newPasswordText.isNotBlank()) {
                  onUpdatePassword(newPasswordText)
                  newPasswordText = ""
                  focusManager.clearFocus()
                }
              },
              enabled = newPasswordText.isNotBlank(),
              modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
              Text("Cambiar contraseña")
            }
          }
        }
      }

      item {
        AppUpdateCard(
          updateState = appUpdateState,
          onCheckUpdate = onCheckAppUpdate,
          onDownloadUpdate = onDownloadAppUpdate,
          onCancelDownload = onCancelAppUpdateDownload,
          onAllowUnknownSources = onAllowUnknownSources,
          onInstallUpdate = onInstallAppUpdate,
        )
      }

      item {
        Button(
          onClick = {
            focusManager.clearFocus()
            if (newPasswordText.isNotBlank()) {
              onUpdatePassword(newPasswordText)
              newPasswordText = ""
            }
            onSaveAndReschedule()
          },
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("save_editar_button"),
        ) {
          Text("Listo (los cambios ya están activos)")
        }
        Spacer(modifier = Modifier.height(24.dp))
        Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.ime))
      }
    }
  }

  if (editingNormalTime) {
    TimePickerConfirmDialog(
      title = "Hora alarma normal",
      initialHour = config.normalHour,
      initialMinute = config.normalMinute,
      onDismiss = { editingNormalTime = false },
      onConfirmTime = { hour, minute ->
        onUpdateSchedule(selectedQuincena, null, null, null, hour, minute, null, null, null)
        editingNormalTime = false
      },
    )
  }

  editingAggressiveSlotIndex?.let { slotIndex ->
    val currentHour = config.aggressiveSlots().getOrNull(slotIndex)?.first ?: 9
    val currentMinute = config.aggressiveSlots().getOrNull(slotIndex)?.second ?: 0
    TimePickerConfirmDialog(
      title = "Hora de alarma agresiva #${slotIndex + 1}",
      initialHour = currentHour,
      initialMinute = currentMinute,
      onDismiss = { editingAggressiveSlotIndex = null },
      onConfirmTime = { newHour, newMinute ->
        val updatedHours =
          config.aggressiveHours.toMutableList().apply {
            if (slotIndex in indices) set(slotIndex, newHour)
          }
        val updatedMinutes =
          MutableList(updatedHours.size) { idx ->
            if (idx == slotIndex) newMinute else config.aggressiveMinutes.getOrElse(idx) { 0 }
          }
        onUpdateSchedule(
          selectedQuincena,
          null,
          null,
          null,
          null,
          null,
          null,
          updatedHours,
          updatedMinutes,
        )
        editingAggressiveSlotIndex = null
      },
    )
  }

  if (showUnsavedExitDialog) {
    UnsavedChangesExitDialog(
      onDismiss = { showUnsavedExitDialog = false },
      onDiscardAndExit = {
        showUnsavedExitDialog = false
        newPasswordText = ""
        onDiscardAndExit()
      },
      onSaveAndExit = {
        showUnsavedExitDialog = false
        val pendingPwd = newPasswordText.trim().takeIf { it.isNotEmpty() }
        newPasswordText = ""
        onSaveAndExit(pendingPwd)
      },
    )
  }
}

@Composable
private fun FixedExpenseRowItem(
  item: FixedExpenseItem,
  onToggleMonitored: (Boolean) -> Unit,
  onMissingValueClick: () -> Unit,
) {
  val hasValidValor = item.valueText.isNotBlank()
  val canToggle = !item.isPaidInWeb
  val rowBg = if (item.isPaidInWeb) ExpenseRowPaidBg else ExpenseRowUnpaidBg
  val rowBorder = if (item.isPaidInWeb) ExpenseRowPaidBorder else ExpenseRowUnpaidBorder
  val rowTextColor = if (item.isPaidInWeb) ExpenseRowPaidText else ExpenseRowUnpaidText

  Surface(
    color = rowBg,
    shape = RoundedCornerShape(10.dp),
    border = BorderStroke(1.dp, rowBorder),
    modifier =
      Modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = 48.dp)
        .then(
          if (item.isPaidInWeb) {
            Modifier.clickable { onMissingValueClick() }
          } else {
            Modifier
          },
        ),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = 2.dp, end = 8.dp, top = 1.dp, bottom = 1.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Checkbox(
        checked = item.isMonitored,
        onCheckedChange = { checked ->
          if (canToggle) onToggleMonitored(checked)
        },
        enabled = canToggle,
        colors =
          CheckboxDefaults.colors(
            checkedColor = ActiveGreen,
            checkmarkColor = OnActiveGreen,
            uncheckedColor = ExpenseUncheckedBox,
            disabledCheckedColor = ExpensePaidCheckboxDisabled,
            disabledUncheckedColor = ExpensePaidCheckboxDisabled,
            disabledIndeterminateColor = ExpensePaidCheckboxDisabled,
          ),
        modifier = Modifier.testTag("monitor_checkbox_${item.id}"),
      )
      Text(
        text = item.name,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        color = rowTextColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textDecoration = if (item.isPaidInWeb) TextDecoration.LineThrough else TextDecoration.None,
        modifier = Modifier
          .weight(1f)
          .padding(end = 8.dp),
      )
      if (item.isMonitored) {
        Icon(
          imageVector = Icons.Rounded.NotificationsActive,
          contentDescription =
            if (item.isPaidInWeb) {
              "Alarma marcada (pagado en pantalla principal)"
            } else {
              "Alarma activa"
            },
          tint = if (item.isPaidInWeb) ExpenseRowPaidText else ActiveGreen,
          modifier = Modifier
            .padding(end = 6.dp)
            .size(16.dp)
            .testTag("monitor_bell_${item.id}"),
        )
      }
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (item.isPaidInWeb) ExpenseRowPaidBg else ValorPillBg,
        border = BorderStroke(1.dp, if (item.isPaidInWeb) ExpenseRowPaidBorder else ValorPillBorder),
      ) {
        Box(
          modifier = Modifier
            .widthIn(min = 96.dp)
            .padding(horizontal = 12.dp, vertical = 5.dp),
          contentAlignment = Alignment.CenterStart,
        ) {
          Text(
            text =
              if (!item.isPaidInWeb) {
                item.valueText.ifBlank { "Sin valor" }
              } else {
                item.valueText.ifBlank { "Valor" }
              },
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (!item.isPaidInWeb && hasValidValor) FontWeight.SemiBold else FontWeight.Medium,
            color =
              when {
                item.isPaidInWeb -> ExpenseRowPaidText
                hasValidValor -> ExpenseRowUnpaidText
                else -> ValorPlaceholderText
              },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

@Composable
private fun DueDateCard(
  quincena: QuincenaType,
  config: QuincenaScheduleConfig,
  targetYearMonth: Pair<Int, Int>?,
  dueDayText: String,
  onDueDayChange: (String) -> Unit,
  onDone: () -> Unit,
) {
  OutlinedCard(
    modifier = Modifier.fillMaxWidth(),
    colors =
      CardDefaults.outlinedCardColors(
        containerColor = DueDateCardBg,
        contentColor = AlarmCardInk,
      ),
    border = BorderStroke(1.2.dp, DueDateCardBorder),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = DueDateAccentOrange.copy(alpha = 0.16f),
          modifier = Modifier.size(36.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Schedule,
              contentDescription = null,
              tint = DueDateAccentOrange,
              modifier = Modifier.size(20.dp),
            )
          }
        }
        Text(
          text = "Fecha límite de pago • ${quincena.label}",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          color = AlarmCardInk,
        )
      }
      OutlinedTextField(
        value = dueDayText,
        onValueChange = onDueDayChange,
        label = { Text("Día límite del mes") },
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedContainerColor = ValorPillBg,
            unfocusedContainerColor = ValorPillBg,
            focusedTextColor = AlarmCardInk,
            unfocusedTextColor = AlarmCardInk,
            focusedBorderColor = DueDateAccentOrange,
            unfocusedBorderColor = DueDateCardBorder,
            focusedLabelColor = DueDateAccentOrange,
            unfocusedLabelColor = AlarmCardMutedInk,
          ),
        supportingText = {
          Text(
            text =
              ReminderLogic.formatDueDateCalendarText(
                dueDay = config.dueDay,
                targetYearMonth = targetYearMonth,
              ),
            color = AlarmCardMutedInk,
          )
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        singleLine = true,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("input_due_day"),
      )
    }
  }
}

@Composable
private fun NormalAlarmCard(
  quincena: QuincenaType,
  config: QuincenaScheduleConfig,
  targetYearMonth: Pair<Int, Int>?,
  startNormalText: String,
  onStartNormalChange: (String) -> Unit,
  onDone: () -> Unit,
  onTapNormalTime: () -> Unit,
) {
  OutlinedCard(
    modifier = Modifier.fillMaxWidth(),
    colors =
      CardDefaults.outlinedCardColors(
        containerColor = NormalAlarmCardBg,
        contentColor = AlarmCardInk,
      ),
    border = BorderStroke(1.2.dp, NormalAlarmCardBorder),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = SaveActionBlue.copy(alpha = 0.16f),
          modifier = Modifier.size(36.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.NotificationsActive,
              contentDescription = null,
              tint = SaveActionBlue,
              modifier = Modifier.size(20.dp),
            )
          }
        }
        Column(modifier = Modifier.weight(1f)) {
          val now = remember { Calendar.getInstance() }
          val isNormalToday = ReminderLogic.isNormalOnDate(now, config, targetYearMonth)
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = "Alarma Normal (1 vez al día)",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = AlarmCardInk,
              modifier = Modifier.weight(1f, fill = false),
            )
            if (isNormalToday) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = ActiveGreen,
              ) {
                Text(
                  text = "ACTIVA HOY",
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.Bold,
                  color = OnActiveGreen,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
              }
            }
          }
          Text(
            text =
              ReminderLogic.formatNormalAlarmSubtitle(
                quincena = quincena,
                config = config,
                targetYearMonth = targetYearMonth,
              ),
            style = MaterialTheme.typography.bodySmall,
            color = if (isNormalToday) SaveActionBlue else AlarmCardMutedInk,
          )
        }
      }

      OutlinedTextField(
        value = startNormalText,
        onValueChange = onStartNormalChange,
        label = { Text("Día de inicio (alarma normal)") },
        supportingText = {
          Text(
            text =
              ReminderLogic.formatStartDayCalendarText(
                startDay = config.startNormalDay,
                targetYearMonth = targetYearMonth,
                dueDay = config.dueDay,
              ),
            color = AlarmCardMutedInk,
          )
        },
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedContainerColor = ValorPillBg,
            unfocusedContainerColor = ValorPillBg,
            focusedTextColor = AlarmCardInk,
            unfocusedTextColor = AlarmCardInk,
            focusedBorderColor = SaveActionBlue,
            unfocusedBorderColor = NormalAlarmCardBorder,
            focusedLabelColor = SaveActionBlue,
            unfocusedLabelColor = AlarmCardMutedInk,
          ),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        singleLine = true,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("input_start_normal"),
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Hora alarma normal",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = AlarmCardInk,
          )
          Text(
            text = "Toca para ajustar hora y minutos",
            style = MaterialTheme.typography.bodySmall,
            color = AlarmCardMutedInk,
          )
        }
        Spacer(modifier = Modifier.width(8.dp))
        FilledTonalButton(
          onClick = onTapNormalTime,
          colors =
            ButtonDefaults.filledTonalButtonColors(
              containerColor = ValorPillBg,
              contentColor = SaveActionBlue,
            ),
          modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag("normal_time_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Alarm,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = ReminderLogic.formatHourMinute12h(config.normalHour, config.normalMinute),
            fontWeight = FontWeight.Bold,
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AggressiveAlarmCard(
  quincena: QuincenaType,
  config: QuincenaScheduleConfig,
  targetYearMonth: Pair<Int, Int>?,
  startAggressiveText: String,
  onStartAggressiveChange: (String) -> Unit,
  onDone: () -> Unit,
  onChangeAggressiveCount: (Int) -> Unit,
  onTapAggressiveSlot: (Int) -> Unit,
) {
  OutlinedCard(
    modifier = Modifier.fillMaxWidth(),
    colors =
      CardDefaults.outlinedCardColors(
        containerColor = AggressiveAlarmCardBg,
        contentColor = AlarmCardInk,
      ),
    border = BorderStroke(1.2.dp, AggressiveAlarmCardBorder),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = DiscardActionRed.copy(alpha = 0.16f),
          modifier = Modifier.size(36.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Alarm,
              contentDescription = null,
              tint = DiscardActionRed,
              modifier = Modifier.size(20.dp),
            )
          }
        }
        Column(modifier = Modifier.weight(1f)) {
          val now = remember { Calendar.getInstance() }
          val isAggressiveToday = ReminderLogic.isAggressiveOnDate(now, config, targetYearMonth)
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = "Alarmas Agresivas (varias veces al día)",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = AlarmCardInk,
              modifier = Modifier.weight(1f, fill = false),
            )
            if (isAggressiveToday) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = ActiveGreen,
              ) {
                Text(
                  text = "ACTIVA HOY",
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.Bold,
                  color = OnActiveGreen,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
              }
            }
          }
          Text(
            text =
              ReminderLogic.formatAggressiveAlarmSubtitle(
                quincena = quincena,
                config = config,
                targetYearMonth = targetYearMonth,
              ),
            style = MaterialTheme.typography.bodySmall,
            color = if (isAggressiveToday) DiscardActionRed else AlarmCardMutedInk,
          )
        }
      }

      OutlinedTextField(
        value = startAggressiveText,
        onValueChange = onStartAggressiveChange,
        label = { Text("Día de inicio (alarma agresiva)") },
        supportingText = {
          Text(
            text =
              ReminderLogic.formatStartDayCalendarText(
                startDay = config.startAggressiveDay,
                targetYearMonth = targetYearMonth,
                dueDay = config.dueDay,
              ),
            color = AlarmCardMutedInk,
          )
        },
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedContainerColor = ValorPillBg,
            unfocusedContainerColor = ValorPillBg,
            focusedTextColor = AlarmCardInk,
            unfocusedTextColor = AlarmCardInk,
            focusedBorderColor = DiscardActionRed,
            unfocusedBorderColor = AggressiveAlarmCardBorder,
            focusedLabelColor = DiscardActionRed,
            unfocusedLabelColor = AlarmCardMutedInk,
          ),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        singleLine = true,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("input_start_aggressive"),
      )

      HorizontalDivider(color = AggressiveAlarmCardBorder.copy(alpha = 0.7f))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Cantidad de alarmas al día",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = AlarmCardInk,
          )
          Text(
            text = "${config.aggressiveTimesPerDay} veces al día (mínimo 3)",
            style = MaterialTheme.typography.bodySmall,
            color = AlarmCardMutedInk,
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = { onChangeAggressiveCount(-1) },
            enabled = config.aggressiveTimesPerDay > 3,
            colors =
              ButtonDefaults.outlinedButtonColors(
                containerColor = ValorPillBg,
                contentColor = DiscardActionRed,
                disabledContainerColor = ValorPillBg.copy(alpha = 0.5f),
                disabledContentColor = AlarmCardMutedInk.copy(alpha = 0.5f),
              ),
            border = BorderStroke(1.dp, AggressiveAlarmCardBorder),
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Text("-")
          }
          OutlinedButton(
            onClick = { onChangeAggressiveCount(1) },
            colors =
              ButtonDefaults.outlinedButtonColors(
                containerColor = ValorPillBg,
                contentColor = DiscardActionRed,
              ),
            border = BorderStroke(1.dp, AggressiveAlarmCardBorder),
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Text("+")
          }
        }
      }

      Text(
        text = "Horas de alarma agresiva (toca una para cambiar):",
        style = MaterialTheme.typography.labelMedium,
        color = AlarmCardMutedInk,
      )
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        config.aggressiveSlots().forEachIndexed { index, (hour, minute) ->
          AssistChip(
            onClick = { onTapAggressiveSlot(index) },
            colors =
              AssistChipDefaults.assistChipColors(
                containerColor = ValorPillBg,
                labelColor = AlarmCardInk,
                leadingIconContentColor = DiscardActionRed,
              ),
            border = BorderStroke(1.dp, AggressiveAlarmCardBorder),
            label = { Text(ReminderLogic.formatHourMinute12h(hour, minute)) },
            leadingIcon = {
              Icon(
                imageVector = Icons.Rounded.Alarm,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
            },
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhatsAppAndPreviewCard(
  quincena: QuincenaType,
  config: QuincenaScheduleConfig,
  targetYearMonth: Pair<Int, Int>?,
  provider: WhatsAppProvider,
  autoSendEnabled: Boolean,
  whatsappText: String,
  apiKeyText: String,
  greenApiUrlText: String,
  greenInstanceIdText: String,
  greenTokenText: String,
  lastSendStatus: String,
  onSelectProvider: (WhatsAppProvider) -> Unit,
  onToggleAutoSend: (Boolean) -> Unit,
  onWhatsappChange: (String) -> Unit,
  onApiKeyChange: (String) -> Unit,
  onGreenApiUrlChange: (String) -> Unit,
  onGreenInstanceIdChange: (String) -> Unit,
  onGreenTokenChange: (String) -> Unit,
  onOpenProviderGuide: () -> Unit,
) {
  val context = LocalContext.current
  val focusManager = LocalFocusManager.current
  val unpaid = ReminderLogic.unpaidMonitoredItems(config)
  val daysLeft = ReminderLogic.calculateDaysRemaining(Calendar.getInstance(), config, targetYearMonth)
  val previewMessage =
    ReminderLogic.buildReminderMessage(
      quincena = quincena,
      pendingItems = unpaid,
      daysRemaining = daysLeft,
      dueDay = config.dueDay,
      targetYearMonth = targetYearMonth,
    )

  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "WhatsApp automático (${provider.label})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Envía el aviso automáticamente al sonar la alarma",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
          checked = autoSendEnabled,
          onCheckedChange = onToggleAutoSend,
          modifier = Modifier.testTag("whatsapp_auto_send_switch"),
        )
      }

      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = "Servicio de envío automático:",
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.SemiBold,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          WhatsAppProvider.entries.forEach { item ->
            val selected = item == provider
            val modeTag =
              if (item == WhatsAppProvider.GREEN_API || item == WhatsAppProvider.TEXTMEFLOW) {
                " (QR)"
              } else {
                " (Sin QR)"
              }
            FilterChip(
              selected = selected,
              onClick = { onSelectProvider(item) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = ActiveGreen.copy(alpha = 0.16f),
                  selectedLabelColor = ActiveGreen,
                ),
              label = {
                Text(
                  text = "${item.label}$modeTag",
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              },
              modifier = Modifier.testTag("whatsapp_provider_${item.id}"),
            )
          }
        }
      }

      OutlinedTextField(
        value = whatsappText,
        onValueChange = onWhatsappChange,
        label = { Text("Número de WhatsApp") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        singleLine = true,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("whatsapp_number_input"),
      )

      when (provider) {
        WhatsAppProvider.GREEN_API -> {
          OutlinedTextField(
            value = greenInstanceIdText,
            onValueChange = onGreenInstanceIdChange,
            label = { Text("idInstance (Green-API)") },
            placeholder = { Text("Ej: 7103123456") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            singleLine = true,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("green_instance_input"),
          )
          OutlinedTextField(
            value = greenTokenText,
            onValueChange = onGreenTokenChange,
            label = { Text("apiTokenInstance (Green-API)") },
            placeholder = { Text("Token largo de tu consola") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            singleLine = true,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("green_token_input"),
          )
          OutlinedTextField(
            value = greenApiUrlText,
            onValueChange = onGreenApiUrlChange,
            label = { Text("apiUrl (de tu consola Green-API)") },
            placeholder = { Text("https://api.green-api.com") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            singleLine = true,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("green_url_input"),
          )
        }

        WhatsAppProvider.TEXTMEFLOW -> {
          OutlinedTextField(
            value = apiKeyText,
            onValueChange = onApiKeyChange,
            label = { Text("API Key de TextMeFlow") },
            placeholder = { Text("Ej: tmf_...") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            singleLine = true,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("whatsapp_apikey_input"),
          )
        }

        WhatsAppProvider.WHATABOT -> {
          OutlinedTextField(
            value = apiKeyText,
            onValueChange = onApiKeyChange,
            label = { Text("API Key de Whatabot") },
            placeholder = { Text("Pegar ApiKey que responde el bot") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            singleLine = true,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("whatsapp_apikey_input"),
          )
        }

        WhatsAppProvider.CALLMEBOT -> {
          OutlinedTextField(
            value = apiKeyText,
            onValueChange = onApiKeyChange,
            label = { Text("API Key de CallMeBot") },
            placeholder = { Text("Ej: 1234567") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            singleLine = true,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("whatsapp_apikey_input"),
          )
        }
      }

      Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          val (guideTitle, guideBody, guideButtonLabel) =
            when (provider) {
              WhatsAppProvider.GREEN_API ->
                Triple(
                  "Cómo activar Green-API (ILIMITADO gratis para siempre, requiere QR):",
                  "1) Crea cuenta gratis en console.green-api.com (Plan Developer: mensajes ILIMITADOS gratis para siempre hasta 3 chats).\n" +
                    "2) Crea una instancia y escanea el QR una sola vez con tu WhatsApp (Dispositivos vinculados).\n" +
                    "3) Pega aquí tu idInstance, apiTokenInstance y apiUrl.",
                  "Abrir Green-API",
                )
              WhatsAppProvider.TEXTMEFLOW ->
                Triple(
                  "Cómo activar TextMeFlow (gratis, requiere QR):",
                  "1) Entra a textmeflow.eu (50 mensajes/mes gratis para siempre, sin tarjeta).\n" +
                    "2) Vincula tu WhatsApp escaneando el código QR (Dispositivos vinculados).\n" +
                    "3) Copia tu API Key (empieza por tmf_) y pégala arriba.",
                  "Abrir TextMeFlow",
                )
              WhatsAppProvider.CALLMEBOT ->
                Triple(
                  "Cómo activar CallMeBot (sin vincular tu WhatsApp):",
                  "1) Guarda el número oficial de la guía en tus contactos y envíale \"I allow callmebot to send me messages\".\n" +
                    "2) Es gratis para uso personal continuo (sin límite fijo de 200 mensajes, con uso justo).",
                  "Obtener API Key CallMeBot",
                )
              WhatsAppProvider.WHATABOT ->
                Triple(
                  "Cómo activar Whatabot (sin vincular tu WhatsApp):",
                  "1) Toca el botón para abrir whatabot.io/get-started y escribe al bot de Whatabot el mensaje: \"I allow whatabot to send me messages\".\n" +
                    "2) No escaneas QR ni vinculas tu cuenta; el bot te responde con tu API Key.\n" +
                    "3) Incluye ~200 mensajes gratis de prueba (sin límite por largo de texto). Cuando se acaben, puedes usar CallMeBot (sin QR) o Green-API (ilimitado gratis con QR).",
                  "Abrir Whatabot",
                )
            }
          Text(
            text = guideTitle,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = guideBody,
            style = MaterialTheme.typography.bodySmall,
          )
          OutlinedButton(
            onClick = onOpenProviderGuide,
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(guideButtonLabel)
          }
        }
      }

      if (lastSendStatus.isNotBlank()) {
        Surface(
          shape = MaterialTheme.shapes.small,
          color = MaterialTheme.colorScheme.surfaceVariant,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = lastSendStatus,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(10.dp),
          )
        }
      }

      if (unpaid.isEmpty()) {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = AllClearGreenBg,
          border = BorderStroke(1.2.dp, AllClearGreenBorder),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("all_clear_status_card"),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.CheckCircle,
              contentDescription = null,
              tint = ActiveGreen,
              modifier = Modifier.size(22.dp),
            )
            Text(
              text = "Todo está al día, no debes nada",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = ActiveGreen,
            )
          }
        }
      } else {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surfaceVariant,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = "Mensaje automático a WhatsApp (${unpaid.size} pendientes activos):",
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = previewMessage,
              style = MaterialTheme.typography.bodySmall,
            )
          }
        }

        OutlinedButton(
          onClick = {
            runCatching {
              context.startActivity(
                WhatsAppAutoSender.buildWhatsAppDirectIntent(whatsappText, previewMessage),
              )
            }
          },
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("open_whatsapp_direct_button"),
        ) {
          Text("Abrir WhatsApp directo (sin bot)")
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerConfirmDialog(
  title: String,
  initialHour: Int,
  initialMinute: Int,
  onDismiss: () -> Unit,
  onConfirmTime: (Int, Int) -> Unit,
) {
  val timeState =
    rememberTimePickerState(
      initialHour = initialHour.coerceIn(0, 23),
      initialMinute = initialMinute.coerceIn(0, 59),
      is24Hour = false,
    )
  var useKeyboardInput by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        IconButton(onClick = { useKeyboardInput = !useKeyboardInput }) {
          Icon(
            imageVector = if (useKeyboardInput) Icons.Rounded.Schedule else Icons.Rounded.Keyboard,
            contentDescription = "Cambiar modo de hora",
          )
        }
      }
    },
    text = {
      Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
      ) {
        if (useKeyboardInput) {
          TimeInput(state = timeState)
        } else {
          TimePicker(state = timeState)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirmTime(timeState.hour, timeState.minute) },
        modifier = Modifier
          .minimumInteractiveComponentSize()
          .testTag("time_picker_ok_button"),
      ) {
        Text("OK")
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.minimumInteractiveComponentSize(),
      ) {
        Text(stringResource(R.string.action_cancel))
      }
    },
  )
}

@Composable
private fun UnsavedChangesExitDialog(
  onDismiss: () -> Unit,
  onDiscardAndExit: () -> Unit,
  onSaveAndExit: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    shape = RoundedCornerShape(24.dp),
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    tonalElevation = 6.dp,
    icon = {
      Surface(
        shape = CircleShape,
        color = SaveActionBlue.copy(alpha = 0.14f),
        modifier = Modifier.size(56.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Rounded.Save,
            contentDescription = null,
            tint = SaveActionBlue,
            modifier = Modifier.size(28.dp),
          )
        }
      }
    },
    title = {
      Text(
        text = "¿Deseas guardar los cambios?",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    text = {
      Text(
        text = "Guarda todos tus ajustes antes de salir o sal sin conservar los cambios recientes.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Button(
          onClick = onDiscardAndExit,
          shape = RoundedCornerShape(14.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = DiscardActionRed,
              contentColor = OnDiscardActionRed,
            ),
          modifier = Modifier
            .weight(1f)
            .minimumInteractiveComponentSize()
            .testTag("exit_discard_button"),
        ) {
          Text(
            text = "Salir",
            fontWeight = FontWeight.SemiBold,
          )
        }
        Button(
          onClick = onSaveAndExit,
          shape = RoundedCornerShape(14.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = SaveActionBlue,
              contentColor = OnSaveActionBlue,
            ),
          modifier = Modifier
            .weight(1f)
            .minimumInteractiveComponentSize()
            .testTag("exit_save_button"),
        ) {
          Text(
            text = "Guardar",
            fontWeight = FontWeight.SemiBold,
          )
        }
      }
    },
  )
}
