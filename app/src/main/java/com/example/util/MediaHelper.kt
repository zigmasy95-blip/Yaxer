package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max

data class PreparedImage(
    val base64Jpeg: String,
    val byteSize: Long
)

data class PreparedFile(
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val base64Content: String?
)

object MediaHelper {
    private const val MAX_IMAGE_DIMENSION = 560
    private const val MAX_IMAGE_BYTES = 180_000
    private const val MAX_INLINE_FILE_BYTES = 150_000L

    suspend fun compressImageToBase64(context: Context, uri: Uri): PreparedImage? =
        withContext(Dispatchers.IO) {
            try {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, boundsOpts)
                }
                val maxSide = max(boundsOpts.outWidth, boundsOpts.outHeight)
                var sampleSize = 1
                while (maxSide / sampleSize > MAX_IMAGE_DIMENSION * 2) {
                    sampleSize *= 2
                }

                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                } ?: return@withContext null

                val scaled = scaleDownIfNeeded(rawBitmap, MAX_IMAGE_DIMENSION)
                if (scaled !== rawBitmap) rawBitmap.recycle()

                val out = ByteArrayOutputStream()
                var quality = 78
                do {
                    out.reset()
                    scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                    quality -= 10
                } while (out.size() > MAX_IMAGE_BYTES && quality >= 30)

                scaled.recycle()
                val bytes = out.toByteArray()
                PreparedImage(
                    base64Jpeg = Base64.encodeToString(bytes, Base64.NO_WRAP),
                    byteSize = bytes.size.toLong()
                )
            } catch (_: Exception) {
                null
            }
        }

    suspend fun readFileMetadataAndSmallPayload(context: Context, uri: Uri): PreparedFile? =
        withContext(Dispatchers.IO) {
            try {
                var fileName = "document"
                var fileSize = 0L
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                        if (sizeIdx >= 0) fileSize = cursor.getLong(sizeIdx)
                    }
                }
                val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
                var inlineBase64: String? = null
                if (fileSize in 1..MAX_INLINE_FILE_BYTES) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    if (bytes != null && bytes.size <= MAX_INLINE_FILE_BYTES) {
                        inlineBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    }
                }
                PreparedFile(
                    fileName = fileName.take(110),
                    mimeType = mimeType,
                    sizeBytes = fileSize.coerceAtLeast(0L),
                    base64Content = inlineBase64
                )
            } catch (_: Exception) {
                null
            }
        }

    fun decodeBitmapFromBase64(base64: String): Bitmap? {
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= maxDim && height <= maxDim) return bitmap
        val ratio = width.toFloat() / height.toFloat()
        val targetW: Int
        val targetH: Int
        if (width >= height) {
            targetW = maxDim
            targetH = (maxDim / ratio).toInt().coerceAtLeast(1)
        } else {
            targetH = maxDim
            targetW = (maxDim * ratio).toInt().coerceAtLeast(1)
        }
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}
