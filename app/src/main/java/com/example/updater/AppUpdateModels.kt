package com.example.updater

import java.io.File
import java.net.URI

object UpdateConfig {
  const val GITHUB_REPOSITORY = "jesus823/gastooooos"
  const val GITHUB_RELEASES_URL = "https://github.com/$GITHUB_REPOSITORY/releases"
  const val GITHUB_LATEST_RELEASE_API_URL =
    "https://api.github.com/repos/$GITHUB_REPOSITORY/releases/latest"
  const val MAX_REDIRECTS = 5
  const val UPDATES_CACHE_SUBDIR = "updates"
}

data class ReleaseInfo(
  val tagName: String,
  val versionName: String,
  val releaseName: String,
  val body: String,
  val apkUrl: String,
  val apkName: String,
  val apkSizeBytes: Long,
  val htmlUrl: String,
)

sealed interface CheckUpdateResult {
  data class UpdateAvailable(val release: ReleaseInfo) : CheckUpdateResult
  data class UpToDate(val currentVersion: String, val latestVersion: String) : CheckUpdateResult
  data class Error(val message: String) : CheckUpdateResult
}

sealed interface AppUpdateUiState {
  data object Idle : AppUpdateUiState
  data object Checking : AppUpdateUiState
  data class UpToDate(val currentVersion: String, val latestVersion: String) : AppUpdateUiState
  data class UpdateAvailable(val release: ReleaseInfo) : AppUpdateUiState
  data class Downloading(
    val release: ReleaseInfo,
    val bytesDownloaded: Long,
    val totalBytes: Long,
  ) : AppUpdateUiState
  data class ReadyToInstall(
    val release: ReleaseInfo,
    val apkFile: File,
    val needsUnknownSourcesPermission: Boolean,
  ) : AppUpdateUiState
  data class Error(val message: String) : AppUpdateUiState
}

object VersionComparator {

  /**
   * Normalizes a tag/version string by trimming whitespace, stripping leading 'v'/'V',
   * and removing build metadata ('+...').
   */
  fun normalize(raw: String): String {
    val trimmed = raw.trim().removePrefix("v").removePrefix("V").trim()
    return trimmed.substringBefore('+').trim()
  }

  /**
   * Compares two versions numerically segment by segment (e.g., "1.2" < "1.10", "6.0" < "6.1").
   * Returns positive if [a] > [b], negative if [a] < [b], or 0 if equal.
   */
  fun compare(a: String, b: String): Int {
    val normA = normalize(a)
    val normB = normalize(b)
    if (normA == normB) return 0

    val coreA = normA.substringBefore('-')
    val coreB = normB.substringBefore('-')
    val preA = normA.substringAfter('-', missingDelimiterValue = "")
    val preB = normB.substringAfter('-', missingDelimiterValue = "")

    val partsA = coreA.split('.').map { it.trim() }
    val partsB = coreB.split('.').map { it.trim() }
    val maxLen = maxOf(partsA.size, partsB.size)

    for (i in 0 until maxLen) {
      val segA = partsA.getOrNull(i).orEmpty().ifEmpty { "0" }
      val segB = partsB.getOrNull(i).orEmpty().ifEmpty { "0" }

      val numA = segA.toLongOrNull()
      val numB = segB.toLongOrNull()
      val cmp =
        if (numA != null && numB != null) {
          numA.compareTo(numB)
        } else {
          compareAlphanumeric(segA, segB)
        }
      if (cmp != 0) return cmp
    }

    // Core numeric parts are equal: a stable release beats a pre-release.
    if (preA.isEmpty() && preB.isNotEmpty()) return 1
    if (preA.isNotEmpty() && preB.isEmpty()) return -1
    return compareAlphanumeric(preA, preB)
  }

  fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
    return compare(remoteVersion, currentVersion) > 0
  }

  private fun compareAlphanumeric(a: String, b: String): Int {
    val tokensA = splitAlphaNum(a)
    val tokensB = splitAlphaNum(b)
    val maxLen = maxOf(tokensA.size, tokensB.size)
    for (i in 0 until maxLen) {
      val ta = tokensA.getOrNull(i) ?: return -1
      val tb = tokensB.getOrNull(i) ?: return 1
      val na = ta.toLongOrNull()
      val nb = tb.toLongOrNull()
      val cmp =
        if (na != null && nb != null) {
          na.compareTo(nb)
        } else {
          ta.compareTo(tb, ignoreCase = true)
        }
      if (cmp != 0) return cmp
    }
    return 0
  }

  private fun splitAlphaNum(input: String): List<String> {
    if (input.isEmpty()) return emptyList()
    val tokens = mutableListOf<String>()
    val current = StringBuilder()
    var lastDigit: Boolean? = null
    for (ch in input) {
      if (ch == '-' || ch == '_' || ch == '.') {
        if (current.isNotEmpty()) {
          tokens.add(current.toString())
          current.clear()
        }
        lastDigit = null
        continue
      }
      val isDigit = ch.isDigit()
      if (lastDigit != null && lastDigit != isDigit && current.isNotEmpty()) {
        tokens.add(current.toString())
        current.clear()
      }
      current.append(ch)
      lastDigit = isDigit
    }
    if (current.isNotEmpty()) tokens.add(current.toString())
    return tokens
  }
}

object ReleaseJsonParser {
  private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

  fun parseLatestRelease(jsonText: String): ReleaseInfo? {
    val root = PureJsonParser.parse(jsonText).asObjectOrNull() ?: return null
    if (root["draft"]?.asBooleanOrNull() == true) return null
    if (root["prerelease"]?.asBooleanOrNull() == true) return null

    val tagName = root["tag_name"]?.asStringOrNull()?.trim().orEmpty()
    if (tagName.isEmpty()) return null

    val versionName = VersionComparator.normalize(tagName)
    if (versionName.isEmpty()) return null

    val releaseName = root["name"]?.asStringOrNull()?.trim().orEmpty().ifEmpty { tagName }
    val body = root["body"]?.asStringOrNull()?.trim().orEmpty()
    val htmlUrl =
      root["html_url"]?.asStringOrNull()?.trim()?.takeIf { isHttpsUrl(it) }
        ?: UpdateConfig.GITHUB_RELEASES_URL

    val assets = root["assets"]?.asArrayOrNull().orEmpty()
    var bestAsset: Triple<String, String, Long>? = null
    for (assetVal in assets) {
      val asset = assetVal.asObjectOrNull() ?: continue
      val name = asset["name"]?.asStringOrNull()?.trim().orEmpty()
      val downloadUrl = asset["browser_download_url"]?.asStringOrNull()?.trim().orEmpty()
      val size = asset["size"]?.asLongOrNull() ?: -1L
      if (!name.endsWith(".apk", ignoreCase = true)) continue
      if (!isHttpsUrl(downloadUrl)) continue
      if (bestAsset == null || name.equals("app-debug.apk", ignoreCase = true)) {
        bestAsset = Triple(name, downloadUrl, size)
      }
    }

    val chosen = bestAsset ?: return null
    return ReleaseInfo(
      tagName = tagName,
      versionName = versionName,
      releaseName = releaseName,
      body = body,
      apkUrl = chosen.second,
      apkName = chosen.first,
      apkSizeBytes = chosen.third,
      htmlUrl = htmlUrl,
    )
  }

  fun isHttpsUrl(rawUrl: String): Boolean {
    return runCatching {
      val uri = URI(rawUrl.trim())
      uri.scheme?.equals("https", ignoreCase = true) == true && !uri.host.isNullOrBlank()
    }.getOrDefault(false)
  }

  fun resolveSafeRedirectUrl(baseUrl: String, location: String): String {
    val cleanLocation = location.trim()
    if (cleanLocation.isEmpty()) {
      throw SecurityException("Redirección sin destino.")
    }
    val resolved = URI(baseUrl).resolve(cleanLocation).toString()
    if (!isHttpsUrl(resolved)) {
      throw SecurityException("Redirección bloqueada: solo se permite HTTPS.")
    }
    return resolved
  }

  fun hasValidZipHeader(file: File): Boolean {
    if (!file.exists() || !file.isFile || file.length() < ZIP_MAGIC.size) return false
    return runCatching {
      val header = ByteArray(ZIP_MAGIC.size)
      file.inputStream().use { input ->
        var readTotal = 0
        while (readTotal < header.size) {
          val n = input.read(header, readTotal, header.size - readTotal)
          if (n <= 0) return@use false
          readTotal += n
        }
        ZIP_MAGIC.contentEquals(header)
      }
    }.getOrDefault(false)
  }

  fun sanitizeApkFileName(versionName: String): String {
    val cleaned = versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_").trim('_', '.')
    val suffix = cleaned.ifEmpty { "latest" }
    return "gastos-leydy-$suffix.apk"
  }
}
