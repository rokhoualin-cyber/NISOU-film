package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.model.UpdateCheckState
import com.example.core.model.UpdateStage
import com.example.ui.theme.CyanOptical
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError
import java.util.Locale

/**
 * Lightweight, D-pad/remote-friendly update banner overlay.
 * Hidden completely when already up to date (never shows annoying popups).
 */
@Composable
fun UpdateStatusBanner(
    state: UpdateCheckState,
    onInstall: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onDownload: () -> Unit = onRetry
) {
    AnimatedVisibility(
        visible = state.showBanner && state.stage != UpdateStage.UP_TO_DATE && state.stage != UpdateStage.IDLE,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier
    ) {
        val borderColor = when (state.stage) {
            UpdateStage.FAILED -> StatusError.copy(alpha = 0.7f)
            UpdateStage.READY_TO_INSTALL -> StatusConnected.copy(alpha = 0.75f)
            UpdateStage.PERMISSION_REQUIRED -> GoldPrimary.copy(alpha = 0.8f)
            else -> SilverHairline
        }
        Surface(
            color = RoyalMidnight.copy(alpha = 0.96f),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = 10.dp,
            modifier = Modifier
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .testTag("update_status_banner")
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val (icon, tint) = when (state.stage) {
                        UpdateStage.READY_TO_INSTALL -> Icons.Rounded.Verified to StatusConnected
                        UpdateStage.VERIFYING -> Icons.Rounded.Security to CyanOptical
                        UpdateStage.FAILED -> Icons.Rounded.ErrorOutline to StatusError
                        else -> Icons.Rounded.SystemUpdate to GoldPrimary
                    }
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        val title = when (state.stage) {
                            UpdateStage.UPDATE_AVAILABLE ->
                                stringResource(R.string.update_banner_available, state.latestVersion ?: "")
                            UpdateStage.DOWNLOADING ->
                                stringResource(R.string.update_banner_downloading, state.progressPercent)
                            UpdateStage.VERIFYING ->
                                stringResource(R.string.update_banner_verifying)
                            UpdateStage.READY_TO_INSTALL ->
                                stringResource(R.string.update_banner_ready, state.latestVersion ?: "")
                            UpdateStage.PERMISSION_REQUIRED ->
                                stringResource(R.string.update_banner_permission)
                            UpdateStage.FAILED ->
                                stringResource(R.string.update_banner_failed)
                            else -> stringResource(R.string.set_updates)
                        }
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val detail = when (state.stage) {
                            UpdateStage.DOWNLOADING -> formatBytesPair(state.downloadedBytes, state.totalBytes) +
                                if (state.isResumedDownload) " · Resumed" else ""
                            UpdateStage.FAILED -> state.errorDetail ?: state.message
                            else -> state.message
                        }
                        if (detail.isNotBlank()) {
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .tvFocusRing(RoundedCornerShape(12.dp))
                            .testTag("update_banner_dismiss")
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (state.stage == UpdateStage.DOWNLOADING || state.stage == UpdateStage.VERIFYING) {
                    if (state.stage == UpdateStage.DOWNLOADING && state.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { (state.progressPercent / 100f).coerceIn(0f, 1f) },
                            color = GoldPrimary,
                            trackColor = Color.White.copy(alpha = 0.14f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                    } else {
                        LinearProgressIndicator(
                            color = CyanOptical,
                            trackColor = Color.White.copy(alpha = 0.14f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                    }
                }

                if (state.stage == UpdateStage.UPDATE_AVAILABLE ||
                    state.stage == UpdateStage.READY_TO_INSTALL ||
                    state.stage == UpdateStage.PERMISSION_REQUIRED ||
                    state.stage == UpdateStage.FAILED
                ) {
                    Row(
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        when (state.stage) {
                            UpdateStage.UPDATE_AVAILABLE -> Button(
                                onClick = onDownload,
                                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                                modifier = Modifier
                                    .height(48.dp)
                                    .tvFocusRing(RoundedCornerShape(12.dp))
                                    .testTag("update_banner_download_button")
                            ) {
                                Icon(Icons.Rounded.SystemUpdate, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.update_action_now))
                            }
                            UpdateStage.READY_TO_INSTALL -> Button(
                                onClick = onInstall,
                                colors = ButtonDefaults.buttonColors(containerColor = StatusConnected, contentColor = ObsidianVoid),
                                modifier = Modifier
                                    .height(48.dp)
                                    .tvFocusRing(RoundedCornerShape(12.dp))
                                    .testTag("update_banner_install_button")
                            ) {
                                Icon(Icons.Rounded.Verified, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.update_action_install))
                            }
                            UpdateStage.PERMISSION_REQUIRED -> Button(
                                onClick = onInstall,
                                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                                modifier = Modifier
                                    .height(48.dp)
                                    .tvFocusRing(RoundedCornerShape(12.dp))
                                    .testTag("update_banner_allow_button")
                            ) {
                                Icon(Icons.Rounded.Security, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.update_action_allow_install))
                            }
                            UpdateStage.FAILED -> Button(
                                onClick = onRetry,
                                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                                modifier = Modifier
                                    .height(48.dp)
                                    .tvFocusRing(RoundedCornerShape(12.dp))
                                    .testTag("update_banner_retry_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_retry))
                            }
                        }
                    }
                }
            }
        }
    }
}

fun formatBytesPair(done: Long, total: Long): String {
    val doneMb = done / (1024.0 * 1024.0)
    return if (total > 0L) {
        val totalMb = total / (1024.0 * 1024.0)
        String.format(Locale.US, "%.1f / %.1f MB", doneMb, totalMb)
    } else {
        String.format(Locale.US, "%.1f MB", doneMb)
    }
}
