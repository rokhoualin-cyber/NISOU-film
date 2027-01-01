package com.example.ui.components

import android.Manifest
import android.app.UiModeManager
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.core.model.ProtocolType
import com.example.core.network.ImportedSubscriptionPayload
import com.example.core.network.PhonePairSendResult
import com.example.core.network.PhonePairingClient
import com.example.core.network.QrTransferCodec
import com.example.core.network.TvPairingPayload
import com.example.core.network.TvPairingServer
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.SilverBright
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class ScanTarget {
    NONE,
    SUBSCRIPTION_QR,
    TV_PAIRING_QR
}

private enum class PickTarget {
    SUBSCRIPTION_IMAGE,
    TV_PAIRING_IMAGE
}

/**
 * Unified reverse-direction QR Pairing Dialog:
 * - On Android TV: Strictly opens in TV Receive Mode. Displays a temporary expiring pairing QR
 *   plus 6-digit PIN containing NO subscription credentials, listens on a private LAN ephemeral
 *   port, and auto-saves/syncs when the phone sends a valid subscription.
 * - On Phone / Tablet: Opens in Phone Send Mode. User scans/picks/pastes their subscription QR
 *   in Step 1, then scans the TV's pairing QR (or enters TV host:port + token/PIN manually) in
 *   Step 2 and sends securely over the local Wi-Fi network.
 */
@Composable
fun QrPairingDialog(
    initialTvPairingJson: String? = null,
    onImported: (ImportedSubscriptionPayload) -> Unit,
    onOpenManualEntry: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val defaultTvMode = remember(context) { isAndroidTvDevice(context) }
    var showTvReceive by remember(defaultTvMode) { mutableStateOf(defaultTvMode) }

    if (showTvReceive) {
        TvReceivePairingDialog(
            onSubscriptionReceived = onImported,
            onSwitchToPhoneMode = { showTvReceive = false },
            onDismiss = onDismiss
        )
    } else {
        PhoneSendPairingDialog(
            initialTvPairingJson = initialTvPairingJson,
            onSaveLocally = onImported,
            onOpenManualEntry = onOpenManualEntry,
            onSwitchToTvMode = { showTvReceive = true },
            onDismiss = onDismiss
        )
    }
}

private fun isAndroidTvDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
}

@Composable
private fun TvReceivePairingDialog(
    onSubscriptionReceived: (ImportedSubscriptionPayload) -> Unit,
    onSwitchToPhoneMode: () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var sessionKey by remember { mutableIntStateOf(0) }
    var activePayload by remember { mutableStateOf<TvPairingPayload?>(null) }
    var startError by remember { mutableStateOf<String?>(null) }
    var receivedName by remember { mutableStateOf<String?>(null) }
    var revoked by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val pairingServer = remember {
        TvPairingServer { payload ->
            scope.launch(Dispatchers.Main) {
                receivedName = payload.name
                onSubscriptionReceived(payload)
                delay(1600L)
                onDismiss()
            }
        }
    }

    LaunchedEffect(sessionKey) {
        revoked = false
        startError = null
        activePayload = null
        val result = withContext(Dispatchers.IO) {
            pairingServer.start()
        }
        result.onSuccess { payload ->
            activePayload = payload
            nowMs = System.currentTimeMillis()
        }.onFailure { err ->
            startError = err.message
        }
    }

    LaunchedEffect(activePayload, revoked, receivedName) {
        while (activePayload != null && !revoked && receivedName == null) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pairingServer.stop()
        }
    }

    val payload = activePayload
    val remainingSec = if (payload != null) {
        ((payload.expiresAtEpochMs - nowMs) / 1000L).coerceAtLeast(0L)
    } else 0L
    val isExpired = payload != null && remainingSec <= 0L && receivedName == null

    val qrBitmapState = produceState<Pair<Boolean, Bitmap?>>(initialValue = false to null, key1 = payload?.token) {
        val current = payload
        if (current == null) {
            value = false to null
            return@produceState
        }
        value = true to null
        val bmp = withContext(Dispatchers.Default) {
            QrTransferCodec.generateQrBitmap(current.toPhoneLaunchUri(), 900)
        }
        value = false to bmp
    }
    val (isGeneratingQr, qrBitmap) = qrBitmapState.value

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.Tv, contentDescription = null, tint = GoldPrimary)
                Text(stringResource(R.string.qr_pair_tv_title), color = Color.White)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.qr_pair_tv_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverBright.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center
                )
                TextButton(
                    onClick = onSwitchToPhoneMode,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("qr_pair_switch_to_phone_button")
                ) {
                    Text(
                        text = stringResource(R.string.qr_pair_switch_phone),
                        color = EmeraldBright,
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                when {
                    receivedName != null -> {
                        Surface(
                            color = EmeraldDeep.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, EmeraldBright, RoundedCornerShape(16.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = StatusConnected, modifier = Modifier.size(30.dp))
                                Text(
                                    text = stringResource(R.string.qr_pair_tv_received, receivedName.orEmpty()),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    startError != null -> {
                        Surface(
                            color = StatusError.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, StatusError.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                        ) {
                            Text(
                                text = stringResource(R.string.qr_pair_tv_no_lan),
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusError,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                    revoked -> {
                        Text(
                            text = stringResource(R.string.qr_pair_tv_revoked),
                            style = MaterialTheme.typography.bodyMedium,
                            color = StatusWarning,
                            textAlign = TextAlign.Center
                        )
                    }
                    isExpired -> {
                        Text(
                            text = stringResource(R.string.qr_pair_tv_expired),
                            style = MaterialTheme.typography.bodyMedium,
                            color = StatusWarning,
                            textAlign = TextAlign.Center
                        )
                    }
                    payload != null -> {
                        if (isGeneratingQr || qrBitmap == null) {
                            Box(
                                modifier = Modifier
                                    .size(220.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = ObsidianVoid, strokeWidth = 3.dp)
                            }
                        } else {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = stringResource(R.string.qr_pair_tv_title),
                                modifier = Modifier
                                    .size(228.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White)
                                    .padding(12.dp)
                            )
                        }

                        Surface(
                            color = RoyalMidnight.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, GoldPrimary.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.qr_pair_tv_pin_label, payload.pin),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = GoldBright
                                )
                                Text(
                                    text = stringResource(R.string.qr_pair_tv_endpoint, payload.host, payload.port),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldBright
                                )
                                val mins = remainingSec / 60L
                                val secs = remainingSec % 60L
                                Text(
                                    text = stringResource(
                                        R.string.qr_pair_tv_expires,
                                        String.format(Locale.US, "%02d:%02d", mins, secs)
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SilverBright.copy(alpha = 0.8f)
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                color = GoldPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.qr_pair_tv_waiting),
                                style = MaterialTheme.typography.labelMedium,
                                color = SilverBright
                            )
                        }
                    }
                    else -> {
                        CircularProgressIndicator(color = GoldPrimary, modifier = Modifier.size(28.dp))
                    }
                }

                if (receivedName == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { sessionKey++ },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("qr_pair_regenerate_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp), tint = GoldPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.qr_pair_tv_regenerate),
                                color = GoldPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (payload != null && !revoked && !isExpired) {
                            OutlinedButton(
                                onClick = {
                                    pairingServer.revoke()
                                    revoked = true
                                    activePayload = null
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("qr_pair_revoke_button")
                            ) {
                                Icon(Icons.Rounded.Block, null, modifier = Modifier.size(16.dp), tint = StatusWarning)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.qr_pair_tv_revoke),
                                    color = StatusWarning,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("qr_pair_close_button")
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun PhoneSendPairingDialog(
    initialTvPairingJson: String?,
    onSaveLocally: (ImportedSubscriptionPayload) -> Unit,
    onOpenManualEntry: () -> Unit,
    onSwitchToTvMode: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasCamera = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }

    var entryModeManual by remember { mutableStateOf(true) }
    var subProtocol by remember { mutableStateOf(ProtocolType.XTREAM) }
    var subName by remember { mutableStateOf("") }
    var subUrl by remember { mutableStateOf("") }
    var subUser by remember { mutableStateOf("") }
    var subPass by remember { mutableStateOf("") }
    var subMac by remember { mutableStateOf("") }

    var subscriptionText by remember { mutableStateOf("") }
    var tvHostPort by remember { mutableStateOf("") }
    var tvToken by remember { mutableStateOf("") }
    var tvPin by remember { mutableStateOf("") }
    var saveLocallyToo by remember { mutableStateOf(false) }

    var activeScanTarget by remember { mutableStateOf(ScanTarget.NONE) }
    var pendingScanTarget by remember { mutableStateOf(ScanTarget.NONE) }
    var pendingPickTarget by remember { mutableStateOf(PickTarget.SUBSCRIPTION_IMAGE) }

    var isDecodingImage by remember { mutableStateOf(false) }
    var isSending by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showManualFallback by remember { mutableStateOf(false) }
    var successMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialTvPairingJson) {
        val pairing = initialTvPairingJson?.let { TvPairingPayload.parse(it) }
        if (pairing != null) {
            tvHostPort = "${pairing.host}:${pairing.port}"
            tvToken = pairing.token
            tvPin = pairing.pin
            errorMsg = null
        } else if (initialTvPairingJson != null) {
            errorMsg = context.getString(R.string.qr_pair_phone_invalid_tv_qr)
        }
    }

    fun applySubscriptionDecoded(raw: String) {
        val parsed = QrTransferCodec.parseTransferString(raw)
        if (parsed != null) {
            subscriptionText = raw.trim()
            errorMsg = null
            showManualFallback = false
        } else {
            subscriptionText = raw.trim()
            errorMsg = context.getString(R.string.qr_pair_phone_unsupported)
            showManualFallback = true
        }
    }

    fun applyTvPairingDecoded(raw: String) {
        val pairing = TvPairingPayload.parse(raw)
        if (pairing != null) {
            tvHostPort = "${pairing.host}:${pairing.port}"
            tvToken = pairing.token
            // When scanned from the TV web-form URL, PIN is intentionally omitted so user reads it from TV.
            if (pairing.pin != "000000" || raw.trimStart().startsWith("{")) {
                tvPin = pairing.pin
            }
            errorMsg = null
        } else {
            errorMsg = context.getString(R.string.qr_pair_phone_invalid_tv_qr)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            errorMsg = null
            activeScanTarget = pendingScanTarget
        } else {
            activeScanTarget = ScanTarget.NONE
            errorMsg = context.getString(R.string.qr_camera_permission_denied)
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            errorMsg = null
            isDecodingImage = true
            val target = pendingPickTarget
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    decodeQrFromUriMultiPass(context, uri)
                }
                isDecodingImage = false
                when (res) {
                    is QrUriDecodeResult.Decoded -> {
                        if (target == PickTarget.SUBSCRIPTION_IMAGE) {
                            applySubscriptionDecoded(res.text)
                        } else {
                            applyTvPairingDecoded(res.text)
                        }
                    }
                    QrUriDecodeResult.NotDetected -> errorMsg = context.getString(R.string.qr_not_detected)
                    QrUriDecodeResult.ReadError -> errorMsg = context.getString(R.string.qr_image_read_error)
                }
            }
        }
    }

    fun startCameraScan(target: ScanTarget) {
        errorMsg = null
        successMsg = null
        pendingScanTarget = target
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            activeScanTarget = target
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun parseManualPairing(): TvPairingPayload? {
        val hp = tvHostPort.trim()
        val host = hp.substringBeforeLast(':').trim()
        val port = hp.substringAfterLast(':', "").trim().toIntOrNull() ?: return null
        val json = org.json.JSONObject().apply {
            put("app", TvPairingPayload.PAIRING_APP_ID)
            put("v", TvPairingPayload.PAIRING_VERSION)
            put("host", host)
            put("port", port)
            put("token", tvToken.trim())
            put("pin", tvPin.trim())
            put("exp", System.currentTimeMillis() + 60_000L)
        }.toString()
        return TvPairingPayload.parse(json)
    }

    AlertDialog(
        onDismissRequest = {
            if (activeScanTarget != ScanTarget.NONE) activeScanTarget = ScanTarget.NONE else onDismiss()
        },
        containerColor = ObsidianSurface,
        title = { Text(stringResource(R.string.qr_pair_phone_title), color = Color.White) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (activeScanTarget != ScanTarget.NONE) {
                    val target = activeScanTarget
                    QrCameraScannerBox(
                        onQrDetected = { decoded ->
                            activeScanTarget = ScanTarget.NONE
                            if (target == ScanTarget.SUBSCRIPTION_QR) {
                                applySubscriptionDecoded(decoded)
                            } else {
                                applyTvPairingDecoded(decoded)
                            }
                        },
                        onCameraError = {
                            activeScanTarget = ScanTarget.NONE
                            errorMsg = context.getString(R.string.qr_camera_unavailable)
                        },
                        onClose = { activeScanTarget = ScanTarget.NONE }
                    )
                    Text(
                        text = stringResource(
                            if (target == ScanTarget.SUBSCRIPTION_QR) R.string.qr_scan_aim_hint
                            else R.string.qr_pair_phone_scan_tv_hint
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverBright.copy(alpha = 0.85f)
                    )
                } else {
                    TextButton(
                        onClick = onSwitchToTvMode,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("qr_pair_switch_to_tv_button")
                    ) {
                        Icon(Icons.Rounded.Tv, null, modifier = Modifier.size(16.dp), tint = EmeraldBright)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.qr_pair_switch_tv),
                            color = EmeraldBright,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    // STEP 1: Scan TV pairing QR
                    Text(
                        text = stringResource(R.string.qr_pair_flow_step1_tv),
                        style = MaterialTheme.typography.labelLarge,
                        color = GoldPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (hasCamera) {
                            Button(
                                onClick = { startCameraScan(ScanTarget.TV_PAIRING_QR) },
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep, contentColor = EmeraldBright),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("qr_pair_scan_tv_button")
                            ) {
                                Icon(Icons.Rounded.QrCodeScanner, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.qr_pair_phone_scan_tv), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                pendingPickTarget = PickTarget.TV_PAIRING_IMAGE
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            enabled = !isDecodingImage,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("qr_pair_pick_tv_button")
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = stringResource(R.string.qr_pick_image), modifier = Modifier.size(16.dp), tint = GoldPrimary)
                        }
                    }

                    OutlinedTextField(
                        value = tvHostPort,
                        onValueChange = { tvHostPort = it; errorMsg = null },
                        label = { Text(stringResource(R.string.qr_pair_phone_tv_host)) },
                        placeholder = { Text("192.168.1.25:42100") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("qr_pair_host_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = tvToken,
                            onValueChange = { tvToken = it; errorMsg = null },
                            label = { Text(stringResource(R.string.qr_pair_phone_tv_token)) },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f).testTag("qr_pair_token_input")
                        )
                        OutlinedTextField(
                            value = tvPin,
                            onValueChange = { tvPin = it.filter { ch -> ch.isDigit() }.take(6); errorMsg = null },
                            label = { Text(stringResource(R.string.qr_pair_phone_tv_pin)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("qr_pair_pin_input")
                        )
                    }

                    Spacer(Modifier.height(4.dp))

                    // STEP 2: Enter subscription credentials (default) OR paste/scan QR link
                    Text(
                        text = stringResource(R.string.qr_pair_flow_step2_enter),
                        style = MaterialTheme.typography.labelLarge,
                        color = GoldPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = entryModeManual,
                            onClick = { entryModeManual = true; errorMsg = null },
                            label = { Text(stringResource(R.string.qr_pair_mode_enter), maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldPrimary,
                                selectedLabelColor = RoyalMidnight
                            ),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("qr_pair_mode_manual")
                        )
                        FilterChip(
                            selected = !entryModeManual,
                            onClick = { entryModeManual = false; errorMsg = null },
                            label = { Text(stringResource(R.string.qr_pair_mode_link), maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldPrimary,
                                selectedLabelColor = RoyalMidnight
                            ),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("qr_pair_mode_link")
                        )
                    }

                    if (entryModeManual) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                ProtocolType.XTREAM to "Xtream",
                                ProtocolType.M3U to "M3U",
                                ProtocolType.M3U8 to "M3U8",
                                ProtocolType.STALKER to "MAG"
                            ).forEach { (proto, label) ->
                                FilterChip(
                                    selected = subProtocol == proto,
                                    onClick = { subProtocol = proto; errorMsg = null },
                                    label = { Text(label, maxLines = 1) },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("qr_pair_proto_${proto.name.lowercase()}")
                                )
                            }
                        }
                        OutlinedTextField(
                            value = subName,
                            onValueChange = { subName = it; errorMsg = null },
                            label = { Text(stringResource(R.string.sub_field_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("qr_pair_name_input")
                        )
                        OutlinedTextField(
                            value = subUrl,
                            onValueChange = { subUrl = it; errorMsg = null },
                            label = { Text(stringResource(R.string.sub_field_url)) },
                            placeholder = { Text("http://example.com:8080") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("qr_pair_url_input")
                        )
                        if (subProtocol == ProtocolType.XTREAM) {
                            OutlinedTextField(
                                value = subUser,
                                onValueChange = { subUser = it; errorMsg = null },
                                label = { Text(stringResource(R.string.sub_field_username)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("qr_pair_user_input")
                            )
                            OutlinedTextField(
                                value = subPass,
                                onValueChange = { subPass = it; errorMsg = null },
                                label = { Text(stringResource(R.string.sub_field_password)) },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("qr_pair_pass_input")
                            )
                        } else if (subProtocol == ProtocolType.STALKER) {
                            OutlinedTextField(
                                value = subMac,
                                onValueChange = { subMac = it; errorMsg = null },
                                label = { Text(stringResource(R.string.sub_field_mac)) },
                                placeholder = { Text("00:1A:79:XX:XX:XX") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("qr_pair_mac_input")
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (hasCamera) {
                                OutlinedButton(
                                    onClick = { startCameraScan(ScanTarget.SUBSCRIPTION_QR) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("qr_pair_scan_sub_button")
                                ) {
                                    Icon(Icons.Rounded.QrCodeScanner, null, modifier = Modifier.size(16.dp), tint = GoldPrimary)
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.qr_scan_camera), maxLines = 1, overflow = TextOverflow.Ellipsis, color = GoldPrimary)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    pendingPickTarget = PickTarget.SUBSCRIPTION_IMAGE
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                enabled = !isDecodingImage,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("qr_pair_pick_sub_button")
                            ) {
                                Icon(Icons.Rounded.Image, null, modifier = Modifier.size(16.dp), tint = GoldPrimary)
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.qr_pick_image), maxLines = 1, overflow = TextOverflow.Ellipsis, color = GoldPrimary)
                            }
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                    if (clip.isNotBlank()) applySubscriptionDecoded(clip)
                                    else errorMsg = context.getString(R.string.qr_clipboard_empty)
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("qr_pair_paste_sub_button")
                            ) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = stringResource(R.string.action_paste), modifier = Modifier.size(16.dp), tint = GoldPrimary)
                            }
                        }

                        OutlinedTextField(
                            value = subscriptionText,
                            onValueChange = {
                                subscriptionText = it
                                errorMsg = null
                                showManualFallback = false
                            },
                            label = { Text(stringResource(R.string.qr_paste_label)) },
                            maxLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("qr_pair_sub_input")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.qr_pair_phone_save_local),
                            style = MaterialTheme.typography.bodySmall,
                            color = SilverBright,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = saveLocallyToo,
                            onCheckedChange = { saveLocallyToo = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = RoyalMidnight, checkedTrackColor = GoldPrimary)
                        )
                    }

                    if (isDecodingImage || isSending) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(color = GoldPrimary, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Text(
                                text = if (isSending) stringResource(R.string.qr_pair_phone_sending) else stringResource(R.string.sub_status_testing),
                                style = MaterialTheme.typography.labelMedium,
                                color = GoldBright
                            )
                        }
                    }

                    if (successMsg != null) {
                        Text(
                            text = successMsg.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusConnected,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (errorMsg != null) {
                        Text(
                            text = errorMsg.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusError
                        )
                    }

                    if (showManualFallback) {
                        TextButton(
                            onClick = {
                                onDismiss()
                                onOpenManualEntry()
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(16.dp), tint = GoldPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.qr_pair_phone_manual_fallback), color = GoldPrimary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (activeScanTarget == ScanTarget.NONE) {
                Button(
                    onClick = {
                        errorMsg = null
                        successMsg = null
                        val rawSub = if (entryModeManual) {
                            QrTransferCodec.encodePayload(
                                name = subName.ifBlank { "${subProtocol.label} Subscription" },
                                type = subProtocol,
                                serverUrl = subUrl.trim(),
                                username = subUser.trim(),
                                password = subPass,
                                macAddress = subMac.trim()
                            )
                        } else {
                            subscriptionText.trim()
                        }
                        val parsedSub = QrTransferCodec.parseTransferString(rawSub)
                        if (parsedSub == null) {
                            errorMsg = context.getString(R.string.qr_pair_phone_unsupported)
                            showManualFallback = true
                            return@Button
                        }
                        val pairing = parseManualPairing()
                        if (pairing == null) {
                            errorMsg = context.getString(R.string.qr_pair_phone_invalid_tv_qr)
                            return@Button
                        }
                        isSending = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                PhonePairingClient.sendSubscription(pairing, rawSub)
                            }
                            isSending = false
                            when (result) {
                                is PhonePairSendResult.Success -> {
                                    if (saveLocallyToo) onSaveLocally(parsedSub)
                                    successMsg = context.getString(R.string.qr_pair_phone_sent_ok, result.subscriptionName)
                                }
                                PhonePairSendResult.InvalidPayload -> {
                                    errorMsg = context.getString(R.string.qr_pair_phone_unsupported)
                                    showManualFallback = true
                                }
                                PhonePairSendResult.ExpiredOrRevoked -> errorMsg = context.getString(R.string.qr_pair_phone_err_expired)
                                PhonePairSendResult.Unauthorized -> errorMsg = context.getString(R.string.qr_pair_phone_err_auth)
                                PhonePairSendResult.NotLanAddress -> errorMsg = context.getString(R.string.qr_pair_phone_err_lan)
                                PhonePairSendResult.PayloadTooLarge -> errorMsg = context.getString(R.string.qr_pair_phone_err_too_large)
                                is PhonePairSendResult.NetworkError -> errorMsg = context.getString(R.string.qr_pair_phone_err_network, result.detail)
                            }
                        }
                    },
                    enabled = !isSending && !isDecodingImage,
                    colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("qr_pair_send_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.qr_pair_phone_send_button))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (activeScanTarget != ScanTarget.NONE) activeScanTarget = ScanTarget.NONE else onDismiss()
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    stringResource(if (activeScanTarget != ScanTarget.NONE) R.string.action_back else R.string.action_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}
