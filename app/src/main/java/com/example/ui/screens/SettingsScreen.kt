package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.R
import com.example.core.model.AppLanguage
import com.example.core.model.AppSection
import com.example.core.model.BackdropStyle
import com.example.core.model.DnsMode
import com.example.core.model.PlayerUserAgentPreset
import com.example.core.model.QualityPreference
import com.example.core.model.StreamFormatPreference
import com.example.core.model.UpdateCheckState
import com.example.core.model.UpdateLogLevel
import com.example.core.model.UpdateStage
import com.example.core.model.UserSettings
import com.example.ui.components.backdropStyleDrawable
import com.example.ui.components.formatBytesPair
import com.example.ui.components.tvFocusRing
import com.example.ui.theme.CyanOptical
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: UserSettings,
    updateState: UpdateCheckState,
    onLanguageChange: (AppLanguage) -> Unit,
    onBackdropChange: (BackdropStyle) -> Unit,
    onQualityChange: (QualityPreference) -> Unit,
    onSaveNetwork: (dnsMode: DnsMode, customDns: String, timeoutSec: Int) -> Unit,
    onSavePlayer: (subSize: Int, preferArabic: Boolean, autoReconnect: Boolean, hwDecode: Boolean) -> Unit,
    onSavePlaybackCompat: (StreamFormatPreference, PlayerUserAgentPreset) -> Unit = { _, _ -> },
    onOpenSubscriptions: () -> Unit,
    onOpenFavorites: () -> Unit,
    onClearCache: () -> Unit,
    onCheckUpdates: () -> Unit,
    onToggleAutoUpdate: (Boolean) -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    onRetryUpdate: () -> Unit = {},
    onSyncRemoteConfig: () -> Unit = {},
    onClearUpdateLogs: () -> Unit = {},
    onOpenPrivateVault: () -> Unit = {}
) {
    var selectedDnsMode by remember(settings.dnsMode) { mutableStateOf(settings.dnsMode) }
    var dnsInput by remember(settings.customDnsHost) { mutableStateOf(settings.customDnsHost) }
    var timeoutSlider by remember(settings.connectionTimeoutSec) { mutableFloatStateOf(settings.connectionTimeoutSec.toFloat()) }
    var subSizeSlider by remember(settings.subtitleSizeSp) { mutableFloatStateOf(settings.subtitleSizeSp.toFloat()) }
    var showUpdateLogs by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = stringResource(R.string.sec_settings),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        // Language (AR / FR / EN with live RTL switching)
        item {
            SettingsCard(title = stringResource(R.string.set_language)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AppLanguage.entries) { lang ->
                        FilterChip(
                            selected = settings.language == lang,
                            onClick = { onLanguageChange(lang) },
                            label = { Text(lang.nativeName) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldPrimary,
                                selectedLabelColor = ObsidianVoid
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("lang_chip_${lang.code}")
                        )
                    }
                }
            }
        }

        // Theme & Cinematic Wallpaper Gallery
        item {
            SettingsCard(title = stringResource(R.string.set_theme)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(BackdropStyle.entries) { style ->
                        val selected = settings.backdropStyle == style
                        val thumbRes = backdropStyleDrawable(style)
                        val previewPainter = if (LocalInspectionMode.current) painterResource(thumbRes) else null
                        val label = when (style) {
                            BackdropStyle.OBSIDIAN_GOLD -> stringResource(R.string.backdrop_royal_sapphire)
                            BackdropStyle.MIDNIGHT_SAPPHIRE -> stringResource(R.string.backdrop_grand_cinema)
                            BackdropStyle.CINEMA_ONYX -> stringResource(R.string.backdrop_emerald_aurora)
                        }
                        Box(
                            modifier = Modifier
                                .width(184.dp)
                                .height(104.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) GoldBright else SilverHairline,
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .tvFocusRing(RoundedCornerShape(16.dp))
                                .clickable { onBackdropChange(style) }
                                .testTag("backdrop_card_${style.name.lowercase()}")
                        ) {
                            AsyncImage(
                                model = thumbRes,
                                contentDescription = label,
                                placeholder = previewPainter,
                                error = previewPainter,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color.Transparent,
                                                RoyalMidnight.copy(alpha = 0.78f)
                                            )
                                        )
                                    )
                            )
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp)
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(GoldPrimary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = RoyalMidnight,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) GoldBright else SilverBright,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        // Playback Quality
        item {
            SettingsCard(title = stringResource(R.string.set_quality)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(QualityPreference.entries) { q ->
                        FilterChip(
                            selected = settings.qualityPreference == q,
                            onClick = { onQualityChange(q) },
                            label = { Text(q.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldPrimary,
                                selectedLabelColor = ObsidianVoid
                            ),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
            }
        }

        // DNS & Network (System DNS default + selectable DoH providers + Custom DoH URL)
        item {
            SettingsCard(title = stringResource(R.string.set_dns)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DnsMode.entries) { mode ->
                        FilterChip(
                            selected = selectedDnsMode == mode,
                            onClick = {
                                selectedDnsMode = mode
                                if (mode != DnsMode.CUSTOM) {
                                    dnsInput = mode.presetValue
                                }
                            },
                            label = { Text(mode.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldPrimary,
                                selectedLabelColor = ObsidianVoid
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("dns_mode_${mode.name.lowercase()}")
                        )
                    }
                }
                if (selectedDnsMode == DnsMode.CUSTOM) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = dnsInput,
                        onValueChange = { dnsInput = it },
                        label = { Text(stringResource(R.string.set_custom_dns)) },
                        placeholder = { Text("https://cloudflare-dns.com/dns-query") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (selectedDnsMode != DnsMode.SYSTEM) {
                    OutlinedButton(
                        onClick = {
                            selectedDnsMode = DnsMode.SYSTEM
                            dnsInput = ""
                            onSaveNetwork(DnsMode.SYSTEM, "", timeoutSlider.toInt())
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("revert_system_dns_button")
                    ) {
                        Text(stringResource(R.string.dns_revert_system), color = GoldPrimary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "${stringResource(R.string.set_timeout)}: ${timeoutSlider.toInt()}s",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White
                )
                Slider(
                    value = timeoutSlider,
                    valueRange = 5f..45f,
                    onValueChange = { timeoutSlider = it },
                    colors = SliderDefaults.colors(thumbColor = GoldPrimary, activeTrackColor = GoldPrimary)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.set_tls_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusConnected,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { onSaveNetwork(selectedDnsMode, dnsInput, timeoutSlider.toInt()) },
                        colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                        modifier = Modifier
                            .height(48.dp)
                            .tvFocusRing(RoundedCornerShape(12.dp))
                            .testTag("save_network_button")
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }

        // Player, Audio & Subtitles
        item {
            SettingsCard(title = stringResource(R.string.set_player)) {
                Text(
                    text = stringResource(R.string.player_format_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = GoldPrimary
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(StreamFormatPreference.entries) { fmt ->
                        FilterChip(
                            selected = settings.streamFormatPreference == fmt,
                            onClick = { onSavePlaybackCompat(fmt, settings.playerUserAgentPreset) },
                            label = { Text(fmt.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldPrimary,
                                selectedLabelColor = ObsidianVoid
                            ),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.player_ua_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = GoldPrimary
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlayerUserAgentPreset.entries) { ua ->
                        FilterChip(
                            selected = settings.playerUserAgentPreset == ua,
                            onClick = { onSavePlaybackCompat(settings.streamFormatPreference, ua) },
                            label = { Text(ua.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldPrimary,
                                selectedLabelColor = ObsidianVoid
                            ),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${stringResource(R.string.set_subtitles)}: ${subSizeSlider.toInt()}sp",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White
                )
                Slider(
                    value = subSizeSlider,
                    valueRange = 12f..30f,
                    onValueChange = { subSizeSlider = it },
                    onValueChangeFinished = {
                        onSavePlayer(
                            subSizeSlider.toInt(),
                            settings.preferArabicAudio,
                            settings.autoReconnectPlayer,
                            settings.hardwareDecoding
                        )
                    },
                    colors = SliderDefaults.colors(thumbColor = GoldPrimary, activeTrackColor = GoldPrimary)
                )
                SettingSwitchRow(
                    label = "Prefer Arabic audio track",
                    checked = settings.preferArabicAudio,
                    onCheckedChange = {
                        onSavePlayer(subSizeSlider.toInt(), it, settings.autoReconnectPlayer, settings.hardwareDecoding)
                    }
                )
                SettingSwitchRow(
                    label = "Auto-reconnect dropped streams (max 3x)",
                    checked = settings.autoReconnectPlayer,
                    onCheckedChange = {
                        onSavePlayer(subSizeSlider.toInt(), settings.preferArabicAudio, it, settings.hardwareDecoding)
                    }
                )
                SettingSwitchRow(
                    label = "Hardware video decoding",
                    checked = settings.hardwareDecoding,
                    onCheckedChange = {
                        onSavePlayer(subSizeSlider.toInt(), settings.preferArabicAudio, settings.autoReconnectPlayer, it)
                    }
                )
            }
        }

        // Quick Links: Subscriptions, Favorites, Cache
        item {
            SettingsCard(title = stringResource(R.string.set_privacy)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Security, null, tint = StatusConnected)
                    Text(
                        text = "Credentials are AES-256-GCM encrypted via Android Keystore. Each subscription uses its own isolated SQLite database.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onOpenSubscriptions, modifier = Modifier.height(48.dp)) {
                        Text(stringResource(R.string.sec_subscriptions), color = Color.White)
                    }
                    OutlinedButton(onClick = onOpenFavorites, modifier = Modifier.height(48.dp)) {
                        Text(stringResource(R.string.sec_favorites), color = Color.White)
                    }
                    OutlinedButton(
                        onClick = onClearCache,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("clear_cache_button")
                    ) {
                        Icon(Icons.Rounded.CleaningServices, null, tint = GoldPrimary)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.set_cache), color = GoldPrimary)
                    }
                }
            }
        }

        // Smart Online Auto Update, Remote Config & About
        item {
            SettingsCard(title = stringResource(R.string.set_about)) {
                Text(
                    text = "NISOU4K · v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.titleMedium,
                    color = GoldPrimary
                )
                Text(
                    text = "applicationId: ${BuildConfig.APPLICATION_ID}",
                    style = MaterialTheme.typography.bodySmall,
                    color = CyanOptical
                )
                Text(
                    text = "Source: rokhoualin-cyber/NISOU-film (main · HTTPS)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SettingSwitchRow(
                    label = stringResource(R.string.update_auto_toggle),
                    checked = settings.autoUpdateEnabled,
                    onCheckedChange = onToggleAutoUpdate
                )
                Text(
                    text = stringResource(R.string.update_installer_honesty_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (updateState.stage == UpdateStage.DOWNLOADING) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${stringResource(R.string.update_banner_downloading, updateState.progressPercent)} · ${formatBytesPair(updateState.downloadedBytes, updateState.totalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = GoldPrimary
                    )
                    LinearProgressIndicator(
                        progress = { (updateState.progressPercent / 100f).coerceIn(0f, 1f) },
                        color = GoldPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Button(
                            onClick = onCheckUpdates,
                            colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                            modifier = Modifier
                                .height(48.dp)
                                .tvFocusRing(RoundedCornerShape(12.dp))
                                .testTag("check_updates_button")
                        ) {
                            Icon(Icons.Rounded.SystemUpdate, null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.set_updates))
                        }
                    }
                    if (updateState.stage == UpdateStage.READY_TO_INSTALL || updateState.stage == UpdateStage.PERMISSION_REQUIRED) {
                        item {
                            Button(
                                onClick = onInstallUpdate,
                                colors = ButtonDefaults.buttonColors(containerColor = StatusConnected, contentColor = ObsidianVoid),
                                modifier = Modifier
                                    .height(48.dp)
                                    .tvFocusRing(RoundedCornerShape(12.dp))
                                    .testTag("settings_install_update_button")
                            ) {
                                Icon(Icons.Rounded.Verified, null)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(
                                        if (updateState.stage == UpdateStage.READY_TO_INSTALL) R.string.update_action_install
                                        else R.string.update_action_allow_install
                                    )
                                )
                            }
                        }
                    }
                    if (updateState.stage == UpdateStage.FAILED && updateState.pendingManifest != null) {
                        item {
                            OutlinedButton(
                                onClick = onRetryUpdate,
                                modifier = Modifier
                                    .height(48.dp)
                                    .tvFocusRing(RoundedCornerShape(12.dp))
                            ) {
                                Icon(Icons.Rounded.Refresh, null, tint = GoldPrimary)
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_retry), color = GoldPrimary)
                            }
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = onSyncRemoteConfig,
                            modifier = Modifier
                                .height(48.dp)
                                .tvFocusRing(RoundedCornerShape(12.dp))
                                .testTag("sync_remote_config_button")
                        ) {
                            Icon(Icons.Rounded.CloudSync, null, tint = CyanOptical)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.update_sync_config), color = Color.White)
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { showUpdateLogs = !showUpdateLogs },
                            modifier = Modifier
                                .height(48.dp)
                                .tvFocusRing(RoundedCornerShape(12.dp))
                                .testTag("toggle_update_logs_button")
                        ) {
                            Icon(Icons.Rounded.History, null, tint = GoldPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.update_logs_title), color = GoldPrimary)
                        }
                    }
                }
                if (updateState.message.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = updateState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (updateState.stage == UpdateStage.FAILED) StatusError else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val cfg = updateState.remoteConfig
                val announcement = cfg.localizedAnnouncement(settings.language)
                if (cfg.sourceVerified) {
                    Text(
                        text = "Remote Config v${cfg.configVersion}${if (announcement.isNotBlank()) " · $announcement" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CyanOptical
                    )
                }
                if (showUpdateLogs) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        color = ObsidianVoid.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.update_logs_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = GoldPrimary
                                )
                                if (updateState.logEntries.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = onClearUpdateLogs,
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Text(stringResource(R.string.action_clear), color = Color.White)
                                    }
                                }
                            }
                            if (updateState.logEntries.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.update_logs_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                val fmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.US) }
                                updateState.logEntries.take(15).forEach { entry ->
                                    val entryColor = when (entry.level) {
                                        UpdateLogLevel.ERROR -> StatusError
                                        UpdateLogLevel.SUCCESS -> StatusConnected
                                        UpdateLogLevel.WARN -> GoldPrimary
                                        UpdateLogLevel.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                    Text(
                                        text = "${fmt.format(Date(entry.timestampMs))} [${entry.category}] ${entry.message}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = entryColor
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Private Cloud Vault & Control Panel (zero embedded credentials)
        item {
            SettingsCard(title = stringResource(R.string.vault_title)) {
                Text(
                    text = stringResource(R.string.vault_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onOpenPrivateVault,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_open_private_vault_button")
                ) {
                    Icon(Icons.Rounded.Security, contentDescription = null, tint = GoldPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.vault_open_button), color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        color = ObsidianSurface.copy(alpha = 0.64f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SilverHairline, RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = GoldPrimary
            )
            content()
        }
    }
}

@Composable
private fun SettingSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianVoid,
                checkedTrackColor = GoldPrimary
            )
        )
    }
}
