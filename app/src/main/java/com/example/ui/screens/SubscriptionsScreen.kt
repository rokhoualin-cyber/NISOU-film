package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Stream
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.model.DnsCheckStatus
import com.example.core.model.DnsDiagnosticResult
import com.example.core.model.ProtocolType
import com.example.core.model.SubscriptionStatus
import com.example.core.model.SubscriptionSummary
import com.example.core.model.VerificationStepResult
import com.example.core.network.NisouHttpClient
import com.example.core.data.SubscriptionRepository
import com.example.core.model.BuiltInSubscription
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.QrExportDialog
import com.example.ui.components.QrPairingDialog
import com.example.ui.components.StatusPill
import com.example.ui.components.tvFocusRing
import com.example.ui.theme.EmeraldAbyss
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalHighlight
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ProtocolCardSpec(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val protocol: ProtocolType?,
    val isQr: Boolean = false
)

@Composable
fun SubscriptionsScreen(
    subscriptions: List<SubscriptionSummary>,
    initialTvPairingJson: String? = null,
    onPairingLinkConsumed: () -> Unit = {},
    isVerifying: Boolean,
    lastVerification: VerificationStepResult?,
    dnsDiagnosticsBySub: Map<Long, Pair<DnsDiagnosticResult, DnsDiagnosticResult?>> = emptyMap(),
    testingDnsSubId: Long? = null,
    onSaveAndVerify: (
        id: Long,
        name: String,
        type: ProtocolType,
        url: String,
        user: String,
        pass: String,
        mac: String,
        makeActive: Boolean
    ) -> Unit,
    onVerify: (Long) -> Unit,
    onTestDns: (Long) -> Unit = {},
    onActivate: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    isMerging: Boolean = false,
    onMergeAll: () -> Unit = {}
) {
    var editingSub by remember { mutableStateOf<SubscriptionSummary?>(null) }
    var presetProtocol by remember { mutableStateOf(ProtocolType.XTREAM) }
    var showAddDialog by remember { mutableStateOf(false) }
    var deleteConfirmSub by remember { mutableStateOf<SubscriptionSummary?>(null) }
    var exportQrSub by remember { mutableStateOf<SubscriptionSummary?>(null) }
    var showImportQr by remember { mutableStateOf(false) }
    var pairingJsonForDialog by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialTvPairingJson) {
        if (initialTvPairingJson != null) {
            pairingJsonForDialog = initialTvPairingJson
            showImportQr = true
            onPairingLinkConsumed()
        }
    }

    val qrTileSubtitle = stringResource(R.string.qr_pair_tile_subtitle)
    val protocolTiles = remember(qrTileSubtitle) {
        listOf(
            ProtocolCardSpec("Xtream Codes", "Server + User + Pass", Icons.Rounded.Dns, GoldPrimary, ProtocolType.XTREAM),
            ProtocolCardSpec("M3U", "URL or Local File", Icons.AutoMirrored.Rounded.PlaylistPlay, EmeraldGlow, ProtocolType.M3U),
            ProtocolCardSpec("M3U8", "HLS URL or File", Icons.Rounded.Stream, RoyalHighlight, ProtocolType.M3U8),
            ProtocolCardSpec("Stalker / MAG", "Portal + MAC Auth", Icons.Rounded.Router, SilverBright, ProtocolType.STALKER),
            ProtocolCardSpec("QR Transfer", qrTileSubtitle, Icons.Rounded.QrCodeScanner, GoldBright, null, isQr = true)
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("subscriptions_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.sec_subscriptions),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                    color = SilverBright
                )
                Text(
                    text = "HTTP & HTTPS Supported · Strict TLS on HTTPS · Isolated SQLite per Subscription",
                    style = MaterialTheme.typography.bodySmall,
                    color = EmeraldBright
                )
            }
        }

        // 5 DISTINCT PROTOCOL LAUNCH TILES
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(protocolTiles) { tile ->
                    Column(
                        modifier = Modifier
                            .width(158.dp)
                            .height(126.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(RoyalSurface.copy(alpha = 0.68f), EmeraldDeep.copy(alpha = 0.62f))
                                )
                            )
                            .tvFocusRing(RoundedCornerShape(22.dp), unfocusedBorder = tile.accent.copy(alpha = 0.45f))
                            .clickable {
                                if (tile.isQr) {
                                    showImportQr = true
                                } else {
                                    editingSub = null
                                    presetProtocol = tile.protocol ?: ProtocolType.XTREAM
                                    showAddDialog = true
                                }
                            }
                            .padding(14.dp)
                            .testTag(
                                if (tile.isQr) "import_qr_button"
                                else "add_proto_${tile.protocol?.name?.lowercase()}"
                            ),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(tile.accent.copy(alpha = 0.16f))
                                .border(1.dp, tile.accent.copy(alpha = 0.65f), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(tile.icon, null, tint = tile.accent, modifier = Modifier.size(24.dp))
                        }
                        Column {
                            Text(
                                text = tile.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = SilverBright,
                                maxLines = 1
                            )
                            Text(
                                text = tile.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Live 4-Step Verification Diagnostic Timeline (DNS -> Auth -> Live -> Full Catalog)
        if (subscriptions.isNotEmpty() && (isVerifying || lastVerification != null)) {
            item {
                val res = lastVerification
                Surface(
                    color = RoyalSurface.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (res?.error == null && !isVerifying) EmeraldGlow.copy(alpha = 0.6f) else SilverHairline,
                            RoundedCornerShape(22.dp)
                        )
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val isWarningErr = res != null && com.example.core.network.IptvErrorMapper.isWarningCode(res.error?.code)
                        val bannerTint = when {
                            isVerifying -> GoldPrimary
                            res?.error == null -> StatusConnected
                            isWarningErr -> StatusWarning
                            else -> StatusError
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (isVerifying) {
                                CircularProgressIndicator(color = GoldPrimary, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text("DNS & Subscription Verification…", color = GoldBright, style = MaterialTheme.typography.titleSmall)
                            } else if (res != null) {
                                Icon(Icons.Rounded.VerifiedUser, null, tint = bannerTint)
                                val category = com.example.core.network.IptvErrorMapper.diagnosticCategory(res.error?.code, res.failedStage)
                                val stageSuffix = res.failedStage?.takeIf { res.error != null }?.let { " · $it" }.orEmpty()
                                val attemptsSuffix = if (res.attemptsUsed > 1) " (${res.attemptsUsed} tries)" else ""
                                val headerCode = if (res.error != null && category != res.error.code) {
                                    "$category (${res.error.code})"
                                } else {
                                    res.error?.code.orEmpty()
                                }
                                Text(
                                    text = if (res.error == null) "Connection Verified$attemptsSuffix" else "$headerCode$stageSuffix$attemptsSuffix",
                                    color = bannerTint,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            StepDot("1. DNS", res?.dnsResult?.isReachableByDns == true)
                            StepDot("2. HTTP", res?.httpReachable == true)
                            StepDot("3. Auth", res?.authValid == true)
                            StepDot("4. Live", (res?.sampleStreamsVerified ?: 0) > 0)
                            StepDot("5. Sync", res?.syncedLiveCount != null || res?.syncedMovieCount != null || res?.syncedSeriesCount != null)
                        }
                        res?.dnsResult?.let { dns ->
                            DnsDiagnosticBox(
                                primary = dns,
                                alternate = res.alternateDnsResult,
                                connectionFailedDespiteDns = dns.isReachableByDns && res.error != null
                            )
                        }
                        if (res?.usesPlainHttp == true) {
                            HttpWarningPill()
                        }
                        if (res != null) {
                            Text(
                                text = if (res.error == null) res.summaryMessage else "${res.error.title}\n${res.error.suggestion}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SilverBright.copy(alpha = 0.92f)
                            )
                        }
                    }
                }
            }
        }

        if (subscriptions.isEmpty()) {
            item {
                EmptyStatePanel(
                    title = stringResource(R.string.empty_no_subscription_title),
                    description = stringResource(R.string.empty_no_subscription_desc),
                    actionLabel = stringResource(R.string.action_add_subscription),
                    onAction = {
                        editingSub = null
                        presetProtocol = ProtocolType.XTREAM
                        showAddDialog = true
                    },
                    artworkRes = R.drawable.img_royal_hero
                )
            }
        } else {
            val sourceSubs = subscriptions.filterNot { SubscriptionRepository.isMerged(it) }
            if (sourceSubs.size >= 2) {
                item(key = "merge_all_card") {
                    val totalLive = sourceSubs.sumOf { it.liveCount }
                    val totalMovies = sourceSubs.sumOf { it.movieCount }
                    val totalSeries = sourceSubs.sumOf { it.seriesCount }
                    val hasMergedAlready = subscriptions.any { SubscriptionRepository.isMerged(it) }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(RoyalSurface.copy(alpha = 0.72f), EmeraldDeep.copy(alpha = 0.68f))
                                )
                            )
                            .border(1.dp, GoldPrimary.copy(alpha = 0.65f), RoundedCornerShape(22.dp))
                            .padding(18.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(GoldPrimary.copy(alpha = 0.16f))
                                        .border(1.dp, GoldPrimary.copy(alpha = 0.7f), RoundedCornerShape(14.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.MergeType, contentDescription = null, tint = GoldPrimary, modifier = Modifier.size(26.dp))
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = stringResource(R.string.sub_merge_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = SilverBright
                                    )
                                    Text(
                                        text = stringResource(R.string.sub_merge_desc, sourceSubs.size),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = EmeraldBright
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CounterChip("LIVE", totalLive, EmeraldGlow, Modifier.weight(1f))
                                CounterChip("MOVIES", totalMovies, GoldPrimary, Modifier.weight(1f))
                                CounterChip("SERIES", totalSeries, RoyalHighlight, Modifier.weight(1f))
                            }
                            Button(
                                onClick = onMergeAll,
                                enabled = !isMerging,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = GoldPrimary,
                                    contentColor = RoyalMidnight
                                ),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("merge_all_subscriptions_button")
                            ) {
                                if (isMerging) {
                                    CircularProgressIndicator(color = RoyalMidnight, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.sub_merge_progress), fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(Icons.Rounded.MergeType, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(
                                            if (hasMergedAlready) R.string.sub_merge_refresh_button
                                            else R.string.sub_merge_button
                                        ),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
            items(subscriptions, key = { it.id }) { sub ->
                val isBuiltIn = BuiltInSubscription.isBuiltIn(sub)
                val isMerged = SubscriptionRepository.isMerged(sub)
                SubscriptionCommandCard(
                    sub = sub,
                    isBuiltIn = isBuiltIn,
                    isMerged = isMerged,
                    dnsDiagnostics = dnsDiagnosticsBySub[sub.id],
                    isTestingDns = testingDnsSubId == sub.id,
                    onActivate = { onActivate(sub.id) },
                    onTestDns = { onTestDns(sub.id) },
                    onVerify = { onVerify(sub.id) },
                    onEdit = {
                        editingSub = sub
                        presetProtocol = sub.type
                        showAddDialog = true
                    },
                    onExportQr = { exportQrSub = sub },
                    onDelete = { deleteConfirmSub = sub }
                )
            }
        }
    }

    if (showAddDialog) {
        SubscriptionEditorDialog(
            existing = editingSub,
            initialProtocol = presetProtocol,
            hasExistingSubscriptions = subscriptions.isNotEmpty(),
            onDismiss = { showAddDialog = false },
            onSubmit = { name, type, url, user, pass, mac, makeActive ->
                showAddDialog = false
                onSaveAndVerify(editingSub?.id ?: 0L, name, type, url, user, pass, mac, makeActive)
            }
        )
    }

    if (showImportQr) {
        QrPairingDialog(
            initialTvPairingJson = pairingJsonForDialog,
            onImported = { payload ->
                showImportQr = false
                onSaveAndVerify(
                    0L,
                    payload.name,
                    payload.type,
                    payload.serverUrl,
                    payload.username,
                    payload.password,
                    payload.macAddress,
                    subscriptions.isEmpty()
                )
            },
            onOpenManualEntry = {
                editingSub = null
                presetProtocol = ProtocolType.XTREAM
                showAddDialog = true
            },
            onDismiss = { showImportQr = false }
        )
    }

    exportQrSub?.let { sub ->
        QrExportDialog(subscription = sub, onDismiss = { exportQrSub = null })
    }

    deleteConfirmSub?.let { sub ->
        AlertDialog(
            onDismissRequest = { deleteConfirmSub = null },
            containerColor = RoyalDeep,
            title = { Text(stringResource(R.string.sub_delete_confirm_title), color = SilverBright) },
            text = {
                Text("${sub.name}\n\n${stringResource(R.string.sub_delete_confirm_desc)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDelete(sub.id)
                        deleteConfirmSub = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusError, contentColor = RoyalMidnight)
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmSub = null }) {
                    Text(stringResource(R.string.action_cancel), color = SilverBright)
                }
            }
        )
    }
}

@Composable
private fun HttpWarningPill() {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(StatusWarning.copy(alpha = 0.14f))
            .border(1.dp, StatusWarning.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(Icons.Rounded.LockOpen, null, tint = StatusWarning, modifier = Modifier.size(16.dp))
        Text(
            text = "Unencrypted HTTP connection — supported, but HTTPS is recommended if your provider offers it.",
            style = MaterialTheme.typography.labelSmall,
            color = StatusWarning
        )
    }
}

@Composable
private fun StepDot(label: String, passed: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(if (passed) EmeraldGlow else SilverHairline)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (passed) EmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DnsDiagnosticBox(
    primary: DnsDiagnosticResult,
    alternate: DnsDiagnosticResult? = null,
    connectionFailedDespiteDns: Boolean = false
) {
    val (statusText, statusColor) = when {
        connectionFailedDespiteDns && (primary.status == DnsCheckStatus.RESOLVED || primary.status == DnsCheckStatus.IP_LITERAL) ->
            stringResource(R.string.dns_ok_conn_failed_badge) to StatusWarning
        primary.status == DnsCheckStatus.RESOLVED -> stringResource(R.string.dns_resolved) to StatusConnected
        primary.status == DnsCheckStatus.IP_LITERAL -> stringResource(R.string.dns_resolved) to StatusConnected
        primary.status == DnsCheckStatus.LOCAL_FILE -> "Local File" to StatusConnected
        primary.status == DnsCheckStatus.TIMEOUT -> stringResource(R.string.dns_timeout) to StatusWarning
        primary.status == DnsCheckStatus.UNRESOLVED || primary.status == DnsCheckStatus.INVALID_HOST -> stringResource(R.string.dns_unresolved) to StatusError
        else -> stringResource(R.string.sub_status_idle) to SilverBright
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(RoyalMidnight.copy(alpha = 0.72f))
            .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "DNS · ${primary.resolverLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = SilverBright.copy(alpha = 0.85f)
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = statusColor
            )
        }
        if (primary.ipv4Addresses.isNotEmpty() || primary.ipv6Addresses.isNotEmpty()) {
            val ipSummary = buildList {
                if (primary.ipv4Addresses.isNotEmpty()) add("IPv4: ${primary.ipv4Addresses.take(2).joinToString(", ")}")
                if (primary.ipv6Addresses.isNotEmpty()) add("IPv6: ${primary.ipv6Addresses.take(1).joinToString(", ")}")
            }.joinToString(" · ")
            Text(
                text = "$ipSummary (${primary.latencyMs}ms)",
                style = MaterialTheme.typography.labelSmall,
                color = EmeraldBright
            )
        } else if (primary.detail.isNotBlank()) {
            Text(
                text = primary.detail,
                style = MaterialTheme.typography.bodySmall,
                color = SilverBright.copy(alpha = 0.85f)
            )
        }
        if (connectionFailedDespiteDns) {
            Text(
                text = stringResource(R.string.dns_ok_not_connected),
                style = MaterialTheme.typography.labelSmall,
                color = StatusWarning
            )
        }
        alternate?.let { alt ->
            val altColor = if (alt.isReachableByDns) StatusConnected else StatusWarning
            val altStatus = when (alt.status) {
                DnsCheckStatus.RESOLVED -> stringResource(R.string.dns_resolved)
                DnsCheckStatus.TIMEOUT -> stringResource(R.string.dns_timeout)
                else -> stringResource(R.string.dns_unresolved)
            }
            Text(
                text = "Alt ${alt.resolverLabel}: $altStatus" +
                    if (alt.ipv4Addresses.isNotEmpty()) " (${alt.ipv4Addresses.first()})" else "",
                style = MaterialTheme.typography.labelSmall,
                color = altColor
            )
        }
    }
}

@Composable
private fun SubscriptionCommandCard(
    sub: SubscriptionSummary,
    isBuiltIn: Boolean = false,
    isMerged: Boolean = false,
    dnsDiagnostics: Pair<DnsDiagnosticResult, DnsDiagnosticResult?>?,
    isTestingDns: Boolean,
    onActivate: () -> Unit,
    onTestDns: () -> Unit,
    onVerify: () -> Unit,
    onEdit: () -> Unit,
    onExportQr: () -> Unit,
    onDelete: () -> Unit
) {
    val errorCategory = remember(sub.lastErrorCode) {
        com.example.core.network.IptvErrorMapper.diagnosticCategory(sub.lastErrorCode)
    }
    val isDnsError = errorCategory == "DNS_ERROR"
    val isTimeoutError = sub.lastErrorCode == "CONNECT_TIMEOUT" ||
        sub.lastErrorCode == "SOCKET_TIMEOUT" ||
        sub.lastErrorCode == "TIMEOUT"
    val isAuthError = errorCategory == "AUTH_ERROR"
    val isRateLimitError = sub.lastErrorCode == "HTTP_512" || sub.lastErrorCode == "HTTP_429"
    val isGatewayError = sub.lastErrorCode == "HTTP_502" ||
        sub.lastErrorCode == "HTTP_503" ||
        sub.lastErrorCode == "HTTP_504" ||
        sub.lastErrorCode?.startsWith("HTTP_52") == true
    val isWarningError = com.example.core.network.IptvErrorMapper.isWarningCode(sub.lastErrorCode)
    val hasAnyLoadedCatalog = (sub.liveCount + sub.movieCount + sub.seriesCount) > 0
    val hideZeroCounters = !hasAnyLoadedCatalog && sub.status != SubscriptionStatus.CONNECTED

    val (dotColor, statusText) = when (sub.status) {
        SubscriptionStatus.CONNECTED -> StatusConnected to stringResource(R.string.sub_status_connected)
        SubscriptionStatus.ERROR -> when {
            isDnsError -> StatusError to stringResource(R.string.sub_status_dns_error)
            isAuthError -> StatusError to stringResource(R.string.sub_status_auth_error)
            isRateLimitError -> StatusWarning to stringResource(R.string.sub_status_rate_limited)
            isGatewayError -> StatusWarning to stringResource(R.string.sub_status_gateway_error)
            isTimeoutError -> StatusWarning to stringResource(R.string.sub_status_timeout)
            else -> StatusError to stringResource(R.string.sub_status_error)
        }
        SubscriptionStatus.TESTING -> StatusWarning to stringResource(R.string.sub_status_testing)
        SubscriptionStatus.IDLE -> StatusWarning to stringResource(R.string.sub_status_idle)
    }
    val protoIcon = if (isMerged) Icons.Rounded.MergeType else when (sub.type) {
        ProtocolType.XTREAM -> Icons.Rounded.Dns
        ProtocolType.M3U -> Icons.AutoMirrored.Rounded.PlaylistPlay
        ProtocolType.M3U8 -> Icons.Rounded.Stream
        ProtocolType.STALKER -> Icons.Rounded.Router
    }
    val updatedLabel = remember(sub.lastUpdatedEpochMs) {
        if (sub.lastUpdatedEpochMs <= 0L) "Never"
        else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(sub.lastUpdatedEpochMs))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        if (sub.isActive && sub.status == SubscriptionStatus.CONNECTED) RoyalSurface.copy(alpha = 0.76f) else RoyalDeep.copy(alpha = 0.68f),
                        if (sub.isActive && sub.status == SubscriptionStatus.CONNECTED) EmeraldDeep.copy(alpha = 0.72f) else EmeraldAbyss.copy(alpha = 0.66f)
                    )
                )
            )
            .tvFocusRing(
                RoundedCornerShape(22.dp),
                focusedScale = 1.015f,
                unfocusedBorder = when {
                    sub.status == SubscriptionStatus.ERROR -> StatusError.copy(alpha = 0.5f)
                    sub.isActive && sub.status == SubscriptionStatus.CONNECTED -> GoldPrimary.copy(alpha = 0.65f)
                    else -> SilverHairline
                }
            )
            .padding(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(RoyalMidnight.copy(alpha = 0.8f))
                        .border(1.dp, GoldPrimary.copy(alpha = 0.55f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(protoIcon, null, tint = GoldPrimary, modifier = Modifier.size(24.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = when {
                                isMerged -> stringResource(R.string.sub_merged_title)
                                isBuiltIn -> BuiltInSubscription.subscriptionCardTitle(sub)
                                else -> sub.name
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = SilverBright,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isMerged) {
                            Text(
                                text = stringResource(R.string.sub_merged_badge),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = RoyalMidnight,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(GoldBright)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        } else if (isBuiltIn) {
                            Text(
                                text = stringResource(R.string.qr_pair_builtin_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldBright,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(EmeraldDeep.copy(alpha = 0.8f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                        // NEVER show "Active" / "Actif" when connection status is ERROR / DNS_ERROR!
                        if (sub.isActive && sub.status == SubscriptionStatus.CONNECTED) {
                            Text(
                                text = stringResource(R.string.sub_active),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = RoyalMidnight,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(GoldPrimary)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        } else if (sub.isActive) {
                            Text(
                                text = stringResource(R.string.sub_default_slot),
                                style = MaterialTheme.typography.labelSmall,
                                color = SilverBright.copy(alpha = 0.8f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SilverHairline.copy(alpha = 0.5f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = when {
                            isMerged -> sub.redactedHost
                            isBuiltIn -> "${sub.type.label} · ••••••••"
                            else -> "${sub.type.label} · ${sub.redactedHost}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldBright,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusPill(label = statusText, dotColor = dotColor)
            }

            if (sub.usesPlainHttp) {
                HttpWarningPill()
            }

            // Never show 0 LIVE / 0 MOVIES / 0 SERIES as if loading succeeded when connection failed!
            val counterHint = when {
                hideZeroCounters -> stringResource(R.string.sub_not_loaded)
                sub.status == SubscriptionStatus.ERROR && hasAnyLoadedCatalog -> stringResource(R.string.sub_cached_label)
                else -> null
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CounterChip("LIVE", if (hideZeroCounters) null else sub.liveCount, EmeraldGlow, Modifier.weight(1f))
                CounterChip("MOVIES", if (hideZeroCounters) null else sub.movieCount, GoldPrimary, Modifier.weight(1f))
                CounterChip("SERIES", if (hideZeroCounters) null else sub.seriesCount, RoyalHighlight, Modifier.weight(1f))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Updated: $updatedLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                counterHint?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (sub.status == SubscriptionStatus.ERROR) StatusWarning else SilverBright.copy(alpha = 0.7f)
                    )
                }
            }

            dnsDiagnostics?.let { (primary, alt) ->
                DnsDiagnosticBox(
                    primary = primary,
                    alternate = alt,
                    connectionFailedDespiteDns = primary.isReachableByDns && sub.status == SubscriptionStatus.ERROR
                )
            }

            if (!sub.lastErrorMessage.isNullOrBlank()) {
                val errAccent = if (isWarningError) StatusWarning else StatusError
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(errAccent.copy(alpha = 0.14f))
                        .border(1.dp, errAccent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val errLabel = if (errorCategory != sub.lastErrorCode && !sub.lastErrorCode.isNullOrBlank()) {
                        "$errorCategory (${sub.lastErrorCode})"
                    } else {
                        sub.lastErrorCode.orEmpty()
                    }
                    Text(
                        text = "$errLabel: ${sub.lastErrorMessage}",
                        style = MaterialTheme.typography.labelMedium,
                        color = errAccent,
                        fontWeight = FontWeight.Bold
                    )
                    sub.lastErrorSuggestion?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = SilverBright.copy(alpha = 0.9f))
                    }
                }
            }

            // Primary actions row: Test DNS (hidden on merged) + Reconnect / Re-merge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isMerged) {
                    OutlinedButton(
                        onClick = onTestDns,
                        enabled = !isTestingDns,
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("test_dns_button_${sub.id}")
                    ) {
                        if (isTestingDns) {
                            CircularProgressIndicator(color = GoldPrimary, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Dns, null, tint = EmeraldBright, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.action_test_dns),
                                color = EmeraldBright,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Button(
                    onClick = onVerify,
                    colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = RoyalMidnight),
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("reconnect_button_${sub.id}")
                ) {
                    Text(
                        text = stringResource(
                            if (isMerged) R.string.sub_merge_refresh_button
                            else R.string.action_reconnect
                        ),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Secondary row: Select slot + QR / Edit / Delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!sub.isActive) {
                    TextButton(onClick = onActivate, modifier = Modifier.height(48.dp)) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = GoldPrimary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_activate), color = GoldBright)
                    }
                } else {
                    Spacer(Modifier.width(8.dp))
                }
                Row {
                    if (!isBuiltIn && !isMerged) {
                        IconButton(onClick = onExportQr) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = stringResource(R.string.action_export_qr), tint = SilverBright)
                        }
                        IconButton(onClick = onEdit) {
                            Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.action_edit), tint = SilverBright)
                        }
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.action_delete), tint = StatusError)
                    }
                }
            }
        }
    }
}

@Composable
private fun CounterChip(label: String, value: Int?, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(RoyalMidnight.copy(alpha = 0.65f))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(vertical = 8.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value?.toString() ?: "—",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (value != null) SilverBright else SilverBright.copy(alpha = 0.45f)
        )
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = accent)
    }
}

@Composable
private fun SubscriptionEditorDialog(
    existing: SubscriptionSummary?,
    initialProtocol: ProtocolType,
    hasExistingSubscriptions: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String, ProtocolType, String, String, String, String, Boolean) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var type by remember { mutableStateOf(existing?.type ?: initialProtocol) }
    var url by remember { mutableStateOf(existing?.serverUrl.orEmpty()) }
    var user by remember { mutableStateOf(existing?.username.orEmpty()) }
    var pass by remember { mutableStateOf(existing?.password.orEmpty()) }
    var mac by remember { mutableStateOf(existing?.macAddress.orEmpty()) }
    var makeActive by remember { mutableStateOf(existing?.isActive ?: !hasExistingSubscriptions) }
    var localFileLabel by remember { mutableStateOf<String?>(null) }

    // Zero-permission Storage Access Framework picker for local .m3u / .m3u8 files
    val playlistPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val copied = copyPlaylistToPrivateStorage(context, uri)
            if (copied != null) {
                url = copied.first.toURI().toString()
                localFileLabel = copied.second
                if (name.isBlank()) {
                    name = copied.second.substringBeforeLast('.').ifBlank { "Local Playlist" }
                }
            }
        }
    }

    val previewNormalized = remember(url) { NisouHttpClient.normalizeUrl(url) }
    val previewHttpWarning = previewNormalized.startsWith("http://", ignoreCase = true)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RoyalDeep,
        title = {
            Text(
                if (existing == null) stringResource(R.string.action_add_subscription) else stringResource(R.string.action_edit),
                color = SilverBright
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ProtocolType.entries) { proto ->
                        FilterChip(
                            selected = type == proto,
                            onClick = { type = proto },
                            label = { Text(proto.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldPrimary,
                                selectedLabelColor = RoyalMidnight
                            )
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.sub_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                when (type) {
                    ProtocolType.XTREAM -> {
                        OutlinedTextField(
                            value = url,
                            onValueChange = { input ->
                                url = input
                                // Smart auto-fill if user pastes a full get.php / player_api.php link
                                NisouHttpClient.parseXtreamInput(input).onSuccess { parsed ->
                                    if (!parsed.username.isNullOrBlank() && user.isBlank()) user = parsed.username
                                    if (!parsed.password.isNullOrBlank() && pass.isBlank()) pass = parsed.password
                                }
                            },
                            label = { Text(stringResource(R.string.sub_server_url)) },
                            placeholder = { Text("http://panel.example.com:8080") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = user,
                            onValueChange = { user = it },
                            label = { Text(stringResource(R.string.sub_username)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = pass,
                            onValueChange = { pass = it },
                            label = { Text(stringResource(R.string.sub_password)) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    ProtocolType.M3U, ProtocolType.M3U8 -> {
                        OutlinedTextField(
                            value = url,
                            onValueChange = {
                                url = it
                                localFileLabel = null
                            },
                            label = { Text("${type.label} URL or Local File") },
                            placeholder = { Text("http://host/list.${type.name.lowercase()}") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            onClick = { playlistPicker.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Rounded.FolderOpen, null, tint = GoldPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = localFileLabel ?: "Pick Local .m3u / .m3u8 File",
                                color = SilverBright,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    ProtocolType.STALKER -> {
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it },
                            label = { Text("Portal URL (/c or /server/load.php)") },
                            placeholder = { Text("http://portal.example.com:8080/c") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = mac,
                            onValueChange = { mac = it },
                            label = { Text(stringResource(R.string.sub_mac)) },
                            placeholder = { Text("00:1A:79:AA:BB:CC") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        val normalizedMac = NisouHttpClient.normalizeMacAddress(mac)
                        if (mac.isNotBlank()) {
                            Text(
                                text = if (normalizedMac != null) "Formatted MAC: $normalizedMac" else "Enter 12 hex digits (separators optional).",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (normalizedMac != null) EmeraldBright else StatusWarning
                            )
                        }
                    }
                }

                if (previewHttpWarning) {
                    HttpWarningPill()
                }

                if (hasExistingSubscriptions && existing == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Activate immediately (keeps previous subscriptions)",
                            style = MaterialTheme.typography.bodySmall,
                            color = SilverBright,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = makeActive,
                            onCheckedChange = { makeActive = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = RoyalMidnight, checkedTrackColor = GoldPrimary)
                        )
                    }
                }
            }
        },
        confirmButton = {
            val isValid = url.isNotBlank() && when (type) {
                ProtocolType.XTREAM -> true // validated deeply inside XtreamClient
                ProtocolType.STALKER -> mac.isNotBlank()
                else -> true
            }
            Button(
                onClick = { onSubmit(name, type, url, user, pass, mac, makeActive) },
                enabled = isValid,
                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = RoyalMidnight),
                modifier = Modifier.testTag("sub_save_verify_button")
            ) {
                Text(stringResource(R.string.action_verify_connect))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = SilverBright)
            }
        }
    )
}

private fun copyPlaylistToPrivateStorage(context: Context, uri: Uri): Pair<File, String>? {
    return runCatching {
        var displayName = "playlist.m3u"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) displayName = c.getString(idx) ?: displayName
            }
        }
        val dir = File(context.filesDir, "playlists").apply { mkdirs() }
        val safeFile = File(dir, "pl_${System.currentTimeMillis()}_${displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(safeFile).use { output ->
                input.copyTo(output)
            }
        } ?: return null
        safeFile to displayName
    }.getOrNull()
}
