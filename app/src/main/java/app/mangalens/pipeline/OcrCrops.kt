package app.mangalens.pipeline

import android.graphics.Bitmap
import android.graphics.Rect
import java.nio.IntBuffer

/** Builds a caller-owned OCR image from a software ARGB_8888 screen capture. */
internal object OcrCrops {
    fun scaled(bitmap: Bitmap, crop: Rect, width: Int, height: Int, inverted: Boolean): Bitmap {
        // Keep the crop boundary explicit. A single filtered Canvas draw
        // samples the surrounding art at the rim and can shift fine strokes.
        val full = crop.left == 0 && crop.top == 0 && crop.right == bitmap.width && crop.bottom == bitmap.height
        val source = if (full) bitmap else Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width(), crop.height())
        val result = try {
            if (source.width == width && source.height == height) {
                // A no-op resize can return its input. Never hand the caller
                // the page itself to invert or recycle.
                source.copy(Bitmap.Config.ARGB_8888, true)
            } else {
                Bitmap.createScaledBitmap(source, width, height, true)
            }
        } finally {
            if (source !== bitmap) source.recycle()
        }
        if (inverted) invertInPlace(result)
        return result
    }

    private fun invertInPlace(bitmap: Bitmap) {
        // After scaling, flip the existing crop without allocating another
        // image or converting the full raster to and from straight alpha.
        val buffer = IntBuffer.allocate(bitmap.byteCount / Int.SIZE_BYTES)
        bitmap.copyPixelsToBuffer(buffer)
        val pixels = buffer.array()
        for (i in pixels.indices) {
            // Native RGBA_8888 has alpha in the high byte on Android. A
            // premultiplied channel c becomes alpha - c. Since c <= alpha,
            // the three subtractions never borrow across byte boundaries.
            val p = pixels[i]
            val alpha = p ushr 24
            pixels[i] = (p and 0xFF000000.toInt()) or (alpha * 0x010101 - (p and 0xFFFFFF))
        }
        buffer.rewind()
        bitmap.copyPixelsFromBuffer(buffer)
    }
}
