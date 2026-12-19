package com.example.ui.webapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.ui.theme.DiscardActionRed
import com.example.ui.theme.OnDiscardActionRed
import com.example.ui.theme.OnSaveActionBlue
import com.example.ui.theme.SaveActionBlue

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GastosWebAppScreen(
  notificationIntent: Intent? = null,
  onNotificationIntentConsumed: () -> Unit = {},
  viewModel: WebAppViewModel = viewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val focusManager = LocalFocusManager.current
  val keyboardController = LocalSoftwareKeyboardController.current
  val snackbarHostState = remember { SnackbarHostState() }

  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
  var allowMultipleFiles by remember { mutableStateOf(false) }

  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (!granted) {
        viewModel.showSnackbar("Activa el permiso de notificaciones para recibir alertas en el celular.")
      }
    }

  LaunchedEffect(Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  LaunchedEffect(notificationIntent) {
    if (notificationIntent != null) {
      viewModel.handleNotificationIntent(notificationIntent)
      onNotificationIntentConsumed()
    }
  }

  val filePickerLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
      val callback = pendingFileCallback
      pendingFileCallback = null
      if (callback != null) {
        if (uris.isEmpty()) {
          callback.onReceiveValue(null)
        } else {
          val selected = if (allowMultipleFiles) uris else uris.take(1)
          callback.onReceiveValue(selected.toTypedArray())
        }
      }
    }

  LaunchedEffect(uiState.isEditarOpen, uiState.showPasswordDialog) {
    if (uiState.isEditarOpen || uiState.showPasswordDialog) {
      focusManager.clearFocus()
      keyboardController?.hide()
      webViewRef?.clearFocus()
    }
    if (uiState.isEditarOpen) {
      webViewRef?.evaluateJavascript(WebViewNativeBridge.SYNC_NOW_JS, null)
    } else {
      webViewRef?.evaluateJavascript(
        "(function(){if(window.__injectOrUpdateLiveDateBadge){window.__injectOrUpdateLiveDateBadge();}})();",
        null,
      )
      webViewRef?.evaluateJavascript(WebViewNativeBridge.CLOSE_WEB_MENU_JS, null)
    }
  }

  LaunchedEffect(uiState.sessionRefreshNonce) {
    if (uiState.sessionRefreshNonce > 0) {
      webViewRef?.evaluateJavascript(WebViewNativeBridge.REFRESH_SUPABASE_SESSION_JS, null)
    }
  }

  LaunchedEffect(uiState.adicionalesSyncNonce, uiState.isLoading) {
    if (!uiState.isLoading && uiState.adicionalesSyncNonce > 0) {
      webViewRef?.evaluateJavascript(WebViewNativeBridge.REFRESH_ADICIONALES_JS, null)
    }
  }

  LaunchedEffect(uiState.snackbarMessage) {
    val msg = uiState.snackbarMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    viewModel.consumeSnackbar()
  }

  BackHandler(enabled = uiState.canGoBack && !uiState.isEditarOpen) {
    val wv = webViewRef
    if (wv != null && wv.canGoBack()) {
      wv.goBack()
    } else {
      viewModel.updateCanGoBack(false)
    }
  }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> {
          webViewRef?.onResume()
          webViewRef?.evaluateJavascript(WebViewNativeBridge.RESUME_SYNC_JS, null)
          viewModel.onAppResumed()
        }
        Lifecycle.Event.ON_PAUSE -> {
          webViewRef?.evaluateJavascript(WebViewNativeBridge.PAUSE_COMMIT_JS, null)
          webViewRef?.onPause()
        }
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      pendingFileCallback?.onReceiveValue(null)
      pendingFileCallback = null
      webViewRef?.apply {
        stopLoading()
        destroy()
      }
      webViewRef = null
    }
  }

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets.safeDrawing,
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
  ) { innerPadding ->
    Box(
      modifier =
        Modifier
          .fillMaxSize()
          .padding(innerPadding),
    ) {
      AndroidView(
        modifier = Modifier
          .fillMaxSize()
          .testTag("webview_container"),
        factory = { ctx ->
          val nativeBridge =
            WebViewNativeBridge(
              context = ctx,
              webViewProvider = { webViewRef },
              onMessage = { message -> viewModel.showSnackbar(message) },
              onOpenEditar = { viewModel.requestOpenEditar() },
              onWebSnapshotSynced = { snapshot -> viewModel.onWebSnapshotSynced(snapshot) },
              onSupabaseSessionSynced = { session -> viewModel.onSupabaseSessionSynced(session) },
              onGetAdicionalesJson = { monthKey -> viewModel.getAdicionalesJson(monthKey) },
              onSaveAdicionalesJson = { monthKey, itemsJson ->
                viewModel.saveAdicionalesJson(monthKey, itemsJson)
              },
            )

          WebView(ctx).apply {
            val webView = this
            layoutParams =
              ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              )
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER

            settings.apply {
              javaScriptEnabled = true
              domStorageEnabled = true
              databaseEnabled = true
              allowFileAccess = true
              allowContentAccess = true
              useWideViewPort = true
              loadWithOverviewMode = true
              setSupportZoom(false)
              builtInZoomControls = false
              displayZoomControls = false
              setSupportMultipleWindows(true)
              javaScriptCanOpenWindowsAutomatically = true
              cacheMode = WebSettings.LOAD_DEFAULT
              mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
              mediaPlaybackRequiresUserGesture = false
            }

            CookieManager.getInstance().apply {
              setAcceptCookie(true)
              setAcceptThirdPartyCookies(webView, true)
            }

            addJavascriptInterface(nativeBridge, "AndroidBridge")

            setDownloadListener { url, _, contentDisposition, mimeType, _ ->
              nativeBridge.handleDownload(url, contentDisposition, mimeType)
            }

            webViewClient =
              object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                  view?.evaluateJavascript(WebViewNativeBridge.PREHIDE_AUTH_BOX_JS, null)
                  viewModel.onPageStarted()
                  viewModel.updateCanGoBack(view?.canGoBack() == true)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                  CookieManager.getInstance().flush()
                  view?.evaluateJavascript(WebViewNativeBridge.PRINT_POLYFILL_JS, null)
                  view?.evaluateJavascript(
                    "(function(){if(window.__injectOrUpdateLiveDateBadge){window.__injectOrUpdateLiveDateBadge();}})();",
                    null,
                  )
                  viewModel.onPageFinished(view?.canGoBack() == true)
                }

                override fun shouldOverrideUrlLoading(
                  view: WebView?,
                  request: WebResourceRequest?,
                ): Boolean {
                  val uri = request?.url ?: return false
                  val scheme = uri.scheme?.lowercase() ?: return false
                  if (scheme == "http" || scheme == "https") {
                    return false
                  }
                  runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(intent)
                  }.onFailure {
                    viewModel.showSnackbar(ctx.getString(R.string.external_app_unavailable))
                  }
                  return true
                }

                override fun onReceivedError(
                  view: WebView?,
                  request: WebResourceRequest?,
                  error: WebResourceError?,
                ) {
                  if (request?.isForMainFrame == true) {
                    viewModel.onMainFrameError(error?.description?.toString())
                  }
                }
              }

            webChromeClient =
              object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                  if (newProgress >= 5) {
                    view?.evaluateJavascript(WebViewNativeBridge.PREHIDE_AUTH_BOX_JS, null)
                  }
                  if (newProgress >= 50) {
                    view?.evaluateJavascript(WebViewNativeBridge.PRINT_POLYFILL_JS, null)
                  }
                  viewModel.onProgressChanged(newProgress)
                }

                override fun onCreateWindow(
                  view: WebView?,
                  isDialog: Boolean,
                  isUserGesture: Boolean,
                  resultMsg: Message?,
                ): Boolean {
                  val href = view?.hitTestResult?.extra
                  if (!href.isNullOrBlank()) {
                    runCatching {
                      val intent = Intent(Intent.ACTION_VIEW, Uri.parse(href)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                      }
                      ctx.startActivity(intent)
                    }
                  }
                  return false
                }

                override fun onShowFileChooser(
                  webView: WebView?,
                  filePathCallback: ValueCallback<Array<Uri>>?,
                  fileChooserParams: FileChooserParams?,
                ): Boolean {
                  pendingFileCallback?.onReceiveValue(null)
                  pendingFileCallback = filePathCallback
                  allowMultipleFiles =
                    fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE

                  val mimeTypes = resolveAcceptedMimeTypes(fileChooserParams?.acceptTypes)
                  runCatching {
                    filePickerLauncher.launch(mimeTypes)
                  }.onFailure {
                    pendingFileCallback?.onReceiveValue(null)
                    pendingFileCallback = null
                  }
                  return true
                }

                override fun onJsAlert(
                  view: WebView?,
                  url: String?,
                  message: String?,
                  result: JsResult?,
                ): Boolean {
                  if (result == null) return false
                  val rawMessage = message.orEmpty()
                  val mentionsBoth =
                    rawMessage.contains("gasto", ignoreCase = true) &&
                      rawMessage.contains("valor", ignoreCase = true)

                  if (mentionsBoth && view != null) {
                    view.evaluateJavascript(WebViewNativeBridge.INSPECT_GASTO_VALOR_JS) { json ->
                      val resolvedMessage = resolveSpecificGastoValorMessage(rawMessage, json)
                      viewModel.showJsDialog(
                        JsDialogRequest.Alert(
                          message = resolvedMessage,
                          onConfirm = { result.confirm() },
                          onCancel = { result.cancel() },
                        ),
                      )
                    }
                  } else {
                    viewModel.showJsDialog(
                      JsDialogRequest.Alert(
                        message = rawMessage,
                        onConfirm = { result.confirm() },
                        onCancel = { result.cancel() },
                      ),
                    )
                  }
                  return true
                }

                override fun onJsConfirm(
                  view: WebView?,
                  url: String?,
                  message: String?,
                  result: JsResult?,
                ): Boolean {
                  if (result == null) return false
                  viewModel.showJsDialog(
                    JsDialogRequest.Confirm(
                      message = message.orEmpty(),
                      onConfirm = { result.confirm() },
                      onCancel = { result.cancel() },
                    ),
                  )
                  return true
                }

                override fun onJsPrompt(
                  view: WebView?,
                  url: String?,
                  message: String?,
                  defaultValue: String?,
                  result: JsPromptResult?,
                ): Boolean {
                  if (result == null) return false
                  viewModel.showJsDialog(
                    JsDialogRequest.Prompt(
                      message = message.orEmpty(),
                      defaultValue = defaultValue.orEmpty(),
                      onConfirm = { value -> result.confirm(value) },
                      onCancel = { result.cancel() },
                    ),
                  )
                  return true
                }
              }

            webViewRef = this
            loadUrl(WebAppViewModel.APP_URL)
          }
        },
        update = { webView ->
          webViewRef = webView
        },
      )

      AnimatedVisibility(
        visible = uiState.isLoading && !uiState.hasError,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter),
      ) {
        LinearProgressIndicator(
          progress = { (uiState.progress.coerceIn(0, 100)) / 100f },
          modifier = Modifier
            .fillMaxWidth()
            .height(3.dp),
        )
      }

      if (uiState.hasError) {
        WebErrorOverlay(
          onRetry = {
            viewModel.clearErrorForRetry()
            webViewRef?.loadUrl(WebAppViewModel.APP_URL)
          },
        )
      }
    }
  }

  if (uiState.isEditarOpen) {
    EditarScreen(
      selectedQuincena = uiState.selectedQuincena,
      settings = uiState.reminderSettings,
      hasUnsavedChanges = uiState.hasUnsavedEditarChanges,
      cloudSyncStatus = uiState.cloudSyncStatus,
      isCloudSyncing = uiState.isCloudSyncing,
      snackbarHostState = snackbarHostState,
      onBack = { viewModel.closeEditar() },
      onMarkDirty = { viewModel.markEditarDirty() },
      onSaveAndExit = { pendingPwd -> viewModel.saveAndExitEditar(pendingPwd) },
      onDiscardAndExit = { viewModel.discardAndExitEditar() },
      onSyncFromWeb = {
        webViewRef?.evaluateJavascript(WebViewNativeBridge.SYNC_NOW_JS, null)
        viewModel.syncWithSupabase(forcePull = true)
      },
      onSelectQuincena = { q -> viewModel.selectQuincena(q) },
      onToggleItemMonitored = { q, id, checked ->
        viewModel.toggleItemMonitored(q, id, checked)
      },
      onUpdateSchedule = { q, dueDay, startNormal, startAgg, normalHour, normalMin, aggCount, aggHours, aggMinutes ->
        viewModel.updateScheduleDays(
          quincena = q,
          dueDay = dueDay,
          startNormalDay = startNormal,
          startAggressiveDay = startAgg,
          normalHour = normalHour,
          normalMinute = normalMin,
          aggressiveTimesPerDay = aggCount,
          aggressiveHours = aggHours,
          aggressiveMinutes = aggMinutes,
        )
      },
      onUpdateWhatsappNumber = { phone -> viewModel.updateWhatsappNumber(phone) },
      onUpdateWhatsappConfig = { autoEnabled, apiKey, provider, greenApiUrl, greenInstanceId, greenToken ->
        viewModel.updateWhatsappConfig(
          autoSendEnabled = autoEnabled,
          apiKey = apiKey,
          provider = provider,
          greenApiUrl = greenApiUrl,
          greenApiInstanceId = greenInstanceId,
          greenApiToken = greenToken,
        )
      },
      onUpdatePassword = { pwd -> viewModel.updateEntryPassword(pwd) },
      onSaveAndReschedule = { viewModel.saveAndReschedule() },
      onShowMessage = { msg -> viewModel.showSnackbar(msg) },
      appUpdateState = uiState.appUpdateState,
      onCheckAppUpdate = { viewModel.checkForAppUpdate() },
      onDownloadAppUpdate = { release -> viewModel.downloadAppUpdate(release) },
      onCancelAppUpdateDownload = { viewModel.cancelAppUpdateDownload() },
      onAllowUnknownSources = { viewModel.openUnknownSourcesPermissionSettings() },
      onInstallAppUpdate = { viewModel.installDownloadedUpdate() },
      onRefreshUnknownSourcesPermission = { viewModel.refreshUnknownSourcesPermission() },
    )
  }

  if (uiState.showPasswordDialog) {
    PasswordGateDialog(
      isFirstSetup = uiState.reminderSettings.password.isNullOrBlank(),
      errorText = uiState.passwordError,
      onDismiss = { viewModel.dismissPasswordDialog() },
      onCreatePassword = { pwd, confirm -> viewModel.submitCreatePassword(pwd, confirm) },
      onVerifyPassword = { attempt -> viewModel.submitVerifyPassword(attempt) },
    )
  }

  uiState.activeInAppAlarm?.let { alarm ->
    InAppAlarmDialog(
      alarm = alarm,
      onDismiss = { viewModel.dismissInAppAlarm() },
    )
  }

  uiState.activeDialog?.let { dialog ->
    JsBridgeDialog(
      request = dialog,
      onDismiss = { viewModel.resolveJsDialog(confirmed = false) },
      onConfirm = { value -> viewModel.resolveJsDialog(confirmed = true, promptValue = value) },
    )
  }
}

@Composable
private fun InAppAlarmDialog(
  alarm: InAppAlarmAlert,
  onDismiss: () -> Unit,
) {
  val accentColor = if (alarm.isAggressive) DiscardActionRed else SaveActionBlue
  val onAccentColor = if (alarm.isAggressive) OnDiscardActionRed else OnSaveActionBlue
  AlertDialog(
    onDismissRequest = onDismiss,
    shape = RoundedCornerShape(24.dp),
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    icon = {
      Surface(
        shape = CircleShape,
        color = accentColor.copy(alpha = 0.14f),
        modifier = Modifier.size(56.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Rounded.NotificationsActive,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(28.dp),
          )
        }
      }
    },
    title = {
      Text(
        text =
          if (alarm.isAggressive) {
            "¡Alarma urgente! • ${alarm.quincena.label}"
          } else {
            "Recordatorio de pago • ${alarm.quincena.label}"
          },
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    text = {
      Text(
        text = alarm.message,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      Button(
        onClick = onDismiss,
        shape = RoundedCornerShape(14.dp),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = accentColor,
            contentColor = onAccentColor,
          ),
        modifier = Modifier
          .fillMaxWidth()
          .minimumInteractiveComponentSize()
          .testTag("in_app_alarm_ok_button"),
      ) {
        Text(
          text = "Entendido",
          fontWeight = FontWeight.SemiBold,
        )
      }
    },
  )
}

@Composable
private fun WebErrorOverlay(
  onRetry: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxSize(),
    color = MaterialTheme.colorScheme.background,
  ) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(24.dp),
      contentAlignment = Alignment.Center,
    ) {
      Column(
        modifier = Modifier.widthIn(max = 420.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.WifiOff,
          contentDescription = stringResource(R.string.cd_error_icon),
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(64.dp),
        )
        Text(
          text = stringResource(R.string.error_load_failed_title),
          style = MaterialTheme.typography.headlineSmall,
          textAlign = TextAlign.Center,
        )
        Text(
          text = stringResource(R.string.error_load_failed_subtitle),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
          onClick = onRetry,
          modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag("retry_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.size(8.dp))
          Text(text = stringResource(R.string.action_retry))
        }
      }
    }
  }
}

@Composable
private fun JsBridgeDialog(
  request: JsDialogRequest,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  var promptText by remember(request) {
    mutableStateOf(if (request is JsDialogRequest.Prompt) request.defaultValue else "")
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = stringResource(R.string.app_name),
        style = MaterialTheme.typography.titleMedium,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (request.message.isNotBlank()) {
          Text(
            text = request.message,
            style = MaterialTheme.typography.bodyMedium,
          )
        }
        if (request is JsDialogRequest.Prompt) {
          OutlinedTextField(
            value = promptText,
            onValueChange = { promptText = it },
            singleLine = true,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("dialog_prompt_input"),
          )
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = { onConfirm(promptText) },
        modifier = Modifier
          .minimumInteractiveComponentSize()
          .testTag("dialog_confirm_button"),
      ) {
        Text(text = stringResource(R.string.action_accept))
      }
    },
    dismissButton =
      if (request is JsDialogRequest.Confirm || request is JsDialogRequest.Prompt) {
        {
          TextButton(
            onClick = onDismiss,
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .testTag("dialog_cancel_button"),
          ) {
            Text(text = stringResource(R.string.action_cancel))
          }
        }
      } else {
        null
      },
  )
}

private fun resolveAcceptedMimeTypes(acceptTypes: Array<String>?): Array<String> {
  if (acceptTypes.isNullOrEmpty()) return arrayOf("*/*")
  val mapped =
    acceptTypes
      .flatMap { it.split(',') }
      .map { it.trim() }
      .filter { it.isNotBlank() }
      .mapNotNull { token ->
        when {
          token.contains('/') -> token
          token.startsWith('.') -> {
            val ext = token.removePrefix(".").lowercase()
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
          }
          else -> null
        }
      }
      .distinct()
  return if (mapped.isEmpty()) arrayOf("*/*") else mapped.toTypedArray()
}

private fun resolveSpecificGastoValorMessage(
  fallbackMessage: String,
  rawJson: String?,
): String {
  if (rawJson.isNullOrBlank() || rawJson == "null" || rawJson == "\"null\"") {
    return fallbackMessage
  }
  val hasGasto =
    when {
      rawJson.contains("hasGasto\\\":true") || rawJson.contains("hasGasto\":true") -> true
      rawJson.contains("hasGasto\\\":false") || rawJson.contains("hasGasto\":false") -> false
      else -> return fallbackMessage
    }
  val hasValor =
    when {
      rawJson.contains("hasValor\\\":true") || rawJson.contains("hasValor\":true") -> true
      rawJson.contains("hasValor\\\":false") || rawJson.contains("hasValor\":false") -> false
      else -> return fallbackMessage
    }
  return when {
    !hasGasto && !hasValor -> "Debes digitar el gasto y el valor."
    !hasGasto -> "Debes digitar el gasto."
    !hasValor -> "Debes digitar el valor."
    else -> fallbackMessage
  }
}
