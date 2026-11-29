package io.github.artcraftandroid.pdfcraft.ui

import io.github.artcraftandroid.pdfcraft.core.CommentInfo
import io.github.artcraftandroid.pdfcraft.ui.viewer.PagePoint
import io.github.artcraftandroid.pdfcraft.ui.viewer.highlightAt
import io.github.artcraftandroid.pdfcraft.ui.viewer.matchingHighlight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HighlightHitTest {
    private val firstLine = listOf(60f, 100f, 100f, 112f)
    private val secondLine = listOf(20f, 116f, 42f, 128f)
    private val highlight = CommentInfo(
        page = 0u, index = 0u, subtype = "Highlight", kind = "Highlight",
        author = null, contents = null, modified = null,
        rect = listOf(20f, 100f, 100f, 128f), markupRects = listOf(firstLine, secondLine),
        color = null, name = null, replyTo = null, hasReplies = false, state = null,
        locked = false, fillSign = false, opacity = 1f, width = null,
    )

    @Test
    fun tappingBetweenLinesDoesNotHitTheHighlightsBoundingBox() {
        val comments = listOf(highlight)
        assertNull(highlightAt(comments, PagePoint(0, 40f, 105f)))
        assertEquals(highlight, highlightAt(comments, PagePoint(0, 40f, 120f)))
        assertNull(highlightAt(comments, PagePoint(1, 40f, 120f)))
    }

    @Test
    fun repeatingTheSameSelectionFindsTheExistingHighlightButAnOverlappingSelectionDoesNot() {
        val comments = listOf(highlight)
        assertEquals(highlight, matchingHighlight(comments, 0, listOf(firstLine.toFloatArray(), secondLine.toFloatArray())))
        assertNull(matchingHighlight(comments, 0, listOf(firstLine.toFloatArray())))
    }
}
