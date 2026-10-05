package com.example.callog.data.provider

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.callog.core.constants.Constants
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class DiscoveredRecording(
    val filePath: String,
    val phoneNumber: String?,
    val contactName: String?,
    val timestamp: Long,
    val durationMs: Long,
    val fileSize: Long,
    val lastModified: Long,
    val parserName: String
)

@Singleton
class RecordingScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val recordingStorageManager: com.example.callog.data.telecom.RecordingStorageManager
) {
    fun scanRecordings(
        knownDurations: Map<String, Long> = emptyMap(),
        skipKnownFiles: Boolean = false
    ): List<DiscoveredRecording> {
        val permission = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
            Log.w("RecordingScanner", "Permission not granted to read audio files")
            return emptyList()
        }

        val list = mutableListOf<DiscoveredRecording>()
        val scannedPaths = HashSet<String>()

        // 1. Query all audio files via MediaStore FIRST (fastest, pre-indexed duration, no MediaMetadataRetriever overhead)
        val projection = arrayOf(
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DURATION
        )

        try {
            val cursor = context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )

            Log.d("RecordingScanner", "Querying MediaStore, cursor size = ${cursor?.count ?: 0}")

            cursor?.use { c ->
                val dataIdx = c.getColumnIndex(MediaStore.Audio.Media.DATA)
                val nameIdx = c.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val dateAddedIdx = c.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
                val dateModifiedIdx = c.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
                val sizeIdx = c.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val durationIdx = c.getColumnIndex(MediaStore.Audio.Media.DURATION)

                while (c.moveToNext()) {
                    val filePath = if (dataIdx != -1) c.getString(dataIdx) ?: "" else ""
                    val displayName = if (nameIdx != -1) c.getString(nameIdx) ?: "" else ""
                    val dateAdded = if (dateAddedIdx != -1) c.getLong(dateAddedIdx) else 0L
                    val dateModified = if (dateModifiedIdx != -1) c.getLong(dateModifiedIdx) else 0L
                    val fileSize = if (sizeIdx != -1) c.getLong(sizeIdx) else 0L
                    val mediaStoreDuration = if (durationIdx != -1) c.getLong(durationIdx) else 0L

                    if (filePath.isEmpty() || displayName.isEmpty()) continue
                    if (!scannedPaths.add(filePath)) continue

                    val isRecording = isCallRecordingFile(filePath, displayName)
                    if (isRecording) {
                        val file = File(filePath)
                        val effectiveSize = if (fileSize > 0) fileSize else if (file.exists()) file.length() else 0L
                        if (effectiveSize == 0L) continue // Ignore empty or unflushed files

                        val lastMod = if (dateModified > 0) dateModified * 1000L else if (file.exists()) file.lastModified() else dateAdded * 1000L
                        val metadata = RecordingParserChain.parse(displayName, lastMod)

                        // Leverage MediaStore duration or cached duration to avoid slow MediaMetadataRetriever IPC
                        val duration = if (mediaStoreDuration > 0L) {
                            mediaStoreDuration
                        } else if (knownDurations.containsKey(filePath) && (knownDurations[filePath] ?: 0L) > 0L) {
                            knownDurations[filePath] ?: 0L
                        } else if (skipKnownFiles && knownDurations.containsKey(filePath)) {
                            0L
                        } else {
                            getRecordingDuration(filePath)
                        }

                        list.add(
                            DiscoveredRecording(
                                filePath = filePath,
                                phoneNumber = metadata.phoneNumber,
                                contactName = metadata.contactName,
                                timestamp = metadata.timestamp ?: lastMod,
                                durationMs = duration,
                                fileSize = effectiveSize,
                                lastModified = lastMod,
                                parserName = metadata.parserName
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("RecordingScanner", "Error querying MediaStore for audio recordings", e)
        }

        // 2. Discover filesystem directories (deduplicated by canonical path)
        val candidateDirs = mutableListOf<File>()
        try {
            val dedicatedDir = recordingStorageManager.getDedicatedRecordingDirectory()
            if (dedicatedDir.exists() && dedicatedDir.isDirectory) {
                candidateDirs.add(dedicatedDir)
            }
        } catch (e: Exception) {
            Log.e("RecordingScanner", "Error checking dedicated recording directory", e)
        }

        val customPath = recordingStorageManager.getCustomRecordingPath()
        if (customPath.isNotEmpty()) {
            try {
                val directory = File(customPath)
                if (directory.exists() && directory.isDirectory) {
                    candidateDirs.add(directory)
                }
            } catch (e: Exception) {
                Log.e("RecordingScanner", "Error checking custom directory: $customPath", e)
            }
        }

        try {
            val root = android.os.Environment.getExternalStorageDirectory()
            if (root != null && root.exists()) {
                for (dirRel in Constants.RECORDING_DIRECTORIES) {
                    val dir = File(root, dirRel)
                    if (dir.exists() && dir.isDirectory && dir.canRead()) {
                        candidateDirs.add(dir)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("RecordingScanner", "Error checking OEM directories", e)
        }

        val uniqueDirs = candidateDirs.mapNotNull { 
            try { it.canonicalFile } catch (e: Exception) { it }
        }.distinctBy { it.absolutePath }

        for (dir in uniqueDirs) {
            scanFolder(dir, list, scannedPaths, knownDurations, skipKnownFiles)
        }

        val distinctList = list.distinctBy { it.filePath }
        Log.w("RecordingScanner", "Scanned and found ${distinctList.size} unique matching recording files")
        return distinctList
    }

    private fun isCallRecordingFile(filePath: String, displayName: String): Boolean {
        // 1. Check if file extension is supported
        val ext = displayName.substringAfterLast(".", "").lowercase()
        if (ext !in Constants.SUPPORTED_RECORDING_EXTENSIONS) return false

        // 2. Check if folder path contains call recording folders
        val pathLower = filePath.replace('\\', '/').lowercase()
        val inRecordingFolder = Constants.RECORDING_DIRECTORIES.any { dir ->
            val dLower = dir.lowercase()
            pathLower.contains("/$dLower/") || pathLower.endsWith("/$dLower") || pathLower.contains("/$dLower")
        }
        if (inRecordingFolder) return true

        // 3. Check display name hints
        val nameLower = displayName.lowercase()
        if (nameLower.contains("call") || nameLower.contains("record") || nameLower.contains("recorder") || nameLower.contains("callog")) {
            return true
        }

        return false
    }

    private fun getRecordingDuration(filePath: String): Long {
        var retriever: MediaMetadataRetriever? = null
        try {
            retriever = MediaMetadataRetriever()
            retriever.setDataSource(filePath)
            val timeStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            return timeStr?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            return 0L
        } finally {
            try {
                retriever?.release()
            } catch (e: Exception) {
                // Ignore
            }
        }
    }

    private fun scanFolder(
        directory: File,
        list: MutableList<DiscoveredRecording>,
        scannedPaths: MutableSet<String>,
        knownDurations: Map<String, Long>,
        skipKnownFiles: Boolean
    ) {
        val files = directory.listFiles() ?: return
        files.forEach { file ->
            if (file.isFile && scannedPaths.add(file.absolutePath)) {
                val ext = file.extension.lowercase()
                if (ext in Constants.SUPPORTED_RECORDING_EXTENSIONS) {
                    val displayName = file.name
                    val metadata = RecordingParserChain.parse(displayName, file.lastModified())

                    val duration = if (knownDurations.containsKey(file.absolutePath) && (knownDurations[file.absolutePath] ?: 0L) > 0L) {
                        knownDurations[file.absolutePath] ?: 0L
                    } else if (skipKnownFiles && knownDurations.containsKey(file.absolutePath)) {
                        0L
                    } else {
                        getRecordingDuration(file.absolutePath)
                    }

                    list.add(
                        DiscoveredRecording(
                            filePath = file.absolutePath,
                            phoneNumber = metadata.phoneNumber,
                            contactName = metadata.contactName,
                            timestamp = metadata.timestamp ?: file.lastModified(),
                            durationMs = duration,
                            fileSize = file.length(),
                            lastModified = file.lastModified(),
                            parserName = metadata.parserName
                        )
                    )
                }
            }
        }
    }
}
