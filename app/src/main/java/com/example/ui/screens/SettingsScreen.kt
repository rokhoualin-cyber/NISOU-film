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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.core.model.AppLanguage
import com.example.core.model.AppSection
import com.example.core.model.BackdropStyle
import com.example.core.model.DnsMode
import com.example.core.model.QualityPreference
import com.example.core.model.UpdateCheckState
import com.example.core.model.UserSettings
import com.example.ui.components.tvFocusRing
import com.example.ui.theme.CyanOptical
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.StatusConnected

@Composable
fun SettingsScreen(
    settings: UserSettings,
    updateState: UpdateCheckState,
    onLanguageChange: (AppLanguage) -> Unit,
    onBackdropChange: (BackdropStyle) -> Unit,
    onQualityChange: (QualityPreference) -> Unit,
    onSaveNetwork: (dnsMode: DnsMode, customDns: String, timeoutSec: Int) -> Unit,
    onSavePlayer: (subSize: Int, preferArabic: Boolean, autoReconnect: Boolean, hwDecode: Boolean) -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenFavorites: () -> Unit,
    onClearCache: () -> Unit,
    onCheckUpdates: () -> Unit
) {
    var selectedDnsMode by remember(settings.dnsMode) { mutableStateOf(settings.dnsMode) }
    var dnsInput by remember(settings.customDnsHost) { mutableStateOf(settings.customDnsHost) }
    var timeoutSlider by remember(settings.connectionTimeoutSec) { mutableFloatStateOf(settings.connectionTimeoutSec.toFloat()) }
    var subSizeSlider by remember(settings.subtitleSizeSp) { mutableFloatStateOf(settings.subtitleSizeSp.toFloat()) }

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

        // Theme & Backdrop
        item {
            SettingsCard(title = stringResource(R.string.set_theme)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(BackdropStyle.entries) { style ->
                        FilterChip(
                            selected = settings.backdropStyle == style,
                            onClick = { onBackdropChange(style) },
                            label = { Text(style.label) },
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

        // Safe Optional Update Checker & About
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
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onCheckUpdates,
                    colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("check_updates_button")
                ) {
                    Icon(Icons.Rounded.SystemUpdate, null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.set_updates))
                }
                if (updateState.message.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = updateState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
        color = ObsidianSurface.copy(alpha = 0.88f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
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
