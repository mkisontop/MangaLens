package app.mangalens.pipeline

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import app.mangalens.ocr.Balloon
import kotlin.math.max
import kotlin.math.min

/**
 * The fill a cleaned balloon should get when its paper is not one colour.
 *
 * Most balloons are flat white, and a flat fill in the sampled colour is
 * the right cleaning for them. Coloured manhwa balloons are not flat: they
 * carry gradients, soft vignettes, sometimes a texture, and a flat average
 * painted over one reads as a patch stuck onto the balloon rather than the
 * balloon with its lettering gone. For those the fill is inpainted: each
 * cell of the balloon's own mask takes the colour of the paper pixels it
 * holds, and cells the lettering touches are filled in from their
 * neighbours until the gradient runs through unbroken. A cell with any
 * lettering in it is never read for paper: the grey anti-aliased rim of
 * every glyph passes for paper, and a fill read from it keeps a faint copy
 * of the text, cell by cell, under the English.
 *
 * Returns null when the paper is flat, so the ordinary fill is used.
 */
object BalloonFill {

    /**
     * Spread of paper colour across the interior — the widest 15th-to-85th
     * percentile range of any channel over the cells well inside the mask —
     * below which the paper is one colour and a flat fill is right. Judged
     * per channel: a pink-to-blue gradient barely changes luminance at all.
     * Measured away from the mask's edge, where the outline's anti-aliasing
     * greys the cells of every balloon.
     */
    private const val FLAT_SPREAD = 12f

    /** Paper luminance floors, matching the pipeline's own sampling. */
    private const val PAPER_LIGHT = 150
    private const val PAPER_DARK = 120

    private const val MAX_DIFFUSION = 120

    /** A cell with more than one pixel in this many dark holds lettering (or the outline), not paper alone. */
    private const val INK_FREE = 50

    /** An opaque [Balloon.maskW] x [Balloon.maskH] fill, or null for a flat balloon. */
    fun build(bitmap: Bitmap, balloon: Balloon): Bitmap? = prepare(bitmap, balloon).fill

    internal class Paper(val color: Int, val fill: Bitmap? = null)

    /** Sample the background and inpaint from the same bounded pixel reads. */
    internal fun prepare(bitmap: Bitmap, balloon: Balloon): Paper {
        val fallback = if (balloon.inverted) 0xFF17181C.toInt() else Color.WHITE
        val mw = balloon.maskW
        val mh = balloon.maskH
        if (mw < 1 || mh < 1 || balloon.mask.size < mw.toLong() * mh) return Paper(fallback)
        val src = balloon.box
        val clip = Rect(
            src.left.coerceIn(0, bitmap.width),
            src.top.coerceIn(0, bitmap.height),
            src.right.coerceIn(0, bitmap.width),
            src.bottom.coerceIn(0, bitmap.height),
        )
        // An edge fragment cannot support diffusion, but it can still
        // supply the same paper colour as the original mask-centre sampler.
        if (mw < 2 || mh < 2 || clip.width() < 2 || clip.height() < 2) {
            return Paper(PageColors.interiorColor(bitmap, balloon))
        }

        val n = mw * mh
        val sumR = LongArray(n)
        val sumG = LongArray(n)
        val sumB = LongArray(n)
        val cnt = IntArray(n)
        val ink = IntArray(n)
        val cw = clip.width()
        val cxOf = IntArray(cw) { x -> ((clip.left + x - src.left).toLong() * mw / src.width()).toInt().coerceIn(0, mw - 1) }
        val band = max(1, min(clip.height(), (1 shl 18) / cw))
        val px = IntArray(cw * band)
        // Preserve the mask-centre sampling grid, even when a clipped
        // edge maps several samples to the same screen pixel.
        val stepX = (mw / 48).coerceAtLeast(1)
        val stepY = (mh / 48).coerceAtLeast(1)
        var sampleY = 0
        var totalR = 0
        var totalG = 0
        var totalB = 0
        var samples = 0
        var y = clip.top
        while (y < clip.bottom) {
            val rows = min(band, clip.bottom - y)
            bitmap.getPixels(px, 0, cw, clip.left, y, cw, rows)
            while (sampleY < mh) {
                val sy = (src.top + (2 * sampleY + 1) * src.height() / (2 * mh))
                    .coerceIn(clip.top, clip.bottom - 1)
                if (sy >= y + rows) break
                for (cx in 0 until mw step stepX) {
                    if (!balloon.mask[sampleY * mw + cx]) continue
                    val sx = (src.left + (2 * cx + 1) * src.width() / (2 * mw))
                        .coerceIn(clip.left, clip.right - 1)
                    val p = px[(sy - y) * cw + sx - clip.left]
                    val lum = luminance(p)
                    val paper = if (balloon.inverted) lum <= PAPER_DARK else lum >= PAPER_LIGHT
                    if (!paper) continue
                    totalR += Color.red(p)
                    totalG += Color.green(p)
                    totalB += Color.blue(p)
                    samples++
                }
                sampleY += stepY
            }
            for (r in 0 until rows) {
                val cy = ((y + r - src.top).toLong() * mh / src.height()).toInt().coerceIn(0, mh - 1)
                val cellRow = cy * mw
                val srcRow = r * cw
                for (x in 0 until cw) {
                    val p = px[srcRow + x]
                    val red = p shr 16 and 0xFF
                    val green = p shr 8 and 0xFF
                    val blue = p and 0xFF
                    val lum = (red * 299 + green * 587 + blue * 114) / 1000
                    val paper = if (balloon.inverted) lum <= PAPER_DARK else lum >= PAPER_LIGHT
                    val i = cellRow + cxOf[x]
                    if (!paper) {
                        ink[i]++
                        continue
                    }
                    sumR[i] += red
                    sumG[i] += green
                    sumB[i] += blue
                    cnt[i]++
                }
            }
            y += rows
        }

        val average = if (samples == 0) fallback else Color.rgb(totalR / samples, totalG / samples, totalB / samples)
        val color = if (!balloon.inverted && luminance(average) > 190) Color.WHITE else average

        val red = FloatArray(n)
        val green = FloatArray(n)
        val blue = FloatArray(n)
        // Lettering and the cells beside it: the rim of a stroke can spill
        // into the next cell without any of its dark core.
        val lettered = BooleanArray(n)
        for (i in 0 until n) {
            if (ink[i] * INK_FREE <= ink[i] + cnt[i]) continue
            val x = i % mw
            val yy = i / mw
            lettered[i] = true
            if (x > 0) lettered[i - 1] = true
            if (x < mw - 1) lettered[i + 1] = true
            if (yy > 0) lettered[i - mw] = true
            if (yy < mh - 1) lettered[i + mw] = true
        }
        var knownCount = 0
        for (i in 0 until n) {
            if (cnt[i] == 0 || lettered[i]) {
                cnt[i] = 0
                continue
            }
            red[i] = sumR[i].toFloat() / cnt[i]
            green[i] = sumG[i].toFloat() / cnt[i]
            blue[i] = sumB[i].toFloat() / cnt[i]
            cnt[i] = 1 // Reuse counts as diffusion depths, starting at one for known paper.
            knownCount++
        }
        if (knownCount < n / 8 || !textured(balloon.mask, cnt, red, green, blue, mw, mh)) return Paper(color)
        if (knownCount < n) diffuse(cnt, red, green, blue, mw, mh)

        val out = IntArray(n)
        for (i in 0 until n) {
            out[i] = Color.rgb(
                red[i].toInt().coerceIn(0, 255),
                green[i].toInt().coerceIn(0, 255),
                blue[i].toInt().coerceIn(0, 255),
            )
        }
        return Paper(color, Bitmap.createBitmap(out, mw, mh, Bitmap.Config.ARGB_8888))
    }

    private fun luminance(c: Int) = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000

    // The order also fixes floating-point rounding in the colour average.
    private inline fun neighbours(i: Int, w: Int, n: Int, visit: (Int) -> Unit) {
        val x = i % w
        if (x > 0) visit(i - 1)
        if (x < w - 1) visit(i + 1)
        if (i >= w) visit(i - w)
        if (i + w < n) visit(i + w)
    }

    /**
     * Grow into lettering and outside the mask in breadth-first order. Only
     * earlier layers can contribute, so this gives the same synchronous
     * averages without rescanning the entire mask for each layer.
     */
    private fun diffuse(depth: IntArray, red: FloatArray, green: FloatArray, blue: FloatArray, w: Int, h: Int) {
        val n = w * h
        val queue = IntArray(n)
        var tail = 0
        for (i in depth.indices) {
            if (depth[i] != 0) continue
            neighbours(i, w, n) { j -> if (depth[j] == 1) depth[i] = 2 }
            if (depth[i] == 2) queue[tail++] = i
        }
        var head = 0
        while (head < tail) {
            val i = queue[head++]
            val layer = depth[i]
            var r = 0f
            var g = 0f
            var b = 0f
            var count = 0
            neighbours(i, w, n) { j ->
                if (depth[j] == 0) {
                    if (layer <= MAX_DIFFUSION) {
                        depth[j] = layer + 1
                        queue[tail++] = j
                    }
                } else if (depth[j] < layer) {
                    r += red[j]
                    g += green[j]
                    b += blue[j]
                    count++
                }
            }
            red[i] = r / count
            green[i] = g / count
            blue[i] = b / count
        }
    }

    /** Test exactly the 15th and 85th percentiles, skipping sorts on flat channels. */
    private fun textured(
        mask: BooleanArray,
        known: IntArray,
        red: FloatArray,
        green: FloatArray,
        blue: FloatArray,
        w: Int,
        h: Int,
    ): Boolean {
        val interior = IntArray(w * h)
        var count = 0
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                if (known[i] == 0 || !mask[i]) continue
                if (!mask[i - 1] || !mask[i + 1] || !mask[i - w] || !mask[i + w]) continue
                interior[count++] = i
            }
        }
        if (count < 8) return false
        val values = FloatArray(count)
        fun varies(channel: FloatArray): Boolean {
            var low = 255f
            var high = 0f
            for (k in 0 until count) {
                val v = channel[interior[k]]
                values[k] = v
                low = min(low, v)
                high = max(high, v)
            }
            if (high - low < FLAT_SPREAD) return false
            values.sort()
            return values[count * 85 / 100] - values[count * 15 / 100] >= FLAT_SPREAD
        }
        return varies(red) || varies(green) || varies(blue)
    }
}
