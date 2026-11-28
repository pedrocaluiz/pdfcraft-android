package io.github.artcraftandroid.pdfcraft.ui

import io.github.artcraftandroid.pdfcraft.core.ReadingBlock
import io.github.artcraftandroid.pdfcraft.core.TextRange
import io.github.artcraftandroid.pdfcraft.ui.viewer.languageIndex
import io.github.artcraftandroid.pdfcraft.ui.viewer.paragraphStart
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadAloudLanguageTest {
    private val langs = listOf(Locale("deu", "DEU"), Locale("eng", "GBR"), Locale("eng", "USA"), Locale("fra", "FRA"))

    @Test
    fun twoLetterLocaleFindsItsThreeLetterTwin() {
        assertEquals(2, languageIndex(langs, Locale.US))
    }

    @Test
    fun sameLanguageWhenTheCountryIsMissing() {
        assertEquals(1, languageIndex(langs, Locale("en", "AU")))
    }

    @Test
    fun missingLanguage() {
        assertEquals(-1, languageIndex(langs, Locale.JAPAN))
    }
    @Test
    fun aWordInsideAParagraphStartsAtItsFirstGlyph() {
        val blocks = listOf(
            ReadingBlock("First paragraph", TextRange(3u, 0u, 14u), emptyList()),
            ReadingBlock("Second paragraph", TextRange(3u, 16u, 32u), emptyList()),
        )
        assertEquals(16u, paragraphStart(blocks, TextRange(3u, 24u, 29u)))
        assertNull(paragraphStart(blocks, TextRange(3u, 14u, 15u)))
        assertNull(paragraphStart(blocks, TextRange(4u, 24u, 29u)))
    }
}
