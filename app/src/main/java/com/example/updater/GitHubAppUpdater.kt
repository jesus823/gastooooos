package com.example.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

object GitHubAppUpdater {
  private const val CONNECT_TIMEOUT_MS = 15_000
  private const val READ_TIMEOUT_MS = 30_000
  private const val BUFFER_SIZE = 16 * 1024

  suspend fun checkForUpdate(
    currentVersion: String = BuildConfig.VERSION_NAME,
  ): CheckUpdateResult =
    withContext(Dispatchers.IO) {
      var connection: HttpURLConnection? = null
      try {
        connection =
          openHttpsConnection(
            initialUrl = UpdateConfig.GITHUB_LATEST_RELEASE_API_URL,
            acceptHeader = "application/vnd.github+json",
            includeGitHubApiVersion = true,
          )
        val code = connection.responseCode
        when (code) {
          HttpURLConnection.HTTP_OK -> {
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val release = ReleaseJsonParser.parseLatestRelease(body)
              ?: return@withContext CheckUpdateResult.Error(
                "No se encontró un archivo APK válido en la última publicación de GitHub.",
              )
            if (VersionComparator.isNewerVersion(release.versionName, currentVersion)) {
              CheckUpdateResult.UpdateAvailable(release)
            } else {
              CheckUpdateResult.UpToDate(
                currentVersion = currentVersion,
                latestVersion = release.versionName,
              )
            }
          }
          HttpURLConnection.HTTP_NOT_FOUND ->
            CheckUpdateResult.Error(
              "Aún no hay versiones publicadas en ${UpdateConfig.GITHUB_REPOSITORY}.",
            )
          HttpURLConnection.HTTP_FORBIDDEN ->
            CheckUpdateResult.Error(
              "GitHub limitó temporalmente las consultas. Intenta en unos minutos.",
            )
          else ->
            CheckUpdateResult.Error("GitHub respondió con código HTTP $code.")
        }
      } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
      } catch (e: SecurityException) {
        CheckUpdateResult.Error(e.message ?: "Conexión bloqueada por seguridad (solo HTTPS).")
      } catch (e: Exception) {
        CheckUpdateResult.Error(
          e.message?.takeIf { it.isNotBlank() }
            ?: "No se pudo verificar actualizaciones. Revisa tu conexión a internet.",
        )
      } finally {
        connection?.disconnect()
      }
    }

  suspend fun downloadAndValidateApk(
    context: Context,
    release: ReleaseInfo,
    onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
  ): Result<File> =
    withContext(Dispatchers.IO) {
      val updatesDir = File(context.cacheDir, UpdateConfig.UPDATES_CACHE_SUBDIR)
      if (!updatesDir.exists() && !updatesDir.mkdirs()) {
        return@withContext Result.failure(
          IllegalStateException("No se pudo crear la carpeta temporal de actualizaciones."),
        )
      }
      // Clean previous downloaded APKs and partial files before starting.
      updatesDir.listFiles()?.forEach { file ->
        if (file.isFile && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
          file.delete()
        }
      }

      val finalFileName = ReleaseJsonParser.sanitizeApkFileName(release.versionName)
      val partFile = File(updatesDir, "$finalFileName.part")
      val finalFile = File(updatesDir, finalFileName)
      var connection: HttpURLConnection? = null

      try {
        connection =
          openHttpsConnection(
            initialUrl = release.apkUrl,
            acceptHeader = "application/octet-stream",
            includeGitHubApiVersion = false,
          )
        val code = connection.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
          return@withContext Result.failure(
            IllegalStateException("Error al descargar el APK (HTTP $code)."),
          )
        }

        val headerLength = connection.contentLengthLong
        val totalBytes = if (headerLength > 0L) headerLength else release.apkSizeBytes
        var downloaded = 0L
        var lastEmitMs = 0L

        connection.inputStream.use { input ->
          FileOutputStream(partFile).use { output ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
              coroutineContext.ensureActive()
              val read = input.read(buffer)
              if (read == -1) break
              output.write(buffer, 0, read)
              downloaded += read
              val now = System.currentTimeMillis()
              if (now - lastEmitMs >= 100L || (totalBytes > 0L && downloaded >= totalBytes)) {
                lastEmitMs = now
                onProgress(downloaded, totalBytes)
              }
            }
            output.flush()
          }
        }

        if (partFile.length() <= 0L) {
          partFile.delete()
          return@withContext Result.failure(
            IllegalStateException("El archivo descargado está vacío."),
          )
        }

        if (!ReleaseJsonParser.hasValidZipHeader(partFile)) {
          partFile.delete()
          return@withContext Result.failure(
            SecurityException("El archivo descargado no es un APK válido (cabecera ZIP incorrecta)."),
          )
        }

        if (finalFile.exists()) finalFile.delete()
        if (!partFile.renameTo(finalFile)) {
          partFile.copyTo(finalFile, overwrite = true)
          partFile.delete()
        }

        if (!validateApkPackageName(context, finalFile, context.packageName)) {
          finalFile.delete()
          return@withContext Result.failure(
            SecurityException(
              "El APK descargado no coincide con el paquete de esta aplicación (${context.packageName}).",
            ),
          )
        }

        onProgress(downloaded, if (totalBytes > 0L) totalBytes else downloaded)
        Result.success(finalFile)
      } catch (e: kotlinx.coroutines.CancellationException) {
        partFile.delete()
        throw e
      } catch (e: Exception) {
        partFile.delete()
        Result.failure(e)
      } finally {
        connection?.disconnect()
      }
    }

  private fun openHttpsConnection(
    initialUrl: String,
    acceptHeader: String,
    includeGitHubApiVersion: Boolean,
  ): HttpURLConnection {
    var currentUrl = initialUrl.trim()
    var redirectCount = 0

    while (true) {
      if (!ReleaseJsonParser.isHttpsUrl(currentUrl)) {
        throw SecurityException("Solo se permiten conexiones HTTPS para actualizaciones.")
      }
      val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = CONNECT_TIMEOUT_MS
        readTimeout = READ_TIMEOUT_MS
        requestMethod = "GET"
        setRequestProperty("Accept", acceptHeader)
        setRequestProperty("User-Agent", "GastosLeydy-Android/${BuildConfig.VERSION_NAME}")
        if (includeGitHubApiVersion) {
          setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
      }
      val status = conn.responseCode
      val isRedirect =
        status == HttpURLConnection.HTTP_MOVED_PERM ||
          status == HttpURLConnection.HTTP_MOVED_TEMP ||
          status == HttpURLConnection.HTTP_SEE_OTHER ||
          status == 307 ||
          status == 308

      if (!isRedirect) {
        return conn
      }

      val location = conn.getHeaderField("Location").orEmpty()
      conn.disconnect()
      redirectCount++
      if (redirectCount > UpdateConfig.MAX_REDIRECTS) {
        throw SecurityException("Se superó el máximo de ${UpdateConfig.MAX_REDIRECTS} redirecciones.")
      }
      currentUrl = ReleaseJsonParser.resolveSafeRedirectUrl(currentUrl, location)
    }
  }

  fun validateApkPackageName(
    context: Context,
    apkFile: File,
    expectedPackageName: String,
  ): Boolean {
    return runCatching {
      val pm = context.packageManager
      val pkgInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(0L))
        } else {
          @Suppress("DEPRECATION")
          pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
        }
      pkgInfo != null && pkgInfo.packageName == expectedPackageName
    }.getOrDefault(false)
  }

  fun canRequestPackageInstalls(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      context.packageManager.canRequestPackageInstalls()
    } else {
      true
    }
  }

  fun openUnknownSourcesSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      runCatching {
        val intent =
          Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          }
        context.startActivity(intent)
      }.onFailure {
        openAppDetailsSettings(context)
      }
    } else {
      openAppDetailsSettings(context)
    }
  }

  private fun openAppDetailsSettings(context: Context) {
    runCatching {
      val fallback =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
          data = Uri.parse("package:${context.packageName}")
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      context.startActivity(fallback)
    }
  }

  fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> {
    return runCatching {
      val authority = "${context.packageName}.fileprovider"
      val uri = FileProvider.getUriForFile(context, authority, apkFile)
      val intent =
        Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(uri, "application/vnd.android.package-archive")
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      context.startActivity(intent)
    }
  }
}
