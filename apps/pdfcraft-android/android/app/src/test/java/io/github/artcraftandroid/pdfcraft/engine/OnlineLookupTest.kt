package io.github.artcraftandroid.pdfcraft.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineLookupTest {
    @Test
    fun onlineLimitCountsUtf8Bytes() {
        assertTrue(canSendOnline("é".repeat(250)))
        assertFalse(canSendOnline("é".repeat(251)))
    }

    @Test
    fun wrappedTextIsOneSegmentButSeparatedParagraphsStayLocal() {
        assertTrue(canSendOnline("The library opens\r\nat noon."))
        assertFalse(canSendOnline("The library opens.\r\n \r\nReaders wait outside."))
        assertFalse(canSendOnline("The library opens.\u2029Readers wait outside."))
    }
}
