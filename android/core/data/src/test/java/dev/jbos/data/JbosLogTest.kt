package dev.jbos.data

import dev.jbos.data.log.JbosLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class JbosLogTest {

    @Test
    fun `redact removes URLs, including credentials in the path`() {
        val text = "Failed to load http://iptv.example.com:8080/live/alice/s3cret/123.ts after retry"
        val redacted = JbosLog.redact(text)
        assertEquals("Failed to load <url> after retry", redacted)
        assertFalse(redacted.contains("s3cret"))
    }

    @Test
    fun `redact removes username and password parameters outside URLs`() {
        val redacted = JbosLog.redact("bad query username=alice&password=s3cret&action=x")
        assertEquals("bad query username=<redacted>&password=<redacted>&action=x", redacted)
    }

    @Test
    fun `describe gives the class name and a redacted message`() {
        val error = IllegalStateException("cannot open https://h/x?password=p")
        assertEquals("IllegalStateException: cannot open <url>", JbosLog.describe(error))
        assertEquals("RuntimeException", JbosLog.describe(RuntimeException()))
    }
}
