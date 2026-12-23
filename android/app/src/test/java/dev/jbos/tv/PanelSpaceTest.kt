package dev.jbos.tv

import androidx.compose.ui.unit.dp
import dev.jbos.tv.ui.movies.panelSpaceFor
import dev.jbos.tv.ui.theme.JbosSpacing
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Movies and Series grid: five columns beside the categories, seven without, posters the same size. */
class PanelSpaceTest {
    @Test fun aPosterIsTheSameSizeInFiveColumnsAndSeven() {
        val gap = JbosSpacing.CardGap.value
        for (width in listOf(794f, 700f, 900f)) {
            val panel = panelSpaceFor(width.dp).value
            val seven = (width - 16 - 6 * gap) / 7
            val five = (width - panel - 16 - 4 * gap) / 5
            assertEquals("at $width dp", seven, five, 0.01f)
        }
        // A TV-sized browser: the categories get about 228 dp.
        assertEquals(228f, panelSpaceFor(794.dp).value, 1f)
    }
}
