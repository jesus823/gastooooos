package com.example.ui.webapp

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.ui.theme.ActiveGreen
import com.example.ui.theme.AllClearGreenBg
import com.example.ui.theme.AllClearGreenBorder
import com.example.ui.theme.DiscardActionRed
import com.example.ui.theme.DueDateAccentOrange
import com.example.ui.theme.DueDateCardBg
import com.example.ui.theme.DueDateCardBorder
import com.example.ui.theme.OnSaveActionBlue
import com.example.ui.theme.SaveActionBlue
import com.example.updater.AppUpdateUiState
import com.example.updater.ReleaseInfo
import com.example.updater.UpdateConfig
import java.util.Locale

@Composable
fun AppUpdateCard(
  updateState: AppUpdateUiState,
  onCheckUpdate: () -> Unit,
  onDownloadUpdate: (ReleaseInfo) -> Unit,
  onCancelDownload: () -> Unit,
  onAllowUnknownSources: () -> Unit,
  onInstallUpdate: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var originExpanded by remember { mutableStateOf(false) }

  Card(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.SystemUpdate,
          contentDescription = null,
          tint = SaveActionBlue,
          modifier = Modifier.size(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.updates_card_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = stringResource(
              R.string.updates_current_version,
              BuildConfig.VERSION_NAME,
              BuildConfig.VERSION_CODE,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      when (updateState) {
        is AppUpdateUiState.Idle -> {
          CheckUpdateButton(
            label = stringResource(R.string.updates_check_button),
            onClick = onCheckUpdate,
          )
        }

        is AppUpdateUiState.Checking -> {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            CircularProgressIndicator(
              modifier = Modifier.size(22.dp),
              strokeWidth = 2.5.dp,
            )
            Text(
              text = stringResource(R.string.updates_checking),
              style = MaterialTheme.typography.bodyMedium,
            )
          }
        }

        is AppUpdateUiState.UpToDate -> {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = AllClearGreenBg,
            border = BorderStroke(1.dp, AllClearGreenBorder),
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = ActiveGreen,
                modifier = Modifier.size(20.dp),
              )
              Text(
                text = stringResource(R.string.updates_up_to_date, updateState.currentVersion),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
              )
            }
          }
          CheckUpdateButton(
            label = stringResource(R.string.updates_check_button),
            onClick = onCheckUpdate,
          )
        }

        is AppUpdateUiState.UpdateAvailable -> {
          val release = updateState.release
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
            border = BorderStroke(1.dp, SaveActionBlue.copy(alpha = 0.45f)),
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = stringResource(R.string.updates_available_title, release.tagName),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
              )
              if (release.apkSizeBytes > 0L) {
                Text(
                  text = "Tamaño: ${formatMegabytes(release.apkSizeBytes)}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              if (release.body.isNotBlank()) {
                Text(
                  text = release.body.take(400),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
          Button(
            onClick = { onDownloadUpdate(release) },
            colors =
              ButtonDefaults.buttonColors(
                containerColor = SaveActionBlue,
                contentColor = OnSaveActionBlue,
              ),
            modifier = Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .testTag("download_update_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Download,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.updates_download_button))
          }
        }

        is AppUpdateUiState.Downloading -> {
          val total = updateState.totalBytes
          val downloaded = updateState.bytesDownloaded
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = stringResource(R.string.updates_downloading),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
              )
              if (total > 0L) {
                val pct = ((downloaded * 100L) / total).coerceIn(0L, 100L)
                Text(
                  text = "$pct%",
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.Bold,
                )
              }
            }
            if (total > 0L) {
              val progress = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
              LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(8.dp)
                  .testTag("update_download_progress"),
              )
              Text(
                text = "${formatMegabytes(downloaded)} / ${formatMegabytes(total)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              LinearProgressIndicator(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(8.dp)
                  .testTag("update_download_progress"),
              )
              Text(
                text = formatMegabytes(downloaded),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            OutlinedButton(
              onClick = onCancelDownload,
              colors = ButtonDefaults.outlinedButtonColors(contentColor = DiscardActionRed),
              border = BorderStroke(1.dp, DiscardActionRed),
              modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("cancel_download_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(stringResource(R.string.updates_cancel_button))
            }
          }
        }

        is AppUpdateUiState.ReadyToInstall -> {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = if (updateState.needsUnknownSourcesPermission) DueDateCardBg else AllClearGreenBg,
            border = BorderStroke(
              1.dp,
              if (updateState.needsUnknownSourcesPermission) DueDateCardBorder else AllClearGreenBorder,
            ),
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector =
                    if (updateState.needsUnknownSourcesPermission) {
                      Icons.Rounded.Security
                    } else {
                      Icons.Rounded.CheckCircle
                    },
                  contentDescription = null,
                  tint =
                    if (updateState.needsUnknownSourcesPermission) {
                      DueDateAccentOrange
                    } else {
                      ActiveGreen
                    },
                  modifier = Modifier.size(20.dp),
                )
                Text(
                  text = stringResource(R.string.updates_ready_title, updateState.release.tagName),
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                )
              }
              Text(
                text =
                  if (updateState.needsUnknownSourcesPermission) {
                    stringResource(R.string.updates_unknown_sources_notice)
                  } else {
                    "APK verificado. Se instalará encima de la versión actual sin perder tus datos."
                  },
                style = MaterialTheme.typography.bodySmall,
              )
            }
          }

          if (updateState.needsUnknownSourcesPermission) {
            Button(
              onClick = onAllowUnknownSources,
              colors = ButtonDefaults.buttonColors(containerColor = DueDateAccentOrange),
              modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("allow_unknown_sources_button"),
            ) {
              Text(stringResource(R.string.updates_allow_install_button))
            }
          }

          Button(
            onClick = onInstallUpdate,
            enabled = !updateState.needsUnknownSourcesPermission,
            colors =
              ButtonDefaults.buttonColors(
                containerColor = SaveActionBlue,
                contentColor = OnSaveActionBlue,
              ),
            modifier = Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .testTag("install_update_button"),
          ) {
            Text(stringResource(R.string.updates_install_button))
          }
        }

        is AppUpdateUiState.Error -> {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
          ) {
            Text(
              text = updateState.message,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier.padding(12.dp),
            )
          }
          CheckUpdateButton(
            label = stringResource(R.string.updates_check_button),
            onClick = onCheckUpdate,
          )
        }
      }

      HorizontalDivider()

      Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
        modifier = Modifier
          .fillMaxWidth()
          .defaultMinSize(minHeight = 48.dp)
          .clickable { originExpanded = !originExpanded }
          .testTag("toggle_update_origin_button"),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = stringResource(R.string.updates_origin_toggle),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
          )
          Icon(
            imageVector = if (originExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
          )
        }
      }

      AnimatedVisibility(visible = originExpanded) {
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = UpdateConfig.GITHUB_REPOSITORY,
              style = MaterialTheme.typography.bodySmall,
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = UpdateConfig.GITHUB_RELEASES_URL,
              style = MaterialTheme.typography.bodySmall,
              fontFamily = FontFamily.Monospace,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun CheckUpdateButton(
  label: String,
  onClick: () -> Unit,
) {
  Button(
    onClick = onClick,
    colors =
      ButtonDefaults.buttonColors(
        containerColor = SaveActionBlue,
        contentColor = OnSaveActionBlue,
      ),
    modifier = Modifier
      .fillMaxWidth()
      .minimumInteractiveComponentSize()
      .testTag("check_update_button"),
  ) {
    Text(text = label)
  }
}

private fun formatMegabytes(bytes: Long): String {
  if (bytes <= 0L) return "0.0 MB"
  val mb = bytes.toDouble() / (1024.0 * 1024.0)
  return String.format(Locale.US, "%.1f MB", mb)
}
