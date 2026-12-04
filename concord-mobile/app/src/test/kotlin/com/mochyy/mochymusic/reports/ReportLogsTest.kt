package com.mochyy.mochymusic.reports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportLogsTest {

    @Test
    fun `private values are redacted`() {
        assertEquals("[redacted: private value]", ReportLogs.sanitize("cookie=abc123"))
        assertEquals("[redacted: private value]", ReportLogs.sanitize("Authorization: Bearer xyz"))
    }

    @Test
    fun `urls lose their query`() {
        assertEquals(
            "fetching https://example.com/a",
            ReportLogs.sanitize("fetching https://example.com/a?utm=1"),
        )
    }

    @Test
    fun `ordinary lines stay`() {
        assertEquals("plays from Apple Music", ReportLogs.sanitize("plays from Apple Music"))
        assertNull(ReportLogs.sanitize(""))
    }
}
