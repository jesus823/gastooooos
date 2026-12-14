package com.example.reminders

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class SupabaseSession(
  val supabaseUrl: String,
  val anonKey: String,
  val accessToken: String,
  val userId: String,
  val userEmail: String = "",
  val loggedOut: Boolean = false,
) {
  fun isValid(): Boolean =
    SupabaseAlarmSync.isValidSupabaseUrl(supabaseUrl) &&
      SupabaseAlarmSync.isValidUuid(userId) &&
      accessToken.isNotBlank() &&
      !loggedOut

  fun normalizedUrl(): String = SupabaseAlarmSync.normalizeSupabaseUrl(supabaseUrl)
}

data class CloudAlarmRecord(
  val userId: String,
  val userEmail: String?,
  val settingsJson: JSONObject,
  val monthlyItemsJson: JSONObject,
  val updatedAtMillis: Long,
)

sealed class SupabaseSyncResult<out T> {
  data class Success<T>(val data: T) : SupabaseSyncResult<T>()

  data class Unauthorized(val message: String) : SupabaseSyncResult<Nothing>()

  data class Failure(val message: String, val statusCode: Int? = null) : SupabaseSyncResult<Nothing>()
}

object SupabaseAlarmSync {
  private const val TABLE_NAME = "alarm_settings"
  private const val CONNECT_TIMEOUT_MS = 10_000
  private const val READ_TIMEOUT_MS = 12_000

  private val SUPABASE_URL_REGEX = Regex("^https://[a-zA-Z0-9-]+\\.supabase\\.co/?$")
  private val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
  private val ISO_TIMESTAMP_REGEX =
    Regex("^(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d{1,9}))?(Z|[+-]\\d{2}:?\\d{2})?$")

  fun normalizeSupabaseUrl(url: String): String = url.trim().trimEnd('/')

  fun isValidSupabaseUrl(url: String): Boolean {
    val trimmed = url.trim()
    return trimmed.isNotEmpty() && SUPABASE_URL_REGEX.matches(trimmed)
  }

  fun isValidUuid(userId: String): Boolean {
    val trimmed = userId.trim()
    return trimmed.isNotEmpty() && UUID_REGEX.matches(trimmed)
  }

  fun formatIso8601Millis(millis: Long): String {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
      timeInMillis = millis
    }
    return String.format(
      Locale.ROOT,
      "%04d-%02d-%02dT%02d:%02d:%02d.%03dZ",
      cal.get(Calendar.YEAR),
      cal.get(Calendar.MONTH) + 1,
      cal.get(Calendar.DAY_OF_MONTH),
      cal.get(Calendar.HOUR_OF_DAY),
      cal.get(Calendar.MINUTE),
      cal.get(Calendar.SECOND),
      cal.get(Calendar.MILLISECOND),
    )
  }

  fun parseIso8601Millis(timestamp: String?): Long {
    if (timestamp.isNullOrBlank()) return 0L
    val match = ISO_TIMESTAMP_REGEX.matchEntire(timestamp.trim()) ?: return 0L
    val year = match.groupValues[1].toIntOrNull() ?: return 0L
    val month = match.groupValues[2].toIntOrNull() ?: return 0L
    val day = match.groupValues[3].toIntOrNull() ?: return 0L
    val hour = match.groupValues[4].toIntOrNull() ?: return 0L
    val minute = match.groupValues[5].toIntOrNull() ?: return 0L
    val second = match.groupValues[6].toIntOrNull() ?: return 0L
    val fracRaw = match.groupValues[7]
    val millis =
      if (fracRaw.isEmpty()) {
        0
      } else {
        fracRaw.take(3).padEnd(3, '0').toIntOrNull() ?: 0
      }
    val tzRaw = match.groupValues[8]
    val tzOffsetMillis =
      if (tzRaw.isEmpty() || tzRaw == "Z") {
        0L
      } else {
        val sign = if (tzRaw.startsWith("-")) -1L else 1L
        val cleaned = tzRaw.drop(1).replace(":", "")
        val tzHours = cleaned.take(2).toIntOrNull() ?: 0
        val tzMins = cleaned.drop(2).take(2).toIntOrNull() ?: 0
        sign * ((tzHours * 60L + tzMins) * 60_000L)
      }

    if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
      return 0L
    }

    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
      clear()
      set(Calendar.YEAR, year)
      set(Calendar.MONTH, month - 1)
      set(Calendar.DAY_OF_MONTH, day)
      set(Calendar.HOUR_OF_DAY, hour)
      set(Calendar.MINUTE, minute)
      set(Calendar.SECOND, second)
      set(Calendar.MILLISECOND, millis)
    }
    return cal.timeInMillis - tzOffsetMillis
  }

  suspend fun fetchAlarmSettings(
    session: SupabaseSession,
  ): SupabaseSyncResult<CloudAlarmRecord?> =
    withContext(Dispatchers.IO) {
      if (!session.isValid()) {
        return@withContext SupabaseSyncResult.Failure("Sesión de Supabase incompleta o inválida.")
      }
      var conn: HttpURLConnection? = null
      try {
        val endpoint =
          "${session.normalizedUrl()}/rest/v1/$TABLE_NAME?user_id=eq.${session.userId.trim()}&select=user_id,user_email,settings_json,monthly_items_json,updated_at&limit=1"
        conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
          requestMethod = "GET"
          connectTimeout = CONNECT_TIMEOUT_MS
          readTimeout = READ_TIMEOUT_MS
          useCaches = false
          setRequestProperty("apikey", session.anonKey.trim())
          setRequestProperty("Authorization", "Bearer ${session.accessToken.trim()}")
          setRequestProperty("Accept", "application/json")
        }

        val code = conn.responseCode
        val body = readResponseBody(conn, code >= 400)

        if (code == 401 && !isPermissionOrRlsError(body)) {
          return@withContext SupabaseSyncResult.Unauthorized(extractSupabaseErrorMessage(body, code))
        }
        if (code !in 200..299) {
          return@withContext SupabaseSyncResult.Failure(extractSupabaseErrorMessage(body, code), code)
        }

        val arr = JSONArray(body.ifBlank { "[]" })
        if (arr.length() == 0) {
          return@withContext SupabaseSyncResult.Success(null)
        }
        val row = arr.optJSONObject(0)
          ?: return@withContext SupabaseSyncResult.Success(null)

        val userId = row.optString("user_id", session.userId)
        val rawEmail = row.optString("user_email", "")
        val userEmail = rawEmail.takeIf { it.isNotBlank() && it != "null" }
        val settingsObj = row.optJSONObject("settings_json") ?: JSONObject()
        val monthlyObj = row.optJSONObject("monthly_items_json") ?: JSONObject()
        val updatedAtMillis = parseIso8601Millis(row.optString("updated_at", ""))

        SupabaseSyncResult.Success(
          CloudAlarmRecord(
            userId = userId,
            userEmail = userEmail,
            settingsJson = settingsObj,
            monthlyItemsJson = monthlyObj,
            updatedAtMillis = updatedAtMillis,
          ),
        )
      } catch (e: Exception) {
        SupabaseSyncResult.Failure(
          e.message?.take(120) ?: "Error de red al consultar Supabase.",
        )
      } finally {
        conn?.disconnect()
      }
    }

  suspend fun upsertAlarmSettings(
    session: SupabaseSession,
    settingsJson: JSONObject,
    monthlyItemsJson: JSONObject,
    updatedAtMillis: Long,
  ): SupabaseSyncResult<Long> =
    withContext(Dispatchers.IO) {
      if (!session.isValid()) {
        return@withContext SupabaseSyncResult.Failure("Sesión de Supabase incompleta o inválida.")
      }
      var conn: HttpURLConnection? = null
      try {
        val endpoint = "${session.normalizedUrl()}/rest/v1/$TABLE_NAME?on_conflict=user_id"
        val payload =
          JSONObject().apply {
            put("user_id", session.userId.trim())
            if (session.userEmail.isNotBlank()) {
              put("user_email", session.userEmail.trim())
            }
            put("settings_json", settingsJson)
            put("monthly_items_json", monthlyItemsJson)
            put("updated_at", formatIso8601Millis(updatedAtMillis))
          }

        conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
          requestMethod = "POST"
          connectTimeout = CONNECT_TIMEOUT_MS
          readTimeout = READ_TIMEOUT_MS
          doOutput = true
          useCaches = false
          setRequestProperty("apikey", session.anonKey.trim())
          setRequestProperty("Authorization", "Bearer ${session.accessToken.trim()}")
          setRequestProperty("Content-Type", "application/json; charset=utf-8")
          setRequestProperty("Accept", "application/json")
          setRequestProperty("Prefer", "resolution=merge-duplicates,return=representation")
        }

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
          writer.write(payload.toString())
          writer.flush()
        }

        val code = conn.responseCode
        val body = readResponseBody(conn, code >= 400)

        if (code == 401 && !isPermissionOrRlsError(body)) {
          return@withContext SupabaseSyncResult.Unauthorized(extractSupabaseErrorMessage(body, code))
        }
        if (code !in 200..299) {
          return@withContext SupabaseSyncResult.Failure(extractSupabaseErrorMessage(body, code), code)
        }

        val arr = JSONArray(body.ifBlank { "[]" })
        val returnedMillis =
          if (arr.length() > 0) {
            val row = arr.optJSONObject(0)
            val parsed = row?.optString("updated_at", "")?.let { parseIso8601Millis(it) } ?: 0L
            if (parsed > 0L) parsed else updatedAtMillis
          } else {
            updatedAtMillis
          }

        SupabaseSyncResult.Success(returnedMillis)
      } catch (e: Exception) {
        SupabaseSyncResult.Failure(
          e.message?.take(120) ?: "Error de red al guardar en Supabase.",
        )
      } finally {
        conn?.disconnect()
      }
    }

  private fun isPermissionOrRlsError(body: String): Boolean {
    val lower = body.lowercase(Locale.ROOT)
    return lower.contains("42501") ||
      lower.contains("permission denied") ||
      lower.contains("row-level security")
  }

  private fun extractSupabaseErrorMessage(
    body: String,
    statusCode: Int,
  ): String {
    val parsed =
      runCatching {
        val obj = JSONObject(body)
        obj.optString("message").ifBlank {
          obj.optString("hint").ifBlank { obj.optString("error") }
        }
      }.getOrDefault("")
    return if (parsed.isNotBlank()) {
      "Supabase ($statusCode): $parsed"
    } else {
      "Supabase respondió código $statusCode"
    }
  }

  private fun readResponseBody(
    conn: HttpURLConnection,
    isError: Boolean,
  ): String {
    val stream = (if (isError) conn.errorStream else conn.inputStream) ?: return ""
    return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
  }
}
