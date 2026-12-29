package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.ui.theme.CyanOptical
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ObsidianSurface

@Composable
fun HelpSupportScreen() {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("help_support_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = stringResource(R.string.sec_help),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        item {
            HelpCard(
                title = "Adding IPTV Subscriptions",
                body = "NISOU4K supports Xtream Codes (Server URL + Username + Password), M3U / M3U8 playlists, Stalker Portal / MAG (Portal URL + MAC), and QR Code Transfer. Every subscription has its own isolated SQLite database and encrypted credentials."
            )
        }
        item {
            HelpCard(
                title = "Fast 3-Step Verification",
                body = "When testing a subscription, NISOU4K verifies (1) server reachability, (2) credentials/handshake token, and (3) a tiny sample of 2–3 live channels. It never downloads thousands of movies or series during initial verification."
            )
        }
        item {
            HelpCard(
                title = "Common Network & HTTP Codes",
                body = "• HTTP 401 — Invalid username, password, or MAC.\n" +
                    "• HTTP 403 — Expired account or blocked IP/region.\n" +
                    "• HTTP 404 — Incorrect server URL or playlist path.\n" +
                    "• HTTP 429 — Rate limited; wait briefly before retrying.\n" +
                    "• HTTP 500 / 503 — Provider server temporarily down.\n" +
                    "• HTTP 884 — Blocked by WAF / Proxy firewall.\n" +
                    "• ECONNRESET / Timeout — Increase timeout in Settings > DNS & Network.\n" +
                    "• DNS Failure — Check hostname spelling or optional DNS setting."
            )
        }
        item {
            HelpCard(
                title = "Android TV & Remote D-Pad Guide",
                body = "• D-Pad Arrows: Move gold focus ring across navigation & content rails.\n" +
                    "• OK / Center: Open item or toggle Play / Pause inside the player.\n" +
                    "• Left / Right in Player: Seek -10s / +10s on movies & series.\n" +
                    "• Back: Return cleanly to the previous section or exit player."
            )
        }
        item {
            HelpCard(
                title = "Security & Build Info",
                body = "Version: ${BuildConfig.VERSION_NAME} (Code ${BuildConfig.VERSION_CODE})\n" +
                    "Package: ${BuildConfig.APPLICATION_ID}\n" +
                    "TLS Policy: Strict certificate validation is always enforced."
            )
        }
    }
}

@Composable
private fun HelpCard(title: String, body: String) {
    Surface(
        color = ObsidianSurface.copy(alpha = 0.88f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = GoldPrimary)
            Text(text = body, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.9f))
        }
    }
}
