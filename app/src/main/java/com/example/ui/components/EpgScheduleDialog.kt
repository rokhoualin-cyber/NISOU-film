package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.core.content.ContextCompat
import com.example.R
import com.example.core.epg.EpgDialogState
import com.example.core.epg.EpgProgrammeUi
import com.example.core.epg.EpgReminderUi
import com.example.core.epg.EpgSourceUi
import com.example.core.model.MediaItemUi
import com.example.ui.theme.EmeraldAbyss
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.RoyalSurfaceElevated
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.StatusError
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-featured XMLTV EPG Schedule, Program Reminders, and Sources dialog styled in NISOU4K's
 * Royal Blue / Deep Emerald / Gold / Silver aesthetic with TV D-pad focus rings and 48dp targets.
 */
@Composable
fun EpgScheduleDialog(
    state: EpgDialogState,
    sources: List<EpgSourceUi>,
    reminders: List<EpgReminderUi>,
    onSelectLeadMinutes: (Int) -> Unit,
    onToggleReminder: (MediaItemUi, EpgProgrammeUi, Boolean) -> Unit,
    onCancelReminder: (Long) -> Unit,
    onWatchChannel: (MediaItemUi) -> Unit,
    onWatchReminder: (EpgReminderUi) -> Unit,
    onAddSource: (String, String) -> Unit,
    onSyncSource: (Long) -> Unit,
    onSyncXtreamAuto: () -> Unit,
    onDeleteSource: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var activeTab by remember { mutableIntStateOf(0) }
    var pendingToggle by remember { mutableStateOf<Pair<MediaItemUi, EpgProgrammeUi>?>(null) }
    var sourceLabel by remember { mutableStateOf("") }
    var sourceUrl by remember { mutableStateOf("") }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingToggle
        pendingToggle = null
        if (pending != null) {
            onToggleReminder(pending.first, pending.second, granted)
        }
    }

    fun requestToggleWithPermission(channel: MediaItemUi, prog: EpgProgrammeUi) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingToggle = channel to prog
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        onToggleReminder(channel, prog, true)
    }

    val reminderStartsForTarget = remember(reminders, state.targetChannel) {
        val target = state.targetChannel ?: return@remember emptySet<Long>()
        reminders
            .filter { it.subscriptionId == target.subscriptionId && it.mediaItemId == target.id }
            .map { it.startEpochMs }
            .toSet()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 820.dp)
                .fillMaxHeight(0.86f)
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.verticalGradient(listOf(RoyalMidnight, RoyalDeep, EmeraldAbyss))
                )
                .border(1.2.dp, GoldPrimary.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                .testTag("epg_schedule_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(GoldPrimary.copy(alpha = 0.2f))
                                .border(1.dp, GoldPrimary, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, tint = GoldBright)
                        }
                        Column {
                            Text(
                                text = state.targetChannel?.title ?: stringResource(R.string.epg_dialog_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = SilverBright,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = state.schedule.matchedChannelName ?: stringResource(R.string.epg_dialog_title),
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldBright,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        state.targetChannel?.let { ch ->
                            IconButton(
                                onClick = {
                                    onDismiss()
                                    onWatchChannel(ch)
                                },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(GoldPrimary)
                                    .tvFocusRing(CircleShape)
                                    .testTag("epg_watch_channel_button")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.action_watch_now), tint = RoyalMidnight)
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(RoyalSurfaceElevated)
                                .border(1.dp, SilverHairline, CircleShape)
                                .tvFocusRing(CircleShape)
                                .testTag("epg_close_button")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = SilverBright)
                        }
                    }
                }

                // Tabs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EpgTabChip(
                        label = stringResource(R.string.epg_tab_schedule),
                        selected = activeTab == 0,
                        tag = "epg_tab_schedule",
                        onClick = { activeTab = 0 },
                        modifier = Modifier.weight(1f)
                    )
                    EpgTabChip(
                        label = "${stringResource(R.string.epg_tab_reminders)} (${reminders.size})",
                        selected = activeTab == 1,
                        tag = "epg_tab_reminders",
                        onClick = { activeTab = 1 },
                        modifier = Modifier.weight(1f)
                    )
                    EpgTabChip(
                        label = "${stringResource(R.string.epg_tab_sources)} (${sources.size})",
                        selected = activeTab == 2,
                        tag = "epg_tab_sources",
                        onClick = { activeTab = 2 },
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider(color = SilverHairline.copy(alpha = 0.5f))

                when (activeTab) {
                    0 -> ScheduleTabContent(
                        state = state,
                        reminderStarts = reminderStartsForTarget,
                        onSelectLeadMinutes = onSelectLeadMinutes,
                        onToggleReminder = { prog ->
                            state.targetChannel?.let { requestToggleWithPermission(it, prog) }
                        },
                        onOpenSourcesTab = { activeTab = 2 },
                        onSyncXtreamAuto = onSyncXtreamAuto,
                        modifier = Modifier.weight(1f)
                    )
                    1 -> RemindersTabContent(
                        reminders = reminders,
                        onWatchReminder = {
                            onDismiss()
                            onWatchReminder(it)
                        },
                        onCancelReminder = onCancelReminder,
                        modifier = Modifier.weight(1f)
                    )
                    else -> SourcesTabContent(
                        sources = sources,
                        isSyncingSourceId = state.isSyncingSourceId,
                        labelInput = sourceLabel,
                        urlInput = sourceUrl,
                        onLabelChange = { sourceLabel = it },
                        onUrlChange = { sourceUrl = it },
                        onAddSource = {
                            if (sourceUrl.isNotBlank()) {
                                onAddSource(sourceLabel, sourceUrl)
                                sourceLabel = ""
                                sourceUrl = ""
                            }
                        },
                        onSyncSource = onSyncSource,
                        onSyncXtreamAuto = onSyncXtreamAuto,
                        onDeleteSource = onDeleteSource,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun EpgTabChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) GoldPrimary else RoyalSurface.copy(alpha = 0.72f))
            .border(1.dp, if (selected) GoldBright else SilverHairline, RoundedCornerShape(14.dp))
            .tvFocusRing(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (selected) RoyalMidnight else SilverBright,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ScheduleTabContent(
    state: EpgDialogState,
    reminderStarts: Set<Long>,
    onSelectLeadMinutes: (Int) -> Unit,
    onToggleReminder: (EpgProgrammeUi) -> Unit,
    onOpenSourcesTab: () -> Unit,
    onSyncXtreamAuto: () -> Unit,
    modifier: Modifier = Modifier
) {
    val nowMs = remember(state.schedule) { System.currentTimeMillis() }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Lead time selector row
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.epg_lead_label),
                style = MaterialTheme.typography.labelMedium,
                color = SilverBright
            )
            listOf(
                0 to stringResource(R.string.epg_lead_at_start),
                5 to stringResource(R.string.epg_lead_5m),
                15 to stringResource(R.string.epg_lead_15m)
            ).forEach { (mins, label) ->
                val selected = state.selectedLeadMinutes == mins
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) EmeraldDeep else RoyalSurface)
                        .border(1.dp, if (selected) EmeraldBright else SilverHairline, RoundedCornerShape(999.dp))
                        .tvFocusRing(RoundedCornerShape(999.dp))
                        .clickable { onSelectLeadMinutes(mins) }
                        .padding(horizontal = 12.dp)
                        .testTag("epg_lead_${mins}m"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) EmeraldBright else SilverBright
                    )
                }
            }
        }

        if (state.isLoadingSchedule) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = GoldPrimary)
            }
            return@Column
        }

        if (!state.schedule.hasData) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Rounded.Schedule, contentDescription = null, tint = GoldPrimary.copy(alpha = 0.7f), modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.epg_no_schedule_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = SilverBright
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.epg_no_schedule_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onSyncXtreamAuto,
                        colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = RoyalMidnight),
                        modifier = Modifier.height(48.dp).tvFocusRing(RoundedCornerShape(999.dp)).testTag("epg_sync_xtream_empty_button")
                    ) {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.epg_source_sync_all), fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onOpenSourcesTab,
                        colors = ButtonDefaults.buttonColors(containerColor = RoyalSurfaceElevated, contentColor = SilverBright),
                        modifier = Modifier.height(48.dp).tvFocusRing(RoundedCornerShape(999.dp)).testTag("epg_open_sources_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.epg_tab_sources))
                    }
                }
            }
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(state.schedule.upcoming, key = { it.id }) { prog ->
                val isLive = prog.isLiveAt(nowMs)
                val hasReminder = prog.startEpochMs in reminderStarts
                val timeLabel = formatProgrammeTimeRange(prog.startEpochMs, prog.stopEpochMs)
                val dayLabel = formatDayLabel(prog.startEpochMs)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isLive) EmeraldDeep.copy(alpha = 0.65f) else RoyalSurface.copy(alpha = 0.72f))
                        .border(
                            1.dp,
                            if (isLive) EmeraldBright.copy(alpha = 0.7f) else SilverHairline.copy(alpha = 0.55f),
                            RoundedCornerShape(14.dp)
                        )
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isLive) {
                                Text(
                                    text = stringResource(R.string.epg_now_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(StatusError)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            } else if (prog.id == state.schedule.next?.id) {
                                Text(
                                    text = stringResource(R.string.epg_next_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = RoyalMidnight,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(GoldBright)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = "$dayLabel · $timeLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = GoldBright
                            )
                            if (isLive) {
                                Text(
                                    text = stringResource(R.string.epg_min_left, prog.remainingMinutesAt(nowMs)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldBright
                                )
                            }
                        }
                        Text(
                            text = prog.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = SilverBright,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (prog.description.isNotBlank()) {
                            Text(
                                text = prog.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isLive) {
                            LinearProgressIndicator(
                                progress = { prog.progressAt(nowMs) },
                                color = GoldPrimary,
                                trackColor = RoyalMidnight,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )
                        }
                    }

                    if (!isLive && prog.startEpochMs > nowMs) {
                        IconButton(
                            onClick = { onToggleReminder(prog) },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (hasReminder) GoldPrimary else RoyalSurfaceElevated)
                                .border(1.dp, if (hasReminder) GoldBright else SilverHairline, CircleShape)
                                .tvFocusRing(CircleShape)
                                .testTag("epg_reminder_toggle_${prog.id}")
                        ) {
                            Icon(
                                imageVector = if (hasReminder) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                                contentDescription = stringResource(
                                    if (hasReminder) R.string.epg_reminder_remove_action else R.string.epg_reminder_set_action
                                ),
                                tint = if (hasReminder) RoyalMidnight else SilverBright
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemindersTabContent(
    reminders: List<EpgReminderUi>,
    onWatchReminder: (EpgReminderUi) -> Unit,
    onCancelReminder: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (reminders.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.epg_no_reminders),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(reminders, key = { it.id }) { rem ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(RoyalSurface.copy(alpha = 0.78f))
                    .border(1.dp, GoldPrimary.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = GoldBright)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(rem.programTitle, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = SilverBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${rem.channelTitle} · ${formatDayLabel(rem.startEpochMs)} ${formatProgrammeTimeRange(rem.startEpochMs, rem.stopEpochMs)}", style = MaterialTheme.typography.labelSmall, color = EmeraldBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(
                    onClick = { onWatchReminder(rem) },
                    modifier = Modifier.clip(CircleShape).background(GoldPrimary).tvFocusRing(CircleShape)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.action_watch_now), tint = RoyalMidnight)
                }
                IconButton(
                    onClick = { onCancelReminder(rem.id) },
                    modifier = Modifier.clip(CircleShape).background(RoyalSurfaceElevated).border(1.dp, SilverHairline, CircleShape).tvFocusRing(CircleShape).testTag("epg_cancel_reminder_${rem.id}")
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.epg_reminder_remove_action), tint = StatusError)
                }
            }
        }
    }
}

@Composable
private fun SourcesTabContent(
    sources: List<EpgSourceUi>,
    isSyncingSourceId: Long?,
    labelInput: String,
    urlInput: String,
    onLabelChange: (String) -> Unit,
    onUrlChange: (String) -> Unit,
    onAddSource: () -> Unit,
    onSyncSource: (Long) -> Unit,
    onSyncXtreamAuto: () -> Unit,
    onDeleteSource: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.epg_source_add_title), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = GoldBright)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = labelInput,
                onValueChange = onLabelChange,
                label = { Text(stringResource(R.string.epg_source_label_hint)) },
                singleLine = true,
                modifier = Modifier.weight(0.4f).testTag("epg_source_label_input")
            )
            OutlinedTextField(
                value = urlInput,
                onValueChange = onUrlChange,
                label = { Text(stringResource(R.string.epg_source_url_hint)) },
                singleLine = true,
                modifier = Modifier.weight(0.6f).testTag("epg_source_url_input")
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onAddSource,
                enabled = urlInput.isNotBlank() && isSyncingSourceId == null,
                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = RoyalMidnight),
                modifier = Modifier.height(48.dp).tvFocusRing(RoundedCornerShape(999.dp)).testTag("epg_source_add_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.epg_source_add_button), fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = onSyncXtreamAuto,
                enabled = isSyncingSourceId == null,
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep, contentColor = EmeraldBright),
                modifier = Modifier.height(48.dp).tvFocusRing(RoundedCornerShape(999.dp)).testTag("epg_sync_xtream_button")
            ) {
                Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.epg_source_sync_all))
            }
        }

        HorizontalDivider(color = SilverHairline.copy(alpha = 0.4f))

        if (sources.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.epg_source_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sources, key = { it.id }) { src ->
                    val syncing = isSyncingSourceId == src.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(RoyalSurface.copy(alpha = 0.78f))
                            .border(1.dp, SilverHairline, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(src.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = SilverBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (src.isAutoXtream) {
                                    Text(
                                        text = stringResource(R.string.epg_source_auto_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldBright,
                                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(EmeraldDeep).padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(src.displayUrl, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(R.string.epg_source_counts, src.channelCount, src.programCount), style = MaterialTheme.typography.labelSmall, color = GoldBright)
                            src.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                                Text(err, style = MaterialTheme.typography.labelSmall, color = StatusError, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        IconButton(
                            onClick = { onSyncSource(src.id) },
                            enabled = !syncing && isSyncingSourceId == null,
                            modifier = Modifier.clip(CircleShape).background(RoyalSurfaceElevated).border(1.dp, GoldPrimary.copy(alpha = 0.5f), CircleShape).tvFocusRing(CircleShape)
                        ) {
                            if (syncing) {
                                CircularProgressIndicator(color = GoldPrimary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.epg_source_sync_now), tint = GoldPrimary)
                            }
                        }
                        IconButton(
                            onClick = { onDeleteSource(src.id) },
                            modifier = Modifier.clip(CircleShape).background(RoyalSurfaceElevated).border(1.dp, SilverHairline, CircleShape).tvFocusRing(CircleShape)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.epg_source_delete_action), tint = StatusError)
                        }
                    }
                }
            }
        }
    }
}

internal fun formatProgrammeTimeRange(startMs: Long, stopMs: Long): String {
    val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    return "${fmt.format(Date(startMs))} – ${fmt.format(Date(stopMs))}"
}

private fun formatDayLabel(epochMs: Long): String {
    val fmt = SimpleDateFormat("EEE d MMM", Locale.getDefault())
    return fmt.format(Date(epochMs))
}
