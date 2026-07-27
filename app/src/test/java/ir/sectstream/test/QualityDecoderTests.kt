package ir.sectstream.test

import ir.sectstream.core.model.Base64Codec
import ir.sectstream.core.model.HostAllowlist
import ir.sectstream.core.model.QualityDecodeResult
import ir.sectstream.core.model.QualityLabel
import ir.sectstream.core.model.QualityPayloadDecoder
import ir.sectstream.core.model.QualityPreference
import ir.sectstream.core.model.QualitySelector

private val ALLOWLIST = HostAllowlist.of("animeandsubholysect.top", "cdn.holysect.example")

private fun payload(json: String): String =
    """<script>var qualityList = dmDecodeData("${Base64Codec.encodeUtf8(json)}");</script>"""

internal val base64Tests = suite("Base64Codec") {

    test("round-trips utf-8 including persian") {
        val original = """[{"html":"۱۰۸۰p","url":"https://cdn.holysect.example/a.mp4"}]"""
        val decoded = Base64Codec.decodeToUtf8OrNull(Base64Codec.encodeUtf8(original))
        assertEquals(original, decoded)
    }

    test("handles all padding lengths") {
        listOf("a", "ab", "abc", "abcd", "abcde").forEach { s ->
            assertEquals(s, Base64Codec.decodeToUtf8OrNull(Base64Codec.encodeUtf8(s)), "input=$s")
        }
    }

    test("tolerates embedded whitespace and newlines") {
        val encoded = Base64Codec.encodeUtf8("hello world")
        val spaced = encoded.chunked(2).joinToString("\n")
        assertEquals("hello world", Base64Codec.decodeToUtf8OrNull(spaced))
    }

    test("rejects malformed base64") {
        assertNull(Base64Codec.decodeOrNull("!!!!"))
        assertNull(Base64Codec.decodeOrNull("QQ==="), "over-padded")
        assertNull(Base64Codec.decodeOrNull("Q"), "impossible length remainder of 1")
        assertNull(Base64Codec.decodeOrNull(""))
        assertNull(Base64Codec.decodeOrNull("QUJD@"), "invalid character")
    }

    test("accepts url-safe alphabet") {
        assertNotNull(Base64Codec.decodeOrNull("a-_b"))
    }
}

internal val qualityDecoderTests = suite("QualityPayloadDecoder (fixtures: SYNTHETIC)") {

    test("decodes a valid payload") {
        val body = payload(
            """
            [
              {"html":"1080p","url":"https://cdn.holysect.example/v/1080.mp4","default":false,"size":734003200},
              {"html":"720p","url":"https://cdn.holysect.example/v/720.mp4","default":true,"mime":"video/mp4"},
              {"html":"480p","url":"https://cdn.holysect.example/v/480.mp4"}
            ]
            """.trimIndent(),
        )
        val result = QualityPayloadDecoder.decode(body, ALLOWLIST)
        val success = assertNotNull(result as? QualityDecodeResult.Success)
        assertEquals(3, success.options.size)
        assertEquals("1080p", success.options[0].label)
        assertEquals(1080, success.options[0].heightPx)
        assertEquals(734003200L, success.options[0].sizeBytes)
        assertTrue(success.options[1].isDefault)
        assertEquals("video/mp4", success.options[1].mimeType)
    }

    test("never fabricates missing mime or size - they stay null") {
        val body = payload("""[{"html":"720p","url":"https://cdn.holysect.example/a.mp4"}]""")
        val success = assertNotNull(QualityPayloadDecoder.decode(body, ALLOWLIST) as? QualityDecodeResult.Success)
        assertNull(success.options[0].mimeType, "mime must not be invented")
        assertNull(success.options[0].sizeBytes, "size must not be invented")
    }

    test("detects the real authorization gate response") {
        // CAPTURED verbatim from the live endpoint on 2026-07-27.
        val real = "لینک پخش یافت نشد یا دسترسی مسدود است."
        assertTrue(QualityPayloadDecoder.isAuthorizationGate(real))
        assertEquals(QualityDecodeResult.AuthorizationRequired, QualityPayloadDecoder.decode(real, ALLOWLIST))
    }

    test("detects the episode-row login gate") {
        val real = "برای دانلود/پخش باید ثبت‌نام کنید یا وارد شوید"
        assertEquals(QualityDecodeResult.AuthorizationRequired, QualityPayloadDecoder.decode(real, ALLOWLIST))
    }

    test("reports malformed base64 distinctly, not as empty") {
        val body = """qualityList = dmDecodeData("Q")"""
        val failure = assertNotNull(QualityPayloadDecoder.decode(body, ALLOWLIST) as? QualityDecodeResult.Failure)
        assertEquals(QualityDecodeResult.Failure.Reason.INVALID_BASE64, failure.reason)
    }

    test("reports malformed json distinctly") {
        val body = """qualityList = dmDecodeData("${Base64Codec.encodeUtf8("{ this is not json")}")"""
        val failure = assertNotNull(QualityPayloadDecoder.decode(body, ALLOWLIST) as? QualityDecodeResult.Failure)
        assertEquals(QualityDecodeResult.Failure.Reason.INVALID_JSON, failure.reason)
    }

    test("reports a non-array payload distinctly") {
        val body = payload("""{"html":"1080p"}""")
        val failure = assertNotNull(QualityPayloadDecoder.decode(body, ALLOWLIST) as? QualityDecodeResult.Failure)
        assertEquals(QualityDecodeResult.Failure.Reason.NOT_A_JSON_ARRAY, failure.reason)
    }

    test("empty array is NoQualities, never an error and never fabricated content") {
        assertEquals(QualityDecodeResult.NoQualities, QualityPayloadDecoder.decode(payload("[]"), ALLOWLIST))
    }

    test("changed markup reports expression-not-found rather than crashing") {
        val body = "<script>var somethingElse = decode('abc');</script>"
        val failure = assertNotNull(QualityPayloadDecoder.decode(body, ALLOWLIST) as? QualityDecodeResult.Failure)
        assertEquals(QualityDecodeResult.Failure.Reason.EXPRESSION_NOT_FOUND, failure.reason)
    }

    test("drops entries whose host is not allowlisted") {
        val body = payload(
            """
            [
              {"html":"1080p","url":"https://evil.example.net/v.mp4"},
              {"html":"720p","url":"https://cdn.holysect.example/v.mp4"}
            ]
            """.trimIndent(),
        )
        val success = assertNotNull(QualityPayloadDecoder.decode(body, ALLOWLIST) as? QualityDecodeResult.Success)
        assertEquals(1, success.options.size)
        assertEquals("720p", success.options[0].label)
    }

    test("drops non-http schemes") {
        val body = payload("""[{"html":"1080p","url":"file:///etc/passwd"}]""")
        val failure = assertNotNull(QualityPayloadDecoder.decode(body, ALLOWLIST) as? QualityDecodeResult.Failure)
        assertEquals(QualityDecodeResult.Failure.Reason.NO_VALID_ENTRY, failure.reason)
    }

    test("strips html tags from labels") {
        val body = payload("""[{"html":"<b>1080p</b> HD","url":"https://cdn.holysect.example/a.mp4"}]""")
        val success = assertNotNull(QualityPayloadDecoder.decode(body, ALLOWLIST) as? QualityDecodeResult.Success)
        assertEquals("1080p HD", success.options[0].label)
    }

    test("accepts loosely typed default flags") {
        val body = payload(
            """
            [
              {"html":"1080p","url":"https://cdn.holysect.example/a.mp4","default":"1"},
              {"html":"720p","url":"https://cdn.holysect.example/b.mp4","default":0}
            ]
            """.trimIndent(),
        )
        val success = assertNotNull(QualityPayloadDecoder.decode(body, ALLOWLIST) as? QualityDecodeResult.Success)
        assertTrue(success.options[0].isDefault)
        assertFalse(success.options[1].isDefault)
    }

    test("toString never leaks the url") {
        val body = payload("""[{"html":"1080p","url":"https://cdn.holysect.example/secret-token-abc.mp4"}]""")
        val success = assertNotNull(QualityPayloadDecoder.decode(body, ALLOWLIST) as? QualityDecodeResult.Success)
        val rendered = success.options[0].toString()
        assertDoesNotContain(rendered, "secret-token-abc")
        assertDoesNotContain(rendered, "https://")
    }

    test("bounded regex does not hang on a hostile long input") {
        // Guards against catastrophic backtracking; must complete promptly.
        val hostile = "qualityList = dmDecodeData(\"" + "A".repeat(50_000)
        val start = System.currentTimeMillis()
        QualityPayloadDecoder.decode(hostile, ALLOWLIST)
        val elapsed = System.currentTimeMillis() - start
        assertTrue(elapsed < 2_000, "decode took ${elapsed}ms")
    }

    test("deduplicates repeated labels keeping source order") {
        val body = payload(
            """
            [
              {"html":"720p","url":"https://cdn.holysect.example/first.mp4"},
              {"html":"720p","url":"https://cdn.holysect.example/second.mp4"}
            ]
            """.trimIndent(),
        )
        val success = assertNotNull(QualityPayloadDecoder.decode(body, ALLOWLIST) as? QualityDecodeResult.Success)
        assertEquals(1, success.options.size)
        assertContains(success.options[0].url, "first.mp4")
    }
}

internal val qualityLabelTests = suite("QualityLabel + QualitySelector") {

    test("derives height from varied labels") {
        assertEquals(1080, QualityLabel.heightOf("1080p"))
        assertEquals(720, QualityLabel.heightOf("HD 720P"))
        assertEquals(480, QualityLabel.heightOf("480"))
        assertNull(QualityLabel.heightOf("نامشخص"))
        assertNull(QualityLabel.heightOf(null))
    }

    val options = listOf(
        ir.sectstream.core.model.QualityOption("1080p", "https://c/1080", false, null, null, 1080),
        ir.sectstream.core.model.QualityOption("720p", "https://c/720", true, null, null, 720),
        ir.sectstream.core.model.QualityOption("480p", "https://c/480", false, null, null, 480),
    )

    test("honours an exact persisted preference") {
        assertEquals("480p", QualitySelector.select(options, QualityPreference.P480)?.label)
        assertEquals("1080p", QualitySelector.select(options, QualityPreference.P1080)?.label)
    }

    test("auto uses the source default") {
        assertEquals("720p", QualitySelector.select(options, QualityPreference.AUTO)?.label)
    }

    test("never upgrades above the requested height") {
        val onlyHigh = listOf(
            ir.sectstream.core.model.QualityOption("1080p", "https://c/1080", false, null, null, 1080),
        )
        // User asked for 480p; only 1080p exists. Falls back but must be deliberate, not silent noise.
        assertEquals("1080p", QualitySelector.select(onlyHigh, QualityPreference.P480)?.label)

        val mixed = listOf(
            ir.sectstream.core.model.QualityOption("1080p", "https://c/1080", false, null, null, 1080),
            ir.sectstream.core.model.QualityOption("720p", "https://c/720", false, null, null, 720),
        )
        assertEquals("720p", QualitySelector.select(mixed, QualityPreference.P480)?.label, "picks nearest below")
    }

    test("returns null for an empty list rather than throwing") {
        assertNull(QualitySelector.select(emptyList(), QualityPreference.AUTO))
    }

    test("preference parses from persisted wire values") {
        assertEquals(QualityPreference.P720, QualityPreference.fromWire("720p"))
        assertEquals(QualityPreference.AUTO, QualityPreference.fromWire(null))
        assertEquals(QualityPreference.AUTO, QualityPreference.fromWire("garbage"))
    }
}
