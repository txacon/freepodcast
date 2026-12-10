package com.freepodcast.core.system

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

data class ExportedAlarmAudio(
    val displayPath: String,
    val contentUri: Uri?,
)

object AlarmAudioExporter {

    private const val BUFFER_SIZE_BYTES = 32 * 1024
    private const val ALARM_SUBFOLDER = "FreePodcast"
    private const val MIME_TYPE_MP3 = "audio/mpeg"

    /**
     * Exports a downloaded local audio file to the system Alarms location so the
     * user can select it in the native Clock app.
     */
    fun exportToSystemAlarms(
        context: Context,
        localFileUri: String,
        title: String,
    ): Result<ExportedAlarmAudio> = runCatching {
        val parsedUri = Uri.parse(localFileUri)
        val sourcePath = parsedUri.path
        if ((parsedUri.scheme != null && parsedUri.scheme != "file") || sourcePath.isNullOrBlank()) {
            throw IllegalArgumentException("Invalid local audio file URI: $localFileUri")
        }

        val sourceFile = File(sourcePath)
        if (!sourceFile.exists() || !sourceFile.isFile) {
            throw FileNotFoundException("Local audio file does not exist: $sourcePath")
        }

        val appContext = context.applicationContext
        val safeFileName = sanitizeFileName(title)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exportViaMediaStore(
                context = appContext,
                sourceFile = sourceFile,
                safeFileName = safeFileName,
                title = title,
            )
        } else {
            exportToLegacyExternalDir(
                context = appContext,
                sourceFile = sourceFile,
                safeFileName = safeFileName,
            )
        }
    }

    private fun exportViaMediaStore(
        context: Context,
        sourceFile: File,
        safeFileName: String,
        title: String,
    ): ExportedAlarmAudio {
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_ALARMS}/$ALARM_SUBFOLDER"
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, safeFileName)
            put(MediaStore.Audio.Media.TITLE, title.ifBlank { safeFileName.removeSuffix(".mp3") })
            put(MediaStore.Audio.Media.MIME_TYPE, MIME_TYPE_MP3)
            put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Audio.Media.IS_ALARM, 1)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Failed to insert alarm audio entry into MediaStore")

        return try {
            val outputStream = resolver.openOutputStream(itemUri)
                ?: throw IOException("Failed to open MediaStore output stream for $itemUri")
            copyStream(sourceFile, outputStream)

            val publishValues = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            resolver.update(itemUri, publishValues, null, null)
            ExportedAlarmAudio(
                displayPath = "Alarms/$ALARM_SUBFOLDER/$safeFileName",
                contentUri = itemUri,
            )
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw t
        }
    }

    private fun exportToLegacyExternalDir(
        context: Context,
        sourceFile: File,
        safeFileName: String,
    ): ExportedAlarmAudio {
        val alarmDir = context.getExternalFilesDir(Environment.DIRECTORY_ALARMS)
            ?: throw IOException("External alarms directory is unavailable")
        if (!alarmDir.exists() && !alarmDir.mkdirs()) {
            throw IOException("Failed to create alarms directory: ${alarmDir.absolutePath}")
        }

        val targetFile = File(alarmDir, safeFileName)
        try {
            copyStream(sourceFile, FileOutputStream(targetFile))
            return ExportedAlarmAudio(
                displayPath = targetFile.absolutePath,
                contentUri = Uri.fromFile(targetFile),
            )
        } catch (t: Throwable) {
            runCatching {
                if (targetFile.exists()) {
                    targetFile.delete()
                }
            }
            throw t
        }
    }

    private fun copyStream(
        sourceFile: File,
        outputStream: OutputStream,
    ) {
        BufferedInputStream(FileInputStream(sourceFile), BUFFER_SIZE_BYTES).use { input ->
            BufferedOutputStream(outputStream, BUFFER_SIZE_BYTES).use { output ->
                val buffer = ByteArray(BUFFER_SIZE_BYTES)
                while (true) {
                    val bytesRead = input.read(buffer)
                    if (bytesRead == -1) break
                    output.write(buffer, 0, bytesRead)
                }
                output.flush()
            }
        }
    }

    private fun sanitizeFileName(title: String): String {
        val base = title
            .trim()
            .replace(Regex("[^\\p{L}\\p{N}._-]+"), "_")
            .trim('_', '.')
            .take(80)
            .ifBlank { "freepodcast_alarm" }
        return if (base.endsWith(".mp3", ignoreCase = true)) base else "$base.mp3"
    }
}
