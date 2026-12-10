package com.freepodcast.core.backup

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.room.withTransaction
import com.freepodcast.core.settings.AppSettings
import com.freepodcast.core.settings.AppSettingsRepository
import com.freepodcast.core.settings.AppThemeMode
import com.freepodcast.core.settings.BufferProfile
import com.freepodcast.data.local.db.FreePodcastDatabase
import com.freepodcast.data.local.db.entity.BookmarkEntity
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

@Serializable
data class FreePodcastBackupPayload(
    val version: Int = BACKUP_SCHEMA_VERSION,
    val exportedAt: Long = 0L,
    val settings: BackupSettings = BackupSettings(),
    val subscriptions: List<BackupSubscription> = emptyList(),
    val episodeProgress: List<BackupEpisodeProgress> = emptyList(),
    val bookmarks: List<BackupBookmark> = emptyList(),
) {
    companion object {
        const val BACKUP_SCHEMA_VERSION = 1
    }
}

@Serializable
data class BackupSettings(
    val wifiOnlyDownloadsAndSync: Boolean = true,
    val blockStreamingOnMobileData: Boolean = false,
    val bufferProfile: String = BufferProfile.BATTERY_SAVER.name,
    val hardwareOffloadEnabled: Boolean = true,
    val skipSilenceEnabled: Boolean = false,
    val voiceBoostEnabled: Boolean = false,
    val seekBackSeconds: Int = 15,
    val seekForwardSeconds: Int = 30,
    val defaultPlaybackSpeed: Float = 1.0f,
    val syncIntervalHours: Int = 12,
    val globalAutoCleanup: Boolean = true,
    val themeMode: String = AppThemeMode.OLED_BLACK.name,
)

@Serializable
data class BackupSubscription(
    val sourceType: String = SourceType.PODCAST.name,
    val title: String,
    val author: String = "",
    val description: String = "",
    val feedUrl: String,
    val streamUrl: String? = null,
    val artworkUrl: String? = null,
    val websiteUrl: String? = null,
    val autoCleanupPlayed: Boolean = true,
    val autoDownloadNew: Boolean = false,
    val isFavorite: Boolean = false,
)

@Serializable
data class BackupEpisodeProgress(
    val subscriptionFeedUrl: String,
    val episodeGuid: String,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlayed: Boolean = false,
    val lastPlayedAt: Long? = null,
)

@Serializable
data class BackupBookmark(
    val subscriptionFeedUrl: String,
    val episodeGuid: String,
    val positionMs: Long,
    val note: String = "",
    val createdAt: Long = 0L,
)

/**
 * Full local JSON backup & restore for settings, subscriptions, episode playback progress,
 * and episode bookmarks.
 */
class FullBackupManager(context: Context) {

    private val appContext = context.applicationContext
    private val db = FreePodcastDatabase.getInstance(appContext)
    private val subscriptionDao = db.subscriptionDao()
    private val episodeDao = db.episodeDao()
    private val bookmarkDao = db.bookmarkDao()
    private val settingsRepo = AppSettingsRepository.getInstance(appContext)

    suspend fun exportBackupToDownloads(
        fileName: String = DEFAULT_BACKUP_FILENAME,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = File(fileName).name.ifBlank { DEFAULT_BACKUP_FILENAME }
            val payload = buildBackupPayload()
            val jsonText = backupJson.encodeToString(FreePodcastBackupPayload.serializer(), payload)
            writeBackupToDownloads(safeName, jsonText)
        }
    }

    suspend fun restoreBackupFromUri(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val rawJson = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                readTextWithLimit(stream, MAX_BACKUP_BYTES)
            } ?: error("Unable to open backup file")

            if (rawJson.isBlank()) {
                error("Backup file is empty")
            }

            val payload = backupJson.decodeFromString(FreePodcastBackupPayload.serializer(), rawJson)
            if (payload.version <= 0) {
                error("Unsupported backup version: ${payload.version}")
            }

            db.withTransaction {
                restoreSubscriptions(payload.subscriptions)
                val subscriptionIdByFeedUrl = subscriptionDao.getAll()
                    .associate { it.feedUrl to it.id }
                restoreEpisodeProgress(payload.episodeProgress, subscriptionIdByFeedUrl)
                restoreBookmarks(payload.bookmarks, subscriptionIdByFeedUrl)
            }

            restoreSettings(payload.settings)
            payload.subscriptions.size
        }
    }

    private suspend fun buildBackupPayload(): FreePodcastBackupPayload {
        val subscriptions = subscriptionDao.getAll()
        val progressSnapshots = episodeDao.getProgressSnapshots()
        val bookmarks = bookmarkDao.getAll()
        val currentSettings = settingsRepo.settings.value

        val feedUrlBySubId = subscriptions.associate { it.id to it.feedUrl }
        val episodeKeyById = HashMap<Long, Pair<String, String>>(
            progressSnapshots.size + bookmarks.size,
        )

        val exportedProgress = progressSnapshots.mapNotNull { snapshot ->
            val feedUrl = feedUrlBySubId[snapshot.subscriptionId] ?: return@mapNotNull null
            episodeKeyById[snapshot.episodeId] = feedUrl to snapshot.guid
            BackupEpisodeProgress(
                subscriptionFeedUrl = feedUrl,
                episodeGuid = snapshot.guid,
                positionMs = snapshot.positionMs,
                durationMs = snapshot.durationMs,
                isPlayed = snapshot.isPlayed,
                lastPlayedAt = snapshot.lastPlayedAt,
            )
        }

        val missingEpisodeIds = bookmarks.asSequence()
            .map { it.episodeId }
            .filter { it !in episodeKeyById }
            .distinct()
            .toList()

        missingEpisodeIds.chunked(SQL_BATCH_LIMIT).forEach { batch ->
            episodeDao.getEpisodesByIds(batch).forEach { episode ->
                val feedUrl = feedUrlBySubId[episode.subscriptionId] ?: return@forEach
                episodeKeyById[episode.id] = feedUrl to episode.guid
            }
        }

        val exportedBookmarks = bookmarks.mapNotNull { bookmark ->
            val (feedUrl, guid) = episodeKeyById[bookmark.episodeId] ?: return@mapNotNull null
            BackupBookmark(
                subscriptionFeedUrl = feedUrl,
                episodeGuid = guid,
                positionMs = bookmark.positionMs,
                note = bookmark.note,
                createdAt = bookmark.createdAt,
            )
        }

        val exportedSubscriptions = subscriptions.map { sub ->
            BackupSubscription(
                sourceType = sub.sourceType.name,
                title = sub.title,
                author = sub.author,
                description = sub.description,
                feedUrl = sub.feedUrl,
                streamUrl = sub.streamUrl,
                artworkUrl = sub.artworkUrl,
                websiteUrl = sub.websiteUrl,
                autoCleanupPlayed = sub.autoCleanupPlayed,
                autoDownloadNew = sub.autoDownloadNew,
                isFavorite = sub.isFavorite,
            )
        }

        return FreePodcastBackupPayload(
            version = FreePodcastBackupPayload.BACKUP_SCHEMA_VERSION,
            exportedAt = System.currentTimeMillis(),
            settings = currentSettings.toBackupSettings(),
            subscriptions = exportedSubscriptions,
            episodeProgress = exportedProgress,
            bookmarks = exportedBookmarks,
        )
    }

    private fun writeBackupToDownloads(safeName: String, jsonText: String): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, JSON_MIME_TYPE)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = appContext.contentResolver
            val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create backup file in Downloads")
            try {
                val outputStream = resolver.openOutputStream(itemUri)
                    ?: error("Could not open output stream in Downloads")
                outputStream.writer(Charsets.UTF_8).buffered(JSON_BUFFER_BYTES).use { writer ->
                    writer.write(jsonText)
                }
                val publishValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(itemUri, publishValues, null, null)
                safeName
            } catch (t: Throwable) {
                resolver.delete(itemUri, null, null)
                throw t
            }
        } else {
            val downloadsDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: File(appContext.filesDir, "downloads")
            downloadsDir.mkdirs()
            val outFile = File(downloadsDir, safeName)
            outFile.outputStream().writer(Charsets.UTF_8).buffered(JSON_BUFFER_BYTES).use { writer ->
                writer.write(jsonText)
            }
            outFile.absolutePath
        }
    }

    private suspend fun restoreSubscriptions(subscriptions: List<BackupSubscription>) {
        if (subscriptions.isEmpty()) return

        val existingByFeedUrl = subscriptionDao.getAll().associateBy { it.feedUrl }
        val uniqueBackupSubs = subscriptions
            .filter { it.feedUrl.isNotBlank() }
            .distinctBy { it.feedUrl }

        val toInsert = ArrayList<SubscriptionEntity>()
        uniqueBackupSubs.forEach { sub ->
            val existing = existingByFeedUrl[sub.feedUrl]
            if (existing == null) {
                toInsert.add(
                    SubscriptionEntity(
                        sourceType = parseEnum(sub.sourceType, SourceType.PODCAST),
                        title = sub.title,
                        author = sub.author,
                        description = sub.description,
                        feedUrl = sub.feedUrl,
                        streamUrl = sub.streamUrl,
                        artworkUrl = sub.artworkUrl,
                        websiteUrl = sub.websiteUrl,
                        autoCleanupPlayed = sub.autoCleanupPlayed,
                        autoDownloadNew = sub.autoDownloadNew,
                        isFavorite = sub.isFavorite,
                    ),
                )
            } else {
                if (existing.isFavorite != sub.isFavorite) {
                    subscriptionDao.setFavorite(existing.id, sub.isFavorite)
                }
                if (existing.autoCleanupPlayed != sub.autoCleanupPlayed) {
                    subscriptionDao.setAutoCleanup(existing.id, sub.autoCleanupPlayed)
                }
                if (existing.autoDownloadNew != sub.autoDownloadNew) {
                    subscriptionDao.setAutoDownloadNew(existing.id, sub.autoDownloadNew)
                }
            }
        }

        toInsert.chunked(BATCH_INSERT_SIZE).forEach { batch ->
            subscriptionDao.insertAll(batch)
        }
    }

    private suspend fun restoreEpisodeProgress(
        progressList: List<BackupEpisodeProgress>,
        subscriptionIdByFeedUrl: Map<String, Long>,
    ) {
        if (progressList.isEmpty()) return

        progressList.asSequence()
            .filter { it.subscriptionFeedUrl.isNotBlank() && it.episodeGuid.isNotBlank() }
            .chunked(BATCH_INSERT_SIZE)
            .forEach { batch ->
                batch.forEach { progress ->
                    val subId = subscriptionIdByFeedUrl[progress.subscriptionFeedUrl]
                        ?: return@forEach
                    episodeDao.restoreProgress(
                        subscriptionId = subId,
                        guid = progress.episodeGuid,
                        positionMs = progress.positionMs.coerceAtLeast(0L),
                        durationMs = progress.durationMs.coerceAtLeast(0L),
                        isPlayed = progress.isPlayed,
                        playedAt = progress.lastPlayedAt,
                    )
                }
            }
    }

    private suspend fun restoreBookmarks(
        bookmarks: List<BackupBookmark>,
        subscriptionIdByFeedUrl: Map<String, Long>,
    ) {
        if (bookmarks.isEmpty()) return

        val existingKeys = bookmarkDao.getAll()
            .mapTo(HashSet()) { Triple(it.episodeId, it.positionMs, it.note) }
        val toInsert = ArrayList<BookmarkEntity>()

        val bookmarksByFeed = bookmarks
            .filter { it.subscriptionFeedUrl.isNotBlank() && it.episodeGuid.isNotBlank() }
            .groupBy { it.subscriptionFeedUrl }

        bookmarksByFeed.forEach { (feedUrl, feedBookmarks) ->
            val subId = subscriptionIdByFeedUrl[feedUrl] ?: return@forEach
            val distinctGuids = feedBookmarks.map { it.episodeGuid }.distinct()
            val episodeIdByGuid = HashMap<String, Long>(distinctGuids.size)

            distinctGuids.chunked(SQL_BATCH_LIMIT).forEach { guidsChunk ->
                episodeDao.getBySubscriptionAndGuids(subId, guidsChunk).forEach { episode ->
                    episodeIdByGuid[episode.guid] = episode.id
                }
            }

            feedBookmarks.forEach { bookmark ->
                val episodeId = episodeIdByGuid[bookmark.episodeGuid] ?: return@forEach
                val safePositionMs = bookmark.positionMs.coerceAtLeast(0L)
                val key = Triple(episodeId, safePositionMs, bookmark.note)
                if (existingKeys.add(key)) {
                    toInsert.add(
                        BookmarkEntity(
                            episodeId = episodeId,
                            positionMs = safePositionMs,
                            note = bookmark.note,
                            createdAt = if (bookmark.createdAt > 0L) {
                                bookmark.createdAt
                            } else {
                                System.currentTimeMillis()
                            },
                        ),
                    )
                }
            }
        }

        toInsert.chunked(BATCH_INSERT_SIZE).forEach { batch ->
            bookmarkDao.insertAll(batch)
        }
    }

    private fun restoreSettings(settings: BackupSettings) {
        val defaults = AppSettings()
        settingsRepo.setWifiOnlyDownloadsAndSync(settings.wifiOnlyDownloadsAndSync)
        settingsRepo.setBlockStreamingOnMobileData(settings.blockStreamingOnMobileData)
        settingsRepo.setBufferProfile(parseEnum(settings.bufferProfile, defaults.bufferProfile))
        settingsRepo.setHardwareOffloadEnabled(settings.hardwareOffloadEnabled)
        settingsRepo.setSkipSilenceEnabled(settings.skipSilenceEnabled)
        settingsRepo.setVoiceBoostEnabled(settings.voiceBoostEnabled)
        settingsRepo.setSeekBackSeconds(settings.seekBackSeconds)
        settingsRepo.setSeekForwardSeconds(settings.seekForwardSeconds)
        settingsRepo.setDefaultPlaybackSpeed(settings.defaultPlaybackSpeed)
        settingsRepo.setSyncIntervalHours(settings.syncIntervalHours)
        settingsRepo.setGlobalAutoCleanup(settings.globalAutoCleanup)
        settingsRepo.setThemeMode(parseEnum(settings.themeMode, defaults.themeMode))
    }

    private fun AppSettings.toBackupSettings(): BackupSettings = BackupSettings(
        wifiOnlyDownloadsAndSync = wifiOnlyDownloadsAndSync,
        blockStreamingOnMobileData = blockStreamingOnMobileData,
        bufferProfile = bufferProfile.name,
        hardwareOffloadEnabled = hardwareOffloadEnabled,
        skipSilenceEnabled = skipSilenceEnabled,
        voiceBoostEnabled = voiceBoostEnabled,
        seekBackSeconds = seekBackSeconds,
        seekForwardSeconds = seekForwardSeconds,
        defaultPlaybackSpeed = defaultPlaybackSpeed,
        syncIntervalHours = syncIntervalHours,
        globalAutoCleanup = globalAutoCleanup,
        themeMode = themeMode.name,
    )

    private fun readTextWithLimit(inputStream: InputStream, maxBytes: Int): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var totalBytes = 0
        while (true) {
            val bytesRead = inputStream.read(buffer)
            if (bytesRead == -1) break
            totalBytes += bytesRead
            if (totalBytes > maxBytes) {
                error("Backup file exceeds maximum allowed size")
            }
            output.write(buffer, 0, bytesRead)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    companion object {
        private const val DEFAULT_BACKUP_FILENAME = "freepodcast_backup.json"
        private const val JSON_MIME_TYPE = "application/json"
        private const val JSON_BUFFER_BYTES = 32 * 1024
        private const val STREAM_BUFFER_BYTES = 32 * 1024
        private const val MAX_BACKUP_BYTES = 10 * 1024 * 1024
        private const val SQL_BATCH_LIMIT = 500
        private const val BATCH_INSERT_SIZE = 250

        private val backupJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = false
        }
    }
}
