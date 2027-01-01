package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.core.model.UpdateCheckState
import com.example.core.model.UpdateStage
import com.example.core.update.UpdateEndpoints
import com.example.ui.theme.CyanOptical
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError

/**
 * Elegant, D-pad & touch friendly OTA update dialog displayed over the Home screen ONLY when
 * a newer verified release exists on `rokhoualin-cyber/NISOU-film`.
 *
 * Shows current version, new version, release notes, download progress %, integrity status,
 * failure reason + Retry, and "Update Now" / "Later" buttons.
 */
@Composable
fun UpdateAvailableDialog(
    state: UpdateCheckState,
    onUpdateNow: () -> Unit,
    onInstall: () -> Unit,
    onRetry: () -> Unit,
    onLater: () -> Unit
) {
    if (!state.showUpdateDialog || state.stage == UpdateStage.UP_TO_DATE || state.stage == UpdateStage.IDLE) {
        return
    }

    val context = LocalContext.current
    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(state.stage) {
        if (state.stage == UpdateStage.UPDATE_AVAILABLE ||
            state.stage == UpdateStage.READY_TO_INSTALL ||
            state.stage == UpdateStage.PERMISSION_REQUIRED ||
            state.stage == UpdateStage.FAILED
        ) {
            runCatching { primaryFocus.requestFocus() }
        }
    }

    val isDownloading = state.stage == UpdateStage.DOWNLOADING
    val isVerifying = state.stage == UpdateStage.VERIFYING
    val isReady = state.stage == UpdateStage.READY_TO_INSTALL
    val needsPermission = state.stage == UpdateStage.PERMISSION_REQUIRED
    val isFailed = state.stage == UpdateStage.FAILED

    val accentColor = when {
        isReady -> StatusConnected
        isVerifying -> CyanOptical
        isFailed -> StatusError
        else -> GoldPrimary
    }

    Dialog(
        onDismissRequest = { onLater() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = Color.Transparent,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
            shadowElevation = 24.dp,
            modifier = Modifier
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .widthIn(max = 540.dp)
                .fillMaxWidth()
                .testTag("update_available_dialog")
        ) {
            Column(
                modifier = Modifier
                    .background(
                        Brush.verticalGradient(
                            listOf(RoyalMidnight, RoyalDeep, EmeraldDeep.copy(alpha = 0.92f))
                        )
                    )
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.16f))
                            .border(1.dp, accentColor.copy(alpha = 0.5f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        val icon = when {
                            isReady -> Icons.Rounded.Verified
                            isVerifying -> Icons.Rounded.Security
                            isFailed -> Icons.Rounded.ErrorOutline
                            else -> Icons.Rounded.SystemUpdate
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                isReady -> stringResource(R.string.update_banner_ready, state.latestVersion ?: "")
                                needsPermission -> stringResource(R.string.update_banner_permission)
                                isFailed -> stringResource(R.string.update_banner_failed)
                                isVerifying -> stringResource(R.string.update_banner_verifying)
                                isDownloading -> stringResource(R.string.update_banner_downloading, state.progressPercent)
                                else -> stringResource(R.string.update_dialog_title)
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.update_dialog_source_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverBright.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Current -> New Version comparison card
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(RoyalMidnight.copy(alpha = 0.65f))
                        .border(1.dp, SilverHairline, RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.update_dialog_current_version),
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverBright.copy(alpha = 0.72f)
                        )
                        Text(
                            text = "v${state.currentVersion} (${state.currentVersionCode})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = SilverBright
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = GoldPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = stringResource(R.string.update_dialog_new_version),
                            style = MaterialTheme.typography.labelSmall,
                            color = GoldBright.copy(alpha = 0.85f)
                        )
                        Text(
                            text = "v${state.latestVersion ?: "—"} (${state.latestVersionCode ?: "—"})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = GoldBright
                        )
                    }
                }

                // Release Notes summary
                val notes = state.releaseNotes?.trim().orEmpty()
                if (notes.isNotEmpty() && !isFailed) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.update_dialog_changelog_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = GoldPrimary
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp, max = 160.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(RoyalMidnight.copy(alpha = 0.55f))
                                .border(1.dp, SilverHairline, RoundedCornerShape(14.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(
                                text = notes,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SilverBright.copy(alpha = 0.94f)
                            )
                        }
                    }
                }

                // Live Download / Verification progress
                if (isDownloading || isVerifying) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isDownloading && state.totalBytes > 0L && state.downloadedBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { (state.progressPercent / 100f).coerceIn(0f, 1f) },
                                color = GoldPrimary,
                                trackColor = Color.White.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = formatBytesPair(state.downloadedBytes, state.totalBytes),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SilverBright.copy(alpha = 0.85f)
                                )
                                Text(
                                    text = "${state.progressPercent}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = GoldBright
                                )
                            }
                        } else {
                            LinearProgressIndicator(
                                color = if (isVerifying) CyanOptical else GoldPrimary,
                                trackColor = Color.White.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = SilverBright.copy(alpha = 0.85f)
                            )
                        }
                    }
                }

                // Failure detail box + safe official browser fallback
                if (isFailed) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(StatusError.copy(alpha = 0.14f))
                            .border(1.dp, StatusError.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = state.errorDetail ?: state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                        Text(
                            text = stringResource(R.string.update_dialog_safe_keep_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverBright.copy(alpha = 0.8f)
                        )
                        val browserUrl = state.pendingManifest?.apkUrl
                            ?.takeIf { UpdateEndpoints.isTrustedUrl(it) }
                            ?: UpdateEndpoints.OFFICIAL_RELEASES_WEB_URL
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(browserUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            border = BorderStroke(1.dp, GoldPrimary.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .tvFocusRing(RoundedCornerShape(999.dp))
                                .testTag("update_dialog_open_browser_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = GoldBright,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.update_action_open_browser),
                                color = GoldBright,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Installer honesty note (respects Android system confirmation & signature verification)
                Text(
                    text = stringResource(R.string.update_installer_honesty_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = SilverBright.copy(alpha = 0.65f)
                )

                // Action buttons (TV D-pad & touch friendly >= 48dp height)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onLater,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, SilverHairline),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .tvFocusRing(RoundedCornerShape(999.dp))
                            .testTag("update_dialog_later_button")
                    ) {
                        Text(
                            text = stringResource(R.string.update_action_later),
                            color = SilverBright,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    when {
                        isReady -> Button(
                            onClick = onInstall,
                            colors = ButtonDefaults.buttonColors(containerColor = StatusConnected, contentColor = ObsidianVoid),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .weight(1.35f)
                                .height(50.dp)
                                .focusRequester(primaryFocus)
                                .tvFocusRing(RoundedCornerShape(999.dp))
                                .testTag("update_dialog_install_button")
                        ) {
                            Icon(Icons.Rounded.Verified, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.update_action_install),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        needsPermission -> Button(
                            onClick = onInstall,
                            colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .weight(1.35f)
                                .height(50.dp)
                                .focusRequester(primaryFocus)
                                .tvFocusRing(RoundedCornerShape(999.dp))
                                .testTag("update_dialog_allow_button")
                        ) {
                            Icon(Icons.Rounded.Security, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.update_action_allow_install),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        isFailed -> Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .weight(1.35f)
                                .height(50.dp)
                                .focusRequester(primaryFocus)
                                .tvFocusRing(RoundedCornerShape(999.dp))
                                .testTag("update_dialog_retry_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_retry),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        isDownloading || isVerifying -> Button(
                            onClick = {},
                            enabled = false,
                            colors = ButtonDefaults.buttonColors(
                                disabledContainerColor = GoldPrimary.copy(alpha = 0.25f),
                                disabledContentColor = GoldBright
                            ),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .weight(1.35f)
                                .height(50.dp)
                        ) {
                            Text(
                                text = if (isVerifying) {
                                    stringResource(R.string.update_dialog_verifying_short)
                                } else {
                                    "${state.progressPercent}%"
                                },
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        else -> Button(
                            onClick = onUpdateNow,
                            colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .weight(1.35f)
                                .height(50.dp)
                                .focusRequester(primaryFocus)
                                .tvFocusRing(RoundedCornerShape(999.dp))
                                .testTag("update_dialog_now_button")
                        ) {
                            Icon(Icons.Rounded.Download, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.update_action_now),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
