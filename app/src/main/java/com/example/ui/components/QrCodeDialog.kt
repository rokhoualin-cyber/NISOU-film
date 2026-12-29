package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.model.SubscriptionSummary
import com.example.core.network.ImportedSubscriptionPayload
import com.example.core.network.QrTransferCodec
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid

@Composable
fun QrExportDialog(
    subscription: SubscriptionSummary,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var copiedFeedback by remember { mutableStateOf(false) }

    val payload = remember(subscription.id) {
        QrTransferCodec.encodePayload(
            name = subscription.name,
            type = subscription.type,
            serverUrl = subscription.serverUrl,
            username = subscription.username,
            password = subscription.password,
            macAddress = subscription.macAddress
        )
    }
    val qrBitmap = remember(payload) { QrTransferCodec.generateQrBitmap(payload, 512) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text(stringResource(R.string.action_export_qr), color = Color.White) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = subscription.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = GoldPrimary
                )
                if (qrBitmap != null) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "Subscription QR Code",
                        modifier = Modifier
                            .size(220.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(8.dp)
                    )
                } else {
                    Text(
                        text = stringResource(R.string.qr_generate_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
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
                        modifier = Modifier.weight(1f).testTag("qr_copy_payload_button")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp), tint = GoldPrimary)
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.action_copy), color = GoldPrimary, maxLines = 1)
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
                        modifier = Modifier.weight(1f).testTag("qr_share_payload_button")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = GoldPrimary)
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.action_share), color = GoldPrimary, maxLines = 1)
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
                modifier = Modifier.testTag("qr_export_close_button")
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
    var rawText by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Zero-permission Android Photo Picker with safe downsampled Bitmap decoding
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val bmp = decodeSampledBitmap(context, uri, maxDimension = 1280)
            if (bmp == null) {
                errorMsg = context.getString(R.string.qr_image_read_error)
            } else {
                val decoded = try {
                    QrTransferCodec.decodeQrBitmap(bmp)
                } finally {
                    bmp.recycle()
                }
                if (decoded != null) {
                    val parsed = QrTransferCodec.parseTransferString(decoded)
                    if (parsed != null) {
                        onImported(parsed)
                    } else {
                        errorMsg = context.getString(R.string.qr_invalid_payload)
                    }
                } else {
                    errorMsg = context.getString(R.string.qr_not_detected)
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text(stringResource(R.string.action_import_qr), color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.sub_qr_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            errorMsg = null
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                        modifier = Modifier.weight(1f).testTag("qr_pick_image_button")
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.qr_pick_image), maxLines = 1)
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
                        modifier = Modifier.testTag("qr_paste_clipboard_button")
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp), tint = GoldPrimary)
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.action_paste), color = GoldPrimary, maxLines = 1)
                    }
                }
                OutlinedTextField(
                    value = rawText,
                    onValueChange = {
                        rawText = it
                        errorMsg = null
                    },
                    label = { Text(stringResource(R.string.qr_paste_label)) },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().testTag("qr_payload_input")
                )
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
            Button(
                onClick = {
                    val parsed = QrTransferCodec.parseTransferString(rawText)
                    if (parsed != null) onImported(parsed)
                    else errorMsg = context.getString(R.string.qr_invalid_payload)
                },
                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                modifier = Modifier.testTag("qr_import_save_button")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

private fun decodeSampledBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
    return runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        } ?: return null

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
