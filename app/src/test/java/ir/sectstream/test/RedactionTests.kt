package ir.sectstream.test

import ir.sectstream.core.common.MiniJson
import ir.sectstream.core.common.Redaction

internal val redactionTests = suite("Redaction of secrets") {

    test("summarises a signed url without leaking the path or query") {
        val signed = "https://cdn.example.com/media/abc123/secret-file.mp4?token=SUPERSECRET&expires=999"
        val summary = Redaction.safeUrlSummary(signed)
        assertDoesNotContain(summary, "SUPERSECRET")
        assertDoesNotContain(summary, "secret-file")
        assertDoesNotContain(summary, "token")
        assertContains(summary, "cdn.example.com")
    }

    test("returns a placeholder for junk input rather than echoing it") {
        assertDoesNotContain(Redaction.safeUrlSummary(null), "null")
        assertDoesNotContain(Redaction.safeUrlSummary("not a url"), "not a url")
    }

    test("extracts a safe host") {
        assertEquals("cdn.example.com", Redaction.safeHost("https://cdn.example.com/a?token=x"))
    }

    test("identifies sensitive parameter names") {
        listOf("token", "access_token", "X-Amz-Signature", "sig", "hash", "md5", "expires", "policy", "jwt")
            .forEach { assertTrue(Redaction.isSensitiveParameterName(it), "$it should be sensitive") }
    }

    test("does not over-redact innocuous catalog parameters") {
        // Regression: a bare "e" hint used to match page/type/order via substring, which made
        // every diagnostic unreadable. Catalog facets must stay visible for troubleshooting.
        listOf("page", "paged", "type", "order", "genr", "countr", "cat", "hasdub", "hassub")
            .forEach { assertFalse(Redaction.isSensitiveParameterName(it), "$it should not be sensitive") }
    }

    test("short signed-token parameter names are redacted as exact matches") {
        listOf("st", "e", "s").forEach {
            assertTrue(Redaction.isSensitiveParameterName(it), "$it should be sensitive as an exact match")
        }
    }

    test("redacts urls embedded in error messages") {
        val raw = "failed to open https://cdn.example.com/v/token-abc.mp4?sig=DEADBEEF after 3 tries"
        val safe = Redaction.safeErrorMessage(raw)
        assertDoesNotContain(safe, "DEADBEEF")
        assertDoesNotContain(safe, "token-abc")
        assertContains(safe, "failed to open")
    }

    test("caps message length so logs cannot be flooded") {
        val long = "x".repeat(5_000)
        assertTrue(Redaction.safeErrorMessage(long).length <= 300)
    }

    test("blank message becomes a known placeholder") {
        assertEquals("نامشخص", Redaction.safeErrorMessage(null))
        assertEquals("نامشخص", Redaction.safeErrorMessage("  "))
    }
}

internal val miniJsonTests = suite("MiniJson strictness") {

    test("parses objects, arrays, numbers, strings, booleans and null") {
        val value = assertNotNull(MiniJson.parseOrNull("""{"a":[1,2.5,-3e2],"b":"x","c":true,"d":null}"""))
        val obj = assertNotNull(value as? ir.sectstream.core.common.JsonValue.Obj)
        assertEquals(4, obj.entries.size)
        val arr = assertNotNull(obj.entries["a"] as? ir.sectstream.core.common.JsonValue.Arr)
        assertEquals(3, arr.items.size)
        assertEquals(-300.0, arr.items[2].asDouble)
    }

    test("handles escapes and unicode") {
        val value = assertNotNull(MiniJson.parseOrNull(""""a\"b\n\u062A""""))
        assertEquals("a\"b\n\u062A", value.asString)
    }

    test("rejects malformed json rather than throwing") {
        listOf("{", "[1,]", "{\"a\":}", "tru", "01x", "\"unterminated", "{\"a\" 1}", "")
            .forEach { assertNull(MiniJson.parseOrNull(it), "should reject: $it") }
    }

    test("rejects trailing garbage") {
        assertNull(MiniJson.parseOrNull("""{"a":1} extra"""))
    }

    test("rejects raw control characters in strings") {
        assertNull(MiniJson.parseOrNull("\"a\u0001b\""))
    }

    test("bounded depth prevents stack exhaustion from hostile input") {
        val deep = "[".repeat(500) + "]".repeat(500)
        assertNull(MiniJson.parseOrNull(deep))
    }

    test("rejects oversized input") {
        assertNull(MiniJson.parseOrNull("\"" + "a".repeat(MiniJson.MAX_INPUT_LENGTH + 10) + "\""))
    }

    test("loose boolean coercion for real-world payloads") {
        val v = assertNotNull(MiniJson.parseOrNull("""{"a":"1","b":0,"c":"true","d":"nope"}"""))
        val obj = assertNotNull(v as? ir.sectstream.core.common.JsonValue.Obj)
        assertEquals(true, obj.entries["a"]?.asBoolean)
        assertEquals(false, obj.entries["b"]?.asBoolean)
        assertEquals(true, obj.entries["c"]?.asBoolean)
        assertNull(obj.entries["d"]?.asBoolean)
    }
}
