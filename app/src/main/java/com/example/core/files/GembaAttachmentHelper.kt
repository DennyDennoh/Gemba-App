package com.example.core.files

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

object GembaAttachmentHelper {
    const val MAX_FILE_BYTES = 10L * 1024L * 1024L // 10 MB
    const val MAX_FILES_PER_TASK = 10

    data class CopiedAttachment(
        val fileName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val localPath: String,
    )

    fun copyUriToAppStorage(context: Context, uri: Uri): Result<CopiedAttachment> = runCatching {
        try {
            val resolver = context.contentResolver
            var displayName: String? = null
            var reportedSize = -1L
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) reportedSize = cursor.getLong(sizeIdx)
                    }
                }

            val mimeType = resolver.getType(uri)
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                    displayName?.substringAfterLast('.', "")?.lowercase(),
                )
                ?: "application/octet-stream"

            val isAllowed = mimeType.startsWith("image/") ||
                mimeType.startsWith("video/") ||
                mimeType == "application/pdf"
            require(isAllowed) { "Only photos, videos, and PDF files can be attached." }

            if (reportedSize > MAX_FILE_BYTES) {
                error("File exceeds the 10 MB limit.")
            }

            val ext = when {
                mimeType == "application/pdf" -> "pdf"
                mimeType == "image/png" -> "png"
                mimeType == "image/webp" -> "webp"
                mimeType == "image/gif" -> "gif"
                mimeType == "video/webm" -> "webm"
                mimeType == "video/3gpp" -> "3gp"
                mimeType == "video/quicktime" -> "mov"
                mimeType.startsWith("video/") -> "mp4"
                else -> "jpg"
            }
            val safeBase = sanitizeFileName(
                displayName?.substringBeforeLast('.') ?: "attachment_${System.currentTimeMillis()}"
            ).ifBlank { "attachment" }
            val finalName = "$safeBase.$ext"

            val dir = File(context.filesDir, "attachments").apply { mkdirs() }
            val target = File(dir, "${UUID.randomUUID()}_$finalName")

            var totalBytes = 0L
            val buffer = ByteArray(16 * 1024)
            resolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_FILE_BYTES) {
                            output.close()
                            target.delete()
                            error("File exceeds the 10 MB limit.")
                        }
                        output.write(buffer, 0, read)
                    }
                }
            } ?: error("Could not read selected file.")

            if (totalBytes <= 0L) {
                target.delete()
                error("Selected file is empty.")
            }

            CopiedAttachment(
                fileName = finalName,
                mimeType = mimeType,
                sizeBytes = totalBytes,
                localPath = target.absolutePath,
            )
        } finally {
            deleteTempCameraFileIfOwned(context, uri)
        }
    }

    private fun deleteTempCameraFileIfOwned(context: Context, uri: Uri) {
        if (uri.authority == "${context.packageName}.fileprovider" && uri.path?.startsWith("/camera/") == true) {
            val name = uri.lastPathSegment
            if (!name.isNullOrBlank()) {
                runCatching {
                    val cameraDir = File(context.cacheDir, "camera").canonicalFile
                    val tempCamera = File(cameraDir, name).canonicalFile
                    if (tempCamera.path.startsWith(cameraDir.path + File.separator) && tempCamera.exists()) {
                        tempCamera.delete()
                    }
                }
            }
        }
    }

    fun sanitizeFileName(raw: String): String {
        return raw.trim()
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_')
            .take(56)
            .ifBlank { "file" }
    }

    fun createTempCameraTarget(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "photo_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return file to uri
    }

    fun createTempVideoTarget(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "video_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.mp4")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return file to uri
    }

    fun formatFileSize(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
            else -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MB"
        }
    }
}
