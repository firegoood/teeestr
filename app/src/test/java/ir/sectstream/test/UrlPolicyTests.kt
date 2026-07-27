package ir.sectstream.test

import ir.sectstream.core.model.AnimeId
import ir.sectstream.core.model.ContentType
import ir.sectstream.core.model.HostAllowlist
import ir.sectstream.core.model.UrlPolicy

private const val BASE = "https://animeandsubholysect.top"

internal val urlPolicyTests = suite("UrlPolicy / canonicalisation") {

    test("parses an absolute https url") {
        val parts = assertNotNull(UrlPolicy.parse("https://animeandsubholysect.top/series/x/?a=1#frag"))
        assertEquals("https", parts.scheme)
        assertEquals("animeandsubholysect.top", parts.host)
        assertEquals("/series/x/", parts.path)
        assertEquals("a=1", parts.query)
        assertNull(parts.port)
    }

    test("rejects non-http schemes") {
        assertNull(UrlPolicy.parse("ftp://example.com/a"))
        assertNull(UrlPolicy.parse("javascript:alert(1)"))
        assertNull(UrlPolicy.parse("data:text/html;base64,AAAA"))
        assertNull(UrlPolicy.parse("file:///etc/passwd"))
    }

    test("rejects urls with embedded credentials") {
        // A media URL must never carry userinfo; treat it as malformed rather than strip it.
        assertNull(UrlPolicy.parse("https://user:pass@cdn.example.com/a.mp4"))
    }

    test("lower-cases host but preserves path case and percent-encoding") {
        val parts = assertNotNull(UrlPolicy.parse("https://EXAMPLE.COM/Series/%D8%A7%DB%8C/"))
        assertEquals("example.com", parts.host)
        assertEquals("/Series/%D8%A7%DB%8C/", parts.path)
    }

    test("canonicalises a relative href against the base") {
        val url = UrlPolicy.resolveCanonicalDetailUrl(BASE, "/series/renegade-immortal/")
        assertEquals("https://animeandsubholysect.top/series/renegade-immortal/", url)
    }

    test("adds a single trailing slash and strips query and fragment") {
        val url = UrlPolicy.resolveCanonicalDetailUrl(BASE, "/series/abc?utm=1#top")
        assertEquals("https://animeandsubholysect.top/series/abc/", url)
    }

    test("preserves percent-encoded persian slugs verbatim") {
        // Real slug observed on the source. Decoding+re-encoding would change identity.
        val slug = "/series/%d8%a7%d8%b1%d8%a8%d8%a7%d8%a8%d8%a7%d9%86-%da%a9%d9%87%d9%86-ancient-lords/"
        val url = assertNotNull(UrlPolicy.resolveCanonicalDetailUrl(BASE, slug))
        assertContains(url, "%d8%a7%d8%b1%d8%a8%d8%a7%d8%a8%d8%a7%d9%86")
        assertEquals("https://animeandsubholysect.top$slug", url)
    }

    test("resolves protocol-relative and absolute hrefs") {
        assertEquals(
            "https://cdn.example.com/movies/x/",
            UrlPolicy.resolveCanonicalDetailUrl(BASE, "//cdn.example.com/movies/x"),
        )
        assertEquals(
            "https://other.example.com/series/y/",
            UrlPolicy.resolveCanonicalDetailUrl(BASE, "https://other.example.com/series/y"),
        )
    }

    test("rejects junk hrefs") {
        assertNull(UrlPolicy.resolveCanonicalDetailUrl(BASE, "#"))
        assertNull(UrlPolicy.resolveCanonicalDetailUrl(BASE, ""))
        assertNull(UrlPolicy.resolveCanonicalDetailUrl(BASE, "javascript:void(0)"))
        assertNull(UrlPolicy.resolveCanonicalDetailUrl(BASE, "/"))
    }

    test("normalises dot segments") {
        assertEquals("/series/x/", UrlPolicy.normalizeDotSegments("/series/./x/"))
        assertEquals("/x/", UrlPolicy.normalizeDotSegments("/series/../x/"))
    }

    test("drops default ports but keeps explicit non-default ports") {
        assertEquals(
            "https://example.com/series/x/",
            UrlPolicy.resolveCanonicalDetailUrl(BASE, "https://example.com:443/series/x"),
        )
        assertEquals(
            "https://example.com:8443/series/x/",
            UrlPolicy.resolveCanonicalDetailUrl(BASE, "https://example.com:8443/series/x"),
        )
    }
}

internal val contentTypeTests = suite("ContentType derivation") {

    test("derives series and movie from the canonical url") {
        assertEquals(
            ContentType.SERIES,
            ContentType.fromCanonicalUrl("https://animeandsubholysect.top/series/renegade-immortal/"),
        )
        assertEquals(
            ContentType.MOVIE,
            ContentType.fromCanonicalUrl("https://animeandsubholysect.top/movies/%d9%86%da%98%d8%a7-ne-zha/"),
        )
    }

    test("returns null for archive roots so they are never treated as details") {
        // The source's own nav links to these; they must be rejected as catalog candidates.
        assertNull(ContentType.fromCanonicalUrl("https://animeandsubholysect.top/series/"))
        assertNull(ContentType.fromCanonicalUrl("https://animeandsubholysect.top/movies/"))
    }

    test("returns null for unrelated paths rather than defaulting to series") {
        assertNull(ContentType.fromCanonicalUrl("https://animeandsubholysect.top/genre/action/"))
        assertNull(ContentType.fromCanonicalUrl("https://animeandsubholysect.top/movie_cats/donghua/"))
        assertNull(ContentType.fromCanonicalUrl("https://animeandsubholysect.top/"))
    }

    test("movie maps to the correct player wire value, never 'series'") {
        // Guards the brief's explicit requirement: never hard-code series for a movie.
        assertEquals("movie", ContentType.MOVIE.playerWireValue)
        assertEquals("movies", ContentType.MOVIE.catalogWireValue)
        assertEquals("series", ContentType.SERIES.playerWireValue)
    }

    test("parses persisted wire values") {
        assertEquals(ContentType.MOVIE, ContentType.fromWire("movies"))
        assertEquals(ContentType.MOVIE, ContentType.fromWire("movie"))
        assertEquals(ContentType.SERIES, ContentType.fromWire("SERIES"))
        assertNull(ContentType.fromWire("nonsense"))
    }
}

internal val animeIdTests = suite("AnimeId identity") {

    test("is stable and derived from the path only") {
        val a = AnimeId.from("holysect", "https://animeandsubholysect.top/series/renegade-immortal/")
        val b = AnimeId.from("holysect", "https://animeandsubholysect.top/series/renegade-immortal/?utm_source=x")
        assertEquals(a, b, "query strings must not affect identity")
    }

    test("differs across sources and titles") {
        val a = AnimeId.from("holysect", "$BASE/series/a/")
        val b = AnimeId.from("other", "$BASE/series/a/")
        val c = AnimeId.from("holysect", "$BASE/series/b/")
        assertNotEquals(a, b)
        assertNotEquals(a, c)
    }

    test("never contains a raw url") {
        // Navigation carries AnimeId; a raw URL inside it would violate the navigation rule.
        val id = AnimeId.from("holysect", "$BASE/series/renegade-immortal/")
        assertDoesNotContain(id.value, "https://")
        assertDoesNotContain(id.value, "animeandsubholysect.top")
    }

    test("rejects a url with no usable path") {
        assertThrows<IllegalArgumentException> { AnimeId.from("holysect", "https://animeandsubholysect.top/") }
    }

    test("rejects a blank id") {
        assertThrows<IllegalArgumentException> { AnimeId("") }
    }
}

internal val hostAllowlistTests = suite("HostAllowlist") {

    val allowlist = HostAllowlist.of("animeandsubholysect.top", "cdn.example.com")

    test("allows exact hosts and subdomains") {
        assertTrue(allowlist.allowsHost("animeandsubholysect.top"))
        assertTrue(allowlist.allowsHost("media.animeandsubholysect.top"))
        assertTrue(allowlist.allowsHost("CDN.EXAMPLE.COM"))
    }

    test("rejects lookalike hosts - the classic endsWith bug") {
        assertFalse(allowlist.allowsHost("evil-animeandsubholysect.top"))
        assertFalse(allowlist.allowsHost("animeandsubholysect.top.evil.com"))
        assertFalse(allowlist.allowsHost("notcdn.example.com.attacker.net"))
    }

    test("rejects blank and null hosts") {
        assertFalse(allowlist.allowsHost(null))
        assertFalse(allowlist.allowsHost(""))
        assertFalse(allowlist.allowsHost("   "))
    }

    test("rejects non-http schemes even on allowed hosts") {
        assertFalse(allowlist.allowsUrl("ftp://cdn.example.com/a.mp4"))
        assertTrue(allowlist.allowsUrl("https://cdn.example.com/a.mp4"))
    }

    test("validates every hop of a redirect chain") {
        assertTrue(
            allowlist.allowsChain(
                listOf("https://animeandsubholysect.top/player.php", "https://cdn.example.com/v.mp4"),
            ),
        )
        // An open redirect through an untrusted intermediary must fail even if the end is allowed.
        assertFalse(
            allowlist.allowsChain(
                listOf("https://animeandsubholysect.top/p", "https://untrusted.net/r", "https://cdn.example.com/v.mp4"),
            ),
        )
        assertFalse(allowlist.allowsChain(emptyList()))
    }

    test("trailing dot in host does not bypass the allowlist") {
        assertTrue(allowlist.allowsHost("cdn.example.com."))
    }
}
