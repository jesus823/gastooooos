package com.example.reminders

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface WhatsAppSendResult {
  data class Success(val statusText: String) : WhatsAppSendResult

  data class Skipped(val reason: String) : WhatsAppSendResult

  data class Failure(val reason: String) : WhatsAppSendResult
}

object WhatsAppAutoSender {

  const val WHATABOT_GUIDE_URL = "https://whatabot.io/get-started"
  const val CALLMEBOT_GUIDE_URL = "https://www.callmebot.com/blog/free-api-whatsapp-messages/"
  const val TEXTMEFLOW_URL = "https://textmeflow.eu"
  const val GREEN_API_URL = "https://console.green-api.com"
  const val WHATABOT_MAX_CHARS = 200

  fun guideUrlFor(provider: WhatsAppProvider): String =
    when (provider) {
      WhatsAppProvider.WHATABOT -> WHATABOT_GUIDE_URL
      WhatsAppProvider.CALLMEBOT -> CALLMEBOT_GUIDE_URL
      WhatsAppProvider.TEXTMEFLOW -> TEXTMEFLOW_URL
      WhatsAppProvider.GREEN_API -> GREEN_API_URL
    }

  fun buildWhatsAppDirectIntent(
    rawPhone: String,
    message: String,
  ): Intent {
    val phoneDigits = ReminderLogic.normalizeWhatsAppDigits(rawPhone)
    val encodedMsg = URLEncoder.encode(message, StandardCharsets.UTF_8.name())
    val uri = Uri.parse("https://wa.me/$phoneDigits?text=$encodedMsg")
    return Intent(Intent.ACTION_VIEW, uri).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }

  suspend fun sendReminderAutomatically(
    context: Context,
    settings: ReminderSettings,
    message: String,
  ): WhatsAppSendResult =
    withContext(Dispatchers.IO) {
      val storage = ReminderStorage(context)
      val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

      if (!settings.whatsappAutoSendEnabled) {
        return@withContext WhatsAppSendResult.Skipped("Envío automático a WhatsApp desactivado.")
      }

      val phoneDigits = ReminderLogic.normalizeWhatsAppDigits(settings.whatsappNumber)

      val missingConfigReason =
        when (settings.whatsappProvider) {
          WhatsAppProvider.CALLMEBOT ->
            if (settings.whatsappApiKey.isBlank()) {
              "Falta configurar la API Key de CallMeBot para enviar automático a WhatsApp ($timeStr)."
            } else {
              null
            }
          WhatsAppProvider.GREEN_API ->
            if (settings.greenApiInstanceId.isBlank() || settings.greenApiToken.isBlank()) {
              "Falta configurar idInstance y apiTokenInstance de Green-API ($timeStr)."
            } else {
              null
            }
          WhatsAppProvider.TEXTMEFLOW ->
            if (settings.whatsappApiKey.isBlank()) {
              "Falta configurar la API Key de TextMeFlow para enviar automático a WhatsApp ($timeStr)."
            } else {
              null
            }
          WhatsAppProvider.WHATABOT ->
            if (settings.whatsappApiKey.isBlank()) {
              "Falta configurar la API Key de Whatabot para enviar automático a WhatsApp ($timeStr)."
            } else {
              null
            }
        }

      if (missingConfigReason != null) {
        storage.updateLastWhatsappStatus(missingConfigReason)
        return@withContext WhatsAppSendResult.Skipped(missingConfigReason)
      }

      val outcome =
        runCatching {
          when (settings.whatsappProvider) {
            WhatsAppProvider.CALLMEBOT ->
              sendViaCallMeBot(phoneDigits, settings.whatsappApiKey.trim(), message)
            WhatsAppProvider.GREEN_API ->
              sendViaGreenApi(
                baseUrl = settings.greenApiUrl,
                instanceId = settings.greenApiInstanceId.trim(),
                token = settings.greenApiToken.trim(),
                phoneDigits = phoneDigits,
                message = message,
              )
            WhatsAppProvider.TEXTMEFLOW ->
              sendViaTextMeFlow(phoneDigits, settings.whatsappApiKey.trim(), message)
            WhatsAppProvider.WHATABOT ->
              sendViaWhatabot(phoneDigits, settings.whatsappApiKey.trim(), message)
          }
          "Enviado automático vía ${settings.whatsappProvider.label} a +$phoneDigits ($timeStr)"
        }

      outcome.fold(
        onSuccess = { okStatus ->
          storage.updateLastWhatsappStatus(okStatus)
          WhatsAppSendResult.Success(okStatus)
        },
        onFailure = { error ->
          val detail = error.message?.take(120) ?: "Error de conexión"
          val failStatus =
            "No se pudo enviar (${settings.whatsappProvider.label}, $timeStr): $detail"
          storage.updateLastWhatsappStatus(failStatus)
          WhatsAppSendResult.Failure(failStatus)
        },
      )
    }

  private fun sendViaCallMeBot(
    phoneDigits: String,
    apiKey: String,
    message: String,
  ) {
    val encodedPhone = URLEncoder.encode("+$phoneDigits", StandardCharsets.UTF_8.name())
    val encodedMsg = URLEncoder.encode(message, StandardCharsets.UTF_8.name())
    val encodedKey = URLEncoder.encode(apiKey, StandardCharsets.UTF_8.name())
    val endpoint =
      "https://api.callmebot.com/whatsapp.php?phone=$encodedPhone&text=$encodedMsg&apikey=$encodedKey"

    val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      connectTimeout = 12_000
      readTimeout = 12_000
      setRequestProperty("User-Agent", "GastosLeydyAndroid/1.0")
    }
    try {
      val code = conn.responseCode
      val body = readResponseBody(conn)
      validateCallMeBotResponse(code, body)
    } finally {
      conn.disconnect()
    }
  }

  internal fun validateCallMeBotResponse(
    code: Int,
    body: String,
  ) {
    if (code in 200..299) {
      val lower = body.lowercase(Locale.ROOT)
      val hasError =
        lower.contains("apikey is invalid") ||
          lower.contains("invalid apikey") ||
          lower.contains("error:") ||
          lower.contains("you need to authorize") ||
          lower.contains("phone number not allowed") ||
          lower.contains("please wait") ||
          lower.contains("paused") ||
          lower.contains("too many requests") ||
          lower.contains("not registered")
      if (hasError) {
        val clean = body.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
        error(clean.take(120))
      }
      return
    }
    error("HTTP $code ${body.take(80)}".trim())
  }

  private fun sendViaGreenApi(
    baseUrl: String,
    instanceId: String,
    token: String,
    phoneDigits: String,
    message: String,
  ) {
    val endpoint = buildGreenApiEndpoint(baseUrl, instanceId, token)
    val payload =
      JSONObject().apply {
        put("chatId", "$phoneDigits@c.us")
        put("message", message)
      }.toString()
    postJson(endpoint, payload, bearerToken = null)
  }

  internal fun buildGreenApiEndpoint(
    baseUrl: String,
    instanceId: String,
    token: String,
  ): String {
    val cleanBase =
      baseUrl.trim().trimEnd('/').ifBlank { ReminderSettings.DEFAULT_GREEN_API_URL }
    val normalizedUrl =
      if (cleanBase.startsWith("http://") || cleanBase.startsWith("https://")) {
        cleanBase
      } else {
        "https://$cleanBase"
      }
    val encodedInstance = URLEncoder.encode(instanceId.trim(), StandardCharsets.UTF_8.name())
    val encodedToken = URLEncoder.encode(token.trim(), StandardCharsets.UTF_8.name())
    return "$normalizedUrl/waInstance$encodedInstance/sendMessage/$encodedToken"
  }

  private fun sendViaTextMeFlow(
    phoneDigits: String,
    apiKey: String,
    message: String,
  ) {
    val payload =
      JSONObject().apply {
        put("to", "+$phoneDigits")
        put("text", message)
      }.toString()
    postJson("https://api.textmeflow.eu/v1/messages", payload, bearerToken = apiKey)
  }

  private suspend fun sendViaWhatabot(
    phoneDigits: String,
    apiKey: String,
    message: String,
  ) {
    val payloads = buildWhatabotPayloads(phoneDigits, apiKey, message)
    payloads.forEachIndexed { index, payload ->
      if (index > 0) {
        delay(3_500L)
      }
      var lastError: Throwable? = null
      var sent = false
      for (attempt in 0 until 3) {
        if (attempt > 0) {
          delay(4_000L)
        }
        val attemptResult =
          runCatching {
            postJson("https://api.whatabot.io/Whatsapp/RequestSendMessage", payload, bearerToken = null)
          }
        if (attemptResult.isSuccess) {
          sent = true
          break
        }
        val err = attemptResult.exceptionOrNull()
        lastError = err
        val msg = err?.message ?: ""
        val retryable =
          msg.contains("HTTP 429") ||
            msg.contains("HTTP 502") ||
            msg.contains("HTTP 503") ||
            msg.contains("timeout", ignoreCase = true)
        if (!retryable) {
          throw err ?: IllegalStateException("Error enviando con Whatabot")
        }
      }
      if (!sent) {
        throw lastError ?: IllegalStateException("Error enviando con Whatabot")
      }
    }
  }

  internal fun buildWhatabotPayload(
    phoneDigits: String,
    apiKey: String,
    message: String,
  ): String {
    return JSONObject().apply {
      put("ApiKey", apiKey.trim())
      put("Phone", phoneDigits)
      put("Text", message.trim())
    }.toString()
  }

  internal fun buildWhatabotPayloads(
    phoneDigits: String,
    apiKey: String,
    message: String,
  ): List<String> =
    splitWhatabotMessages(message).map { part ->
      buildWhatabotPayload(phoneDigits, apiKey, part)
    }

  internal fun compactForWhatabotIfNeeded(
    message: String,
    maxChars: Int = WHATABOT_MAX_CHARS,
  ): String {
    val trimmed = message.trim()
    if (trimmed.length <= maxChars) return trimmed
    val step1 = trimmed.replace(", valor: ", ": ")
    if (step1.length <= maxChars) return step1
    return step1
      .replace("⚠️ *¡RECUERDA PAGAR ESTOS GASTOS!*", "⚠️ *GASTOS PENDIENTES:*")
      .replace("📅 Fecha límite:", "📅 Límite:")
  }

  internal fun splitWhatabotMessages(
    message: String,
    maxChars: Int = WHATABOT_MAX_CHARS,
  ): List<String> {
    val compacted = compactForWhatabotIfNeeded(message, maxChars)
    if (compacted.isEmpty()) return emptyList()
    if (compacted.length <= maxChars) return listOf(compacted)

    val result = mutableListOf<String>()
    val current = StringBuilder()

    fun flushCurrent() {
      val chunk = current.toString().trim()
      if (chunk.isNotEmpty()) {
        result.add(chunk)
      }
      current.clear()
    }

    fun appendLongLine(line: String) {
      var remaining = line.trim()
      while (remaining.length > maxChars) {
        val slice = remaining.substring(0, maxChars)
        val lastSpace = slice.lastIndexOf(' ')
        val cutIndex = if (lastSpace > maxChars / 3) lastSpace else maxChars
        val part = remaining.substring(0, cutIndex).trim()
        if (part.isNotEmpty()) {
          result.add(part)
        }
        remaining = remaining.substring(cutIndex).trimStart()
      }
      if (remaining.isNotEmpty()) {
        current.append(remaining)
      }
    }

    for (rawLine in compacted.split('\n')) {
      val line = rawLine.trimEnd()
      if (line.isEmpty()) {
        val trimmedLine = line.trimStart()
        if (trimmedLine.isEmpty()) continue
        if (trimmedLine.length <= maxChars) {
          current.append(trimmedLine)
        } else {
          appendLongLine(trimmedLine)
        }
      } else if (current.length + line.length + 1 <= maxChars) {
        if (current.isNotEmpty()) current.append('\n')
        current.append(line)
      } else {
        flushCurrent()
        val trimmedLine = line.trimStart()
        if (trimmedLine.isEmpty()) continue
        if (trimmedLine.length <= maxChars) {
          current.append(trimmedLine)
        } else {
          appendLongLine(trimmedLine)
        }
      }
    }
    flushCurrent()
    return result
  }

  private fun postJson(
    endpoint: String,
    jsonBody: String,
    bearerToken: String?,
  ) {
    val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
      requestMethod = "POST"
      doOutput = true
      connectTimeout = 7_500
      readTimeout = 7_500
      setRequestProperty("Content-Type", "application/json; charset=UTF-8")
      setRequestProperty("Accept", "application/json")
      setRequestProperty("User-Agent", "GastosLeydyAndroid/1.0")
      if (!bearerToken.isNullOrBlank()) {
        setRequestProperty("Authorization", "Bearer $bearerToken")
      }
    }
    try {
      OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
        writer.write(jsonBody)
        writer.flush()
      }
      val code = conn.responseCode
      val body = readResponseBody(conn)
      if (code in 200..299) {
        return
      }
      val clean = body.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
      error("HTTP $code ${clean.take(100)}".trim())
    } finally {
      conn.disconnect()
    }
  }

  private fun readResponseBody(conn: HttpURLConnection): String {
    val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
    if (stream == null) return ""
    return BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { reader ->
      reader.readText()
    }
  }
}
