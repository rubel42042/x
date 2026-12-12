package com.example

import com.example.model.UsernameParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun normalizeSingle_stripsAtAndUrls() {
        assertEquals("elonmusk", UsernameParser.normalizeSingle("@elonmusk"))
        assertEquals("djiddugdvs", UsernameParser.normalizeSingle("https://x.com/djiddugdvs"))
        assertEquals("jack", UsernameParser.normalizeSingle("http://twitter.com/jack?s=20"))
        assertEquals("nasa", UsernameParser.normalizeSingle("x.com/nasa/status/123"))
        assertNull(UsernameParser.normalizeSingle("https://x.com/home"))
        assertNull(UsernameParser.normalizeSingle("   "))
    }

    @Test
    fun parseBatch_deduplicatesAndPreservesOrder() {
        val raw = """
            @alpha, beta
            https://x.com/Alpha
            twitter.com/gamma
            delta; epsilon
        """.trimIndent()

        val parsed = UsernameParser.parseBatch(
            rawInput = raw,
            existingUsernamesLower = setOf("delta")
        )

        assertEquals(listOf("alpha", "beta", "gamma", "epsilon"), parsed)
    }
}
