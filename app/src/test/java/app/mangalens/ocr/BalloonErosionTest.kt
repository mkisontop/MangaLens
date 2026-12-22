package app.mangalens.ocr

import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class BalloonErosionTest {
    @Test
    fun `a narrow neck splits at the first qualifying radius`() {
        val mask = BooleanArray(31 * 13) { i -> i % 31 < 13 || i % 31 >= 18 || i / 31 in 5..7 }
        assertEquals(2, BalloonFinder.erodeToSplit(mask, 31, 13, 12)?.first)
        // Neither of the two cores reaches 100 cells after the neck vanishes.
        assertEquals(null, BalloonFinder.erodeToSplit(mask, 31, 13, 100))
    }

    @Test
    fun `reverse connectivity matches repeated four-neighbour erosion`() {
        val rng = Random(874)
        repeat(200) { sample ->
            val w = rng.nextInt(18, 60)
            val h = rng.nextInt(12, 36)
            val mask = BooleanArray(w * h)
            // Irregular components with waists, islands and holes.
            repeat(10) {
                val left = rng.nextInt(w)
                val top = rng.nextInt(h)
                val right = rng.nextInt(left, w)
                val bottom = rng.nextInt(top, h)
                val fill = rng.nextInt(5) != 0
                for (y in top..bottom) for (x in left..right) mask[y * w + x] = fill
            }
            val minCore = rng.nextInt(1, 25)
            val actual = BalloonFinder.erodeToSplit(mask, w, h, minCore)
            var current = mask
            var first: Int? = null
            for (r in 1..minOf(w, h) / 4) {
                current = BooleanArray(mask.size) { i ->
                    i % w in 1 until w - 1 && i / w in 1 until h - 1 &&
                        current[i] && current[i - 1] && current[i + 1] && current[i - w] && current[i + w]
                }
                if (largeComponents(current, w, minCore) >= 2) {
                    first = r
                    break
                }
            }
            assertEquals("sample $sample", first, actual?.first)
            if (actual != null) assertArrayEquals("sample $sample", current, actual.second)
        }
    }

    // One erosion has already cleared the outermost rows and columns.
    private fun largeComponents(mask: BooleanArray, w: Int, minCore: Int): Int {
        val unvisited = mask.indices.filterTo(mutableSetOf()) { mask[it] }
        var count = 0
        while (unvisited.isNotEmpty()) {
            val todo = ArrayDeque<Int>()
            todo.add(unvisited.first())
            var size = 0
            while (todo.isNotEmpty()) {
                val i = todo.removeFirst()
                if (!unvisited.remove(i)) continue
                size++
                todo.addAll(listOf(i - 1, i + 1, i - w, i + w))
            }
            if (size >= minCore) count++
        }
        return count
    }
}
