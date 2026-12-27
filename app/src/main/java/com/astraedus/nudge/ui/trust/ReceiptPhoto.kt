package com.astraedus.nudge.ui.trust

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.R
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A receipt's photo, read off the main thread. The space is held while it loads. */
@Composable
fun ReceiptPhoto(file: File) {
    val bitmap by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }.getOrNull()
        }
    }
    ReceiptPhotoFrame(bitmap)
}

/** 4:3 with the picture filling it, like the photo card in the list. */
@Composable
fun ReceiptPhotoFrame(bitmap: ImageBitmap?) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 3f)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = stringResource(R.string.receipts_photo_description),
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}

/** What is stored for a photo: small, upright, and nothing but the picture. */
internal object ReceiptJpeg {
    const val MAX_SIDE = 1600
    private const val QUALITY = 85

    /** Width and height scaled so the longer side is at most [MAX_SIDE], never enlarged. */
    fun fit(width: Int, height: Int): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= MAX_SIDE) return width to height
        return (width * MAX_SIDE / longest).coerceAtLeast(1) to (height * MAX_SIDE / longest).coerceAtLeast(1)
    }

    /**
     * [source] turned upright and, for the front camera, mirrored to match the preview the user saw.
     * Encoded from the pixels, so no EXIF of the camera's (time, model) is carried over.
     */
    fun encode(source: Bitmap, rotationDegrees: Int, mirror: Boolean): ByteArray {
        val (width, height) = fit(source.width, source.height)
        val matrix = Matrix().apply {
            postScale(width.toFloat() / source.width, height.toFloat() / source.height)
            postRotate(rotationDegrees.toFloat())
            if (mirror) postScale(-1f, 1f)
        }
        val upright = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        return ByteArrayOutputStream().use { out ->
            upright.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
            out.toByteArray()
        }
    }
}
