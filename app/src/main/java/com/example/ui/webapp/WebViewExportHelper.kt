package com.example.ui.webapp

import android.content.Context
import android.content.Intent
import android.print.PrintAttributes
import android.print.PrintManager
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.WebView
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.R
import com.example.reminders.QuincenaType
import com.example.reminders.SupabaseSession
import com.example.reminders.WebScrapedItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class SyncedWebSnapshot(
  val activeQuincena: QuincenaType?,
  val selectedMonth: Int? = null,
  val selectedYear: Int? = null,
  val q05Found: Boolean,
  val q20Found: Boolean,
  val q05Items: List<WebScrapedItem>,
  val q20Items: List<WebScrapedItem>,
)

class WebViewNativeBridge(
  private val context: Context,
  private val webViewProvider: () -> WebView?,
  private val onMessage: (String) -> Unit,
  private val onOpenEditar: () -> Unit,
  private val onWebSnapshotSynced: (SyncedWebSnapshot) -> Unit,
  private val onSupabaseSessionSynced: (SupabaseSession) -> Unit = {},
  private val onGetAdicionalesJson: (String) -> String = { "[]" },
  private val onSaveAdicionalesJson: (String, String) -> Unit = { _, _ -> },
) {

  @JavascriptInterface
  fun getAdicionalesJson(monthKey: String?): String {
    val clean = monthKey?.trim().orEmpty()
    if (clean.isEmpty()) return "[]"
    return runCatching { onGetAdicionalesJson(clean) }.getOrDefault("[]")
  }

  @JavascriptInterface
  fun saveAdicionalesJson(monthKey: String?, itemsJson: String?) {
    val clean = monthKey?.trim().orEmpty()
    if (clean.isEmpty() || itemsJson.isNullOrBlank()) return
    val webView = webViewProvider()
    if (webView != null) {
      webView.post { onSaveAdicionalesJson(clean, itemsJson) }
    } else {
      onSaveAdicionalesJson(clean, itemsJson)
    }
  }

  @JavascriptInterface
  fun notifyCloudSyncError(message: String?) {
    val clean = message?.trim().orEmpty()
    if (clean.isEmpty()) return
    val webView = webViewProvider()
    if (webView != null) {
      webView.post { onMessage(clean) }
    } else {
      onMessage(clean)
    }
  }

  @JavascriptInterface
  fun openEditar() {
    val webView = webViewProvider()
    if (webView != null) {
      webView.post { onOpenEditar() }
    } else {
      onOpenEditar()
    }
  }

  @JavascriptInterface
  fun syncGastosData(rawJson: String?) {
    if (rawJson.isNullOrBlank()) return
    runCatching {
      val root = JSONObject(rawJson)
      val activeStr = root.optString("activeQuincena", "")
      val activeQuincena =
        when (activeStr) {
          "05" -> QuincenaType.Q05
          "20" -> QuincenaType.Q20
          else -> null
        }
      val selectedMonth = root.optInt("selectedMonth", 0).takeIf { it in 1..12 }
      val selectedYear = root.optInt("selectedYear", 0).takeIf { it in 2000..2100 }
      val q05Found = root.optBoolean("q05Found", false)
      val q20Found = root.optBoolean("q20Found", false)
      val q05 = parseItemArray(root.optJSONArray("q05"))
      val q20 = parseItemArray(root.optJSONArray("q20"))
      if (q05Found || q20Found || q05.isNotEmpty() || q20.isNotEmpty() || (selectedMonth != null && selectedYear != null)) {
        val snapshot =
          SyncedWebSnapshot(
            activeQuincena = activeQuincena,
            selectedMonth = selectedMonth,
            selectedYear = selectedYear,
            q05Found = q05Found,
            q20Found = q20Found,
            q05Items = q05,
            q20Items = q20,
          )
        val webView = webViewProvider()
        if (webView != null) {
          webView.post { onWebSnapshotSynced(snapshot) }
        } else {
          onWebSnapshotSynced(snapshot)
        }
      }
    }
  }

  @JavascriptInterface
  fun syncSupabaseSession(rawJson: String?) {
    if (rawJson.isNullOrBlank()) return
    runCatching {
      val root = JSONObject(rawJson)
      val session =
        SupabaseSession(
          supabaseUrl = root.optString("supabaseUrl", "").trim(),
          anonKey = root.optString("anonKey", "").trim(),
          accessToken = root.optString("accessToken", "").trim(),
          userId = root.optString("userId", "").trim(),
          userEmail = root.optString("userEmail", "").trim(),
          loggedOut = root.optBoolean("loggedOut", false),
        )
      val webView = webViewProvider()
      if (webView != null) {
        webView.post { onSupabaseSessionSynced(session) }
      } else {
        onSupabaseSessionSynced(session)
      }
    }
  }

  private fun parseItemArray(array: JSONArray?): List<WebScrapedItem> {
    if (array == null) return emptyList()
    val items = mutableListOf<WebScrapedItem>()
    for (i in 0 until array.length()) {
      val obj = array.optJSONObject(i) ?: continue
      val name = obj.optString("name", "").trim()
      if (name.isEmpty()) continue
      items +=
        WebScrapedItem(
          name = name,
          valueText = obj.optString("valueText", "").trim(),
          isPaid = obj.optBoolean("isPaid", false),
          isFixed = obj.optBoolean("isFixed", false),
        )
    }
    return items
  }

  @JavascriptInterface
  fun onBlobReady(dataUrl: String, fileName: String?, mimeType: String?) {
    saveAndShareDataUrl(
      dataUrl = dataUrl,
      suggestedFileName = fileName,
      fallbackMimeType = mimeType,
    )
  }

  @JavascriptInterface
  fun printPage() {
    val webView = webViewProvider() ?: return
    webView.post {
      val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return@post
      val jobName = context.getString(R.string.app_name)
      val adapter = webView.createPrintDocumentAdapter(jobName)
      printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }
  }

  fun handleDownload(
    url: String,
    contentDisposition: String?,
    mimeType: String?,
  ) {
    val webView = webViewProvider()
    val guessedName = URLUtil.guessFileName(url, contentDisposition, mimeType)

    when {
      url.startsWith("data:", ignoreCase = true) -> {
        saveAndShareDataUrl(
          dataUrl = url,
          suggestedFileName = guessedName,
          fallbackMimeType = mimeType,
        )
      }
      url.startsWith("blob:", ignoreCase = true) && webView != null -> {
        val safeUrl = url.replace("\\", "\\\\").replace("'", "\\'")
        val safeName = guessedName.replace("\\", "\\\\").replace("'", "\\'")
        val safeMime = (mimeType ?: "application/octet-stream").replace("'", "\\'")
        val script =
          """
          (function() {
            var preferredName = window.__lastDownloadFilename || '$safeName';
            window.__lastDownloadFilename = null;
            fetch('$safeUrl')
              .then(function(res) { return res.blob(); })
              .then(function(blob) {
                var reader = new FileReader();
                reader.onloadend = function() {
                  if (window.AndroidBridge && reader.result) {
                    window.AndroidBridge.onBlobReady(reader.result, preferredName, blob.type || '$safeMime');
                  }
                };
                reader.readAsDataURL(blob);
              })
              .catch(function() {});
          })();
          """.trimIndent()
        webView.post { webView.evaluateJavascript(script, null) }
      }
      else -> {
        runCatching {
          val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          }
          context.startActivity(intent)
        }.onFailure {
          onMessage(context.getString(R.string.external_app_unavailable))
        }
      }
    }
  }

  private fun saveAndShareDataUrl(
    dataUrl: String,
    suggestedFileName: String?,
    fallbackMimeType: String?,
  ) {
    runCatching {
      val commaIndex = dataUrl.indexOf(',')
      if (commaIndex == -1) error("Invalid data URL")

      val header = dataUrl.substring(5, commaIndex)
      val payload = dataUrl.substring(commaIndex + 1)
      val isBase64 = header.contains(";base64", ignoreCase = true)
      val headerMime = header.substringBefore(';').ifBlank { null }
      val resolvedMime = headerMime ?: fallbackMimeType ?: "application/octet-stream"

      val bytes =
        if (isBase64) {
          Base64.decode(payload, Base64.DEFAULT)
        } else {
          URLDecoder.decode(payload, StandardCharsets.UTF_8.name()).toByteArray(StandardCharsets.UTF_8)
        }

      val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolvedMime)
      val cleanBaseName =
        (suggestedFileName ?: "export_${System.currentTimeMillis()}")
          .replace(Regex("[^a-zA-Z0-9._-]"), "_")
      val finalName =
        if (cleanBaseName.contains('.') || extension.isNullOrBlank()) {
          cleanBaseName
        } else {
          "$cleanBaseName.$extension"
        }

      val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
      val outFile = File(exportDir, finalName)
      outFile.writeBytes(bytes)

      val uri =
        FileProvider.getUriForFile(
          context,
          "${context.packageName}.fileprovider",
          outFile,
        )

      val shareIntent =
        Intent(Intent.ACTION_SEND).apply {
          type = resolvedMime
          putExtra(Intent.EXTRA_STREAM, uri)
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      val chooser =
        Intent.createChooser(shareIntent, finalName).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      context.startActivity(chooser)
    }.onFailure {
      onMessage(context.getString(R.string.file_export_error))
    }
  }

  companion object {
    const val INSPECT_GASTO_VALOR_JS =
      """
      (function() {
        if (window.__inspectGastoValorState) {
          return JSON.stringify(window.__inspectGastoValorState());
        }
        return 'null';
      })();
      """

    const val PAUSE_COMMIT_JS =
      """
      (function() {
        if (window.__commitPendingGridInputs) {
          window.__commitPendingGridInputs();
        }
      })();
      """

    const val RESUME_SYNC_JS =
      """
      (function() {
        if (window.__commitPendingGridInputs) {
          window.__commitPendingGridInputs();
        }
        if (window.__restorePendingGridBackupIfNeeded) {
          window.__restorePendingGridBackupIfNeeded();
        }
        if (window.__injectOrUpdateLiveDateBadge) {
          window.__injectOrUpdateLiveDateBadge();
        }
        if (window.__refreshSupabaseSession) {
          window.__refreshSupabaseSession(false);
        }
        if (window.__emitSupabaseSession) {
          window.__emitSupabaseSession(true);
        }
        var hasDirty = window.__hasDirtyGridInput && window.__hasDirtyGridInput();
        var hasUnsynced = window.__hasUnsyncedGridBackup && window.__hasUnsyncedGridBackup();
        if (!hasDirty && !hasUnsynced && typeof window.refrescarNube === 'function') {
          try { window.refrescarNube(); } catch (e) {}
        }
        if (window.__syncGastosToAndroid) {
          window.__syncGastosToAndroid();
        }
        if (window.__injectOrUpdateGastosAdicionales) {
          window.__injectOrUpdateGastosAdicionales();
        }
      })();
      """

    const val SYNC_NOW_JS =
      """
      (function() {
        if (window.__commitPendingGridInputs) {
          window.__commitPendingGridInputs();
        }
        var ae = document.activeElement;
        if (ae && ae.tagName && /^(INPUT|TEXTAREA)$/i.test(ae.tagName) && typeof ae.blur === 'function') {
          ae.blur();
        }
        if (window.__injectOrUpdateLiveDateBadge) {
          window.__injectOrUpdateLiveDateBadge();
        }
        if (window.__refreshSupabaseSession) {
          window.__refreshSupabaseSession(false);
        }
        if (window.__emitSupabaseSession) {
          window.__emitSupabaseSession(true);
        }
        if (window.__syncGastosToAndroid) {
          window.__syncGastosToAndroid();
        }
        if (window.__injectOrUpdateGastosAdicionales) {
          window.__injectOrUpdateGastosAdicionales();
        }
      })();
      """

    const val REFRESH_ADICIONALES_JS =
      """
      (function() {
        if (window.__refreshAdicionalesFromAndroid) {
          window.__refreshAdicionalesFromAndroid();
        } else if (window.__injectOrUpdateGastosAdicionales) {
          window.__injectOrUpdateGastosAdicionales();
        }
      })();
      """

    const val CLOSE_WEB_MENU_JS =
      """
      (function() {
        if (window.__closeWebHamburgerMenu) {
          window.__closeWebHamburgerMenu();
        }
      })();
      """

    const val REFRESH_SUPABASE_SESSION_JS =
      """
      (function() {
        if (window.__refreshSupabaseSession) {
          window.__refreshSupabaseSession(true);
        } else if (window.__emitSupabaseSession) {
          window.__emitSupabaseSession(true);
        }
      })();
      """

    const val PREHIDE_AUTH_BOX_JS =
      """
      (function() {
        try {
          var styleId = 'android-prehide-auth';
          var hasSession = false;
          if (window.localStorage) {
            var n = Math.min(window.localStorage.length, 60);
            for (var i = 0; i < n; i++) {
              var k = window.localStorage.key(i) || '';
              if (!/auth-token/i.test(k) && !/^sb-/i.test(k)) continue;
              var raw = window.localStorage.getItem(k);
              if (!raw || raw.charAt(0) !== '{' || raw.indexOf('access_token') === -1) continue;
              var obj = null;
              try { obj = JSON.parse(raw); } catch (e) { continue; }
              var sess = (obj && obj.access_token) ? obj : (obj && obj.currentSession && obj.currentSession.access_token ? obj.currentSession : null);
              if (sess && sess.access_token && sess.user && sess.user.id) {
                hasSession = true;
                break;
              }
            }
          }
          var existing = document.getElementById(styleId);
          if (hasSession) {
            if (!existing) {
              var root = document.head || document.documentElement;
              if (root) {
                var st = document.createElement('style');
                st.id = styleId;
                st.textContent = '#authBox:not(.in) { display: none !important; }';
                root.appendChild(st);
              }
            }
          } else if (existing && existing.parentNode) {
            existing.parentNode.removeChild(existing);
          }
        } catch (e) {}
      })();
      """

    val PRINT_POLYFILL_JS: String by lazy {
      val safeVer = BuildConfig.VERSION_NAME.replace("\\", "\\\\").replace("'", "\\'")
      "window.__androidAppVersion = '$safeVer';\n$PRINT_POLYFILL_PART1_JS\n$PRINT_POLYFILL_PART2_JS\n$PRINT_POLYFILL_PART3_JS"
    }

    private const val PRINT_POLYFILL_PART1_JS =
      """
      (function() {
        if (window.__androidBridgeHooked) {
          if (window.__patchWebAppHooks) window.__patchWebAppHooks();
          if (window.__attachAndroidModalObserver) window.__attachAndroidModalObserver();
          if (window.__enhanceUncheckedValorContrast) window.__enhanceUncheckedValorContrast();
          if (window.__enhanceIngresoAndMonthBadge) window.__enhanceIngresoAndMonthBadge();
          if (window.__injectOrUpdateAppVersionBadge) window.__injectOrUpdateAppVersionBadge();
          if (window.__injectOrUpdateLiveDateBadge) window.__injectOrUpdateLiveDateBadge();
          if (window.__injectOrUpdateGastosAdicionales) window.__injectOrUpdateGastosAdicionales();
          if (window.__emitSupabaseSession) window.__emitSupabaseSession(false);
          if (window.__syncGastosToAndroid) window.__syncGastosToAndroid();
          return;
        }
        window.__androidBridgeHooked = true;

        if (window.AndroidBridge) {
          window.print = function() {
            window.AndroidBridge.printPage();
          };
        }

        function decodeJwtPayloadSafe(jwt) {
          try {
            if (!jwt || typeof jwt !== 'string') return null;
            var parts = jwt.split('.');
            if (parts.length !== 3) return null;
            var b64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
            while (b64.length % 4) b64 += '=';
            return JSON.parse(atob(b64));
          } catch (e) {
            return null;
          }
        }

        function isJwtExpiredOrExpiring(jwt) {
          var payload = decodeJwtPayloadSafe(jwt);
          if (!payload || typeof payload.exp !== 'number') return false;
          return (payload.exp * 1000) <= (Date.now() + 30000);
        }

        function captureSupabaseCandidate(urlStr, headerMap) {
          try {
            if (typeof urlStr === 'string') {
              var uMatch = urlStr.match(/https:\/\/[a-z0-9-]+\.supabase\.co/i);
              if (uMatch) {
                window.__capturedSupabaseUrl = uMatch[0];
              }
            }
            if (headerMap) {
              var k = headerMap.apikey || headerMap.Apikey || headerMap.APIKEY;
              if (k && typeof k === 'string' && k.length > 20) {
                var kp = decodeJwtPayloadSafe(k);
                if (k.indexOf('sb_publishable_') === 0 || !kp || kp.role === 'anon') {
                  window.__capturedSupabaseAnonKey = k;
                }
              }
              var authHdr = headerMap.authorization || headerMap.Authorization || headerMap.AUTHORIZATION;
              if (authHdr && typeof authHdr === 'string' && /^Bearer\s+/i.test(authHdr)) {
                var bearerTok = authHdr.replace(/^Bearer\s+/i, '').trim();
                var bp = decodeJwtPayloadSafe(bearerTok);
                if (bp && bp.sub && bp.role !== 'anon') {
                  window.__capturedNetAccessToken = bearerTok;
                  window.__capturedNetUserId = String(bp.sub);
                  window.__capturedNetEmail = bp.email ? String(bp.email) : (window.__capturedNetEmail || '');
                }
              }
            }
          } catch (e) {}
        }

        var nativeFetchRef = typeof window.fetch === 'function' ? window.fetch.bind(window) : null;

        if (!window.__supabaseNetHooked) {
          window.__supabaseNetHooked = true;
          try {
            var origFetch = window.fetch;
            if (typeof origFetch === 'function') {
              nativeFetchRef = origFetch.bind(window);
              window.fetch = function(input, init) {
                try {
                  var urlStr = typeof input === 'string' ? input : (input && input.url ? input.url : '');
                  if (/\.supabase\.co/i.test(urlStr)) {
                    captureSupabaseCandidate(urlStr, null);
                    var hdrs = (init && init.headers) || (input && input.headers);
                    if (hdrs) {
                      if (typeof hdrs.get === 'function') {
                        captureSupabaseCandidate(urlStr, {
                          apikey: hdrs.get('apikey'),
                          authorization: hdrs.get('authorization')
                        });
                      } else if (Array.isArray(hdrs)) {
                        var objH = {};
                        for (var hIdx = 0; hIdx < hdrs.length; hIdx++) {
                          var pair = hdrs[hIdx];
                          if (pair && pair.length >= 2) {
                            var hn = String(pair[0]).toLowerCase();
                            if (hn === 'apikey' || hn === 'authorization') objH[hn] = String(pair[1]);
                          }
                        }
                        captureSupabaseCandidate(urlStr, objH);
                      } else if (typeof hdrs === 'object') {
                        captureSupabaseCandidate(urlStr, hdrs);
                      }
                    }
                    setTimeout(function() {
                      if (window.__emitSupabaseSession) window.__emitSupabaseSession(false);
                    }, 150);
                  }
                } catch (e) {}
                var syncReqTs = Date.now();
                var reqUrl = typeof input === 'string' ? input : (input && input.url ? input.url : '');
                var reqMethod = ((init && init.method) || (input && input.method) || 'GET').toUpperCase();
                var isEstadoWrite = /\/rest\/v1\/gastos_estado/i.test(reqUrl) &&
                  (reqMethod === 'POST' || reqMethod === 'PATCH' || reqMethod === 'PUT');
                var reqBodyText = (isEstadoWrite && init && typeof init.body === 'string') ? init.body : null;
                var fetchPromise = origFetch.apply(this, arguments);
                try {
                  if (isEstadoWrite && fetchPromise && typeof fetchPromise.then === 'function') {
                    fetchPromise.then(function(resp) {
                      try {
                        if (resp && resp.ok) {
                          if (window.__onGastosEstadoSynced) {
                            window.__onGastosEstadoSynced(syncReqTs, reqBodyText);
                          }
                        } else if (resp && window.__onGastosEstadoSyncError) {
                          var stCode = resp.status || 0;
                          if (typeof resp.clone === 'function') {
                            resp.clone().text().then(function(errTxt) {
                              window.__onGastosEstadoSyncError(stCode, errTxt);
                            }, function() {
                              window.__onGastosEstadoSyncError(stCode, '');
                            });
                          } else {
                            window.__onGastosEstadoSyncError(stCode, '');
                          }
                        }
                      } catch (err) {}
                    }, function(netErr) {
                      try {
                        if (window.__onGastosEstadoSyncError) {
                          window.__onGastosEstadoSyncError(0, netErr && netErr.message ? netErr.message : 'Error de red');
                        }
                      } catch (err2) {}
                    });
                  }
                } catch (e) {}
                return fetchPromise;
              };
            }
          } catch (e) {}

          try {
            var origXhrOpen = XMLHttpRequest.prototype.open;
            var origXhrHeader = XMLHttpRequest.prototype.setRequestHeader;
            XMLHttpRequest.prototype.open = function(method, url) {
              try {
                this.__reqUrl = typeof url === 'string' ? url : '';
                if (/\.supabase\.co/i.test(this.__reqUrl)) {
                  captureSupabaseCandidate(this.__reqUrl, null);
                }
              } catch (e) {}
              return origXhrOpen.apply(this, arguments);
            };
            XMLHttpRequest.prototype.setRequestHeader = function(name, val) {
              try {
                if (this.__reqUrl && /\.supabase\.co/i.test(this.__reqUrl) && typeof name === 'string') {
                  var ln = name.toLowerCase();
                  if (ln === 'apikey') {
                    captureSupabaseCandidate(this.__reqUrl, { apikey: val });
                  } else if (ln === 'authorization') {
                    captureSupabaseCandidate(this.__reqUrl, { authorization: val });
                  }
                }
              } catch (e) {}
              return origXhrHeader.apply(this, arguments);
            };
          } catch (e) {}

          try {
            if (window.localStorage && window.Storage && Storage.prototype && Storage.prototype.setItem) {
              var origSetItem = Storage.prototype.setItem;
              Storage.prototype.setItem = function(k, v) {
                var res = origSetItem.apply(this, arguments);
                try {
                  if (this === window.localStorage && typeof k === 'string' &&
                      (/auth|supabase|token/i.test(k) || (typeof v === 'string' && v.indexOf('access_token') !== -1))) {
                    setTimeout(function() {
                      if (window.__emitSupabaseSession) window.__emitSupabaseSession(false);
                    }, 60);
                  }
                } catch (e) {}
                return res;
              };
            }
          } catch (e) {}
        }

        function inspectTextForSupabaseConfig(text, targetRef) {
          if (!text || typeof text !== 'string') return;
          try {
            if (!window.__capturedSupabaseUrl) {
              var uMatch = text.match(/https:\/\/[a-z0-9-]+\.supabase\.co/i);
              if (uMatch) {
                window.__capturedSupabaseUrl = uMatch[0];
              }
            }
            if (!window.__capturedSupabaseAnonKey) {
              var pubMatch = text.match(/sb_publishable_[A-Za-z0-9_-]{20,}/);
              if (pubMatch) {
                window.__capturedSupabaseAnonKey = pubMatch[0];
                return;
              }
              var jwtRegex = /eyJ[A-Za-z0-9_-]{12,}\.[A-Za-z0-9_-]{12,}\.[A-Za-z0-9_-]{12,}/g;
              var m;
              while ((m = jwtRegex.exec(text)) !== null) {
                var tok = m[0];
                var payload = decodeJwtPayloadSafe(tok);
                if (payload && payload.role === 'anon') {
                  if (!targetRef || !payload.ref || payload.ref === targetRef) {
                    window.__capturedSupabaseAnonKey = tok;
                    break;
                  }
                }
              }
            }
          } catch (e) {}
        }

        function scanSupabaseConfigInScripts(targetRef) {
          try {
            var inlineScripts = document.querySelectorAll('script:not([src])');
            for (var i = 0; i < inlineScripts.length; i++) {
              inspectTextForSupabaseConfig(inlineScripts[i].textContent || '', targetRef);
            }
            if (window.__capturedSupabaseAnonKey && window.__capturedSupabaseUrl) {
              return;
            }
            if (window.__supabaseScriptScanStarted) return;
            window.__supabaseScriptScanStarted = true;
            var extScripts = document.querySelectorAll('script[src]');
            for (var j = 0; j < extScripts.length; j++) {
              var src = extScripts[j].src || '';
              if (!src || src.indexOf(window.location.origin) !== 0) continue;
              (function(scriptUrl) {
                var fn = nativeFetchRef || window.fetch;
                fn(scriptUrl)
                  .then(function(r) { return r.ok ? r.text() : ''; })
                  .then(function(body) {
                    if (body) {
                      inspectTextForSupabaseConfig(body, targetRef);
                      if (window.__emitSupabaseSession) window.__emitSupabaseSession(false);
                    }
                  })
                  .catch(function() {});
              })(src);
            }
          } catch (e) {}
        }

        function readSupabaseAuthFromStorage() {
          try {
            if (window.localStorage) {
              var maxScan = Math.min(window.localStorage.length, 60);
              for (var i = 0; i < maxScan; i++) {
                var key = window.localStorage.key(i) || '';
                var raw = window.localStorage.getItem(key);
                if (!raw || raw.charAt(0) !== '{' || raw.indexOf('access_token') === -1) continue;
                var parsed = null;
                try { parsed = JSON.parse(raw); } catch (e) { continue; }
                var nested = false;
                var sess = null;
                if (parsed && parsed.access_token) {
                  sess = parsed;
                } else if (parsed && parsed.currentSession && parsed.currentSession.access_token) {
                  sess = parsed.currentSession;
                  nested = true;
                }
                if (!sess || !sess.access_token || !sess.user || !sess.user.id) continue;
                var derivedRef = '';
                var keyMatch = key.match(/^sb-([a-z0-9-]+)-auth-token$/i);
                if (keyMatch) derivedRef = keyMatch[1];
                if (!derivedRef) {
                  var tp = decodeJwtPayloadSafe(sess.access_token);
                  if (tp && typeof tp.iss === 'string') {
                    var issMatch = tp.iss.match(/https:\/\/([a-z0-9-]+)\.supabase\.co/i);
                    if (issMatch) derivedRef = issMatch[1];
                  }
                }
                return {
                  storageKey: key,
                  rawObj: parsed,
                  nested: nested,
                  accessToken: String(sess.access_token),
                  refreshToken: sess.refresh_token ? String(sess.refresh_token) : '',
                  userId: String(sess.user.id),
                  userEmail: String(sess.user.email || ''),
                  projectRef: derivedRef
                };
              }
            }
          } catch (e) {}
          if (window.__capturedNetAccessToken && window.__capturedNetUserId) {
            return {
              storageKey: '',
              rawObj: null,
              nested: false,
              accessToken: window.__capturedNetAccessToken,
              refreshToken: '',
              userId: window.__capturedNetUserId,
              userEmail: window.__capturedNetEmail || '',
              projectRef: ''
            };
          }
          return null;
        }

        function refreshSupabaseSessionIfNeeded(force) {
          try {
            var auth = readSupabaseAuthFromStorage();
            if (!auth) return;
            var needsRefresh = Boolean(force) || isJwtExpiredOrExpiring(auth.accessToken);
            if (!needsRefresh) return;
            if (!auth.refreshToken || !auth.storageKey) return;
            var supUrl = window.__capturedSupabaseUrl || (auth.projectRef ? ('https://' + auth.projectRef + '.supabase.co') : '');
            var anonKey = window.__capturedSupabaseAnonKey || '';
            if (!supUrl || !anonKey) return;
            var nowMs = Date.now();
            if (window.__supabaseRefreshInFlight ||
                (window.__lastSupabaseRefreshAt && (nowMs - window.__lastSupabaseRefreshAt) < 12000 && !force)) {
              return;
            }
            window.__supabaseRefreshInFlight = true;
            window.__lastSupabaseRefreshAt = nowMs;
            var fetchFn = nativeFetchRef || window.fetch;
            fetchFn(supUrl + '/auth/v1/token?grant_type=refresh_token', {
              method: 'POST',
              headers: {
                'Content-Type': 'application/json',
                'apikey': anonKey
              },
              body: JSON.stringify({ refresh_token: auth.refreshToken })
            })
              .then(function(resp) {
                if (!resp.ok) throw new Error('HTTP ' + resp.status);
                return resp.json();
              })
              .then(function(newSess) {
                window.__supabaseRefreshInFlight = false;
                if (newSess && newSess.access_token) {
                  try {
                    var target = auth.nested ? (auth.rawObj.currentSession || {}) : (auth.rawObj || {});
                    target.access_token = newSess.access_token;
                    if (newSess.refresh_token) target.refresh_token = newSess.refresh_token;
                    if (newSess.expires_in) target.expires_in = newSess.expires_in;
                    if (newSess.expires_at) target.expires_at = newSess.expires_at;
                    if (newSess.token_type) target.token_type = newSess.token_type;
                    if (newSess.user) target.user = newSess.user;
                    if (auth.nested) {
                      auth.rawObj.currentSession = target;
                    }
                    window.localStorage.setItem(
                      auth.storageKey,
                      JSON.stringify(auth.nested ? auth.rawObj : target)
                    );
                    window.__capturedNetAccessToken = String(newSess.access_token);
                  } catch (storageErr) {}
                  emitSupabaseSession(true);
                }
              })
              .catch(function() {
                window.__supabaseRefreshInFlight = false;
              });
          } catch (e) {
            window.__supabaseRefreshInFlight = false;
          }
        }
        window.__refreshSupabaseSession = refreshSupabaseSessionIfNeeded;

        function emitSupabaseSession(force) {
          if (!window.AndroidBridge || !window.AndroidBridge.syncSupabaseSession) return;
          var auth = readSupabaseAuthFromStorage();
          var targetRef = auth && auth.projectRef ? auth.projectRef : '';
          if (targetRef && !window.__capturedSupabaseUrl) {
            window.__capturedSupabaseUrl = 'https://' + targetRef + '.supabase.co';
          }
          if (!window.__capturedSupabaseAnonKey || !window.__capturedSupabaseUrl) {
            scanSupabaseConfigInScripts(targetRef);
          }
          if (auth && isJwtExpiredOrExpiring(auth.accessToken)) {
            refreshSupabaseSessionIfNeeded(false);
          }
          var effectiveToken = auth ? auth.accessToken : '';
          if (effectiveToken && isJwtExpiredOrExpiring(effectiveToken) &&
              window.__capturedNetAccessToken && !isJwtExpiredOrExpiring(window.__capturedNetAccessToken)) {
            effectiveToken = window.__capturedNetAccessToken;
          }
          var payloadObj = auth ? {
            supabaseUrl: window.__capturedSupabaseUrl || (targetRef ? ('https://' + targetRef + '.supabase.co') : ''),
            anonKey: window.__capturedSupabaseAnonKey || '',
            accessToken: effectiveToken,
            userId: auth.userId,
            userEmail: auth.userEmail,
            loggedOut: false
          } : {
            supabaseUrl: window.__capturedSupabaseUrl || '',
            anonKey: window.__capturedSupabaseAnonKey || '',
            accessToken: '',
            userId: '',
            userEmail: '',
            loggedOut: true
          };
          var serialized = JSON.stringify(payloadObj);
          if (!force && window.__lastEmittedSupabaseSession === serialized) return;
          window.__lastEmittedSupabaseSession = serialized;
          window.AndroidBridge.syncSupabaseSession(serialized);
        }
        window.__emitSupabaseSession = emitSupabaseSession;

        window.addEventListener('storage', function() {
          emitSupabaseSession(false);
        });

        function normEvtTarget(t) {
          return (t && t.nodeType === 3) ? t.parentElement : t;
        }

        document.addEventListener('click', function(e) {
          var t = normEvtTarget(e.target);
          var anchor = t && t.closest ? t.closest('a[download]') : null;
          if (anchor && anchor.getAttribute('download')) {
            window.__lastDownloadFilename = anchor.getAttribute('download');
          }
        }, true);

        var lastInteracted = null;
        var lastEditedPair = null;

        function isEditableInput(el) {
          if (!el || !el.tagName) return false;
          var tag = el.tagName.toLowerCase();
          if (tag !== 'input' && tag !== 'textarea') return false;
          if (el.readOnly || el.disabled) return false;
          if (tag === 'input') {
            var type = (el.type || 'text').toLowerCase();
            if (type === 'checkbox' || type === 'radio' || type === 'button' ||
                type === 'submit' || type === 'reset' || type === 'hidden') {
              return false;
            }
          }
          var style = window.getComputedStyle ? window.getComputedStyle(el) : null;
          if (style && (style.display === 'none' || style.visibility === 'hidden')) return false;
          return el.getClientRects().length > 0;
        }

        function isInsideAdicionales(el) {
          return Boolean(el && el.closest && el.closest('[data-android-adicionales-card="true"], #adic'));
        }

        function getAllVisibleInputs() {
          var nodes = document.querySelectorAll('input, textarea');
          var out = [];
          for (var i = 0; i < nodes.length; i++) {
            if (!isInsideAdicionales(nodes[i]) && isEditableInput(nodes[i])) out.push(nodes[i]);
          }
          return out;
        }

        function classifyPair(inpA, inpB) {
          var metaA = ((inpA.placeholder || '') + ' ' + (inpA.name || '') + ' ' + (inpA.id || '') + ' ' + (inpA.className || '') + ' ' + (inpA.getAttribute('aria-label') || '')).toLowerCase();
          var metaB = ((inpB.placeholder || '') + ' ' + (inpB.name || '') + ' ' + (inpB.id || '') + ' ' + (inpB.className || '') + ' ' + (inpB.getAttribute('aria-label') || '')).toLowerCase();
          var aIsValor = /valor|monto|precio|cant|total|amount|price|cost/.test(metaA) || inpA.type === 'number' || inpA.inputMode === 'numeric' || inpA.inputMode === 'decimal';
          var bIsValor = /valor|monto|precio|cant|total|amount|price|cost/.test(metaB) || inpB.type === 'number' || inpB.inputMode === 'numeric' || inpB.inputMode === 'decimal';
          var aIsGasto = /gasto|nombre|desc|concepto|detalle|item|titulo/.test(metaA);
          var bIsGasto = /gasto|nombre|desc|concepto|detalle|item|titulo/.test(metaB);

          if ((bIsValor && !aIsValor) || (aIsGasto && !bIsGasto)) {
            return { gasto: inpA, valor: inpB };
          }
          if ((aIsValor && !bIsValor) || (bIsGasto && !aIsGasto)) {
            return { gasto: inpB, valor: inpA };
          }
          return { gasto: inpA, valor: inpB };
        }

        function getExactTwoInputPair(container) {
          if (!container || !container.querySelectorAll) return null;
          var nodes = container.querySelectorAll('input, textarea');
          var editable = [];
          for (var i = 0; i < nodes.length; i++) {
            if (isEditableInput(nodes[i])) editable.push(nodes[i]);
          }
          if (editable.length === 2) {
            return classifyPair(editable[0], editable[1]);
          }
          return null;
        }

        function findEnclosingPair(el) {
          var cur = el;
          var depth = 0;
          while (cur && cur !== document.body && cur !== document.documentElement && depth < 5) {
            var nodes = cur.querySelectorAll ? cur.querySelectorAll('input, textarea') : [];
            var editableCount = 0;
            for (var i = 0; i < nodes.length; i++) {
              if (isEditableInput(nodes[i])) editableCount++;
            }
            if (editableCount === 2) {
              return getExactTwoInputPair(cur);
            }
            if (editableCount > 2) {
              return null;
            }
            cur = cur.parentElement;
            depth++;
          }
          return null;
        }

        function isFilledText(inp) {
          return !!((inp && inp.value ? inp.value : '').trim());
        }

        function isFilledValor(inp) {
          var raw = (inp && inp.value ? inp.value : '').trim();
          return /[1-9]/.test(raw);
        }

        var syncTimer = null;
        function scheduleSync() {
          enhanceUncheckedValueContrast();
          if (syncTimer) clearTimeout(syncTimer);
          syncTimer = setTimeout(function() {
            enhanceUncheckedValueContrast();
            if (window.__syncGastosToAndroid) window.__syncGastosToAndroid();
            injectEditarIntoWebMenu();
          }, 300);
        }

        function ensureUncheckedContrastStyle() {
          if (document.getElementById('android-unchecked-valor-contrast')) return;
          var styleEl = document.createElement('style');
          styleEl.id = 'android-unchecked-valor-contrast';
          styleEl.textContent =
            'input[data-android-unchecked-valor="true"], textarea[data-android-unchecked-valor="true"] {' +
            '  color: #000000 !important;' +
            '  -webkit-text-fill-color: #000000 !important;' +
            '  font-weight: 700 !important;' +
            '  opacity: 1 !important;' +
            '}' +
            'input[data-android-unchecked-valor="true"]::placeholder, textarea[data-android-unchecked-valor="true"]::placeholder {' +
            '  color: #64748B !important;' +
            '  -webkit-text-fill-color: #64748B !important;' +
            '  font-weight: 400 !important;' +
            '  opacity: 1 !important;' +
            '}';
          (document.head || document.documentElement).appendChild(styleEl);
        }

        function enhanceUncheckedValueContrast() {
          if (!document.body) return;
          ensureUncheckedContrastStyle();
          var checkboxes = document.querySelectorAll('input[type="checkbox"]');
          for (var i = 0; i < checkboxes.length; i++) {
            var cb = checkboxes[i];
            if (isInsideAdicionales(cb) || !isElementVisible(cb)) continue;
            var row = cb.parentElement;
            var depth = 0;
            var foundRow = null;
            while (row && row !== document.body && row !== document.documentElement && depth < 5) {
              var cbTotal = row.querySelectorAll('input[type="checkbox"]').length;
              if (cbTotal > 1) break;
              if (cbTotal === 1) {
                var rowInputs = row.querySelectorAll('input, textarea');
                var nonCb = [];
                for (var j = 0; j < rowInputs.length; j++) {
                  var tp = (rowInputs[j].type || 'text').toLowerCase();
                  if (tp !== 'checkbox' && tp !== 'radio' && tp !== 'button' && tp !== 'submit' && tp !== 'hidden') {
                    nonCb.push(rowInputs[j]);
                  }
                }
                if (nonCb.length > 2) break;
                if (nonCb.length >= 1 && nonCb.length <= 2) {
                  foundRow = { checked: Boolean(cb.checked), inputs: nonCb };
                  break;
                }
              }
              row = row.parentElement;
              depth++;
            }
            if (!foundRow) continue;
            for (var k = 0; k < foundRow.inputs.length; k++) {
              var inp = foundRow.inputs[k];
              if (!inp) continue;
              if (!foundRow.checked && (inp.value || '').trim().length > 0) {
                inp.setAttribute('data-android-unchecked-valor', 'true');
              } else {
                inp.removeAttribute('data-android-unchecked-valor');
              }
            }
          }
        }
        window.__enhanceUncheckedValorContrast = enhanceUncheckedValueContrast;

        document.addEventListener('click', function(e) {
          var t = normEvtTarget(e.target);
          lastInteracted = t;
          var pair = findEnclosingPair(t);
          if (pair) lastEditedPair = pair;
          scheduleSync();
        }, true);

        document.addEventListener('change', function() {
          scheduleSync();
        }, true);

        document.addEventListener('focusin', function(e) {
          var t = normEvtTarget(e.target);
          lastInteracted = t;
          var pair = findEnclosingPair(t);
          if (pair) lastEditedPair = pair;
        }, true);

        document.addEventListener('input', function(e) {
          var t = normEvtTarget(e.target);
          var pair = findEnclosingPair(t);
          if (pair) lastEditedPair = pair;
          scheduleSync();
        }, true);

        document.addEventListener('keyup', function() {
          scheduleSync();
        }, true);

        function inspectGastoValorState() {
          var priorityTargets = [document.activeElement, lastInteracted];
          for (var i = 0; i < priorityTargets.length; i++) {
            var pair = findEnclosingPair(priorityTargets[i]);
            if (pair) {
              var gOk = isFilledText(pair.gasto);
              var vOk = isFilledValor(pair.valor);
              if (!gOk || !vOk) {
                return { hasGasto: gOk, hasValor: vOk };
              }
            }
          }

          if (lastEditedPair && isEditableInput(lastEditedPair.gasto) && isEditableInput(lastEditedPair.valor)) {
            var gLast = isFilledText(lastEditedPair.gasto);
            var vLast = isFilledValor(lastEditedPair.valor);
            if (!gLast || !vLast) {
              return { hasGasto: gLast, hasValor: vLast };
            }
          }

          var allInputs = getAllVisibleInputs();
          var seenRows = [];
          var incompletePairs = [];
          for (var j = 0; j < allInputs.length; j++) {
            var rowPair = findEnclosingPair(allInputs[j]);
            if (rowPair) {
              var already = seenRows.some(function(r) {
                return r.gasto === rowPair.gasto && r.valor === rowPair.valor;
              });
              if (!already) {
                seenRows.push(rowPair);
                var rg = isFilledText(rowPair.gasto);
                var rv = isFilledValor(rowPair.valor);
                if (!rg || !rv) {
                  incompletePairs.push({ hasGasto: rg, hasValor: rv });
                }
              }
            }
          }

          if (incompletePairs.length > 0) {
            return incompletePairs[incompletePairs.length - 1];
          }

          var gMatches = allInputs.filter(function(x) {
            return /gasto|nombre|desc|concepto|detalle|item/i.test((x.placeholder || '') + ' ' + (x.name || '') + ' ' + (x.id || ''));
          });
          var vMatches = allInputs.filter(function(x) {
            return /valor|monto|precio|cant|total/i.test((x.placeholder || '') + ' ' + (x.name || '') + ' ' + (x.id || '')) || x.type === 'number';
          });
          if (gMatches.length > 0 && vMatches.length > 0) {
            var gSel = gMatches[gMatches.length - 1];
            var vSel = vMatches[vMatches.length - 1];
            if (gSel !== vSel) {
              return { hasGasto: isFilledText(gSel), hasValor: isFilledValor(vSel) };
            }
          }

          return null;
        }

        window.__inspectGastoValorState = inspectGastoValorState;

        function buildSpecificMessage(originalText) {
          var state = inspectGastoValorState();
          if (!state) return originalText;
          if (!state.hasGasto && !state.hasValor) {
            return 'Debes digitar el gasto y el valor.';
          } else if (!state.hasGasto) {
            return 'Debes digitar el gasto.';
          } else if (!state.hasValor) {
            return 'Debes digitar el valor.';
          }
          return originalText;
        }

        var origAlert = window.alert;
        window.alert = function(msg) {
          var text = String(msg == null ? '' : msg);
          if (/gasto/i.test(text) && /valor/i.test(text)) {
            text = buildSpecificMessage(text);
          }
          return origAlert.call(window, text);
        };

        function normalizeItemObj(raw) {
          if (!raw || typeof raw !== 'object') return null;
          var name = raw.nombre || raw.gasto || raw.concepto || raw.descripcion ||
                     raw.desc || raw.name || raw.title || raw.titulo || raw.item ||
                     raw.texto || raw.label || '';
          name = String(name).trim();
          if (!name) return null;
          var val = raw.valor !== undefined ? raw.valor :
                    (raw.monto !== undefined ? raw.monto :
                    (raw.precio !== undefined ? raw.precio :
                    (raw.value !== undefined ? raw.value :
                    (raw.amount !== undefined ? raw.amount : ''))));
          var paid = Boolean(raw.pagado || raw.checked || raw.completado || raw.done ||
                             raw.paid || raw.check || raw.isPaid || raw.estado === true);
          return { name: name, valueText: val == null ? '' : String(val).trim(), isPaid: paid };
        }

        function detectActiveQuincena() {
          var activeEls = document.querySelectorAll('.active, [aria-selected="true"], [aria-current="page"], h1, h2, h3, select, button');
          for (var i = 0; i < activeEls.length; i++) {
            var el = activeEls[i];
            if (isInsideAdicionales(el)) continue;
            if (el.tagName && el.tagName.toLowerCase() === 'select') {
              var sval = String(el.value || '');
              if (/20/.test(sval)) return '20';
              if (/0?5/.test(sval)) return '05';
            }
            var cls = String(el.className || '');
            var isHeadingOrActive = /^H[1-3]$/.test(el.tagName) || /active|selected|current/i.test(cls) || el.getAttribute('aria-selected') === 'true';
            if (isHeadingOrActive) {
              var txt = (el.textContent || '').trim();
              if (/quincena\s*20|\b20\b/i.test(txt) && !/05/.test(txt)) return '20';
              if (/quincena\s*0?5|\b05\b/i.test(txt) && !/20/.test(txt)) return '05';
            }
          }
          var bodyHead = String((document.body && (document.body.innerText || document.body.textContent)) || '').slice(0, 400);
          if (/quincena\s*20/i.test(bodyHead)) return '20';
          if (/quincena\s*0?5/i.test(bodyHead)) return '05';
          return '05';
        }

        function isElementVisible(el) {
          var cur = el;
          while (cur && cur !== document.body && cur !== document.documentElement) {
            if (cur.hidden) return false;
            var st = window.getComputedStyle ? window.getComputedStyle(cur) : null;
            if (st && (st.display === 'none' || st.visibility === 'hidden')) return false;
            cur = cur.parentElement;
          }
          return true;
        }

        function hasNonAdicInputs(el) {
          if (!el || !el.querySelectorAll) return false;
          var inps = el.querySelectorAll('input:not([type="hidden"])');
          for (var i = 0; i < inps.length; i++) {
            if (!isInsideAdicionales(inps[i])) return true;
          }
          return false;
        }

        function isInsideMenuDropdown(el) {
          var cur = el;
          while (cur && cur !== document.body && cur !== document.documentElement) {
            if (hasNonAdicInputs(cur)) return false;
            if (cur.getAttribute) {
              var role = (cur.getAttribute('role') || '').toLowerCase();
              var idCls = ((cur.id || '') + ' ' + (typeof cur.className === 'string' ? cur.className : '')).toLowerCase();
              if (role === 'menu' || role === 'menubar' || /\b(menu|dropdown|drawer)\b/.test(idCls) || /^menu$/i.test(cur.id || '')) {
                return true;
              }
            }
            if (cur.querySelector && cur.querySelector('[data-android-editar="true"]')) {
              return true;
            }
            var st = window.getComputedStyle ? window.getComputedStyle(cur) : null;
            if (st && (st.position === 'fixed' || st.position === 'absolute') &&
                /desmarcar\s*todo|eliminar\s*valores/i.test(cur.textContent || '')) {
              return true;
            }
            cur = cur.parentElement;
          }
          return false;
        }

        function collectVisibleQuincenaHeadings() {
          var raw = [];
          function addCandidate(el, qNum) {
            if (!el || isInsideAdicionales(el) || isInsideMenuDropdown(el) || !isElementVisible(el)) return;
            raw.push({ q: qNum, el: el });
          }

          var tags = document.querySelectorAll('h1, h2, h3, h4, span, div, p, strong, b, label');
          for (var i = 0; i < tags.length; i++) {
            var hEl = tags[i];
            var hTxt = (hEl.textContent || '').replace(/\s+/g, ' ').trim();
            var hClean = hTxt.replace(/^[^a-zA-Z0-9]+|[^a-zA-Z0-9]+$/g, '').trim();
            if (/^quincena\s*(?:del\s*)?0?5$/i.test(hClean)) {
              addCandidate(hEl, '05');
            } else if (/^quincena\s*(?:del\s*)?20$/i.test(hClean)) {
              addCandidate(hEl, '20');
            }
          }

          if (document.createTreeWalker && document.body) {
            var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
            var textNode;
            while ((textNode = walker.nextNode())) {
              var txt = (textNode.nodeValue || '').replace(/\s+/g, ' ').trim();
              if (!txt || txt.length > 35 || !textNode.parentElement) continue;
              var cleanTxt = txt.replace(/^[^a-zA-Z0-9]+|[^a-zA-Z0-9]+$/g, '').trim();
              if (/^quincena\s*(?:del\s*)?0?5$/i.test(cleanTxt)) {
                addCandidate(textNode.parentElement, '05');
              } else if (/^quincena\s*(?:del\s*)?20$/i.test(cleanTxt)) {
                addCandidate(textNode.parentElement, '20');
              }
            }
          }

          raw.sort(function(a, b) {
            if (a.el === b.el) return 0;
            var pos = a.el.compareDocumentPosition(b.el);
            return (pos & Node.DOCUMENT_POSITION_FOLLOWING) ? -1 : 1;
          });

          var deduped = [];
          for (var k = 0; k < raw.length; k++) {
            var item = raw[k];
            if (deduped.length > 0) {
              var prev = deduped[deduped.length - 1];
              if (prev.el === item.el) continue;
              if (prev.el.contains(item.el) && prev.q === item.q) {
                deduped[deduped.length - 1] = item;
                continue;
              }
              if (prev.q === item.q && (item.el.compareDocumentPosition(prev.el) & Node.DOCUMENT_POSITION_CONTAINS)) {
                continue;
              }
              if (prev.q === item.q) continue;
            }
            deduped.push(item);
          }
          return deduped;
        }

        function extractLabelTextExcludingInputs(row) {
          var clone = row.cloneNode(true);
          var toRemove = clone.querySelectorAll('input, textarea, select, button');
          for (var i = 0; i < toRemove.length; i++) {
            if (toRemove[i].parentNode) {
              toRemove[i].parentNode.removeChild(toRemove[i]);
            }
          }
          return (clone.textContent || '')
            .replace(/[✓✔✕✖×]/g, '')
            .replace(/\s+/g, ' ')
            .trim();
        }

        function isRowPaid(row) {
          var cb = row.querySelector('input[type="checkbox"]');
          if (cb) return Boolean(cb.checked);
          if (row.getAttribute && row.getAttribute('aria-checked') === 'true') return true;
          if (row.querySelector('[aria-checked="true"], .checked, .pagado, .paid')) return true;
          var textEls = row.querySelectorAll('span, label, div, input');
          for (var i = 0; i < textEls.length; i++) {
            var st = window.getComputedStyle ? window.getComputedStyle(textEls[i]) : null;
            if (st && st.textDecorationLine && st.textDecorationLine.indexOf('line-through') !== -1) {
              return true;
            }
          }
          return false;
        }

        function scrapeRowsByHeadingOrder(headings) {
          var q05 = [];
          var q20 = [];
          if (!document.body || headings.length === 0) {
            return { q05: q05, q20: q20 };
          }

          var seenRows = [];
          var allInputs = document.body.querySelectorAll('input, textarea');

          for (var i = 0; i < allInputs.length; i++) {
            var inp = allInputs[i];
            if (isInsideAdicionales(inp)) continue;
            var tp = (inp.type || 'text').toLowerCase();
            if (tp === 'radio' || tp === 'button' || tp === 'submit' || tp === 'hidden' || tp === 'file') {
              continue;
            }
            if (!isElementVisible(inp)) continue;

            var row = null;
            var cur = inp.parentElement;
            var depth = 0;
            while (cur && cur !== document.body && cur !== document.documentElement && depth < 5) {
              var cbCount = cur.querySelectorAll('input[type="checkbox"]').length;
              var nonCbCount = 0;
              var subInputs = cur.querySelectorAll('input, textarea');
              for (var s = 0; s < subInputs.length; s++) {
                var stp = (subInputs[s].type || 'text').toLowerCase();
                if (stp !== 'checkbox' && stp !== 'radio' && stp !== 'button' && stp !== 'submit' && stp !== 'hidden') {
                  nonCbCount++;
                }
              }
              var curTxt = (cur.textContent || '');
              if (cbCount > 1 || nonCbCount > 2 ||
                  /agregar\s*gasto|total\s*gastos|ingreso\s*quincenal|quincena\s*(0?5|20)/i.test(curTxt)) {
                break;
              }
              row = cur;
              cur = cur.parentElement;
              depth++;
            }
            if (!row || seenRows.indexOf(row) !== -1 || !isElementVisible(row)) continue;
            seenRows.push(row);

            var rowInputs = [];
            var rawInputs = row.querySelectorAll('input, textarea');
            for (var k = 0; k < rawInputs.length; k++) {
              var rInp = rawInputs[k];
              var rTp = (rInp.type || 'text').toLowerCase();
              if (rTp === 'checkbox' || rTp === 'radio' || rTp === 'button' || rTp === 'submit' || rTp === 'hidden') continue;
              rowInputs.push(rInp);
            }
            if (rowInputs.length === 0) continue;

            var rawText = extractLabelTextExcludingInputs(row);
            if (/ingreso\s*quincenal|pagado|falta\s*por\s*pagar|total\s*gastos|sobra|agregar\s*gasto|ocultar/i.test(rawText)) {
              continue;
            }

            var name = '';
            var valueText = '';
            var isFixed = true;

            if (rowInputs.length >= 2) {
              var pair = classifyPair(rowInputs[0], rowInputs[1]);
              name = (pair.gasto.value || '').trim() || rawText;
              valueText = (pair.valor.value || '').trim();
            } else if (rowInputs.length === 1) {
              valueText = (rowInputs[0].value || '').trim();
              name = rawText;
            }

            var btns = row.querySelectorAll('button, [role="button"]');
            for (var b = 0; b < btns.length; b++) {
              var bTxt = (btns[b].textContent || '').trim();
              var bMeta = (btns[b].title || '') + ' ' + (btns[b].className || '');
              if (/^[x×✕]$/i.test(bTxt) || /eliminar|borrar|delete|remove/i.test(bMeta)) {
                isFixed = false;
                break;
              }
            }

            if (!name || /^(ingreso\s*quincenal|pagado|falta\s*por\s*pagar|total\s*gastos|sobra|agregar\s*gasto|ocultar)$/i.test(name)) {
              continue;
            }

            var ownerQ = null;
            for (var h = 0; h < headings.length; h++) {
              var hEl = headings[h].el;
              if (hEl === row || hEl.contains(row)) continue;
              var pos = hEl.compareDocumentPosition(row);
              if (pos & Node.DOCUMENT_POSITION_FOLLOWING) {
                ownerQ = headings[h].q;
              }
            }

            if (!ownerQ) continue;
            var scraped = {
              name: name,
              valueText: valueText,
              isPaid: isRowPaid(row),
              isFixed: isFixed
            };
            if (ownerQ === '05') {
              q05.push(scraped);
            } else if (ownerQ === '20') {
              q20.push(scraped);
            }
          }
          return { q05: q05, q20: q20 };
        }

        var SPANISH_MONTHS = {
          enero: 1, febrero: 2, marzo: 3, abril: 4, mayo: 5, junio: 6,
          julio: 7, agosto: 8, septiembre: 9, setiembre: 9, octubre: 10, noviembre: 11, diciembre: 12
        };

        function detectSelectedMonthYear() {
          var regex = /\b(enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre)\s+(?:de\s+)?(\d{4})\b/i;
          var candidates = document.querySelectorAll('button, span, div, p, h1, h2, h3, h4, strong, b, label, select');
          for (var i = 0; i < candidates.length; i++) {
            var el = candidates[i];
            if (!isElementVisible(el)) continue;
            if (el.getAttribute && el.getAttribute('data-android-live-date') === 'true') continue;
            if (el.tagName && el.tagName.toLowerCase() === 'select') {
              var optTxt = el.options && el.selectedIndex >= 0 ? (el.options[el.selectedIndex].text || '') : (el.value || '');
              var mSel = regex.exec(optTxt.trim());
              if (mSel) {
                var mm = SPANISH_MONTHS[mSel[1].toLowerCase()];
                var yy = parseInt(mSel[2], 10);
                if (mm && yy >= 2000 && yy <= 2100) return { month: mm, year: yy };
              }
              continue;
            }
            var txt = (el.textContent || '').replace(/\s+/g, ' ').trim();
            if (!txt || txt.length > 36) continue;
            var match = regex.exec(txt);
            if (match) {
              var monthNum = SPANISH_MONTHS[match[1].toLowerCase()];
              var yearNum = parseInt(match[2], 10);
              if (monthNum && yearNum >= 2000 && yearNum <= 2100) {
                return { month: monthNum, year: yearNum };
              }
            }
          }
          return null;
        }

        var SHORT_WEEKDAYS = ['dom', 'lun', 'mart', 'miér', 'jue', 'vier', 'sáb'];
        var SHORT_MONTHS = ['ene', 'feb', 'mar', 'abr', 'may', 'jun', 'jul', 'ago', 'sep', 'oct', 'nov', 'dic'];

        function formatLiveTodayBadgeText() {
          var now = new Date();
          var w = SHORT_WEEKDAYS[now.getDay()] || '';
          var d = String(now.getDate());
          if (d.length < 2) d = '0' + d;
          var m = SHORT_MONTHS[now.getMonth()] || '';
          var y = now.getFullYear();
          return 'Hoy es ' + w + '-' + d + '-' + m + '-' + y;
        }

        function findTopMonthSelectorRow() {
          var regex = /^(enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre)\s+(?:de\s+)?\d{4}$/i;
          var nodes = document.querySelectorAll('button, span, div, p, strong, b, label');
          for (var i = 0; i < nodes.length; i++) {
            var el = nodes[i];
            if (!el || !isElementVisible(el)) continue;
            if (el.getAttribute && el.getAttribute('data-android-live-date') === 'true') continue;
            var txt = (el.textContent || '').replace(/\s+/g, ' ').trim();
            if (!regex.test(txt)) continue;
            var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
            if (rect && rect.top > 320) continue;
            var row = el.parentElement;
            var depth = 0;
            while (row && row !== document.body && row !== document.documentElement && depth < 3) {
              var rowText = (row.textContent || '').replace(/\s+/g, ' ').trim();
              if (row.querySelectorAll('button, [role="button"]').length >= 2 && rowText.length <= 80) {
                return { pill: el, row: row };
              }
              row = row.parentElement;
              depth++;
            }
            if (el.parentElement && el.parentElement !== document.body) {
              return { pill: el, row: el.parentElement };
            }
          }
          return null;
        }

        function injectOrUpdateLiveDateBadge() {
          if (!document.body) return;
          var label = formatLiveTodayBadgeText();
          var existing = document.querySelector('[data-android-live-date="true"]');
          var found = findTopMonthSelectorRow();
          if (!found || !found.row) {
            if (existing && existing.textContent !== label) {
              modalRewriteLock = true;
              existing.textContent = label;
              modalRewriteLock = false;
            }
            return;
          }
          var row = found.row;
          var pillStyle = window.getComputedStyle ? window.getComputedStyle(found.pill) : null;
          modalRewriteLock = true;
          try {
            if (row.style) {
              row.style.setProperty('flex-wrap', 'wrap', 'important');
              row.style.setProperty('align-items', 'center', 'important');
              row.style.setProperty('row-gap', '6px', 'important');
              row.style.setProperty('max-width', '100%', 'important');
            }
            if (!existing || !row.contains(existing)) {
              if (existing && existing.parentNode) existing.parentNode.removeChild(existing);
              existing = document.createElement('span');
              existing.setAttribute('data-android-live-date', 'true');
              existing.style.setProperty('display', 'inline-flex', 'important');
              existing.style.setProperty('align-items', 'center', 'important');
              existing.style.setProperty('padding', '6px 10px', 'important');
              existing.style.setProperty('margin-left', '6px', 'important');
              existing.style.setProperty(
                'border-radius',
                (pillStyle && pillStyle.borderRadius && pillStyle.borderRadius !== '0px') ? pillStyle.borderRadius : '10px',
                'important'
              );
              existing.style.setProperty(
                'background',
                (pillStyle && pillStyle.backgroundImage && pillStyle.backgroundImage !== 'none') ? pillStyle.backgroundImage : 'rgba(28, 78, 72, 0.45)',
                'important'
              );
              existing.style.setProperty(
                'background-color',
                (pillStyle && pillStyle.backgroundColor && pillStyle.backgroundColor !== 'rgba(0, 0, 0, 0)') ? pillStyle.backgroundColor : 'rgba(28, 78, 72, 0.45)',
                'important'
              );
              existing.style.setProperty('backdrop-filter', 'blur(8px)', 'important');
              existing.style.setProperty('-webkit-backdrop-filter', 'blur(8px)', 'important');
              existing.style.setProperty('border', '1px solid rgba(255, 255, 255, 0.16)', 'important');
              existing.style.setProperty('color', 'rgba(241, 245, 249, 0.94)', 'important');
              existing.style.setProperty('font-size', '12px', 'important');
              existing.style.setProperty('font-weight', '600', 'important');
              existing.style.setProperty('line-height', '1.2', 'important');
              existing.style.setProperty('white-space', 'nowrap', 'important');
              existing.style.setProperty('pointer-events', 'none', 'important');
              row.appendChild(existing);
            }
            if (existing.textContent !== label) {
              existing.textContent = label;
            }
          } finally {
            modalRewriteLock = false;
          }
        }
        window.__injectOrUpdateLiveDateBadge = injectOrUpdateLiveDateBadge;

        function syncGastosToAndroid() {
          if (window.__emitSupabaseSession) {
            window.__emitSupabaseSession(false);
          }
          if (!window.AndroidBridge || !window.AndroidBridge.syncGastosData) return;
          var active = detectActiveQuincena();
          var monthYear = detectSelectedMonthYear();
          var headings = collectVisibleQuincenaHeadings();
          var has05 = headings.some(function(h) { return h.q === '05'; });
          var has20 = headings.some(function(h) { return h.q === '20'; });
          var scraped = scrapeRowsByHeadingOrder(headings);

          window.AndroidBridge.syncGastosData(JSON.stringify({
            activeQuincena: active,
            selectedMonth: monthYear ? monthYear.month : 0,
            selectedYear: monthYear ? monthYear.year : 0,
            q05Found: has05,
            q20Found: has20,
            q05: scraped.q05,
            q20: scraped.q20
          }));
        }

        window.__syncGastosToAndroid = syncGastosToAndroid;

        var lastMenuTrigger = null;

        function isSafeDropdownContainer(c) {
          if (!c || !document.body || !document.body.contains(c)) return false;
          if (c === document.body || c === document.documentElement) return false;
          if (c.querySelectorAll('input:not([type="hidden"])').length > 0) return false;
          if (c.hidden) return false;
          var st = window.getComputedStyle ? window.getComputedStyle(c) : null;
          if (st && (st.display === 'none' || st.visibility === 'hidden' || st.opacity === '0')) return false;
          var rects = c.getClientRects ? c.getClientRects() : [];
          if (!rects || rects.length === 0) return false;
          var r = c.getBoundingClientRect();
          if (r.width <= 10 || r.height <= 10) return false;
          if (r.width >= window.innerWidth * 0.88 || r.height >= window.innerHeight * 0.88) return false;
          return true;
        }

        function findVisibleMenuContainers() {
          var out = [];
          var btns = document.querySelectorAll('[data-android-editar="true"]');
          for (var i = 0; i < btns.length; i++) {
            var p = btns[i].parentElement;
            if (p && p.tagName && p.tagName.toLowerCase() === 'li') p = p.parentElement;
            if (isSafeDropdownContainer(p) && out.indexOf(p) === -1) {
              out.push(p);
            }
          }
          return out;
        }

        function isTopRightHamburgerButton(b) {
          if (!b || !isElementVisible(b)) return false;
          if (b.closest && b.closest('[data-android-editar="true"]')) return false;
          var rect = b.getBoundingClientRect();
          return rect.top >= 0 && rect.top <= 180 &&
            rect.right >= window.innerWidth * 0.65 &&
            rect.width > 12 && rect.width <= 96 &&
            rect.height > 12 && rect.height <= 96;
        }

        function findHamburgerToggleButton(openMenus) {
          if (lastMenuTrigger && document.body && document.body.contains(lastMenuTrigger) &&
              isTopRightHamburgerButton(lastMenuTrigger)) {
            var insideMenu = openMenus.some(function(m) { return m.contains(lastMenuTrigger); });
            if (!insideMenu) return lastMenuTrigger;
          }
          var allBtns = document.querySelectorAll('button, [role="button"]');
          for (var i = 0; i < allBtns.length; i++) {
            var b = allBtns[i];
            if (!isTopRightHamburgerButton(b)) continue;
            var insideAny = openMenus.some(function(m) { return m.contains(b); });
            if (insideAny) continue;
            if (b.getAttribute('aria-expanded') === 'true') return b;
            var meta = ((b.id || '') + ' ' + (b.className || '') + ' ' + (b.getAttribute('aria-label') || '') + ' ' + (b.title || '') + ' ' + (b.textContent || '')).toLowerCase();
            if (/hamburg|menu|☰|≡/.test(meta)) return b;
            return b;
          }
          return null;
        }

        function closeWebHamburgerMenu() {
          var openMenus = findVisibleMenuContainers();
          if (openMenus.length === 0) return;

          try {
            document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', bubbles: true }));
          } catch (e) {}
          try {
            if (document.body) {
              document.body.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true, clientX: 8, clientY: 8 }));
              document.body.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, clientX: 8, clientY: 8 }));
            }
          } catch (e) {}

          setTimeout(function() {
            var stillOpen = findVisibleMenuContainers();
            if (stillOpen.length === 0) return;
            var toggleBtn = findHamburgerToggleButton(stillOpen);
            if (toggleBtn) {
              toggleBtn.click();
            }
            setTimeout(function() {
              var remaining = findVisibleMenuContainers();
              for (var k = 0; k < remaining.length; k++) {
                var c = remaining[k];
                if (!isSafeDropdownContainer(c)) continue;
                c.classList.remove('open', 'show', 'active', 'visible', 'is-open');
                c.style.setProperty('display', 'none', 'important');
                c.setAttribute('data-android-closed-menu', 'true');
              }
            }, 45);
          }, 25);
        }

        window.__closeWebHamburgerMenu = closeWebHamburgerMenu;

        function injectEditarIntoWebMenu() {
          if (!window.AndroidBridge || !window.AndroidBridge.openEditar) return;

          var menuItemKeywords = /borrar|eliminar|limpiar|exportar|importar|respaldo|copia|cerrar\s*sesi|reiniciar|restaurar|sincroniz|descargar|cargar|salir|cuenta|perfil|mes|calendario/i;
          var actionNodes = document.querySelectorAll('button, a, [role="menuitem"], li');
          for (var i = 0; i < actionNodes.length; i++) {
            var item = actionNodes[i];
            if (!item || item.getAttribute('data-android-editar') === 'true') continue;
            var style = window.getComputedStyle ? window.getComputedStyle(item) : null;
            if (style && (style.display === 'none' || style.visibility === 'hidden')) continue;
            if (item.getClientRects().length === 0) continue;

            var txt = (item.textContent || '').trim();
            if (!txt || txt.length > 48) continue;

            var inMenuContainer = Boolean(
              item.closest && item.closest('nav, [role="menu"], [class*="menu"], [class*="dropdown"], [class*="drawer"], [id*="menu"], [id*="dropdown"], [id*="drawer"]')
            );
            if (!menuItemKeywords.test(txt) && !inMenuContainer) continue;

            var container = item.parentElement;
            var wrapInLi = false;
            var liClassName = '';
            if (container && container.tagName && container.tagName.toLowerCase() === 'li' && container.parentElement) {
              wrapInLi = true;
              liClassName = container.className || '';
              container = container.parentElement;
            }
            if (item.closest && item.closest('.android-menu-q-group')) container = item.closest('#menuPanel') || container;

            if (!container || container === document.body || container === document.documentElement) continue;
            if (container.querySelector('[data-android-editar="true"]')) continue;
            if (container.querySelectorAll('input[type="checkbox"]').length > 0) continue;
            if (container.querySelectorAll('input:not([type="hidden"])').length > 0) continue;

            var cStyle = window.getComputedStyle ? window.getComputedStyle(container) : null;
            var cPos = cStyle ? cStyle.position : '';
            var isFloatingMenu = cPos === 'fixed' || cPos === 'absolute' || inMenuContainer || menuItemKeywords.test(txt);
            if (!isFloatingMenu) continue;

            var btn = document.createElement(item.tagName.toLowerCase() === 'a' ? 'a' : 'button');
            if (btn.tagName.toLowerCase() === 'button') btn.type = 'button';
            btn.setAttribute('data-android-editar', 'true');
            btn.textContent = 'Editar';
            var itemStyle = window.getComputedStyle ? window.getComputedStyle(item) : null;
            btn.style.setProperty('display', 'block', 'important');
            btn.style.setProperty('width', '100%', 'important');
            btn.style.setProperty('box-sizing', 'border-box', 'important');
            btn.style.setProperty('text-align', (itemStyle && itemStyle.textAlign) || 'center', 'important');
            btn.style.setProperty('padding', (itemStyle && itemStyle.padding) || '10px 14px', 'important');
            btn.style.setProperty('margin', '0 0 6px 0', 'important');
            btn.style.setProperty('border-radius', (itemStyle && itemStyle.borderRadius) || '8px', 'important');
            btn.style.setProperty('font-size', (itemStyle && itemStyle.fontSize) || '14px', 'important');
            btn.style.setProperty('font-family', (itemStyle && itemStyle.fontFamily) || 'inherit', 'important');
            btn.style.setProperty('font-weight', '700', 'important');
            btn.style.setProperty('background', 'linear-gradient(135deg, #8B5CF6, #A855F7)', 'important');
            btn.style.setProperty('background-color', '#9B6BFF', 'important');
            btn.style.setProperty('color', '#FFFFFF', 'important');
            btn.style.setProperty('border', '1px solid #C4B5FD', 'important');
            btn.style.setProperty('cursor', 'pointer', 'important');
            btn.addEventListener('click', function(ev) {
              ev.preventDefault();
              ev.stopPropagation();
              syncGastosToAndroid();
              closeWebHamburgerMenu();
              window.AndroidBridge.openEditar();
            });

            if (wrapInLi) {
              var li = document.createElement('li');
              if (liClassName) li.className = liClassName;
              li.appendChild(btn);
              container.insertBefore(li, container.firstElementChild || container.firstChild);
            } else {
              container.insertBefore(btn, container.firstElementChild || container.firstChild);
            }
          }
        }

        document.addEventListener('click', function(e) {
          var t = normEvtTarget(e.target);
          var closedOnes = document.querySelectorAll('[data-android-closed-menu="true"]');
          for (var m = 0; m < closedOnes.length; m++) {
            var mc = closedOnes[m];
            if (!t || !mc.contains(t)) {
              mc.style.removeProperty('display');
              mc.removeAttribute('data-android-closed-menu');
            }
          }
          var candidateBtn = t && t.closest ? t.closest('button, a, [role="button"]') : t;
          if (candidateBtn && isTopRightHamburgerButton(candidateBtn) && findVisibleMenuContainers().length === 0) {
            lastMenuTrigger = candidateBtn;
          }
          setTimeout(injectEditarIntoWebMenu, 40);
          setTimeout(injectEditarIntoWebMenu, 160);
          setTimeout(injectEditarIntoWebMenu, 350);
        }, true);

        var modalRewriteLock = false;
        function checkModalNodes(root) {
          if (modalRewriteLock || !root) return;
          var candidates = [];
          if (root.nodeType === 1) candidates.push(root);
          if (root.querySelectorAll) {
            var children = root.querySelectorAll('p, span, div, h1, h2, h3, h4, strong, label');
            for (var i = 0; i < children.length; i++) candidates.push(children[i]);
          }
          for (var j = 0; j < candidates.length; j++) {
            var el = candidates[j];
            if (!el || (el.children && el.children.length > 0)) continue;
            if (el.getAttribute && el.getAttribute('data-adic-msg') === '1') continue;
            var txt = (el.textContent || '').trim();
            if (txt.length < 10 || txt.length > 150) continue;
            if (/debes|falta|ingresa|digita|completa/i.test(txt) &&
                /gasto/i.test(txt) && /valor/i.test(txt)) {
              var style = window.getComputedStyle ? window.getComputedStyle(el) : null;
              if (style && (style.display === 'none' || style.visibility === 'hidden')) continue;
              var updated = buildSpecificMessage(txt);
              if (updated && updated !== txt && el.dataset.androidMsgUpdated !== updated) {
                modalRewriteLock = true;
                el.dataset.androidMsgUpdated = updated;
                el.textContent = updated;
                modalRewriteLock = false;
              }
            }
          }
        }
      """

    private const val PRINT_POLYFILL_PART2_JS =
      """
        var ADICIONALES_STORAGE_KEY = 'gastos_adicionales_by_month_v1';
        var renderedAdicionalesMonthKey = null;
        var pendingAdicionalesRemoteRefresh = false;

        function getActiveAdicionalesMonthKey() {
          var detected = detectSelectedMonthYear();
          var y, m;
          if (detected && detected.year && detected.month) {
            y = detected.year;
            m = detected.month;
          } else {
            var now = new Date();
            y = now.getFullYear();
            m = now.getMonth() + 1;
          }
          return String(y) + '-' + (m < 10 ? '0' + m : String(m));
        }

        function readLocalAdicionalesMap() {
          try {
            var raw = window.localStorage ? window.localStorage.getItem(ADICIONALES_STORAGE_KEY) : null;
            if (!raw) return {};
            var obj = JSON.parse(raw);
            return (obj && typeof obj === 'object' && !Array.isArray(obj)) ? obj : {};
          } catch (e) {
            return {};
          }
        }

        function writeLocalAdicionalesMonth(monthKey, items) {
          try {
            if (!window.localStorage) return;
            var map = readLocalAdicionalesMap();
            map[monthKey] = items;
            window.localStorage.setItem(ADICIONALES_STORAGE_KEY, JSON.stringify(map));
          } catch (e) {}
        }

        function loadAdicionalesForMonth(monthKey, preferAndroidBridge) {
          var bridgeItems = null;
          try {
            if (window.AndroidBridge && window.AndroidBridge.getAdicionalesJson) {
              var rawBridge = window.AndroidBridge.getAdicionalesJson(monthKey);
              if (rawBridge) {
                var parsedBridge = JSON.parse(rawBridge);
                if (Array.isArray(parsedBridge)) bridgeItems = parsedBridge;
              }
            }
          } catch (e) {}

          var localMap = readLocalAdicionalesMap();
          var hasLocalKey = Object.prototype.hasOwnProperty.call(localMap, monthKey);
          var localItems = Array.isArray(localMap[monthKey]) ? localMap[monthKey] : [];

          var finalItems;
          if (preferAndroidBridge && bridgeItems !== null) {
            finalItems = bridgeItems;
            writeLocalAdicionalesMonth(monthKey, finalItems);
          } else if (bridgeItems && bridgeItems.length > 0) {
            finalItems = bridgeItems;
            writeLocalAdicionalesMonth(monthKey, finalItems);
          } else if (hasLocalKey && localItems.length > 0 && (!bridgeItems || bridgeItems.length === 0)) {
            finalItems = localItems;
            try {
              if (window.AndroidBridge && window.AndroidBridge.saveAdicionalesJson) {
                window.AndroidBridge.saveAdicionalesJson(monthKey, JSON.stringify(finalItems));
              }
            } catch (e) {}
          } else if (bridgeItems !== null) {
            finalItems = bridgeItems;
          } else {
            finalItems = localItems;
          }

          return finalItems.map(function(item, idx) {
            return {
              id: (item && item.id) ? String(item.id) : ('adic_' + Date.now() + '_' + idx),
              name: (item && item.name != null) ? String(item.name) : '',
              valueText: (item && item.valueText != null) ? String(item.valueText) : '',
              isPaid: Boolean(item && item.isPaid)
            };
          });
        }

        var adicionalesSaveTimer = null;
        function persistAdicionalesForMonth(monthKey, items, immediate) {
          writeLocalAdicionalesMonth(monthKey, items);
          function pushNow() {
            try {
              if (window.AndroidBridge && window.AndroidBridge.saveAdicionalesJson) {
                window.AndroidBridge.saveAdicionalesJson(monthKey, JSON.stringify(items));
              }
            } catch (e) {}
          }
          if (adicionalesSaveTimer) {
            clearTimeout(adicionalesSaveTimer);
            adicionalesSaveTimer = null;
          }
          if (immediate) {
            pushNow();
          } else {
            adicionalesSaveTimer = setTimeout(pushNow, 220);
          }
        }

        function showPageDialog(text, isAviso, onAccept) {
          var dlg = document.getElementById('dlg');
          var txtEl = document.getElementById('dlgTxt');
          if (!dlg || !txtEl || typeof dlg.showModal !== 'function') {
            if (isAviso) {
              window.alert(text);
            } else if (window.confirm(text) && onAccept) {
              onAccept();
            }
            return;
          }
          if (dlg.open) {
            try { dlg.close(''); } catch (e) {}
          }
          var noBtn = dlg.querySelector('button[value="no"]');
          var siBtn = dlg.querySelector('button[value="si"]');
          if (noBtn) noBtn.textContent = 'Cancelar';
          if (siBtn) siBtn.textContent = 'Aceptar';
          txtEl.setAttribute('data-adic-msg', '1');
          txtEl.textContent = text;
          dlg.returnValue = '';
          dlg.classList.remove('aviso', 'dlg-val', 'dlg-falta', 'dlg-fijar', 'dlg-mark', 'dlg-gastos');
          if (isAviso) {
            dlg.classList.add('aviso');
          }
          dlg.onclose = function() {
            dlg.onclose = null;
            dlg.classList.remove('aviso', 'dlg-val', 'dlg-falta', 'dlg-fijar', 'dlg-mark', 'dlg-gastos');
            txtEl.removeAttribute('data-adic-msg');
            if (!isAviso && dlg.returnValue === 'si' && onAccept) onAccept();
          };
          dlg.showModal();
        }

        function formatValorColombian(raw) {
          var s = String(raw == null ? '' : raw).trim();
          if (!s) return '';
          var digitsOnly = s.replace(/[.\s]/g, '');
          if (/^\d+$/.test(digitsOnly) && digitsOnly.length >= 4) {
            return digitsOnly.replace(/\B(?=(\d{3})+(?!\d))/g, '.');
          }
          return s;
        }

        function ensureAdicionalesStyles() {
          if (document.getElementById('android-adicionales-styles')) return;
          var st = document.createElement('style');
          st.id = 'android-adicionales-styles';
          st.textContent =
            '#adic { display: none !important; }' +
            '[data-android-adicionales-card="true"] input::placeholder {' +
            '  color: #9D174D !important;' +
            '  -webkit-text-fill-color: #9D174D !important;' +
            '  opacity: 0.65 !important;' +
            '  font-weight: 500 !important;' +
            '}' +
            '[data-android-adicionales-card="true"] [data-adic-paid="true"] input::placeholder {' +
            '  color: #7A878D !important;' +
            '  -webkit-text-fill-color: #7A878D !important;' +
            '  opacity: 0.85 !important;' +
            '}' +
            '[data-android-adicionales-card="true"] .fw {' +
            '  position: relative !important;' +
            '  min-width: 0 !important;' +
            '}' +
            '[data-android-adicionales-card="true"] .fw .go {' +
            '  display: none !important;' +
            '  position: absolute !important;' +
            '  right: 3px !important;' +
            '  top: 50% !important;' +
            '  transform: translateY(-50%) !important;' +
            '  width: 24px !important;' +
            '  height: 24px !important;' +
            '  padding: 0 !important;' +
            '  margin: 0 !important;' +
            '  border: 0 !important;' +
            '  border-radius: 50% !important;' +
            '  background: #25d366 !important;' +
            '  align-items: center !important;' +
            '  justify-content: center !important;' +
            '  cursor: pointer !important;' +
            '}' +
            '[data-android-adicionales-card="true"] .fw .go svg {' +
            '  width: 14px !important;' +
            '  height: 14px !important;' +
            '  fill: #ffffff !important;' +
            '  margin-left: 1px !important;' +
            '  display: block !important;' +
            '}' +
            '[data-android-adicionales-card="true"] .fw:focus-within .go {' +
            '  display: flex !important;' +
            '}' +
            '[data-android-adicionales-card="true"] .fw:focus-within input {' +
            '  padding-right: 32px !important;' +
            '}' +
            '#grid .inc .fw {' +
            '  flex: 0 1 150px !important;' +
            '  max-width: 150px !important;' +
            '  width: 100% !important;' +
            '}' +
            '#grid .inc .fw input[data-inc] {' +
            '  width: 100% !important;' +
            '  max-width: 150px !important;' +
            '}' +
            '#grid .inc .fw:focus-within input[data-inc] {' +
            '  padding-right: 32px !important;' +
            '}' +
            '#grid .inc input[data-inc]:focus::placeholder {' +
            '  color: transparent !important;' +
            '  opacity: 0 !important;' +
            '}' +
            '#menuPanel {' +
            '  width: 242px !important;' +
            '  padding: 10px !important;' +
            '}' +
            '#menuPanel [data-android-editar="true"] {' +
            '  margin-bottom: 10px !important;' +
            '}' +
            '#menuPanel .android-menu-q-group {' +
            '  border-radius: 12px !important;' +
            '  padding: 9px 9px 8px !important;' +
            '  margin-top: 10px !important;' +
            '  box-sizing: border-box !important;' +
            '}' +
            '#menuPanel .android-menu-q-group:first-child {' +
            '  margin-top: 0 !important;' +
            '}' +
            '#menuPanel .android-menu-q-group.android-menu-q-0 {' +
            '  border: 1.5px dashed #34D399 !important;' +
            '  background: rgba(52, 211, 153, 0.08) !important;' +
            '  box-shadow: inset 0 0 12px rgba(52, 211, 153, 0.07) !important;' +
            '}' +
            '#menuPanel .android-menu-q-group.android-menu-q-1 {' +
            '  border: 1.5px dashed #FACC15 !important;' +
            '  background: rgba(250, 204, 21, 0.08) !important;' +
            '  box-shadow: inset 0 0 12px rgba(250, 204, 21, 0.07) !important;' +
            '}' +
            '#menuPanel .android-menu-q-group h4 {' +
            '  margin: 0 0 8px 0 !important;' +
            '  padding-bottom: 5px !important;' +
            '  font-size: 12px !important;' +
            '  font-weight: 800 !important;' +
            '  letter-spacing: 0.4px !important;' +
            '  text-align: center !important;' +
            '}' +
            '#menuPanel .android-menu-q-group.android-menu-q-0 h4 {' +
            '  color: #6EE7B7 !important;' +
            '  border-bottom: 1px dashed rgba(52, 211, 153, 0.35) !important;' +
            '}' +
            '#menuPanel .android-menu-q-group.android-menu-q-1 h4 {' +
            '  color: #FDE047 !important;' +
            '  border-bottom: 1px dashed rgba(250, 204, 21, 0.35) !important;' +
            '}' +
            '#menuPanel .android-menu-q-group button {' +
            '  margin-bottom: 6px !important;' +
            '}' +
            '#menuPanel .android-menu-q-group button:last-child {' +
            '  margin-bottom: 0 !important;' +
            '}';
          (document.head || document.documentElement).appendChild(st);
        }

        function detectCheckedRowThemeFromDom() {
          var cbs = document.querySelectorAll('input[type="checkbox"]:checked');
          for (var i = 0; i < cbs.length; i++) {
            var cb = cbs[i];
            if (isInsideAdicionales(cb) || !isElementVisible(cb)) continue;
            var row = cb.parentElement;
            var depth = 0;
            while (row && row !== document.body && depth < 4) {
              var rCbs = row.querySelectorAll('input[type="checkbox"]').length;
              if (rCbs > 1) break;
              var rowStyle = window.getComputedStyle(row);
              var bg = rowStyle ? rowStyle.backgroundColor : '';
              var txtInputs = row.querySelectorAll('input:not([type="checkbox"]), textarea');
              if (rCbs === 1 && txtInputs.length >= 1 && txtInputs.length <= 2 &&
                  bg && bg !== 'rgba(0, 0, 0, 0)' && bg !== 'transparent') {
                var inpStyle = window.getComputedStyle(txtInputs[0]);
                return {
                  rowBg: bg,
                  rowBgImage: (rowStyle.backgroundImage && rowStyle.backgroundImage !== 'none') ? rowStyle.backgroundImage : 'none',
                  rowBorderColor: (rowStyle.borderColor && rowStyle.borderColor !== 'rgba(0, 0, 0, 0)') ? rowStyle.borderColor : '#b8c4c8',
                  inputBg: (inpStyle && inpStyle.backgroundColor && inpStyle.backgroundColor !== 'rgba(0, 0, 0, 0)') ? inpStyle.backgroundColor : '#C9FBFF',
                  inputBgImage: (inpStyle && inpStyle.backgroundImage && inpStyle.backgroundImage !== 'none') ? inpStyle.backgroundImage : 'none',
                  inputBorderColor: (inpStyle && inpStyle.borderColor && inpStyle.borderColor !== 'rgba(0, 0, 0, 0)') ? inpStyle.borderColor : '#1f8a4c',
                  inputColor: (inpStyle && inpStyle.color) ? inpStyle.color : '#0b5d2a'
                };
              }
              row = row.parentElement;
              depth++;
            }
          }
          return {
            rowBg: '#C9FBFF',
            rowBgImage: 'none',
            rowBorderColor: '#b8c4c8',
            inputBg: '#C9FBFF',
            inputBgImage: 'repeating-linear-gradient(to right, #7a878d 0 3px, transparent 3px 6px) center / calc(100% - 16px) 1px no-repeat',
            inputBorderColor: '#1f8a4c',
            inputColor: '#0b5d2a'
          };
        }

        function applyRowVisualState(rowEl, cbEl, nameInp, valInp, isPaid) {
          if (isPaid) {
            var theme = detectCheckedRowThemeFromDom();
            rowEl.setAttribute('data-adic-paid', 'true');
            rowEl.style.setProperty('background', theme.rowBgImage !== 'none' ? theme.rowBgImage : theme.rowBg, 'important');
            rowEl.style.setProperty('background-color', theme.rowBg, 'important');
            rowEl.style.setProperty('border', '1px solid ' + theme.rowBorderColor, 'important');
            cbEl.style.setProperty('accent-color', '#2563EB', 'important');
            [nameInp, valInp].forEach(function(inp) {
              inp.style.setProperty('background-color', theme.inputBg, 'important');
              if (theme.inputBgImage && theme.inputBgImage !== 'none') {
                inp.style.setProperty('background-image', theme.inputBgImage, 'important');
              } else {
                inp.style.removeProperty('background-image');
              }
              inp.style.setProperty('border', '2px solid ' + theme.inputBorderColor, 'important');
              inp.style.setProperty('color', theme.inputColor, 'important');
              inp.style.setProperty('-webkit-text-fill-color', theme.inputColor, 'important');
              inp.style.setProperty('text-decoration', 'line-through', 'important');
              inp.style.setProperty('font-weight', '800', 'important');
              inp.style.setProperty('opacity', '1', 'important');
            });
          } else {
            rowEl.removeAttribute('data-adic-paid');
            rowEl.style.setProperty('background', 'linear-gradient(135deg, #FCE7F3, #F9A8D4)', 'important');
            rowEl.style.setProperty('background-color', '#FBCFE8', 'important');
            rowEl.style.setProperty('border', '1.5px solid #EC4899', 'important');
            cbEl.style.setProperty('accent-color', '#DB2777', 'important');
            [nameInp, valInp].forEach(function(inp) {
              inp.style.removeProperty('background-image');
              inp.style.setProperty('background-color', '#FFF1F7', 'important');
              inp.style.setProperty('border', '1px solid #F472B6', 'important');
              inp.style.setProperty('color', '#111827', 'important');
              inp.style.setProperty('-webkit-text-fill-color', '#111827', 'important');
              inp.style.setProperty('text-decoration', 'none', 'important');
              inp.style.setProperty('font-weight', '700', 'important');
              inp.style.setProperty('opacity', '1', 'important');
            });
          }
        }

        function findQuincenaCardsBetweenAnchor() {
          var headings = collectVisibleQuincenaHeadings();
          var q05H = null;
          var q20H = null;
          for (var i = 0; i < headings.length; i++) {
            if (headings[i].q === '05' && !q05H) q05H = headings[i].el;
            if (headings[i].q === '20' && !q20H) q20H = headings[i].el;
          }
          if (!q05H || !q20H) return null;

          var q05Ancestors = [];
          var cur = q05H;
          while (cur && cur !== document.documentElement) {
            q05Ancestors.push(cur);
            cur = cur.parentElement;
          }
          var commonParent = null;
          var q20Child = q20H;
          while (q20Child && q20Child.parentElement && q20Child.parentElement !== document.documentElement) {
            var p = q20Child.parentElement;
            if (q05Ancestors.indexOf(p) !== -1) {
              commonParent = p;
              break;
            }
            q20Child = p;
          }
          if (!commonParent || !q20Child) return null;

          var q05Child = q05H;
          while (q05Child && q05Child.parentElement !== commonParent) {
            q05Child = q05Child.parentElement;
          }
          if (!q05Child || q05Child === q20Child) return null;
          if (isInsideMenuDropdown(commonParent) || isInsideMenuDropdown(q05Child) || isInsideMenuDropdown(q20Child)) {
            return null;
          }
          if (!hasNonAdicInputs(q05Child) || !hasNonAdicInputs(q20Child)) {
            return null;
          }
          return { parent: commonParent, q05Card: q05Child, q20Card: q20Child };
        }

        function renderAdicionalesCardContents(card, monthKey, items, focusNewRow) {
          var stateItems = items.slice();
          renderedAdicionalesMonthKey = monthKey;
          card.setAttribute('data-adic-month', monthKey);

          modalRewriteLock = true;
          try {
            card.innerHTML = '';

            var title = document.createElement('h2');
            title.textContent = 'Gastos Adicionales';
            title.style.setProperty('color', '#FFFFFF', 'important');
            title.style.setProperty('font-size', '18px', 'important');
            title.style.setProperty('font-weight', '800', 'important');
            title.style.setProperty('margin', '0 0 4px 0', 'important');
            card.appendChild(title);

            var listEl = document.createElement('div');
            listEl.style.setProperty('display', stateItems.length > 0 ? 'flex' : 'none', 'important');
            listEl.style.setProperty('flex-direction', 'column', 'important');
            listEl.style.setProperty('gap', '4px', 'important');

            var lastGastoInput = null;

            stateItems.forEach(function(item) {
              var rowEl = document.createElement('div');
              rowEl.style.setProperty('display', 'grid', 'important');
              rowEl.style.setProperty('grid-template-columns', 'auto minmax(0, 1fr) 32px', 'important');
              rowEl.style.setProperty('align-items', 'center', 'important');
              rowEl.style.setProperty('gap', '6px', 'important');
              rowEl.style.setProperty('padding', '2px 6px', 'important');
              rowEl.style.setProperty('border-radius', '10px', 'important');
              rowEl.style.setProperty('box-sizing', 'border-box', 'important');
              rowEl.style.setProperty('width', '100%', 'important');

              var cbEl = document.createElement('input');
              cbEl.type = 'checkbox';
              cbEl.checked = Boolean(item.isPaid);
              cbEl.setAttribute('aria-label', 'Pagado');
              cbEl.style.setProperty('width', '18px', 'important');
              cbEl.style.setProperty('height', '18px', 'important');
              cbEl.style.setProperty('margin', '0', 'important');
              cbEl.style.setProperty('cursor', 'pointer', 'important');

              var fieldsEl = document.createElement('div');
              fieldsEl.style.setProperty('display', 'grid', 'important');
              fieldsEl.style.setProperty('grid-template-columns', 'minmax(0, 1.6fr) minmax(0, 1fr)', 'important');
              fieldsEl.style.setProperty('gap', '6px', 'important');
              fieldsEl.style.setProperty('min-width', '0', 'important');

              var nameInp = document.createElement('input');
              nameInp.type = 'text';
              nameInp.placeholder = 'Gasto';
              nameInp.value = item.name || '';
              nameInp.style.setProperty('width', '100%', 'important');
              nameInp.style.setProperty('min-width', '0', 'important');
              nameInp.style.setProperty('padding-top', '2px', 'important');
              nameInp.style.setProperty('padding-bottom', '2px', 'important');
              nameInp.style.setProperty('padding-left', '10px', 'important');
              nameInp.style.setProperty('padding-right', '10px');
              nameInp.style.setProperty('border-radius', '8px', 'important');
              nameInp.style.setProperty('font-size', '13px', 'important');
              nameInp.style.setProperty('font-family', 'inherit', 'important');
              nameInp.style.setProperty('line-height', '1.4', 'important');
              nameInp.style.setProperty('margin', '0', 'important');
              nameInp.style.setProperty('box-sizing', 'border-box', 'important');
              nameInp.style.setProperty('outline', 'none', 'important');

              var valInp = document.createElement('input');
              valInp.type = 'text';
              valInp.inputMode = 'numeric';
              valInp.placeholder = 'Valor';
              valInp.value = item.valueText || '';
              valInp.style.setProperty('width', '100%', 'important');
              valInp.style.setProperty('min-width', '0', 'important');
              valInp.style.setProperty('padding-top', '2px', 'important');
              valInp.style.setProperty('padding-bottom', '2px', 'important');
              valInp.style.setProperty('padding-left', '10px', 'important');
              valInp.style.setProperty('padding-right', '10px');
              valInp.style.setProperty('border-radius', '8px', 'important');
              valInp.style.setProperty('font-size', '13px', 'important');
              valInp.style.setProperty('font-family', 'inherit', 'important');
              valInp.style.setProperty('line-height', '1.4', 'important');
              valInp.style.setProperty('margin', '0', 'important');
              valInp.style.setProperty('box-sizing', 'border-box', 'important');
              valInp.style.setProperty('outline', 'none', 'important');

              function wrapAdicInputWithGo(inp) {
                var wrap = document.createElement('div');
                wrap.className = 'fw';
                var goBtn = document.createElement('button');
                goBtn.type = 'button';
                goBtn.className = 'go';
                goBtn.setAttribute('aria-label', 'Confirmar');
                var svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
                svg.setAttribute('viewBox', '0 0 24 24');
                svg.setAttribute('aria-hidden', 'true');
                var path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
                path.setAttribute('d', 'M2 21l21-9L2 3v7l15 2-15 2z');
                svg.appendChild(path);
                goBtn.appendChild(svg);
                goBtn.addEventListener('mousedown', function(ev) {
                  ev.preventDefault();
                });
                goBtn.addEventListener('click', function(ev) {
                  ev.preventDefault();
                  ev.stopPropagation();
                  inp.blur();
                });
                inp.addEventListener('keydown', function(ev) {
                  if (ev.key === 'Enter') {
                    ev.preventDefault();
                    inp.blur();
                  }
                });
                wrap.appendChild(inp);
                wrap.appendChild(goBtn);
                return wrap;
              }

              var delBtn = document.createElement('button');
              delBtn.type = 'button';
              delBtn.textContent = '✕';
              delBtn.setAttribute('aria-label', 'Eliminar');
              delBtn.style.setProperty('width', '32px', 'important');
              delBtn.style.setProperty('padding', '3px 0', 'important');
              delBtn.style.setProperty('border-radius', '8px', 'important');
              delBtn.style.setProperty('border', '1px solid #EF4444', 'important');
              delBtn.style.setProperty('background', '#EF4444', 'important');
              delBtn.style.setProperty('color', '#FFFFFF', 'important');
              delBtn.style.setProperty('font-size', '13px', 'important');
              delBtn.style.setProperty('font-family', 'inherit', 'important');
              delBtn.style.setProperty('font-weight', '800', 'important');
              delBtn.style.setProperty('line-height', '1.4', 'important');
              delBtn.style.setProperty('display', 'inline-flex', 'important');
              delBtn.style.setProperty('align-items', 'center', 'important');
              delBtn.style.setProperty('justify-content', 'center', 'important');
              delBtn.style.setProperty('cursor', 'pointer', 'important');

              applyRowVisualState(rowEl, cbEl, nameInp, valInp, item.isPaid);

              cbEl.addEventListener('change', function() {
                var wantPaid = Boolean(cbEl.checked);
                var hasGasto = (nameInp.value || '').trim().length > 0;
                var hasValor = /[1-9]/.test(valInp.value || '');
                if (wantPaid && (!hasGasto || !hasValor)) {
                  cbEl.checked = false;
                  item.isPaid = false;
                  applyRowVisualState(rowEl, cbEl, nameInp, valInp, false);
                  if (!hasGasto && !hasValor) {
                    showPageDialog('Debes digitar el gasto y el valor.', true, null);
                  } else if (!hasGasto) {
                    showPageDialog('Debes digitar el gasto.', true, null);
                  } else {
                    showPageDialog('Debes digitar el valor.', true, null);
                  }
                  return;
                }
                item.isPaid = wantPaid;
                applyRowVisualState(rowEl, cbEl, nameInp, valInp, item.isPaid);
                persistAdicionalesForMonth(monthKey, stateItems, true);
              });

              nameInp.addEventListener('input', function() {
                item.name = nameInp.value;
                persistAdicionalesForMonth(monthKey, stateItems, false);
              });
              nameInp.addEventListener('blur', function() {
                item.name = nameInp.value.trim();
                nameInp.value = item.name;
                persistAdicionalesForMonth(monthKey, stateItems, true);
                if (pendingAdicionalesRemoteRefresh) {
                  pendingAdicionalesRemoteRefresh = false;
                  setTimeout(function() { refreshAdicionalesFromAndroid(); }, 60);
                }
              });

              valInp.addEventListener('input', function() {
                item.valueText = valInp.value;
                persistAdicionalesForMonth(monthKey, stateItems, false);
              });
              valInp.addEventListener('blur', function() {
                var formatted = formatValorColombian(valInp.value);
                valInp.value = formatted;
                item.valueText = formatted;
                persistAdicionalesForMonth(monthKey, stateItems, true);
                if (pendingAdicionalesRemoteRefresh) {
                  pendingAdicionalesRemoteRefresh = false;
                  setTimeout(function() { refreshAdicionalesFromAndroid(); }, 60);
                }
              });

              delBtn.addEventListener('click', function(ev) {
                ev.preventDefault();
                ev.stopPropagation();
                var nombre = (nameInp.value || '').trim() || 'este gasto';
                showPageDialog('¿Seguro quieres eliminar "' + nombre + '"?', false, function() {
                  var pos = stateItems.indexOf(item);
                  if (pos === -1) return;
                  stateItems.splice(pos, 1);
                  persistAdicionalesForMonth(monthKey, stateItems, true);
                  var activeCard = document.querySelector('[data-android-adicionales-card="true"]') || card;
                  renderAdicionalesCardContents(activeCard, monthKey, stateItems, false);
                });
              });

              fieldsEl.appendChild(wrapAdicInputWithGo(nameInp));
              fieldsEl.appendChild(wrapAdicInputWithGo(valInp));
              rowEl.appendChild(cbEl);
              rowEl.appendChild(fieldsEl);
              rowEl.appendChild(delBtn);
              listEl.appendChild(rowEl);
              lastGastoInput = nameInp;
            });

            card.appendChild(listEl);

            if (stateItems.length === 0) {
              var emptyEl = document.createElement('div');
              emptyEl.textContent = 'Aún no hay gastos.';
              emptyEl.style.setProperty('color', '#9DB0B7', 'important');
              emptyEl.style.setProperty('font-size', '13px', 'important');
              emptyEl.style.setProperty('padding', '6px 0 4px 0', 'important');
              emptyEl.style.setProperty('border-top', '1px solid #3D5059', 'important');
              card.appendChild(emptyEl);
            }

            var addWrap = document.createElement('div');
            addWrap.style.setProperty('display', 'grid', 'important');
            addWrap.style.setProperty('gap', '6px', 'important');
            addWrap.style.setProperty('margin-top', stateItems.length > 0 ? '8px' : '4px', 'important');
            addWrap.style.setProperty('padding-top', '0', 'important');
            addWrap.style.setProperty('border-top', '0', 'important');

            var addBtn = document.createElement('button');
            addBtn.type = 'button';
            addBtn.textContent = 'Agregar gasto';
            addBtn.style.setProperty('display', 'block', 'important');
            addBtn.style.setProperty('width', '100%', 'important');
            addBtn.style.setProperty('box-sizing', 'border-box', 'important');
            addBtn.style.setProperty('padding', '6px 10px', 'important');
            addBtn.style.setProperty('border-radius', '8px', 'important');
            addBtn.style.setProperty('line-height', '1.4', 'important');
            addBtn.style.setProperty('border', '1.5px solid #FED7AA', 'important');
            addBtn.style.setProperty('background', 'linear-gradient(135deg, #FF6B00, #F59E0B)', 'important');
            addBtn.style.setProperty('background-color', '#F97316', 'important');
            addBtn.style.setProperty('color', '#FFFFFF', 'important');
            addBtn.style.setProperty('font-size', '13px', 'important');
            addBtn.style.setProperty('font-family', 'inherit', 'important');
            addBtn.style.setProperty('font-weight', '800', 'important');
            addBtn.style.setProperty('box-shadow', '0 4px 12px rgba(249, 115, 22, 0.35)', 'important');
            addBtn.style.setProperty('cursor', 'pointer', 'important');

            addBtn.addEventListener('click', function(ev) {
              ev.preventDefault();
              ev.stopPropagation();
              if (window.__commitPendingGridInputs) {
                window.__commitPendingGridInputs();
              }
              stateItems.push({
                id: 'adic_' + Date.now() + '_' + Math.floor(Math.random() * 10000),
                name: '',
                valueText: '',
                isPaid: false
              });
              persistAdicionalesForMonth(monthKey, stateItems, true);
              var activeCard = document.querySelector('[data-android-adicionales-card="true"]') || card;
              if (document.contains(activeCard)) {
                renderAdicionalesCardContents(activeCard, monthKey, stateItems, true);
              } else {
                injectOrUpdateGastosAdicionales(true, false);
              }
            });

            addWrap.appendChild(addBtn);
            card.appendChild(addWrap);

            if (focusNewRow && lastGastoInput) {
              setTimeout(function() {
                try { lastGastoInput.focus(); } catch (e) {}
              }, 30);
            }
          } finally {
            modalRewriteLock = false;
          }
        }

        function createOrStyleAdicionalesCard(anchor) {
          ensureAdicionalesStyles();
          var card = document.querySelector('[data-android-adicionales-card="true"]');
          if (!card) {
            card = document.createElement('div');
            card.setAttribute('data-android-adicionales-card', 'true');
          }
          var qStyle = window.getComputedStyle ? window.getComputedStyle(anchor.q05Card) : null;
          var pStyle = window.getComputedStyle ? window.getComputedStyle(anchor.parent) : null;
          var gapVal = pStyle ? (parseFloat(pStyle.rowGap || pStyle.gap || '0') || 0) : 0;
          var isMultiColGrid = Boolean(
            pStyle && pStyle.display === 'grid' &&
            pStyle.gridTemplateColumns &&
            pStyle.gridTemplateColumns.trim().split(/\s+/).length > 1
          );

          modalRewriteLock = true;
          try {
            card.style.setProperty('display', 'block', 'important');
            card.style.setProperty('width', '100%', 'important');
            if (qStyle && qStyle.maxWidth && qStyle.maxWidth !== 'none') {
              card.style.setProperty('max-width', qStyle.maxWidth, 'important');
            }
            if (isMultiColGrid) {
              card.style.setProperty('order', '3', 'important');
              card.style.setProperty('grid-column', '1 / -1', 'important');
            } else {
              card.style.setProperty('order', '0', 'important');
              card.style.removeProperty('grid-column');
            }
            card.style.setProperty('box-sizing', 'border-box', 'important');
            card.style.setProperty('margin', gapVal >= 8 ? '0' : '12px 0', 'important');
            card.style.setProperty('padding', (qStyle && qStyle.padding && qStyle.padding !== '0px') ? qStyle.padding : '12px', 'important');
            card.style.setProperty('border-radius', (qStyle && qStyle.borderRadius && qStyle.borderRadius !== '0px') ? qStyle.borderRadius : '18px', 'important');
            card.style.setProperty('background', 'linear-gradient(145deg, rgba(84, 12, 60, 0.95), rgba(44, 7, 38, 0.97))', 'important');
            card.style.setProperty('background-color', '#4A0A35', 'important');
            card.style.setProperty('border', '2px solid #FB7185', 'important');
            card.style.setProperty('box-shadow', '0 8px 24px rgba(244, 63, 94, 0.28)', 'important');

            if (card.parentElement !== anchor.parent || card.nextElementSibling !== anchor.q20Card) {
              anchor.parent.insertBefore(card, anchor.q20Card);
            }
          } finally {
            modalRewriteLock = false;
          }
          return card;
        }

        function injectOrUpdateGastosAdicionales(forceReload, preferAndroidBridge) {
          if (!document.body) return;
          var anchor = findQuincenaCardsBetweenAnchor();
          if (!anchor) return;
          var card = createOrStyleAdicionalesCard(anchor);
          var monthKey = getActiveAdicionalesMonthKey();
          var monthChanged = renderedAdicionalesMonthKey !== monthKey;
          if (!forceReload && !monthChanged && card.childElementCount > 0) {
            return;
          }
          if (card.contains(document.activeElement) && !monthChanged) {
            pendingAdicionalesRemoteRefresh = true;
            return;
          }
          var items = loadAdicionalesForMonth(monthKey, Boolean(preferAndroidBridge));
          renderAdicionalesCardContents(card, monthKey, items, false);
        }

        function refreshAdicionalesFromAndroid() {
          injectOrUpdateGastosAdicionales(true, true);
        }

        window.__injectOrUpdateGastosAdicionales = function() {
          injectOrUpdateGastosAdicionales(false, false);
        };
        window.__refreshAdicionalesFromAndroid = refreshAdicionalesFromAndroid;

        function injectOrUpdateAppVersionBadge() {
          if (!document.body) return;
          var ver = window.__androidAppVersion ? String(window.__androidAppVersion).trim() : '';
          if (!ver) return;
          var label = 'Versión ' + ver;
          var badge = document.querySelector('[data-android-app-version="true"]');
          if (badge && document.body.contains(badge) && badge.textContent === label) return;
          modalRewriteLock = true;
          try {
            if (!badge) {
              badge = document.createElement('span');
              badge.setAttribute('data-android-app-version', 'true');
              document.body.appendChild(badge);
            }
            badge.style.setProperty('position', 'absolute', 'important');
            badge.style.setProperty('top', 'calc(env(safe-area-inset-top, 0px) + 2px)', 'important');
            badge.style.setProperty('left', '8px', 'important');
            badge.style.setProperty('margin', '0', 'important');
            badge.style.setProperty('padding', '0', 'important');
            badge.style.setProperty('font-size', '9px', 'important');
            badge.style.setProperty('font-weight', '600', 'important');
            badge.style.setProperty('line-height', '1.1', 'important');
            badge.style.setProperty('color', 'var(--mut, #9db0b7)', 'important');
            badge.style.setProperty('white-space', 'nowrap', 'important');
            badge.style.setProperty('pointer-events', 'none', 'important');
            badge.style.setProperty('z-index', '5', 'important');
            if (badge.textContent !== label) {
              badge.textContent = label;
            }
          } finally {
            modalRewriteLock = false;
          }
        }
        window.__injectOrUpdateAppVersionBadge = injectOrUpdateAppVersionBadge;

        function syncAuthBoxVisibility() {
          try {
            var styleId = 'android-prehide-auth';
            var auth = null;
            if (typeof readSupabaseAuthFromStorage === 'function') {
              auth = readSupabaseAuthFromStorage();
            }
            var hasSavedSession = Boolean(auth && auth.accessToken && auth.userId);
            var existing = document.getElementById(styleId);
            if (hasSavedSession) {
              if (!existing) {
                var root = document.head || document.documentElement;
                if (root) {
                  var st = document.createElement('style');
                  st.id = styleId;
                  st.textContent = '#authBox:not(.in) { display: none !important; }';
                  root.appendChild(st);
                }
              }
            } else if (existing && existing.parentNode) {
              existing.parentNode.removeChild(existing);
            }
          } catch (e) {}
        }
        window.__syncAuthBoxVisibility = syncAuthBoxVisibility;

        var MONTH_BADGE_COLORS = {
          1:  { bg: '#38BDF8', fg: '#0B1520' }, // Enero - Celeste
          2:  { bg: '#F472B6', fg: '#1F0A18' }, // Febrero - Rosado
          3:  { bg: '#4ADE80', fg: '#072112' }, // Marzo - Verde menta
          4:  { bg: '#FB923C', fg: '#221004' }, // Abril - Naranja
          5:  { bg: '#A78BFA', fg: '#160D29' }, // Mayo - Lila
          6:  { bg: '#2DD4BF', fg: '#06201D' }, // Junio - Turquesa
          7:  { bg: '#F87171', fg: '#240909' }, // Julio - Coral
          8:  { bg: '#FBBF24', fg: '#211703' }, // Agosto - Ámbar
          9:  { bg: '#A3E635', fg: '#131F04' }, // Septiembre - Lima
          10: { bg: '#E879F9', fg: '#200824' }, // Octubre - Fucsia
          11: { bg: '#60A5FA', fg: '#081629' }, // Noviembre - Azul
          12: { bg: '#E4DB35', fg: '#0E110F' }  // Diciembre - Amarillo
        };

        function parseSpanishMonthFromText(text) {
          if (!text) return 0;
          var regex = /\b(enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre)\b/i;
          var m = regex.exec(String(text));
          if (!m) return 0;
          return SPANISH_MONTHS[m[1].toLowerCase()] || 0;
        }

        function enhanceMenuPanelQuincenaGroups() {
          var menu = document.getElementById('menuPanel');
          if (!menu) return;
          var children = Array.prototype.slice.call(menu.children || []);
          var hasUngroupedHeading = false;
          for (var c = 0; c < children.length; c++) {
            var ch = children[c];
            if (ch && ch.tagName && ch.tagName.toUpperCase() === 'H4') {
              hasUngroupedHeading = true;
              break;
            }
          }
          if (!hasUngroupedHeading) {
            var strayEdit = menu.querySelectorAll('.android-menu-q-group [data-android-editar="true"]');
            for (var s = 0; s < strayEdit.length; s++) {
              if (strayEdit[s].parentElement) strayEdit[s].parentElement.removeChild(strayEdit[s]);
            }
            return;
          }

          var groupIdx = 0;
          var currentGroup = null;
          for (var i = 0; i < children.length; i++) {
            var node = children[i];
            if (!node) continue;
            var tag = node.tagName ? node.tagName.toUpperCase() : '';
            if (node.getAttribute && node.getAttribute('data-android-editar') === 'true') {
              currentGroup = null;
              continue;
            }
            if (node.classList && node.classList.contains('android-menu-q-group')) {
              currentGroup = null;
              groupIdx++;
              continue;
            }
            if (tag === 'H4') {
              var qTxt = (node.textContent || '').trim();
              var isSecond = /\b20\b/.test(qTxt) || (groupIdx === 1 && !/\b0?5\b/.test(qTxt));
              var grp = document.createElement('div');
              grp.className = 'android-menu-q-group ' + (isSecond ? 'android-menu-q-1' : 'android-menu-q-0');
              grp.setAttribute('data-android-menu-q', isSecond ? '1' : '0');
              menu.insertBefore(grp, node);
              grp.appendChild(node);
              currentGroup = grp;
              groupIdx++;
            } else if (currentGroup && tag === 'BUTTON') {
              currentGroup.appendChild(node);
            } else {
              currentGroup = null;
            }
          }
          var stray = menu.querySelectorAll('.android-menu-q-group [data-android-editar="true"]');
          for (var k = 0; k < stray.length; k++) {
            if (stray[k].parentElement) stray[k].parentElement.removeChild(stray[k]);
          }
        }
        window.__enhanceMenuPanelQuincenaGroups = enhanceMenuPanelQuincenaGroups;

        function bindIngresoZeroClear(inp) {
          if (!inp || inp.getAttribute('data-android-zero-clear') === 'true') return;
          inp.setAttribute('data-android-zero-clear', 'true');
          inp.addEventListener('focus', function() {
            var ph = inp.getAttribute('placeholder');
            if (ph !== null && ph !== '') {
              inp.setAttribute('data-android-orig-ph', ph);
              inp.setAttribute('placeholder', '');
            }
            if ((inp.value || '').trim() === '0') {
              inp.setAttribute('data-android-cleared-zero', '1');
              inp.value = '';
            }
          });
          inp.addEventListener('blur', function() {
            var origPh = inp.getAttribute('data-android-orig-ph');
            if (origPh !== null) {
              inp.setAttribute('placeholder', origPh);
              inp.removeAttribute('data-android-orig-ph');
            }
            if (inp.getAttribute('data-android-cleared-zero') === '1') {
              inp.removeAttribute('data-android-cleared-zero');
              if ((inp.value || '').trim() === '') {
                inp.value = '0';
              }
            }
          });
        }

        function enhanceIngresoAndMonthBadge() {
          if (!document.body) return;
          ensureAdicionalesStyles();
          modalRewriteLock = true;
          try {
            var incInputs = document.querySelectorAll('#grid .inc input[data-inc]');
            for (var i = 0; i < incInputs.length; i++) {
              var inp = incInputs[i];
              if (!inp || !inp.parentElement) continue;
              bindIngresoZeroClear(inp);
              if (inp.parentElement.classList && inp.parentElement.classList.contains('fw')) continue;
              var wrap = document.createElement('div');
              wrap.className = 'fw';
              var goBtn = document.createElement('button');
              goBtn.type = 'button';
              goBtn.className = 'go';
              goBtn.setAttribute('aria-label', 'Confirmar');
              var svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
              svg.setAttribute('viewBox', '0 0 24 24');
              svg.setAttribute('aria-hidden', 'true');
              var path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
              path.setAttribute('d', 'M2 21l21-9L2 3v7l15 2-15 2z');
              svg.appendChild(path);
              goBtn.appendChild(svg);
              inp.parentElement.insertBefore(wrap, inp);
              wrap.appendChild(inp);
              wrap.appendChild(goBtn);
            }

            var badges = document.querySelectorAll('#grid .q h2 .q-per');
            var fallbackMonth = 0;
            for (var b = 0; b < badges.length; b++) {
              var badge = badges[b];
              var monthNum = parseSpanishMonthFromText(badge.textContent || '');
              if (!monthNum) {
                if (!fallbackMonth) {
                  var detected = detectSelectedMonthYear();
                  fallbackMonth = detected ? detected.month : 0;
                }
                monthNum = fallbackMonth;
              }
              var palette = MONTH_BADGE_COLORS[monthNum];
              if (!palette) continue;
              var keyStr = String(monthNum);
              if (badge.getAttribute('data-month-color-key') !== keyStr) {
                badge.setAttribute('data-month-color-key', keyStr);
                badge.style.setProperty('background', palette.bg, 'important');
                badge.style.setProperty('background-color', palette.bg, 'important');
                badge.style.setProperty('color', palette.fg, 'important');
              }
            }
            enhanceMenuPanelQuincenaGroups();
          } finally {
            modalRewriteLock = false;
          }
        }
        window.__enhanceIngresoAndMonthBadge = enhanceIngresoAndMonthBadge;

        function attachModalObserver() {
          if (window.__androidModalObserverAttached || !window.MutationObserver || !document.body) return;
          window.__androidModalObserverAttached = true;
          var observer = new MutationObserver(function(mutations) {
            if (modalRewriteLock) return;
            var hasExternalMutation = false;
            for (var i = 0; i < mutations.length; i++) {
              var m = mutations[i];
              if (isInsideAdicionales(m.target)) continue;
              hasExternalMutation = true;
              if (m.type === 'childList') {
                for (var k = 0; k < m.addedNodes.length; k++) {
                  checkModalNodes(m.addedNodes[k]);
                }
              } else if (m.target) {
                checkModalNodes(m.target);
              }
            }
            if (!hasExternalMutation) return;
            syncAuthBoxVisibility();
            patchWebAppHooks();
            injectEditarIntoWebMenu();
            enhanceUncheckedValueContrast();
            enhanceIngresoAndMonthBadge();
            injectOrUpdateAppVersionBadge();
            injectOrUpdateLiveDateBadge();
            injectOrUpdateGastosAdicionales(false, false);
            scheduleSync();
          });
          observer.observe(document.body, {
            childList: true,
            subtree: true,
            characterData: true,
            attributes: true,
            attributeFilter: ['style', 'class', 'hidden']
          });
        }

      """

    private const val PRINT_POLYFILL_PART3_JS =
      """
        var GRID_BACKUP_KEY = 'gastos_android_grid_backup_v1';
        var dirtyGridInput = null;
        var committingGridInput = false;
        var restoringGridBackup = false;
        var pendingClearAction = null;
        var gridTapInProgressUntil = 0;
        var pendingPostClickSnapshot = null;
        var gridFocusoutFallbackTimer = null;
        var lastGridViewportH = (window.visualViewport && window.visualViewport.height) || window.innerHeight || 0;
        var viewportCommitTimer = null;
        var lastReportedCloudError = '';
        var lastReportedCloudErrorAt = 0;

        function digitsOnlyStr(s) {
          return String(s == null ? '' : s).replace(/\D/g, '');
        }

        function isTrackableGridInput(el) {
          if (!el || !el.tagName || el.tagName.toLowerCase() !== 'input') return false;
          if (el.readOnly || el.disabled) return false;
          if (isInsideAdicionales(el)) return false;
          if (!el.closest || !el.closest('#grid')) return false;
          var tp = (el.type || 'text').toLowerCase();
          if (tp === 'checkbox' || tp === 'radio' || tp === 'button' || tp === 'submit' || tp === 'hidden') return false;
          return el.hasAttribute('data-f') || el.hasAttribute('data-inc');
        }

        function readGridBackupMap() {
          try {
            var raw = window.localStorage ? window.localStorage.getItem(GRID_BACKUP_KEY) : null;
            if (!raw) return {};
            var parsed = JSON.parse(raw);
            return (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) ? parsed : {};
          } catch (e) {
            return {};
          }
        }

        function writeGridBackupMap(map) {
          try {
            if (!window.localStorage) return;
            var keys = Object.keys(map).sort();
            if (keys.length > 7) {
              var keep = keys.slice(-7);
              for (var i = 0; i < keys.length; i++) {
                if (keep.indexOf(keys[i]) === -1) delete map[keys[i]];
              }
            }
            window.localStorage.setItem(GRID_BACKUP_KEY, JSON.stringify(map));
          } catch (e) {}
        }

        function resolveGridInputBackupInfo(el) {
          if (!isTrackableGridInput(el)) return null;
          var monthKey = getActiveAdicionalesMonthKey();
          var inc = el.getAttribute('data-inc');
          if (inc !== null && inc !== undefined && inc !== '') {
            return {
              monthKey: monthKey,
              q: String(inc),
              id: '',
              f: 'inc',
              label: '__inc__',
              entryKey: String(inc) + '|inc|__inc__'
            };
          }
          var q = String(el.getAttribute('data-q') || '0');
          var id = String(el.getAttribute('data-id') || '');
          var f = String(el.getAttribute('data-f') || 'a');
          var label = '';
          var isFixedRow = false;
          var row = el.closest ? el.closest('.it') : null;
          if (row) {
            var fixedNameInp = row.querySelector('input[data-f="d"]');
            if (fixedNameInp) {
              isFixedRow = fixedNameInp.classList && fixedNameInp.classList.contains('fx');
              if (fixedNameInp.value) label = fixedNameInp.value.trim().toLowerCase();
            } else {
              isFixedRow = true;
              var nmEl = row.querySelector('.nm');
              if (nmEl && nmEl.textContent) label = nmEl.textContent.trim().toLowerCase();
            }
          }
          var entryKey;
          if (isFixedRow && label) {
            entryKey = q + '|' + f + '|lbl:' + label;
          } else if (id) {
            entryKey = q + '|' + f + '|id:' + id;
          } else {
            entryKey = q + '|' + f + '|' + label;
          }
          return {
            monthKey: monthKey,
            q: q,
            id: id,
            f: f,
            label: label,
            entryKey: entryKey
          };
        }

        function saveGridInputBackup(el) {
          var info = resolveGridInputBackupInfo(el);
          if (!info) return;
          var rawVal = (el.value || '').trim();
          var isMoney = el.classList && el.classList.contains('money');
          var isEmptyVal = !rawVal || (isMoney && !/[1-9]/.test(rawVal));
          var map = readGridBackupMap();
          var monthObj = (map[info.monthKey] && typeof map[info.monthKey] === 'object') ? map[info.monthKey] : {};
          if (isEmptyVal) {
            if (Object.prototype.hasOwnProperty.call(monthObj, info.entryKey)) {
              delete monthObj[info.entryKey];
              if (Object.keys(monthObj).length === 0) {
                delete map[info.monthKey];
              } else {
                map[info.monthKey] = monthObj;
              }
              writeGridBackupMap(map);
            }
            return;
          }
          monthObj[info.entryKey] = {
            q: info.q,
            id: info.id,
            f: info.f,
            label: info.label,
            val: rawVal,
            ts: Date.now(),
            cloudSynced: false
          };
          map[info.monthKey] = monthObj;
          writeGridBackupMap(map);
        }

        function isBackupConfirmedInPushedMonth(monthObj, entry) {
          if (!monthObj || !Array.isArray(monthObj.q) || !entry) return false;
          var qObj = monthObj.q[Number(entry.q)];
          if (!qObj) return false;
          if (entry.f === 'inc') {
            var targetDigits = digitsOnlyStr(entry.val) || '0';
            var pushedDigits = String(Math.round(Number(qObj.inc) || 0));
            return pushedDigits === targetDigits;
          }
          var items = Array.isArray(qObj.items) ? qObj.items : [];
          var matched = null;
          for (var i = 0; i < items.length; i++) {
            var it = items[i];
            if (!it) continue;
            if (entry.id && it.id === entry.id) { matched = it; break; }
            if (entry.label && String(it.d || '').trim().toLowerCase() === entry.label) { matched = it; break; }
          }
          if (!matched) return false;
          if (entry.f === 'a') {
            var wantA = digitsOnlyStr(entry.val) || '0';
            var gotA = String(Math.round(Number(matched.a) || 0));
            return gotA === wantA;
          }
          if (entry.f === 'd') {
            return String(matched.d || '').trim() === String(entry.val || '').trim();
          }
          return false;
        }

        window.__onGastosEstadoSynced = function(syncReqTs, reqBodyText) {
          try {
            var cutoff = (typeof syncReqTs === 'number' && syncReqTs > 0) ? syncReqTs : Date.now();
            var pushedM = null;
            if (reqBodyText && typeof reqBodyText === 'string') {
              try {
                var bodyParsed = JSON.parse(reqBodyText);
                var rowObj = Array.isArray(bodyParsed) ? bodyParsed[0] : bodyParsed;
                if (rowObj && rowObj.data && rowObj.data.m && typeof rowObj.data.m === 'object') {
                  pushedM = rowObj.data.m;
                }
              } catch (parseErr) {}
            }
            if (!pushedM) return;

            var map = readGridBackupMap();
            var changed = false;
            var months = Object.keys(map);
            for (var i = 0; i < months.length; i++) {
              var mKey = months[i];
              var mObj = map[mKey];
              if (!mObj || typeof mObj !== 'object') continue;
              var pushedMonth = pushedM[mKey];
              var keys = Object.keys(mObj);
              for (var j = 0; j < keys.length; j++) {
                var k = keys[j];
                var item = mObj[k];
                if (!item || (item.ts || 0) > cutoff) continue;
                if (pushedMonth && isBackupConfirmedInPushedMonth(pushedMonth, item)) {
                  delete mObj[k];
                  changed = true;
                }
              }
              if (Object.keys(mObj).length === 0) {
                delete map[mKey];
                changed = true;
              }
            }
            if (changed) writeGridBackupMap(map);
          } catch (e) {}
        };

        window.__onGastosEstadoSyncError = function(statusCode, rawBody) {
          try {
            if (statusCode === 401 && window.__refreshSupabaseSession) {
              window.__refreshSupabaseSession(true);
            }
            var detail = '';
            if (rawBody && typeof rawBody === 'string') {
              try {
                var errObj = JSON.parse(rawBody);
                detail = errObj.message || errObj.hint || errObj.error || '';
              } catch (pe) {
                detail = rawBody.slice(0, 140);
              }
            }
            var msg = 'No se pudo guardar en Supabase (' + (statusCode || 'red') + ')' + (detail ? ': ' + detail : '');
            var now = Date.now();
            if (msg !== lastReportedCloudError || (now - lastReportedCloudErrorAt) > 15000) {
              lastReportedCloudError = msg;
              lastReportedCloudErrorAt = now;
              if (window.AndroidBridge && window.AndroidBridge.notifyCloudSyncError) {
                window.AndroidBridge.notifyCloudSyncError(msg);
              }
            }
          } catch (e) {}
        };

        function hasUnsyncedGridBackup() {
          try {
            var map = readGridBackupMap();
            var months = Object.keys(map);
            var now = Date.now();
            for (var i = 0; i < months.length; i++) {
              var mObj = map[months[i]];
              if (!mObj || typeof mObj !== 'object') continue;
              var keys = Object.keys(mObj);
              for (var j = 0; j < keys.length; j++) {
                var entry = mObj[keys[j]];
                if (entry && entry.val && !entry.cloudSynced && (now - (entry.ts || 0)) <= 86400000) {
                  return true;
                }
              }
            }
          } catch (e) {}
          return false;
        }
        window.__hasUnsyncedGridBackup = hasUnsyncedGridBackup;

        function findGridInputForBackupEntry(entry) {
          if (!entry) return null;
          if (entry.f === 'inc') {
            return document.querySelector('#grid input[data-inc="' + entry.q + '"]');
          }
          if (entry.id) {
            var safeId = String(entry.id).replace(/"/g, '\\"');
            var byId = document.querySelector('#grid input[data-q="' + entry.q + '"][data-id="' + safeId + '"][data-f="' + entry.f + '"]');
            if (byId) return byId;
          }
          if (entry.label) {
            var allF = document.querySelectorAll('#grid input[data-q="' + entry.q + '"][data-f="' + entry.f + '"]');
            for (var i = 0; i < allF.length; i++) {
              var candidate = allF[i];
              var row = candidate.closest ? candidate.closest('.it') : null;
              if (!row) continue;
              var dInp = row.querySelector('input[data-f="d"]');
              var rowLabel = dInp ? (dInp.value || '').trim().toLowerCase() : '';
              if (!rowLabel) {
                var nm = row.querySelector('.nm');
                if (nm) rowLabel = (nm.textContent || '').trim().toLowerCase();
              }
              if (rowLabel === entry.label) return candidate;
            }
          }
          return null;
        }

        function doesInputMatchBackupValue(inp, entry) {
          var curVal = (inp.value || '').trim();
          var wantVal = (entry.val || '').trim();
          if (entry.f === 'd') {
            return curVal === wantVal;
          }
          var curDigits = digitsOnlyStr(curVal) || '0';
          var wantDigits = digitsOnlyStr(wantVal) || '0';
          return curDigits === wantDigits;
        }

        function restorePendingGridBackupIfNeeded() {
          if (restoringGridBackup || committingGridInput || Date.now() < gridTapInProgressUntil) return;
          var monthKey = getActiveAdicionalesMonthKey();
          var map = readGridBackupMap();
          var monthObj = map[monthKey];
          if (!monthObj || typeof monthObj !== 'object') return;
          var keys = Object.keys(monthObj);
          if (keys.length === 0) return;
          var now = Date.now();
          if (!window.__androidRestoreCooldowns) window.__androidRestoreCooldowns = {};
          restoringGridBackup = true;
          try {
            for (var i = 0; i < keys.length; i++) {
              var k = keys[i];
              var entry = monthObj[k];
              if (!entry || !entry.val || entry.cloudSynced) continue;
              if ((now - (entry.ts || 0)) > 86400000) continue;
              var inp = findGridInputForBackupEntry(entry);
              if (!inp || !isTrackableGridInput(inp)) continue;
              if (document.activeElement === inp) continue;
              if (doesInputMatchBackupValue(inp, entry)) continue;
              var renderToken = monthKey + '|' + k;
              var prevAttempt = window.__androidRestoreCooldowns[renderToken] || 0;
              if ((now - prevAttempt) < 1500) continue;
              window.__androidRestoreCooldowns[renderToken] = now;
              inp.value = entry.val;
              inp.dispatchEvent(new Event('change', { bubbles: true }));
            }
          } finally {
            restoringGridBackup = false;
          }
        }
        window.__restorePendingGridBackupIfNeeded = restorePendingGridBackupIfNeeded;

        function patchWebAppHooks() {
          try {
            if (typeof window.render === 'function' && !window.render.__androidPatched) {
              var origRender = window.render;
              var wrappedRender = function() {
                var res = origRender.apply(this, arguments);
                try {
                  injectOrUpdateLiveDateBadge();
                  injectOrUpdateGastosAdicionales(false, false);
                  restorePendingGridBackupIfNeeded();
                  enhanceUncheckedValueContrast();
                } catch (e) {}
                return res;
              };
              wrappedRender.__androidPatched = true;
              window.render = wrappedRender;
            }
          } catch (e) {}
        }
        window.__patchWebAppHooks = patchWebAppHooks;

        function captureGridFocusMeta(el) {
          if (isInsideAdicionales(el) && el.tagName && el.tagName.toLowerCase() === 'input') {
            var card = el.closest('[data-android-adicionales-card="true"]');
            if (card) {
              var adInputs = card.querySelectorAll('input:not([type="checkbox"])');
              for (var ai = 0; ai < adInputs.length; ai++) {
                if (adInputs[ai] === el) {
                  return { adicInputIndex: ai };
                }
              }
            }
          }
          if (!isTrackableGridInput(el)) return null;
          var meta = {
            inc: el.getAttribute('data-inc'),
            q: el.getAttribute('data-q'),
            id: el.getAttribute('data-id'),
            f: el.getAttribute('data-f'),
            selStart: null,
            selEnd: null
          };
          try {
            meta.selStart = typeof el.selectionStart === 'number' ? el.selectionStart : null;
            meta.selEnd = typeof el.selectionEnd === 'number' ? el.selectionEnd : null;
          } catch (e) {}
          return meta;
        }

        function restoreGridFocusMeta(meta) {
          if (!meta) return;
          try {
            if (typeof meta.adicInputIndex === 'number') {
              injectOrUpdateGastosAdicionales(false, false);
              var card = document.querySelector('[data-android-adicionales-card="true"]');
              if (card) {
                var adInputs = card.querySelectorAll('input:not([type="checkbox"])');
                var adTarget = adInputs[meta.adicInputIndex];
                if (adTarget && typeof adTarget.focus === 'function') {
                  adTarget.focus({ preventScroll: true });
                }
              }
              return;
            }
            var selector = null;
            if (meta.inc !== null && meta.inc !== undefined && meta.inc !== '') {
              selector = '#grid input[data-inc="' + meta.inc + '"]';
            } else if (meta.q !== null && meta.id !== null && meta.f !== null) {
              var safeId = String(meta.id).replace(/"/g, '\\"');
              selector = '#grid input[data-q="' + meta.q + '"][data-id="' + safeId + '"][data-f="' + meta.f + '"]';
            }
            if (!selector) return;
            var nextEl = document.querySelector(selector);
            if (nextEl && typeof nextEl.focus === 'function') {
              nextEl.focus({ preventScroll: true });
              if (meta.selStart !== null && typeof nextEl.setSelectionRange === 'function') {
                var len = (nextEl.value || '').length;
                var s = Math.min(meta.selStart, len);
                var e = Math.min(meta.selEnd !== null ? meta.selEnd : s, len);
                nextEl.setSelectionRange(s, e);
              }
            }
          } catch (e) {}
        }

        function markGridInputDirty(el) {
          if (!isTrackableGridInput(el)) return;
          el.setAttribute('data-android-dirty-input', '1');
          dirtyGridInput = el;
          saveGridInputBackup(el);
        }

        function clearGridInputDirty(el) {
          if (!el) return;
          try {
            el.removeAttribute('data-android-dirty-input');
            el.setAttribute('data-android-initial-val', el.value || '');
          } catch (e) {}
          if (dirtyGridInput === el) dirtyGridInput = null;
        }

        function isGridInputDirty(el) {
          if (!isTrackableGridInput(el) || !document.contains(el)) return false;
          if (el.getAttribute('data-android-dirty-input') === '1') return true;
          if (el.hasAttribute('data-android-initial-val')) {
            return (el.value || '') !== (el.getAttribute('data-android-initial-val') || '');
          }
          return false;
        }

        function commitDirtyGridInput(el, focusMetaToRestore) {
          if (committingGridInput) return false;
          if (!isGridInputDirty(el)) return false;
          committingGridInput = true;
          try {
            saveGridInputBackup(el);
            clearGridInputDirty(el);
            el.dispatchEvent(new Event('change', { bubbles: true }));
            if (focusMetaToRestore) {
              restoreGridFocusMeta(focusMetaToRestore);
            } else if (document.activeElement === el && typeof el.blur === 'function') {
              el.blur();
            }
            if (window.__syncGastosToAndroid) window.__syncGastosToAndroid();
            return true;
          } finally {
            committingGridInput = false;
          }
        }

        function commitPendingGridInputs(restoreToCurrentActive) {
          var target = dirtyGridInput;
          if (!target || !document.contains(target)) {
            target = document.querySelector('#grid input[data-android-dirty-input="1"]');
          }
          if (!target && isTrackableGridInput(document.activeElement) && isGridInputDirty(document.activeElement)) {
            target = document.activeElement;
          }
          if (!target) return false;
          var focusMeta = null;
          if (restoreToCurrentActive && document.activeElement && document.activeElement !== target) {
            focusMeta = captureGridFocusMeta(document.activeElement);
          }
          return commitDirtyGridInput(target, focusMeta);
        }

        window.__commitPendingGridInputs = function() {
          return commitPendingGridInputs(false);
        };
        window.__hasDirtyGridInput = function() {
          return Boolean(
            (dirtyGridInput && document.contains(dirtyGridInput) && isGridInputDirty(dirtyGridInput)) ||
            document.querySelector('#grid input[data-android-dirty-input="1"]')
          );
        };

        document.addEventListener('focusin', function(e) {
          var t = normEvtTarget(e.target);
          if (isTrackableGridInput(t)) {
            lastGridViewportH = (window.visualViewport && window.visualViewport.height) || window.innerHeight || lastGridViewportH;
            if (t.getAttribute('data-android-dirty-input') !== '1') {
              t.setAttribute('data-android-initial-val', t.value || '');
            }
          }
        }, true);

        document.addEventListener('input', function(e) {
          var t = normEvtTarget(e.target);
          if (isTrackableGridInput(t)) {
            markGridInputDirty(t);
          }
        }, true);

        document.addEventListener('compositionend', function(e) {
          var t = normEvtTarget(e.target);
          if (isTrackableGridInput(t)) {
            markGridInputDirty(t);
          }
        }, true);

        document.addEventListener('keyup', function(e) {
          var t = normEvtTarget(e.target);
          if (isTrackableGridInput(t)) {
            var cur = t.value || '';
            var initVal = t.getAttribute('data-android-initial-val') || '';
            if (cur !== initVal || t.getAttribute('data-android-dirty-input') === '1') {
              markGridInputDirty(t);
            }
          }
        }, true);

        document.addEventListener('change', function(e) {
          var t = normEvtTarget(e.target);
          if (isTrackableGridInput(t)) {
            saveGridInputBackup(t);
            clearGridInputDirty(t);
            return;
          }
          if (!committingGridInput && t && t.tagName && t.tagName.toLowerCase() === 'input' &&
              (t.type || '').toLowerCase() === 'checkbox' && !isInsideAdicionales(t) &&
              t.closest && t.closest('#grid')) {
            commitPendingGridInputs(false);
          }
        }, true);

        document.addEventListener('focusout', function(e) {
          var t = normEvtTarget(e.target);
          if (isTrackableGridInput(t) && isGridInputDirty(t)) {
            var lostEl = t;
            if (gridFocusoutFallbackTimer) {
              clearTimeout(gridFocusoutFallbackTimer);
              gridFocusoutFallbackTimer = null;
            }
            gridFocusoutFallbackTimer = setTimeout(function() {
              gridFocusoutFallbackTimer = null;
              if (Date.now() < gridTapInProgressUntil) {
                gridFocusoutFallbackTimer = setTimeout(function() {
                  gridFocusoutFallbackTimer = null;
                  gridTapInProgressUntil = 0;
                  if (!committingGridInput && document.contains(lostEl) && isGridInputDirty(lostEl)) {
                    commitDirtyGridInput(lostEl, captureGridFocusMeta(document.activeElement));
                  }
                }, 420);
                return;
              }
              if (!committingGridInput && document.contains(lostEl) && isGridInputDirty(lostEl)) {
                commitDirtyGridInput(lostEl, captureGridFocusMeta(document.activeElement));
              }
            }, 16);
          }
        }, true);

        document.addEventListener('keydown', function(e) {
          var t = normEvtTarget(e.target);
          if (e.key === 'Enter' && isTrackableGridInput(t) && isGridInputDirty(t)) {
            commitDirtyGridInput(t, null);
          }
        }, true);

        function onGridViewportResize() {
          var curH = (window.visualViewport && window.visualViewport.height) || window.innerHeight || 0;
          var prevH = lastGridViewportH;
          lastGridViewportH = curH;
          if (prevH > 0 && (curH - prevH) >= 90 && window.__hasDirtyGridInput && window.__hasDirtyGridInput()) {
            if (viewportCommitTimer) clearTimeout(viewportCommitTimer);
            viewportCommitTimer = setTimeout(function() {
              viewportCommitTimer = null;
              if (Date.now() >= gridTapInProgressUntil && window.__hasDirtyGridInput && window.__hasDirtyGridInput()) {
                commitPendingGridInputs(false);
              }
            }, 90);
          }
        }
        if (window.visualViewport && window.visualViewport.addEventListener) {
          window.visualViewport.addEventListener('resize', onGridViewportResize);
        }
        window.addEventListener('resize', onGridViewportResize);

        function handlePreTapCommit(rawTarget) {
          var t = normEvtTarget(rawTarget);
          if (!t) return;
          var pending = dirtyGridInput;
          if (!pending || !document.contains(pending) || !isGridInputDirty(pending)) {
            pending = document.querySelector('#grid input[data-android-dirty-input="1"]');
          }
          if (!pending || !isGridInputDirty(pending)) return;
          if (t === pending || (pending.contains && pending.contains(t))) return;
          var insideGrid = t.closest && t.closest('#grid');
          if (insideGrid) {
            var gridInteractive = t.closest('button, a, [role="button"], input[type="checkbox"], label');
            if (gridInteractive) {
              gridTapInProgressUntil = Date.now() + 800;
              var info = resolveGridInputBackupInfo(pending);
              if (info) {
                pendingPostClickSnapshot = { info: info, val: pending.value || '' };
              }
              return;
            }
            if (isTrackableGridInput(t)) {
              commitDirtyGridInput(pending, captureGridFocusMeta(t));
              return;
            }
            commitDirtyGridInput(pending, null);
          } else {
            commitDirtyGridInput(pending, null);
          }
        }

        document.addEventListener('touchstart', function(e) {
          handlePreTapCommit(e.target);
        }, true);

        document.addEventListener('pointerdown', function(e) {
          handlePreTapCommit(e.target);
        }, true);

        document.addEventListener('click', function(e) {
          var t = normEvtTarget(e.target);
          if (!t) return;
          var clearBtn = t.closest ? t.closest('button[data-a="clearval"], button[data-a="clear"], button[data-a="del"]') : null;
          if (clearBtn) {
            pendingClearAction = {
              monthKey: getActiveAdicionalesMonthKey(),
              q: String(clearBtn.getAttribute('data-q') || '0'),
              action: String(clearBtn.getAttribute('data-a') || ''),
              id: String(clearBtn.getAttribute('data-id') || '')
            };
            pendingPostClickSnapshot = null;
          }
          var outsideMonthOrAction = !(t.closest && t.closest('#grid')) && !isInsideAdicionales(t);
          if (outsideMonthOrAction || (t.closest && t.closest('#prev, #next'))) {
            commitPendingGridInputs(false);
          }
        }, true);

        document.addEventListener('click', function(e) {
          gridTapInProgressUntil = 0;
          if (gridFocusoutFallbackTimer) {
            clearTimeout(gridFocusoutFallbackTimer);
            gridFocusoutFallbackTimer = null;
          }
          var dlgEl = document.getElementById('dlg');
          if (dlgEl && dlgEl.open) {
            pendingPostClickSnapshot = null;
            return;
          }
          var snap = pendingPostClickSnapshot;
          pendingPostClickSnapshot = null;
          if (snap && snap.info) {
            var snapTarget = findGridInputForBackupEntry(snap.info);
            if (snapTarget && isTrackableGridInput(snapTarget)) {
              if ((snapTarget.value || '').trim() !== (snap.val || '').trim()) {
                committingGridInput = true;
                try {
                  snapTarget.value = snap.val;
                  saveGridInputBackup(snapTarget);
                  clearGridInputDirty(snapTarget);
                  snapTarget.dispatchEvent(new Event('change', { bubbles: true }));
                  if (window.__syncGastosToAndroid) window.__syncGastosToAndroid();
                } finally {
                  committingGridInput = false;
                }
                return;
              }
            }
          }
          var t = normEvtTarget(e.target);
          if (isInsideAdicionales(t)) return;
          var pending = dirtyGridInput;
          if (pending && document.contains(pending) && isGridInputDirty(pending)) {
            if (pending === t || (pending.contains && pending.contains(t))) return;
            var btn = t && t.closest ? t.closest('button, a, [role="button"]') : null;
            if (btn) {
              commitDirtyGridInput(pending, captureGridFocusMeta(document.activeElement));
            }
          }
        }, false);

        document.addEventListener('close', function(e) {
          var dlg = normEvtTarget(e.target);
          if (!dlg || dlg.id !== 'dlg' || !pendingClearAction) return;
          var act = pendingClearAction;
          pendingClearAction = null;
          if (dlg.returnValue !== 'si') return;
          try {
            var map = readGridBackupMap();
            var mObj = map[act.monthKey];
            if (!mObj || typeof mObj !== 'object') return;
            var keys = Object.keys(mObj);
            for (var i = 0; i < keys.length; i++) {
              var k = keys[i];
              var entry = mObj[k];
              if (!entry || entry.q !== act.q) continue;
              if (act.action === 'clearval' && (entry.f === 'a' || entry.f === 'inc')) {
                delete mObj[k];
              } else if (act.action === 'clear' && entry.id) {
                delete mObj[k];
              } else if (act.action === 'del' && entry.id === act.id) {
                delete mObj[k];
              }
            }
            if (Object.keys(mObj).length === 0) {
              delete map[act.monthKey];
            } else {
              map[act.monthKey] = mObj;
            }
            writeGridBackupMap(map);
          } catch (err) {}
        }, true);

        window.__attachAndroidModalObserver = attachModalObserver;
        syncAuthBoxVisibility();
        patchWebAppHooks();
        attachModalObserver();
        injectEditarIntoWebMenu();
        enhanceUncheckedValueContrast();
        enhanceIngresoAndMonthBadge();
        injectOrUpdateAppVersionBadge();
        injectOrUpdateLiveDateBadge();
        injectOrUpdateGastosAdicionales(true, false);
        restorePendingGridBackupIfNeeded();
        emitSupabaseSession(false);
        syncGastosToAndroid();
        document.addEventListener('visibilitychange', function() {
          if (document.hidden) {
            commitPendingGridInputs(false);
            var ae = document.activeElement;
            if (ae && ae.tagName && /^(INPUT|TEXTAREA)$/i.test(ae.tagName) && typeof ae.blur === 'function') {
              ae.blur();
            }
          }
          syncAuthBoxVisibility();
          patchWebAppHooks();
          enhanceIngresoAndMonthBadge();
          injectOrUpdateAppVersionBadge();
          injectOrUpdateLiveDateBadge();
          injectOrUpdateGastosAdicionales(false, false);
        });
        window.addEventListener('pagehide', function() {
          commitPendingGridInputs(false);
        });
        window.addEventListener('focus', function() {
          syncAuthBoxVisibility();
          patchWebAppHooks();
          enhanceIngresoAndMonthBadge();
          injectOrUpdateAppVersionBadge();
          injectOrUpdateLiveDateBadge();
          injectOrUpdateGastosAdicionales(false, false);
        });
        setInterval(function() {
          syncAuthBoxVisibility();
          patchWebAppHooks();
          enhanceIngresoAndMonthBadge();
          injectOrUpdateAppVersionBadge();
          injectOrUpdateLiveDateBadge();
          injectOrUpdateGastosAdicionales(false, false);
        }, 15000);
        setInterval(function() { emitSupabaseSession(false); }, 15000);
        setTimeout(syncAuthBoxVisibility, 250);
        setTimeout(syncAuthBoxVisibility, 1000);
        setTimeout(syncAuthBoxVisibility, 2500);
        setTimeout(enhanceIngresoAndMonthBadge, 250);
        setTimeout(enhanceIngresoAndMonthBadge, 1000);
        setTimeout(enhanceIngresoAndMonthBadge, 2500);
        setTimeout(patchWebAppHooks, 250);
        setTimeout(patchWebAppHooks, 900);
        setTimeout(patchWebAppHooks, 2200);
        setTimeout(injectOrUpdateAppVersionBadge, 300);
        setTimeout(injectOrUpdateLiveDateBadge, 300);
        setTimeout(injectOrUpdateLiveDateBadge, 1000);
        setTimeout(function() { injectOrUpdateGastosAdicionales(false, false); }, 350);
        setTimeout(function() { injectOrUpdateGastosAdicionales(false, false); }, 1100);
        setTimeout(function() { injectOrUpdateGastosAdicionales(false, false); }, 2500);
        setTimeout(enhanceUncheckedValueContrast, 300);
        setTimeout(enhanceUncheckedValueContrast, 1000);
        setTimeout(restorePendingGridBackupIfNeeded, 400);
        setTimeout(function() { emitSupabaseSession(false); }, 600);
        setTimeout(function() { emitSupabaseSession(false); }, 2000);
        setTimeout(syncGastosToAndroid, 500);
        setTimeout(syncGastosToAndroid, 1500);
        setTimeout(syncGastosToAndroid, 2800);
        setTimeout(syncGastosToAndroid, 5000);
      })();
      """
  }
}
