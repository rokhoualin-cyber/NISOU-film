package com.example.ui.components

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.core.model.SubscriptionSummary
import com.example.core.network.ImportedSubscriptionPayload
import com.example.core.network.QrTransferCodec
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun QrExportDialog(
    subscription: SubscriptionSummary,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var copiedFeedback by remember { mutableStateOf(false) }

    val payload = remember(
        subscription.id,
        subscription.name,
        subscription.type,
        subscription.serverUrl,
        subscription.username,
        subscription.password,
        subscription.macAddress
    ) {
        QrTransferCodec.encodePayload(
            name = subscription.name,
            type = subscription.type,
            serverUrl = subscription.serverUrl,
            username = subscription.username,
            password = subscription.password,
            macAddress = subscription.macAddress
        )
    }

    val qrBitmapState = produceState<Pair<Boolean, Bitmap?>>(initialValue = true to null, key1 = payload) {
        value = true to null
        val bmp = withContext(Dispatchers.Default) {
            QrTransferCodec.generateQrBitmap(payload, 640)
        }
        value = false to bmp
    }
    val (isGenerating, qrBitmap) = qrBitmapState.value

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text(stringResource(R.string.action_export_qr), color = Color.White) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = subscription.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = GoldPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                when {
                    isGenerating -> {
                        Box(
                            modifier = Modifier
                                .size(220.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = ObsidianVoid, strokeWidth = 3.dp)
                        }
                    }
                    qrBitmap != null -> {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.action_export_qr),
                            modifier = Modifier
                                .size(236.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(14.dp)
                        )
                    }
                    else -> {
                        Text(
                            text = stringResource(R.string.qr_generate_failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("NISOU4K Subscription", payload))
                            copiedFeedback = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("qr_copy_payload_button")
                    ) {
                        Icon(
                            Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = GoldPrimary
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            stringResource(R.string.action_copy),
                            color = GoldPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "NISOU4K - ${subscription.name}")
                                putExtra(Intent.EXTRA_TEXT, payload)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(shareIntent, subscription.name))
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("qr_share_payload_button")
                    ) {
                        Icon(
                            Icons.Rounded.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = GoldPrimary
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            stringResource(R.string.action_share),
                            color = GoldPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (copiedFeedback) {
                    Text(
                        text = stringResource(R.string.qr_copied_success),
                        style = MaterialTheme.typography.labelMedium,
                        color = EmeraldBright
                    )
                }
                Text(
                    text = stringResource(R.string.qr_private_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("qr_export_close_button")
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
fun QrImportDialog(
    onImported: (ImportedSubscriptionPayload) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasCamera = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }

    var rawText by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var isDecodingImage by remember { mutableStateOf(false) }
    var showCameraScanner by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            errorMsg = null
            showCameraScanner = true
        } else {
            errorMsg = context.getString(R.string.qr_camera_permission_denied)
        }
    }

    // Zero-permission Android Photo Picker with background EXIF-aware decoding
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            errorMsg = null
            isDecodingImage = true
            scope.launch {
                val decodeResult = withContext(Dispatchers.IO) {
                    decodeQrFromUriMultiPass(context, uri)
                }
                isDecodingImage = false
                when (decodeResult) {
                    is QrUriDecodeResult.Decoded -> {
                        val parsed = QrTransferCodec.parseTransferString(decodeResult.text)
                        if (parsed != null) {
                            onImported(parsed)
                        } else {
                            rawText = decodeResult.text
                            errorMsg = context.getString(R.string.qr_invalid_payload)
                        }
                    }
                    QrUriDecodeResult.NotDetected -> {
                        errorMsg = context.getString(R.string.qr_not_detected)
                    }
                    QrUriDecodeResult.ReadError -> {
                        errorMsg = context.getString(R.string.qr_image_read_error)
                    }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (showCameraScanner) showCameraScanner = false else onDismiss()
        },
        containerColor = ObsidianSurface,
        title = { Text(stringResource(R.string.action_import_qr), color = Color.White) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (showCameraScanner) {
                    QrCameraScannerBox(
                        onQrDetected = { text ->
                            val parsed = QrTransferCodec.parseTransferString(text)
                            if (parsed != null) {
                                showCameraScanner = false
                                onImported(parsed)
                            } else {
                                showCameraScanner = false
                                rawText = text
                                errorMsg = context.getString(R.string.qr_invalid_payload)
                            }
                        },
                        onCameraError = {
                            showCameraScanner = false
                            errorMsg = context.getString(R.string.qr_camera_unavailable)
                        },
                        onClose = { showCameraScanner = false }
                    )
                    Text(
                        text = stringResource(R.string.qr_scan_aim_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = stringResource(R.string.sub_qr_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (hasCamera) {
                        Button(
                            onClick = {
                                errorMsg = null
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    showCameraScanner = true
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GoldPrimary,
                                contentColor = ObsidianVoid
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("qr_scan_camera_button")
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(R.string.qr_scan_camera),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                errorMsg = null
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isDecodingImage,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("qr_pick_image_button")
                        ) {
                            if (isDecodingImage) {
                                CircularProgressIndicator(
                                    color = GoldPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.Image,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = GoldPrimary
                                )
                            }
                            Spacer(Modifier.size(6.dp))
                            Text(
                                stringResource(R.string.qr_pick_image),
                                color = GoldPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                if (clipText.isNotBlank()) {
                                    rawText = clipText.trim()
                                    errorMsg = null
                                } else {
                                    errorMsg = context.getString(R.string.qr_clipboard_empty)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("qr_paste_clipboard_button")
                        ) {
                            Icon(
                                Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = GoldPrimary
                            )
                            Spacer(Modifier.size(6.dp))
                            Text(
                                stringResource(R.string.action_paste),
                                color = GoldPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (!hasCamera) {
                        Text(
                            text = stringResource(R.string.qr_camera_unavailable),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedTextField(
                        value = rawText,
                        onValueChange = {
                            rawText = it
                            errorMsg = null
                        },
                        label = { Text(stringResource(R.string.qr_paste_label)) },
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("qr_payload_input")
                    )
                }

                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            if (!showCameraScanner) {
                Button(
                    onClick = {
                        val parsed = QrTransferCodec.parseTransferString(rawText)
                        if (parsed != null) onImported(parsed)
                        else errorMsg = context.getString(R.string.qr_invalid_payload)
                    },
                    enabled = !isDecodingImage,
                    colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("qr_import_save_button")
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (showCameraScanner) showCameraScanner = false else onDismiss()
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    stringResource(if (showCameraScanner) R.string.action_back else R.string.action_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}

@Composable
internal fun QrCameraScannerBox(
    onQrDetected: (String) -> Unit,
    onCameraError: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val handledOnce = remember { AtomicBoolean(false) }
    // A CameraX provider future may complete after this composable is dismissed.
    // Guard its listener so a late callback cannot rebind the camera after disposal.
    val disposed = remember { AtomicBoolean(false) }
    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var torchEnabled by remember { mutableStateOf(false) }

    LaunchedEffect(lifecycleOwner) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            if (disposed.get()) return@addListener
            runCatching {
                val cameraProvider = providerFuture.get()
                if (disposed.get()) return@addListener
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(Size(1280, 720))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { imageAnalysis ->
                        imageAnalysis.setAnalyzer(analyzerExecutor) { imageProxy ->
                            analyzeQrFrame(imageProxy) { decoded ->
                                if (!disposed.get() && handledOnce.compareAndSet(false, true)) {
                                    mainExecutor.execute {
                                        if (!disposed.get()) onQrDetected(decoded)
                                    }
                                }
                            }
                        }
                    }

                if (disposed.get()) return@addListener
                cameraProvider.unbindAll()
                val selector = when {
                    cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                    cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> {
                        onCameraError()
                        return@addListener
                    }
                }
                if (disposed.get()) {
                    runCatching { cameraProvider.unbind(preview, analysis) }
                    return@addListener
                }
                cameraRef = cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            }.onFailure {
                if (!disposed.get()) onCameraError()
            }
        }, mainExecutor)
    }

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            runCatching {
                ProcessCameraProvider.getInstance(context).get().unbindAll()
            }
            analyzerExecutor.shutdownNow()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(260.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )
        // Gold scanning target frame
        Box(
            modifier = Modifier
                .size(168.dp)
                .align(Alignment.Center)
                .border(2.dp, GoldPrimary, RoundedCornerShape(16.dp))
        )
        // Top-right flash toggle & top-left close icon
        if (cameraRef?.cameraInfo?.hasFlashUnit() == true) {
            Surface(
                color = ObsidianVoid.copy(alpha = 0.72f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
            ) {
                IconButton(
                    onClick = {
                        val next = !torchEnabled
                        torchEnabled = next
                        cameraRef?.cameraControl?.enableTorch(next)
                    }
                ) {
                    Icon(
                        if (torchEnabled) Icons.Rounded.FlashOff else Icons.Rounded.FlashOn,
                        contentDescription = stringResource(R.string.qr_toggle_flash),
                        tint = if (torchEnabled) GoldPrimary else Color.White
                    )
                }
            }
        }
        Surface(
            color = ObsidianVoid.copy(alpha = 0.72f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = Color.White
                )
            }
        }
    }
}

private fun analyzeQrFrame(imageProxy: ImageProxy, onFound: (String) -> Unit) {
    try {
        val yPlane = imageProxy.planes.firstOrNull() ?: return
        val buffer = yPlane.buffer
        val data = ByteArray(buffer.remaining())
        buffer.get(data)
        val decoded = QrTransferCodec.decodeYuvLuminance(
            yBytes = data,
            width = imageProxy.width,
            height = imageProxy.height,
            rowStride = yPlane.rowStride,
            rotationDegrees = imageProxy.imageInfo.rotationDegrees
        )
        if (!decoded.isNullOrBlank()) {
            onFound(decoded)
        }
    } catch (_: Throwable) {
        // Ignore single bad frame safely; ImageAnalysis keeps feeding frames.
    } finally {
        imageProxy.close()
    }
}

internal sealed class QrUriDecodeResult {
    data class Decoded(val text: String) : QrUriDecodeResult()
    data object NotDetected : QrUriDecodeResult()
    data object ReadError : QrUriDecodeResult()
}

internal fun decodeQrFromUriMultiPass(context: Context, uri: Uri): QrUriDecodeResult {
    val rotationDeg = readExifRotationDegrees(context, uri)
    val dimensions = listOf(1024, 1600)
    var decodedAnyBitmap = false
    for (maxDim in dimensions) {
        val raw = decodeSampledBitmap(context, uri, maxDim) ?: continue
        decodedAnyBitmap = true
        val oriented = rotateBitmapIfNeeded(raw, rotationDeg)
        try {
            val found = QrTransferCodec.decodeQrBitmap(oriented)
            if (!found.isNullOrBlank()) {
                return QrUriDecodeResult.Decoded(found)
            }
        } finally {
            if (oriented !== raw) oriented.recycle()
            raw.recycle()
        }
    }
    return if (decodedAnyBitmap) QrUriDecodeResult.NotDetected else QrUriDecodeResult.ReadError
}

private fun readExifRotationDegrees(context: Context, uri: Uri): Int {
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    }.getOrDefault(0)
}

private fun rotateBitmapIfNeeded(bitmap: Bitmap, degrees: Int): Bitmap {
    if (degrees == 0) return bitmap
    return runCatching {
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
}

private fun decodeSampledBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
    return runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        } ?: return null
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        val maxSide = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        while (maxSide / sampleSize > maxDimension) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }.getOrNull()
}
