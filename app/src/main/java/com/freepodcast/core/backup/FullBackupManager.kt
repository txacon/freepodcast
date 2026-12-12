package com.freepodcast.core.backup

import android.app.backup.BackupManager
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.room.withTransaction
import com.freepodcast.core.network.BoundedInputStream
import com.freepodcast.core.settings.AppSettings
import com.freepodcast.core.settings.AppSettingsRepository
import com.freepodcast.core.settings.AppThemeMode
import com.freepodcast.core.settings.AutoBackupFrequency
import com.freepodcast.core.settings.BufferProfile
import com.freepodcast.core.settings.HomeLayoutMode
import com.freepodcast.core.settings.HomeSortMode
import com.freepodcast.data.local.db.FreePodcastDatabase
import com.freepodcast.data.local.db.entity.BookmarkEntity
import com.freepodcast.data.local.db.entity.EpisodeEntity
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.playback.EpisodePlaybackBoundsPolicy
import com.freepodcast.playback.SleepTimerPreferencePolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

@Serializable
data class FreePodcastBackupPayload(
    val version: Int = BACKUP_SCHEMA_VERSION,
    val exportedAt: Long = 0L,
    val settings: BackupSettings = BackupSettings(),
    val subscriptions: List<BackupSubscription> = emptyList(),
    val episodeProgress: List<BackupEpisodeProgress> = emptyList(),
    val bookmarks: List<BackupBookmark> = emptyList(),
    val episodeStubs: List<BackupEpisodeStub> = emptyList(),
) {
    companion object {
        const val BACKUP_SCHEMA_VERSION = 2
    }
}

@Serializable
data class BackupEpisodeStub(
    val subscriptionFeedUrl: String,
    val guid: String,
    val title: String,
    val audioUrl: String,
    val mimeType: String = "audio/mpeg",
    val durationMs: Long = 0L,
    val publishedAt: Long = 0L,
    val artworkUrl: String? = null,
)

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
    val autoBackupFrequency: String = AutoBackupFrequency.WEEKLY.name,
    val homeLayoutMode: String = HomeLayoutMode.GRID.name,
    val homeSortMode: String = HomeSortMode.CUSTOM.name,
    val contentLanguages: List<String> = emptyList(),
    val useAllContentLanguages: Boolean = false,
    val lastSleepTimerMinutes: Int = SleepTimerPreferencePolicy.DEFAULT_MINUTES,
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
    val preferredSpeed: Float? = null,
    val customOrder: Int = 0,
    val isPrivate: Boolean = false,
    val skipIntroSec: Int = 0,
    val skipOutroSec: Int = 0,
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

data class AutoBackupStatus(
    val exists: Boolean = false,
    val lastBackupAtMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val showsCount: Int = 0,
    val bookmarksCount: Int = 0,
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
    private val localPrefs: SharedPreferences =
        appContext.getSharedPreferences(LOCAL_STATE_PREFS, Context.MODE_PRIVATE)

    fun getLastAutoBackupTimestamp(): Long = localPrefs.getLong(KEY_LAST_BACKUP_AT, 0L)

    suspend fun getAutoBackupStatusAsync(): AutoBackupStatus = withContext(Dispatchers.IO) {
        getAutoBackupStatus()
    }

    fun getAutoBackupStatus(): AutoBackupStatus {
        val file = getAutoBackupFile()
        if (!file.exists()) {
            return AutoBackupStatus(exists = false)
        }
        val recordedAt = localPrefs.getLong(KEY_LAST_BACKUP_AT, 0L)
            .takeIf { it > 0L }
            ?: file.lastModified()
        return AutoBackupStatus(
            exists = true,
            lastBackupAtMs = recordedAt,
            sizeBytes = file.length().coerceAtLeast(0L),
            showsCount = localPrefs.getInt(KEY_LAST_BACKUP_SHOWS, 0),
            bookmarksCount = localPrefs.getInt(KEY_LAST_BACKUP_BOOKMARKS, 0),
        )
    }

    suspend fun exportBackupToDownloads(
        fileName: String = DEFAULT_BACKUP_FILENAME,
        includePrivate: Boolean = false,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = sanitizeBackupFileName(fileName)
            val payload = buildBackupPayload(includePrivate = includePrivate)
            val resultPath = writeBackupToDownloads(safeName, payload)
            if (settingsRepo.settings.value.autoBackupFrequency != AutoBackupFrequency.OFF) {
                runCatching { writeAutoBackupSnapshotIfChanged() }
            }
            resultPath
        }
    }

    suspend fun restoreBackupFromUri(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                decodeBackupStream(stream)
            } ?: error("Unable to open backup file")

            if (payload.version <= 0) {
                error("Unsupported backup version: ${payload.version}")
            }

            restoreFromPayload(payload)
            payload.subscriptions.size
        }
    }

    suspend fun writeAutoBackupSnapshotIfChanged(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val payload = buildBackupPayload(exportedAt = 0L, includePrivate = false)
        val hash = computePayloadSha256Hex(payload)

        val autoBackupFile = getAutoBackupFile()
        if (!force && payload.subscriptions.isEmpty() && !autoBackupFile.exists()) {
            return@withContext false
        }
        if (!force && hash == localPrefs.getString(KEY_LAST_BACKUP_HASH, null) && autoBackupFile.exists()) {
            return@withContext false
        }

        val now = System.currentTimeMillis()
        val finalPayload = payload.copy(exportedAt = now)

        val backupDir = autoBackupFile.parentFile ?: File(appContext.filesDir, AUTO_BACKUP_DIR)
        backupDir.mkdirs()
        val tmpFile = File(backupDir, AUTO_BACKUP_TMP_FILENAME)
        writePayloadToFile(tmpFile, finalPayload)
        if (!tmpFile.renameTo(autoBackupFile)) {
            writePayloadToFile(autoBackupFile, finalPayload)
            tmpFile.delete()
        }

        localPrefs.edit()
            .putString(KEY_LAST_BACKUP_HASH, hash)
            .putLong(KEY_LAST_BACKUP_AT, now)
            .putInt(KEY_LAST_BACKUP_SHOWS, payload.subscriptions.size)
            .putInt(KEY_LAST_BACKUP_BOOKMARKS, payload.bookmarks.size)
            .apply()

        BackupManager.dataChanged(appContext.packageName)
        true
    }

    suspend fun restoreAutoBackupIfFreshInstall(): Int = withContext(Dispatchers.IO) {
        if (localPrefs.getBoolean(KEY_AUTO_RESTORE_CHECKED, false)) {
            return@withContext 0
        }
        localPrefs.edit().putBoolean(KEY_AUTO_RESTORE_CHECKED, true).apply()

        val file = getAutoBackupFile()
        if (!file.exists()) {
            return@withContext 0
        }
        if (subscriptionDao.getAll().isNotEmpty()) {
            return@withContext 0
        }

        runCatching {
            if (file.length() <= 0L) {
                return@runCatching 0
            }
            val payload = file.inputStream().use { stream ->
                decodeBackupStream(stream)
            }
            if (payload.version <= 0) {
                return@runCatching 0
            }

            restoreFromPayload(payload)

            val restoredTimestamp = payload.exportedAt.takeIf { it > 0L } ?: file.lastModified()
            localPrefs.edit()
                .putLong(KEY_LAST_BACKUP_AT, restoredTimestamp)
                .putInt(KEY_LAST_BACKUP_SHOWS, payload.subscriptions.size)
                .putInt(KEY_LAST_BACKUP_BOOKMARKS, payload.bookmarks.size)
                .apply()

            payload.subscriptions.size
        }.getOrDefault(0)
    }

    private suspend fun restoreFromPayload(payload: FreePodcastBackupPayload) {
        db.withTransaction {
            restoreSubscriptions(payload.subscriptions)
            val subscriptionIdByFeedUrl = subscriptionDao.getAll()
                .associate { it.feedUrl to it.id }
            restoreEpisodeStubs(payload.episodeStubs, subscriptionIdByFeedUrl)
            restoreEpisodeProgress(payload.episodeProgress, subscriptionIdByFeedUrl)
            restoreBookmarks(payload.bookmarks, subscriptionIdByFeedUrl)
        }

        restoreSettings(payload.settings)
    }

    private suspend fun buildBackupPayload(
        exportedAt: Long = System.currentTimeMillis(),
        includePrivate: Boolean = false,
    ): FreePodcastBackupPayload {
        val currentSettings = settingsRepo.settings.value

        return db.withTransaction {
            val allSubs = subscriptionDao.getAll()
            val subscriptions = if (includePrivate) {
                allSubs
            } else {
                allSubs.filterNot { it.isPrivate }
            }
            val progressSnapshots = episodeDao.getProgressSnapshots()
            val bookmarks = bookmarkDao.getAll()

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

            val referencedEpisodeIds = (progressSnapshots.asSequence()
                .filter { it.subscriptionId in feedUrlBySubId }
                .map { it.episodeId } +
                bookmarks.asSequence().map { it.episodeId })
                .distinct()
                .toList()

            val episodeStubs = ArrayList<BackupEpisodeStub>(referencedEpisodeIds.size)
            referencedEpisodeIds.chunked(SQL_BATCH_LIMIT).forEach { batch ->
                episodeDao.getStubsByIds(batch).forEach { episode ->
                    val feedUrl = feedUrlBySubId[episode.subscriptionId] ?: return@forEach
                    episodeKeyById[episode.id] = feedUrl to episode.guid
                    episodeStubs.add(
                        BackupEpisodeStub(
                            subscriptionFeedUrl = feedUrl,
                            guid = episode.guid,
                            title = episode.title,
                            audioUrl = episode.audioUrl,
                            mimeType = episode.mimeType,
                            durationMs = episode.durationMs,
                            publishedAt = episode.publishedAt,
                            artworkUrl = episode.artworkUrl,
                        ),
                    )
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
                    preferredSpeed = sub.preferredSpeed,
                    customOrder = sub.customOrder,
                    isPrivate = sub.isPrivate,
                    skipIntroSec = sub.skipIntroSec,
                    skipOutroSec = sub.skipOutroSec,
                )
            }

            FreePodcastBackupPayload(
                version = FreePodcastBackupPayload.BACKUP_SCHEMA_VERSION,
                exportedAt = exportedAt,
                settings = currentSettings.toBackupSettings(),
                subscriptions = exportedSubscriptions,
                episodeProgress = exportedProgress,
                bookmarks = exportedBookmarks,
                episodeStubs = episodeStubs.sortedWith(
                    compareBy({ it.subscriptionFeedUrl }, { it.guid }),
                ),
            )
        }
    }

    private fun writeBackupToDownloads(safeName: String, payload: FreePodcastBackupPayload): String {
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
                writePayloadToStream(outputStream, payload)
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
            writePayloadToFile(outFile, payload)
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
                        preferredSpeed = sub.preferredSpeed,
                        customOrder = sub.customOrder,
                        isPrivate = sub.isPrivate,
                        skipIntroSec = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(sub.skipIntroSec),
                        skipOutroSec = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(sub.skipOutroSec),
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
                if (existing.preferredSpeed != sub.preferredSpeed) {
                    subscriptionDao.setPreferredSpeed(existing.id, sub.preferredSpeed)
                }
                if (existing.customOrder != sub.customOrder) {
                    subscriptionDao.updateCustomOrder(existing.id, sub.customOrder)
                }
                if (existing.isPrivate != sub.isPrivate) {
                    subscriptionDao.setPrivate(existing.id, sub.isPrivate)
                }
                val normalizedSkipIntro = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(sub.skipIntroSec)
                val normalizedSkipOutro = EpisodePlaybackBoundsPolicy.normalizeSkipSeconds(sub.skipOutroSec)
                if (existing.skipIntroSec != normalizedSkipIntro ||
                    existing.skipOutroSec != normalizedSkipOutro
                ) {
                    subscriptionDao.setSkipIntroOutro(
                        existing.id,
                        normalizedSkipIntro,
                        normalizedSkipOutro,
                    )
                }
            }
        }

        toInsert.chunked(BATCH_INSERT_SIZE).forEach { batch ->
            subscriptionDao.insertAll(batch)
        }
    }

    private suspend fun restoreEpisodeStubs(
        stubs: List<BackupEpisodeStub>,
        subscriptionIdByFeedUrl: Map<String, Long>,
    ) {
        if (stubs.isEmpty()) return

        val toInsert = stubs.asSequence()
            .filter { it.subscriptionFeedUrl.isNotBlank() && it.guid.isNotBlank() }
            .mapNotNull { stub ->
                val subId = subscriptionIdByFeedUrl[stub.subscriptionFeedUrl] ?: return@mapNotNull null
                EpisodeEntity(
                    subscriptionId = subId,
                    guid = stub.guid,
                    title = stub.title,
                    audioUrl = stub.audioUrl,
                    mimeType = stub.mimeType.ifBlank { "audio/mpeg" },
                    durationMs = stub.durationMs.coerceAtLeast(0L),
                    publishedAt = stub.publishedAt,
                    artworkUrl = stub.artworkUrl,
                )
            }
            .distinctBy { it.subscriptionId to it.guid }
            .toList()

        toInsert.chunked(BATCH_INSERT_SIZE).forEach { batch ->
            episodeDao.insertNewEpisodes(batch)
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
                episodeDao.getGuidIdsBySubscriptionAndGuids(subId, guidsChunk).forEach { episode ->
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
        settingsRepo.setAutoBackupFrequency(
            parseEnum(settings.autoBackupFrequency, defaults.autoBackupFrequency),
        )
        settingsRepo.setHomeLayoutMode(parseEnum(settings.homeLayoutMode, defaults.homeLayoutMode))
        settingsRepo.setHomeSortMode(parseEnum(settings.homeSortMode, defaults.homeSortMode))
        settingsRepo.setContentLanguages(settings.contentLanguages.toSet())
        settingsRepo.setUseAllContentLanguages(settings.useAllContentLanguages)
        settingsRepo.setLastSleepTimerMinutes(settings.lastSleepTimerMinutes)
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
        autoBackupFrequency = autoBackupFrequency.name,
        homeLayoutMode = homeLayoutMode.name,
        homeSortMode = homeSortMode.name,
        contentLanguages = contentLanguages.sorted(),
        useAllContentLanguages = useAllContentLanguages,
        lastSleepTimerMinutes = lastSleepTimerMinutes,
    )

    private fun getAutoBackupFile(): File =
        File(File(appContext.filesDir, AUTO_BACKUP_DIR), AUTO_BACKUP_FILENAME)

    @OptIn(ExperimentalSerializationApi::class)
    private fun decodeBackupStream(stream: InputStream): FreePodcastBackupPayload {
        return backupJson.decodeFromStream(
            FreePodcastBackupPayload.serializer(),
            BoundedInputStream(stream, MAX_BACKUP_BYTES.toLong()),
        )
    }

    private fun writePayloadToFile(file: File, payload: FreePodcastBackupPayload) {
        writePayloadToStream(file.outputStream(), payload)
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun writePayloadToStream(outputStream: OutputStream, payload: FreePodcastBackupPayload) {
        BufferedOutputStream(outputStream, JSON_BUFFER_BYTES).use { stream ->
            backupJson.encodeToStream(FreePodcastBackupPayload.serializer(), payload, stream)
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun computePayloadSha256Hex(payload: FreePodcastBackupPayload): String {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestOutputStream(NullOutputStream, digest).use { digestStream ->
            backupJson.encodeToStream(FreePodcastBackupPayload.serializer(), payload, digestStream)
        }
        return digestBytesToHex(digest.digest())
    }

    private fun digestBytesToHex(digest: ByteArray): String {
        val hexChars = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            hexChars[i * 2] = HEX_ARRAY[v ushr 4]
            hexChars[i * 2 + 1] = HEX_ARRAY[v and 0x0F]
        }
        return String(hexChars)
    }

    private object NullOutputStream : OutputStream() {
        override fun write(b: Int) {}
        override fun write(b: ByteArray, off: Int, len: Int) {}
    }

    private fun sanitizeBackupFileName(rawFileName: String): String {
        val leaf = File(rawFileName.replace('\\', '/')).name.trim()
        if (leaf.isEmpty() || leaf == "." || leaf == "..") {
            return DEFAULT_BACKUP_FILENAME
        }
        val sanitized = leaf.replace(SAFE_FILENAME_REGEX, "_")
        return if (sanitized.isBlank() || sanitized == "." || sanitized == "..") {
            DEFAULT_BACKUP_FILENAME
        } else {
            sanitized
        }
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    companion object {
        private const val DEFAULT_BACKUP_FILENAME = "freepodcast_backup.json"
        private const val AUTO_BACKUP_DIR = "auto_backup"
        private const val AUTO_BACKUP_FILENAME = "freepodcast_auto_backup.json"
        private const val AUTO_BACKUP_TMP_FILENAME = "freepodcast_auto_backup.json.tmp"
        private const val LOCAL_STATE_PREFS = "freepodcast_local_state"
        private const val KEY_LAST_BACKUP_HASH = "last_backup_hash"
        private const val KEY_LAST_BACKUP_AT = "last_backup_at"
        private const val KEY_LAST_BACKUP_SHOWS = "last_backup_shows"
        private const val KEY_LAST_BACKUP_BOOKMARKS = "last_backup_bookmarks"
        private const val KEY_AUTO_RESTORE_CHECKED = "auto_restore_checked"
        private const val JSON_MIME_TYPE = "application/json"
        private const val JSON_BUFFER_BYTES = 32 * 1024
        private const val MAX_BACKUP_BYTES = 10 * 1024 * 1024
        private const val SQL_BATCH_LIMIT = 500
        private const val BATCH_INSERT_SIZE = 250
        private val HEX_ARRAY = "0123456789abcdef".toCharArray()
        private val SAFE_FILENAME_REGEX = Regex("[^A-Za-z0-9._-]")

        private val backupJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = false
        }
    }
}
