package com.example.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.model.AppLanguage
import com.example.core.model.BackdropStyle
import com.example.core.model.DnsMode
import com.example.core.model.PlayerUserAgentPreset
import com.example.core.model.QualityPreference
import com.example.core.model.StreamFormatPreference
import com.example.core.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale

private val Context.nisouDataStore: DataStore<Preferences> by preferencesDataStore(name = "nisou4k_settings")

class SettingsStore(private val context: Context) {
    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val BACKDROP = stringPreferencesKey("backdrop_style")
        val QUALITY = stringPreferencesKey("quality_preference")
        val DNS_MODE = stringPreferencesKey("dns_mode")
        val CUSTOM_DNS = stringPreferencesKey("custom_dns")
        val TIMEOUT_SEC = intPreferencesKey("timeout_sec")
        val SUBTITLE_SIZE = intPreferencesKey("subtitle_size_sp")
        val PREFER_ARABIC = booleanPreferencesKey("prefer_arabic_audio")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect_player")
        val HARDWARE_DECODE = booleanPreferencesKey("hardware_decoding")
        val STREAM_FORMAT = stringPreferencesKey("stream_format_pref")
        val PLAYER_UA = stringPreferencesKey("player_ua_preset")
        val AUTO_UPDATE = booleanPreferencesKey("auto_update_enabled")
    }

    val settingsFlow: Flow<UserSettings> = context.nisouDataStore.data.map { prefs ->
        val rawCustomDns = prefs[Keys.CUSTOM_DNS].orEmpty()
        val savedDnsMode = prefs[Keys.DNS_MODE]
        val dnsMode = if (savedDnsMode != null) {
            DnsMode.fromName(savedDnsMode)
        } else {
            DnsMode.inferFromHost(rawCustomDns)
        }
        val savedLang = prefs[Keys.LANGUAGE]
        val defaultLangCode = when (Locale.getDefault().language.lowercase()) {
            "fr" -> AppLanguage.FRENCH.code
            "en" -> AppLanguage.ENGLISH.code
            else -> AppLanguage.ARABIC.code
        }
        UserSettings(
            language = AppLanguage.fromCode(savedLang ?: defaultLangCode),
            backdropStyle = BackdropStyle.fromName(prefs[Keys.BACKDROP]),
            qualityPreference = QualityPreference.fromName(prefs[Keys.QUALITY]),
            dnsMode = dnsMode,
            customDnsHost = rawCustomDns,
            connectionTimeoutSec = (prefs[Keys.TIMEOUT_SEC] ?: 12).coerceIn(5, 45),
            subtitleSizeSp = (prefs[Keys.SUBTITLE_SIZE] ?: 18).coerceIn(12, 30),
            preferArabicAudio = prefs[Keys.PREFER_ARABIC] ?: true,
            autoReconnectPlayer = prefs[Keys.AUTO_RECONNECT] ?: true,
            hardwareDecoding = prefs[Keys.HARDWARE_DECODE] ?: true,
            streamFormatPreference = StreamFormatPreference.fromName(prefs[Keys.STREAM_FORMAT]),
            playerUserAgentPreset = PlayerUserAgentPreset.fromName(prefs[Keys.PLAYER_UA]),
            autoUpdateEnabled = prefs[Keys.AUTO_UPDATE] ?: true
        )
    }

    suspend fun updateLanguage(language: AppLanguage) {
        context.nisouDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun updateBackdrop(style: BackdropStyle) {
        context.nisouDataStore.edit { it[Keys.BACKDROP] = style.name }
    }

    suspend fun updateQuality(quality: QualityPreference) {
        context.nisouDataStore.edit { it[Keys.QUALITY] = quality.name }
    }

    suspend fun updateNetwork(dnsMode: DnsMode, customDns: String, timeoutSec: Int) {
        context.nisouDataStore.edit {
            it[Keys.DNS_MODE] = dnsMode.name
            it[Keys.CUSTOM_DNS] = when (dnsMode) {
                DnsMode.SYSTEM -> ""
                DnsMode.CLOUDFLARE, DnsMode.GOOGLE, DnsMode.QUAD9 -> dnsMode.presetValue
                DnsMode.CUSTOM -> customDns.trim()
            }
            it[Keys.TIMEOUT_SEC] = timeoutSec.coerceIn(5, 45)
        }
    }

    suspend fun updatePlayerPrefs(
        subtitleSizeSp: Int,
        preferArabicAudio: Boolean,
        autoReconnect: Boolean,
        hardwareDecoding: Boolean
    ) {
        context.nisouDataStore.edit {
            it[Keys.SUBTITLE_SIZE] = subtitleSizeSp.coerceIn(12, 30)
            it[Keys.PREFER_ARABIC] = preferArabicAudio
            it[Keys.AUTO_RECONNECT] = autoReconnect
            it[Keys.HARDWARE_DECODE] = hardwareDecoding
        }
    }

    suspend fun updatePlaybackCompat(
        streamFormat: StreamFormatPreference,
        userAgentPreset: PlayerUserAgentPreset
    ) {
        context.nisouDataStore.edit {
            it[Keys.STREAM_FORMAT] = streamFormat.name
            it[Keys.PLAYER_UA] = userAgentPreset.name
        }
    }

    suspend fun updateAutoUpdateEnabled(enabled: Boolean) {
        context.nisouDataStore.edit {
            it[Keys.AUTO_UPDATE] = enabled
        }
    }
}
