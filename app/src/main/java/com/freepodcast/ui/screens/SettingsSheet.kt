package com.freepodcast.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.freepodcast.R
import com.freepodcast.core.backup.AutoBackupStatus
import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.core.settings.AppSettings
import com.freepodcast.core.settings.AppThemeMode
import com.freepodcast.core.settings.AutoBackupFrequency
import com.freepodcast.core.settings.BufferProfile
import com.freepodcast.core.settings.HomeLayoutMode
import com.freepodcast.core.settings.HomeSortMode
import com.freepodcast.core.stats.ListeningStats
import com.freepodcast.core.system.BatteryRestrictionStatus
import com.freepodcast.data.remote.directory.ContentLanguageFilter
import com.freepodcast.ui.components.ContentLanguagesDialog
import com.freepodcast.ui.components.StudioBrandWordmark
import com.freepodcast.ui.components.StudioCircularIconButton
import com.freepodcast.ui.components.StudioFeedbackBanner
import com.freepodcast.ui.components.StudioHairlineDivider
import com.freepodcast.ui.components.StudioIcons
import com.freepodcast.ui.components.StudioPillChip
import com.freepodcast.ui.components.StudioSectionLabel
import com.freepodcast.ui.components.StudioUtilityPill
import com.freepodcast.ui.components.batteryGuidanceRes
import com.freepodcast.ui.components.formatCompactHoursMinutes
import com.freepodcast.ui.components.formatCompactStorageSize
import com.freepodcast.ui.components.labelRes
import com.freepodcast.ui.theme.StudioColors
import java.util.Locale
import kotlin.math.abs

private val SeekBackOptionsSeconds = listOf(10, 15, 30)
private val SeekForwardOptionsSeconds = listOf(15, 30, 45)
private val PlaybackSpeedOptions = listOf(
    1.0f to "1.0x",
    1.25f to "1.25x",
    1.5f to "1.5x",
)
private val SyncIntervalOptionsHours = listOf(6, 12, 24, 0)

/**
 * Full-height "OLED Amber Studio" settings modal bottom sheet.
 * Every optimization control pairs a clear control with plain-language help text
 * explaining its battery, mobile data, or signal-stability impact.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsModalSheet(
    settings: AppSettings,
    cacheSizeLabel: String,
    autoBackupStatus: AutoBackupStatus,
    listeningStats: ListeningStats,
    oemBatteryStatus: BatteryRestrictionStatus,
    settingsFeedbackMessage: String?,
    isBackupBusy: Boolean,
    onDismiss: () -> Unit,
    onDismissFeedback: () -> Unit,
    onSetWifiOnlyDownloadsAndSync: (Boolean) -> Unit,
    onSetBlockStreamingOnMobileData: (Boolean) -> Unit,
    onSetBufferProfile: (BufferProfile) -> Unit,
    onSetHardwareOffloadEnabled: (Boolean) -> Unit,
    onSetSkipSilenceEnabled: (Boolean) -> Unit,
    onSetVoiceBoostEnabled: (Boolean) -> Unit,
    onSetSeekBackSeconds: (Int) -> Unit,
    onSetSeekForwardSeconds: (Int) -> Unit,
    onSetDefaultPlaybackSpeed: (Float) -> Unit,
    onSetSyncIntervalHours: (Int) -> Unit,
    onSetGlobalAutoCleanup: (Boolean) -> Unit,
    onSetAutoBackupFrequency: (AutoBackupFrequency) -> Unit,
    onUpdateCloudBackupNow: () -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetHomeLayoutMode: (HomeLayoutMode) -> Unit,
    onSetHomeSortMode: (HomeSortMode) -> Unit,
    onClearCache: () -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onOpenLanguageSettings: () -> Unit,
    onUpdateContentLanguages: (Set<String>) -> Unit,
    onOpenBatterySettings: () -> Unit,
    diagnosticReportPreview: String?,
    onRequestDiagnosticReport: () -> Unit,
    onDismissDiagnosticReport: () -> Unit,
    onShareDiagnosticReport: (String) -> Unit,
    onCopyDiagnosticReport: (String) -> Unit,
    onClearDiagnosticLog: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showContentLanguagesDialog by remember { mutableStateOf(false) }
    val effectiveLanguages = remember(settings.contentLanguages, settings.useAllContentLanguages) {
        settings.effectiveContentLanguages()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Surface,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = StudioColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StudioCircularIconButton(
                    icon = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.label_close),
                    onClick = onDismiss,
                )
            }

            if (isBackupBusy) {
                LinearProgressIndicator(
                    color = StudioColors.Amber,
                    trackColor = StudioColors.Divider,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .padding(bottom = 8.dp),
                )
            }

            StudioFeedbackBanner(
                message = settingsFeedbackMessage,
                onDismiss = onDismissFeedback,
            )

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "hero", contentType = "settings_hero_card") {
                    SettingsHeroCalloutCard()
                }

                item(key = "oem_battery", contentType = "settings_battery_card") {
                    OemBatteryStatusCard(
                        status = oemBatteryStatus,
                        onOpenBatterySettings = onOpenBatterySettings,
                    )
                }

                item(key = "network", contentType = "settings_section_network") {
                    NetworkSectionCard(
                        settings = settings,
                        onSetWifiOnlyDownloadsAndSync = onSetWifiOnlyDownloadsAndSync,
                        onSetBlockStreamingOnMobileData = onSetBlockStreamingOnMobileData,
                        onSetBufferProfile = onSetBufferProfile,
                    )
                }

                item(key = "playback", contentType = "settings_section_playback") {
                    PlaybackSectionCard(
                        settings = settings,
                        onSetHardwareOffloadEnabled = onSetHardwareOffloadEnabled,
                        onSetSkipSilenceEnabled = onSetSkipSilenceEnabled,
                        onSetVoiceBoostEnabled = onSetVoiceBoostEnabled,
                        onSetSeekBackSeconds = onSetSeekBackSeconds,
                        onSetSeekForwardSeconds = onSetSeekForwardSeconds,
                        onSetDefaultPlaybackSpeed = onSetDefaultPlaybackSpeed,
                    )
                }

                item(key = "storage", contentType = "settings_section_storage") {
                    StorageSectionCard(
                        settings = settings,
                        cacheSizeLabel = cacheSizeLabel,
                        onSetSyncIntervalHours = onSetSyncIntervalHours,
                        onSetGlobalAutoCleanup = onSetGlobalAutoCleanup,
                        onClearCache = onClearCache,
                    )
                }

                item(key = "backup", contentType = "settings_section_backup") {
                    BackupSectionCard(
                        settings = settings,
                        autoBackupStatus = autoBackupStatus,
                        isBackupBusy = isBackupBusy,
                        onSetAutoBackupFrequency = onSetAutoBackupFrequency,
                        onUpdateCloudBackupNow = onUpdateCloudBackupNow,
                        onExportBackup = onExportBackup,
                        onRestoreBackup = onRestoreBackup,
                    )
                }

                item(key = "stats", contentType = "settings_section_stats") {
                    LocalStatsSectionCard(stats = listeningStats)
                }

                item(key = "appearance", contentType = "settings_section_appearance") {
                    AppearanceSectionCard(
                        settings = settings,
                        effectiveContentLanguages = effectiveLanguages,
                        onSetThemeMode = onSetThemeMode,
                        onSetHomeLayoutMode = onSetHomeLayoutMode,
                        onSetHomeSortMode = onSetHomeSortMode,
                        onOpenLanguageSettings = onOpenLanguageSettings,
                        onOpenContentLanguages = { showContentLanguagesDialog = true },
                    )
                }

                item(key = "diagnostics", contentType = "settings_section_diagnostics") {
                    DiagnosticsSectionCard(
                        onPreviewReport = onRequestDiagnosticReport,
                        onClearDiagnosticLog = onClearDiagnosticLog,
                    )
                }

                item(key = "about_legal", contentType = "settings_section_about") {
                    AboutLegalSectionCard()
                }
            }
        }
    }

    diagnosticReportPreview?.let { reportText ->
        DiagnosticReportPreviewDialog(
            reportText = reportText,
            onShare = {
                onShareDiagnosticReport(reportText)
                onDismissDiagnosticReport()
            },
            onCopy = { onCopyDiagnosticReport(reportText) },
            onDismiss = onDismissDiagnosticReport,
        )
    }

    if (showContentLanguagesDialog) {
        ContentLanguagesDialog(
            selectedLanguages = effectiveLanguages,
            onDismiss = { showContentLanguagesDialog = false },
            onApply = onUpdateContentLanguages,
        )
    }
}

@Composable
private fun OemBatteryStatusCard(
    status: BatteryRestrictionStatus,
    onOpenBatterySettings: () -> Unit,
) {
    if (status.shouldWarnUser) {
        val guidanceRes = status.vendor.batteryGuidanceRes()
        Surface(
            color = StudioColors.SurfaceElevated,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.65f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Surface(
                        color = StudioColors.AmberTint,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.35f)),
                        modifier = Modifier.size(32.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = StudioIcons.BatterySaver,
                                contentDescription = null,
                                tint = StudioColors.Amber,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.oem_battery_status_restricted),
                            style = MaterialTheme.typography.titleSmall,
                            color = StudioColors.TextPrimary,
                        )
                        Text(
                            text = stringResource(guidanceRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioColors.TextSecondary,
                        )
                    }
                }
                StudioUtilityPill(
                    label = stringResource(R.string.oem_battery_action_fix),
                    highlighted = true,
                    onClick = onOpenBatterySettings,
                )
            }
        }
    } else {
        Surface(
            color = StudioColors.OledBlack,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, StudioColors.Border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = StudioColors.Amber,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.oem_battery_status_ok),
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SettingsHeroCalloutCard() {
    Surface(
        color = StudioColors.SurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StudioBrandWordmark(markSize = 30.dp)
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Surface(
                    color = StudioColors.AmberTint,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.35f)),
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = StudioIcons.BatterySaver,
                            contentDescription = null,
                            tint = StudioColors.Amber,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_hero_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioColors.TextPrimary,
                    )
                    Text(
                        text = stringResource(R.string.settings_hero_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioColors.TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun NetworkSectionCard(
    settings: AppSettings,
    onSetWifiOnlyDownloadsAndSync: (Boolean) -> Unit,
    onSetBlockStreamingOnMobileData: (Boolean) -> Unit,
    onSetBufferProfile: (BufferProfile) -> Unit,
) {
    SettingsSectionBlock(title = stringResource(R.string.settings_section_network)) {
        SettingsSwitchRow(
            title = stringResource(R.string.settings_wifi_only_title),
            help = stringResource(R.string.settings_wifi_only_help),
            checked = settings.wifiOnlyDownloadsAndSync,
            onCheckedChange = onSetWifiOnlyDownloadsAndSync,
        )
        StudioHairlineDivider()
        SettingsSwitchRow(
            title = stringResource(R.string.settings_block_mobile_stream_title),
            help = stringResource(R.string.settings_block_mobile_stream_help),
            checked = settings.blockStreamingOnMobileData,
            onCheckedChange = onSetBlockStreamingOnMobileData,
        )
        StudioHairlineDivider()
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_buffer_title),
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
            )
            SettingsChipWrapRow {
                BufferProfile.entries.forEach { profile ->
                    StudioPillChip(
                        label = stringResource(profile.labelRes()),
                        selected = settings.bufferProfile == profile,
                        onClick = { onSetBufferProfile(profile) },
                    )
                }
            }
            val bufferHelpRes = when (settings.bufferProfile) {
                BufferProfile.BATTERY_SAVER -> R.string.settings_buffer_battery_help
                BufferProfile.LOW_COVERAGE -> R.string.settings_buffer_low_coverage_help
                BufferProfile.LOW_DATA -> R.string.settings_buffer_low_data_help
            }
            val bufferSpecRes = when (settings.bufferProfile) {
                BufferProfile.BATTERY_SAVER -> R.string.settings_buffer_battery_spec
                BufferProfile.LOW_COVERAGE -> R.string.settings_buffer_low_coverage_spec
                BufferProfile.LOW_DATA -> R.string.settings_buffer_low_data_spec
            }
            Surface(
                color = StudioColors.SurfaceElevated,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(bufferSpecRes),
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioColors.Amber,
                    )
                    Text(
                        text = stringResource(bufferHelpRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioColors.TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaybackSectionCard(
    settings: AppSettings,
    onSetHardwareOffloadEnabled: (Boolean) -> Unit,
    onSetSkipSilenceEnabled: (Boolean) -> Unit,
    onSetVoiceBoostEnabled: (Boolean) -> Unit,
    onSetSeekBackSeconds: (Int) -> Unit,
    onSetSeekForwardSeconds: (Int) -> Unit,
    onSetDefaultPlaybackSpeed: (Float) -> Unit,
) {
    SettingsSectionBlock(title = stringResource(R.string.settings_section_playback)) {
        SettingsSwitchRow(
            title = stringResource(R.string.settings_offload_title),
            help = stringResource(R.string.settings_offload_help),
            checked = settings.hardwareOffloadEnabled,
            onCheckedChange = onSetHardwareOffloadEnabled,
        )
        StudioHairlineDivider()
        SettingsSwitchRow(
            title = stringResource(R.string.settings_skip_silence_title),
            help = stringResource(R.string.settings_skip_silence_help),
            checked = settings.skipSilenceEnabled,
            onCheckedChange = onSetSkipSilenceEnabled,
        )
        StudioHairlineDivider()
        SettingsSwitchRow(
            title = stringResource(R.string.settings_voice_boost_title),
            help = stringResource(R.string.settings_voice_boost_help),
            checked = settings.voiceBoostEnabled,
            onCheckedChange = onSetVoiceBoostEnabled,
        )
        StudioHairlineDivider()
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_seek_back_title),
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
            )
            SettingsChipWrapRow {
                SeekBackOptionsSeconds.forEach { seconds ->
                    StudioPillChip(
                        label = stringResource(R.string.settings_seconds_short, seconds),
                        selected = settings.seekBackSeconds == seconds,
                        onClick = { onSetSeekBackSeconds(seconds) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.settings_seek_forward_title),
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
            )
            SettingsChipWrapRow {
                SeekForwardOptionsSeconds.forEach { seconds ->
                    StudioPillChip(
                        label = stringResource(R.string.settings_seconds_short, seconds),
                        selected = settings.seekForwardSeconds == seconds,
                        onClick = { onSetSeekForwardSeconds(seconds) },
                    )
                }
            }
            Text(
                text = stringResource(R.string.settings_seek_help),
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.TextSecondary,
            )
        }
        StudioHairlineDivider()
        SettingsChipSelectorBlock(
            title = stringResource(R.string.settings_default_speed_title),
            help = stringResource(R.string.settings_default_speed_help),
        ) {
            PlaybackSpeedOptions.forEach { (speed, label) ->
                StudioPillChip(
                    label = label,
                    selected = abs(settings.defaultPlaybackSpeed - speed) < 0.01f,
                    onClick = { onSetDefaultPlaybackSpeed(speed) },
                )
            }
        }
    }
}

@Composable
private fun StorageSectionCard(
    settings: AppSettings,
    cacheSizeLabel: String,
    onSetSyncIntervalHours: (Int) -> Unit,
    onSetGlobalAutoCleanup: (Boolean) -> Unit,
    onClearCache: () -> Unit,
) {
    SettingsSectionBlock(title = stringResource(R.string.settings_section_storage)) {
        SettingsChipSelectorBlock(
            title = stringResource(R.string.settings_sync_interval_title),
            help = stringResource(R.string.settings_sync_interval_help),
        ) {
            SyncIntervalOptionsHours.forEach { hours ->
                val label = if (hours == 0) {
                    stringResource(R.string.settings_sync_manual)
                } else {
                    stringResource(R.string.settings_sync_hours, hours)
                }
                StudioPillChip(
                    label = label,
                    selected = settings.syncIntervalHours == hours,
                    onClick = { onSetSyncIntervalHours(hours) },
                )
            }
        }
        StudioHairlineDivider()
        SettingsSwitchRow(
            title = stringResource(R.string.settings_auto_cleanup_title),
            help = stringResource(R.string.settings_auto_cleanup_help),
            checked = settings.globalAutoCleanup,
            onCheckedChange = onSetGlobalAutoCleanup,
        )
        StudioHairlineDivider()
        SettingsActionRow(
            title = stringResource(R.string.settings_clear_cache_title),
            help = stringResource(R.string.settings_clear_cache_help, cacheSizeLabel),
            actionLabel = stringResource(R.string.settings_clear_cache_action),
            onActionClick = onClearCache,
        )
    }
}

@Composable
private fun BackupSectionCard(
    settings: AppSettings,
    autoBackupStatus: AutoBackupStatus,
    isBackupBusy: Boolean,
    onSetAutoBackupFrequency: (AutoBackupFrequency) -> Unit,
    onUpdateCloudBackupNow: () -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
) {
    val context = LocalContext.current
    val formattedLastBackup = remember(autoBackupStatus.lastBackupAtMs, context) {
        if (autoBackupStatus.lastBackupAtMs <= 0L) {
            null
        } else {
            DateUtils.formatDateTime(
                context,
                autoBackupStatus.lastBackupAtMs,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
            )
        }
    }
    val formattedSize = remember(autoBackupStatus.sizeBytes) {
        formatCompactStorageSize(autoBackupStatus.sizeBytes)
    }

    SettingsSectionBlock(title = stringResource(R.string.settings_section_backup)) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_auto_backup_title),
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
            )
            SettingsChipWrapRow {
                AutoBackupFrequency.entries.forEach { freq ->
                    val labelRes = when (freq) {
                        AutoBackupFrequency.OFF -> R.string.settings_auto_backup_off
                        AutoBackupFrequency.WEEKLY -> R.string.settings_auto_backup_weekly
                        AutoBackupFrequency.DAILY -> R.string.settings_auto_backup_daily
                    }
                    StudioPillChip(
                        label = stringResource(labelRes),
                        selected = settings.autoBackupFrequency == freq,
                        onClick = { onSetAutoBackupFrequency(freq) },
                    )
                }
            }
            Text(
                text = stringResource(R.string.settings_auto_backup_help),
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.TextSecondary,
            )

            Surface(
                color = StudioColors.SurfaceElevated,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(
                    1.dp,
                    if (autoBackupStatus.exists) {
                        StudioColors.Amber.copy(alpha = 0.35f)
                    } else {
                        StudioColors.Border
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (autoBackupStatus.exists) {
                                R.string.settings_auto_backup_ready
                            } else {
                                R.string.settings_auto_backup_none
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (autoBackupStatus.exists) StudioColors.Amber else StudioColors.TextSecondary,
                    )
                    if (autoBackupStatus.exists && formattedLastBackup != null) {
                        Text(
                            text = stringResource(
                                R.string.settings_auto_backup_details,
                                formattedLastBackup,
                                formattedSize,
                                autoBackupStatus.showsCount,
                                autoBackupStatus.bookmarksCount,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioColors.TextSecondary,
                        )
                    } else if (settings.autoBackupFrequency != AutoBackupFrequency.OFF) {
                        Text(
                            text = stringResource(R.string.settings_auto_backup_pending),
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioColors.TextSecondary,
                        )
                    }
                    if (!isBackupBusy) {
                        StudioUtilityPill(
                            label = stringResource(R.string.settings_auto_backup_now),
                            leadingIcon = StudioIcons.CloudUpload,
                            highlighted = !autoBackupStatus.exists,
                            onClick = onUpdateCloudBackupNow,
                        )
                    }
                }
            }
        }
        StudioHairlineDivider()
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_backup_title),
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
            )
            Text(
                text = stringResource(R.string.settings_backup_help),
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.TextSecondary,
            )
            SettingsChipWrapRow {
                StudioUtilityPill(
                    label = stringResource(R.string.settings_backup_export),
                    leadingIcon = StudioIcons.Upload,
                    highlighted = true,
                    onClick = onExportBackup,
                )
                StudioUtilityPill(
                    label = stringResource(R.string.settings_backup_import),
                    leadingIcon = StudioIcons.Download,
                    onClick = onRestoreBackup,
                )
            }
        }
    }
}

@Composable
private fun LocalStatsSectionCard(
    stats: ListeningStats,
) {
    val listenedText = remember(stats.totalListenedMs) {
        formatCompactHoursMinutes((stats.totalListenedMs / 60_000L).coerceAtLeast(0L))
    }
    val savedText = remember(stats.timeSavedMs) {
        formatCompactHoursMinutes((stats.timeSavedMs / 60_000L).coerceAtLeast(0L))
    }

    SettingsSectionBlock(title = stringResource(R.string.settings_section_stats)) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsChipWrapRow {
                Surface(
                    color = StudioColors.SurfaceElevated,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, StudioColors.Border),
                ) {
                    Text(
                        text = stringResource(R.string.settings_stats_listened, listenedText),
                        style = MaterialTheme.typography.labelLarge,
                        color = StudioColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Surface(
                    color = StudioColors.AmberTint,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.45f)),
                ) {
                    Text(
                        text = stringResource(R.string.settings_stats_saved, savedText),
                        style = MaterialTheme.typography.labelLarge,
                        color = StudioColors.Amber,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            Text(
                text = stringResource(R.string.settings_stats_help),
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun AppearanceSectionCard(
    settings: AppSettings,
    effectiveContentLanguages: Set<String>,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetHomeLayoutMode: (HomeLayoutMode) -> Unit,
    onSetHomeSortMode: (HomeSortMode) -> Unit,
    onOpenLanguageSettings: () -> Unit,
    onOpenContentLanguages: () -> Unit,
) {
    SettingsSectionBlock(title = stringResource(R.string.settings_section_appearance)) {
        SettingsChipSelectorBlock(
            title = stringResource(R.string.settings_theme_title),
            help = stringResource(R.string.settings_theme_help),
        ) {
            AppThemeMode.entries.forEach { mode ->
                val labelRes = when (mode) {
                    AppThemeMode.OLED_BLACK -> R.string.settings_theme_oled
                    AppThemeMode.LIGHT -> R.string.settings_theme_light
                    AppThemeMode.SYSTEM -> R.string.settings_theme_system
                }
                StudioPillChip(
                    label = stringResource(labelRes),
                    selected = settings.themeMode == mode,
                    onClick = { onSetThemeMode(mode) },
                )
            }
        }
        StudioHairlineDivider()
        SettingsChipSelectorBlock(
            title = stringResource(R.string.home_layout_title),
            help = stringResource(R.string.home_layout_help),
        ) {
            HomeLayoutMode.entries.forEach { mode ->
                val labelRes = when (mode) {
                    HomeLayoutMode.GRID -> R.string.home_layout_grid
                    HomeLayoutMode.COMPACT_GRID -> R.string.home_layout_compact
                    HomeLayoutMode.LIST -> R.string.home_layout_list
                }
                StudioPillChip(
                    label = stringResource(labelRes),
                    selected = settings.homeLayoutMode == mode,
                    onClick = { onSetHomeLayoutMode(mode) },
                )
            }
        }
        StudioHairlineDivider()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.home_sort_title),
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
            )
            SettingsChipWrapRow {
                HomeSortMode.entries.forEach { mode ->
                    val labelRes = when (mode) {
                        HomeSortMode.CUSTOM -> R.string.home_sort_custom
                        HomeSortMode.ALPHABETICAL -> R.string.home_sort_alpha
                        HomeSortMode.FAVORITES_FIRST -> R.string.home_sort_favorites
                        HomeSortMode.RECENTLY_ADDED -> R.string.home_sort_recent
                    }
                    StudioPillChip(
                        label = stringResource(labelRes),
                        selected = settings.homeSortMode == mode,
                        onClick = { onSetHomeSortMode(mode) },
                    )
                }
            }
        }
        StudioHairlineDivider()
        SettingsActionRow(
            title = stringResource(R.string.settings_language_title),
            help = stringResource(R.string.settings_language_help),
            actionLabel = stringResource(R.string.settings_language_action),
            onActionClick = onOpenLanguageSettings,
        )
        StudioHairlineDivider()
        val allLanguagesLabel = stringResource(R.string.content_languages_all)
        val contentLanguagesSummary = remember(effectiveContentLanguages, allLanguagesLabel) {
            if (effectiveContentLanguages.isEmpty()) {
                allLanguagesLabel
            } else {
                effectiveContentLanguages
                    .sorted()
                    .joinToString(" · ") { code ->
                        ContentLanguageFilter.optionFor(code)?.nativeName ?: code.uppercase(Locale.ROOT)
                    }
            }
        }
        SettingsActionRow(
            title = stringResource(R.string.settings_content_languages_title),
            help = contentLanguagesSummary,
            actionLabel = stringResource(R.string.settings_language_action),
            onActionClick = onOpenContentLanguages,
        )
    }
}

@Composable
private fun DiagnosticsSectionCard(
    onPreviewReport: () -> Unit,
    onClearDiagnosticLog: () -> Unit,
) {
    SettingsSectionBlock(
        title = stringResource(R.string.settings_section_diagnostics),
        titleIcon = StudioIcons.BugReport,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_diagnostics_help),
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.TextSecondary,
            )
            SettingsChipWrapRow {
                StudioUtilityPill(
                    label = stringResource(R.string.action_preview_report),
                    leadingIcon = StudioIcons.BugReport,
                    highlighted = true,
                    onClick = onPreviewReport,
                )
                StudioUtilityPill(
                    label = stringResource(R.string.action_clear_diagnostics),
                    leadingIcon = StudioIcons.DeleteOutline,
                    onClick = onClearDiagnosticLog,
                )
            }
        }
    }
}

@Composable
private fun AboutLegalSectionCard() {
    val uriHandler = LocalUriHandler.current
    SettingsSectionBlock(
        title = stringResource(R.string.settings_about_title),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${stringResource(R.string.app_name)} · ${
                    stringResource(R.string.settings_about_version, OkHttpFactory.APP_VERSION)
                }",
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
            )
            Text(
                text = stringResource(R.string.settings_about_privacy_zero),
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.Amber,
            )
            OutlinedButton(
                onClick = {
                    runCatching { uriHandler.openUri(OkHttpFactory.PRIVACY_POLICY_URL) }
                },
                shape = CircleShape,
                border = BorderStroke(1.dp, StudioColors.Border),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = StudioColors.SurfaceElevated,
                    contentColor = StudioColors.TextPrimary,
                ),
            ) {
                Text(
                    text = stringResource(R.string.settings_privacy_policy),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        StudioHairlineDivider()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_open_credits_title),
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
            )
            Text(
                text = stringResource(R.string.settings_open_credits_body),
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun DiagnosticReportPreviewDialog(
    reportText: String,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Surface,
        titleContentColor = StudioColors.TextPrimary,
        textContentColor = StudioColors.TextPrimary,
        title = {
            Text(
                text = stringResource(R.string.dialog_report_title),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    color = StudioColors.OledBlack,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, StudioColors.Border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                ) {
                    SelectionContainer {
                        Text(
                            text = reportText,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = StudioColors.TextPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        )
                    }
                }
                Button(
                    onClick = onShare,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioColors.Amber,
                        contentColor = StudioColors.OnAmber,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.action_share_report),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                OutlinedButton(
                    onClick = onCopy,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, StudioColors.Border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = StudioColors.SurfaceElevated,
                        contentColor = StudioColors.TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.action_copy_report),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = StudioColors.TextSecondary),
            ) {
                Text(stringResource(R.string.label_close))
            }
        },
    )
}

@Composable
private fun SettingsSectionBlock(
    title: String,
    titleIcon: ImageVector? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (titleIcon != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = titleIcon,
                    contentDescription = null,
                    tint = StudioColors.Amber,
                    modifier = Modifier.size(14.dp),
                )
                StudioSectionLabel(text = title)
            }
        } else {
            StudioSectionLabel(text = title)
        }
        Surface(
            color = StudioColors.OledBlack,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, StudioColors.Border),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = content,
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    help: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
            )
            Text(
                text = help,
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.TextSecondary,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = StudioColors.OnAmber,
                checkedTrackColor = StudioColors.Amber,
                uncheckedThumbColor = StudioColors.TextSecondary,
                uncheckedTrackColor = StudioColors.Surface,
                uncheckedBorderColor = StudioColors.Border,
            ),
        )
    }
}

@Composable
private fun SettingsChipSelectorBlock(
    title: String,
    help: String,
    chips: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = StudioColors.TextPrimary,
        )
        SettingsChipWrapRow(content = chips)
        Text(
            text = help,
            style = MaterialTheme.typography.bodySmall,
            color = StudioColors.TextSecondary,
        )
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    help: String,
    actionLabel: String,
    onActionClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = StudioColors.TextPrimary,
            )
            Text(
                text = help,
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.TextSecondary,
            )
        }
        StudioUtilityPill(
            label = actionLabel,
            onClick = onActionClick,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsChipWrapRow(
    content: @Composable () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}
