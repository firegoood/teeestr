package ir.sectstream.test

import ir.sectstream.core.model.PlaybackMode
import ir.sectstream.data.source.holysect.HolySectExtractors

internal val srcsetTests = suite("Poster srcset selection") {

    test("picks the widest candidate") {
        val srcset = "small.jpg 320w, medium.jpg 640w, large.jpg 1280w"
        assertEquals("large.jpg", HolySectExtractors.bestSrcsetCandidate(srcset))
    }

    test("handles unordered candidates") {
        val srcset = "large.jpg 1280w, small.jpg 320w, medium.jpg 640w"
        assertEquals("large.jpg", HolySectExtractors.bestSrcsetCandidate(srcset))
    }

    test("supports density descriptors") {
        assertEquals("hi.jpg", HolySectExtractors.bestSrcsetCandidate("lo.jpg 1x, hi.jpg 2x"))
    }

    test("rejects data uri placeholders even though they contain commas") {
        // Regression: naive comma splitting shreds a data: URI and mistakes its base64 tail for
        // a real image URL. Real WordPress lazy-loading markup emits exactly this shape.
        val srcset = "data:image/gif;base64,R0lGODlhAQABAAA 10w, real.jpg 800w"
        assertEquals("real.jpg", HolySectExtractors.bestSrcsetCandidate(srcset))
    }

    test("tokenises srcset without breaking comma-bearing urls") {
        val parsed = HolySectExtractors.parseSrcsetCandidates("data:image/gif;base64,AAA 1w, real.jpg 800w")
        assertEquals(2, parsed.size)
        assertEquals("data:image/gif;base64,AAA", parsed[0].first)
        assertEquals("1w", parsed[0].second)
        assertEquals("real.jpg", parsed[1].first)
        assertEquals("800w", parsed[1].second)
    }

    test("returns null when nothing is usable") {
        assertNull(HolySectExtractors.bestSrcsetCandidate(""))
        assertNull(HolySectExtractors.bestSrcsetCandidate("   "))
        assertNull(HolySectExtractors.bestSrcsetCandidate("data:image/gif;base64,AAA 1w"))
        assertNull(HolySectExtractors.bestSrcsetCandidate("data:image/png;base64,iVBORw0KGgo="))
    }

    test("handles a single candidate with no descriptor") {
        assertEquals("only.jpg", HolySectExtractors.bestSrcsetCandidate("only.jpg"))
    }

    test("handles real wordpress srcset with sized filenames") {
        val srcset = "IMG-175x310.jpg 175w, IMG-350x620.jpg 350w, IMG-scaled.jpeg 2048w"
        assertEquals("IMG-scaled.jpeg", HolySectExtractors.bestSrcsetCandidate(srcset))
    }

    test("identifies unusable image urls") {
        assertFalse(HolySectExtractors.isUsableImageUrl(""))
        assertFalse(HolySectExtractors.isUsableImageUrl("   "))
        assertFalse(HolySectExtractors.isUsableImageUrl("data:image/png;base64,AAAA"))
        assertTrue(HolySectExtractors.isUsableImageUrl("https://x/y.jpg"))
    }
}

internal val ratingExtractionTests = suite("Rating extraction (two independent scales)") {

    test("extracts an out-of-ten score") {
        assertEquals(9.9, HolySectExtractors.extractScoreOutOfTen("MAL 9.9/10"))
        assertEquals(8.0, HolySectExtractors.extractScoreOutOfTen("IMDb 8/10"))
        assertEquals(6.93, HolySectExtractors.extractScoreOutOfTen("6.93/10"))
    }

    test("reads persian digits in a score") {
        assertEquals(9.0, HolySectExtractors.extractScoreOutOfTen("\u06F9/\u06F1\u06F0"))
    }

    test("NEVER derives a score from an approval percentage") {
        // The source shows "84%" for titles that have no /10 score at all. Producing 8.4 here
        // would be fabricating a rating - explicitly forbidden.
        assertNull(HolySectExtractors.extractScoreOutOfTen("84%"))
        assertNull(HolySectExtractors.extractBareScore("84%"))
        assertNull(HolySectExtractors.extractScoreOutOfTen("100%"))
    }

    test("extracts the approval percentage separately") {
        assertEquals(84, HolySectExtractors.extractApprovalPercent("84%"))
        assertEquals(100, HolySectExtractors.extractApprovalPercent("100%"))
        assertEquals(50, HolySectExtractors.extractApprovalPercent("\u06F5\u06F0%"))
    }

    test("both scales coexist on one card without contaminating each other") {
        // Real card text: "98% 9.9/10".
        val cardText = "98% 9.9/10"
        assertEquals(9.9, HolySectExtractors.extractScoreOutOfTen(cardText))
        assertEquals(98, HolySectExtractors.extractApprovalPercent(cardText))
    }

    test("missing rating stays null rather than defaulting to zero") {
        assertNull(HolySectExtractors.extractScoreOutOfTen(null))
        assertNull(HolySectExtractors.extractScoreOutOfTen(""))
        assertNull(HolySectExtractors.extractScoreOutOfTen("\u0646\u0627\u0645\u0634\u062E\u0635"))
        assertNull(HolySectExtractors.extractApprovalPercent("no numbers here"))
    }

    test("rejects impossible scores") {
        assertNull(HolySectExtractors.extractBareScore("42"))
        assertNull(HolySectExtractors.extractApprovalPercent("980%"))
    }

    test("extracts a bare score from an isolated rating element") {
        assertEquals(9.9, HolySectExtractors.extractBareScore("9.9"))
        assertEquals(8.0, HolySectExtractors.extractBareScore(" 8 "))
    }
}

internal val genreTaxonomyTests = suite("Genre taxonomy (split by content type)") {

    test("accepts the movie genre taxonomy") {
        assertEquals(
            "action",
            HolySectExtractors.genreSlugOf("https://animeandsubholysect.top/genre/action/"),
        )
    }

    test("accepts the SERIES genre taxonomy - the brief's selector would have missed this") {
        // Series use /seriegenre/, not /genre/. A /genre/-only selector loses every series genre.
        assertEquals(
            "action",
            HolySectExtractors.genreSlugOf("https://animeandsubholysect.top/seriegenre/action/"),
        )
    }

    test("handles percent-encoded persian genre slugs") {
        val href = "https://animeandsubholysect.top/seriegenre/%d8%a7%da%a9%d8%b4%d9%86/"
        assertEquals("%d8%a7%da%a9%d8%b4%d9%86", HolySectExtractors.genreSlugOf(href))
    }

    test("rejects category, country, release and language taxonomies") {
        // These are real taxonomies on the source but they are NOT genres.
        assertNull(HolySectExtractors.genreSlugOf("https://animeandsubholysect.top/movie_cats/donghua/"))
        assertNull(HolySectExtractors.genreSlugOf("https://animeandsubholysect.top/country/china/"))
        assertNull(HolySectExtractors.genreSlugOf("https://animeandsubholysect.top/release/2023/"))
        assertNull(HolySectExtractors.genreSlugOf("https://animeandsubholysect.top/language/chinese/"))
    }

    test("rejects malformed taxonomy links") {
        assertNull(HolySectExtractors.genreSlugOf("https://animeandsubholysect.top/"))
        assertNull(HolySectExtractors.genreSlugOf("/genre/"))
        assertNull(HolySectExtractors.genreSlugOf(""))
    }

    test("identifies archive roots that must never become detail entries") {
        assertTrue(HolySectExtractors.isArchiveRoot("https://animeandsubholysect.top/series/"))
        assertTrue(HolySectExtractors.isArchiveRoot("https://animeandsubholysect.top/movies/"))
        assertFalse(HolySectExtractors.isArchiveRoot("https://animeandsubholysect.top/series/renegade-immortal/"))
    }
}

internal val modeDerivationTests = suite("Mode derivation from real source labels") {

    test("explicit data-mode wins over any label") {
        assertEquals(PlaybackMode.DUB, HolySectExtractors.deriveMode("\u0632\u06CC\u0631\u0646\u0648\u06CC\u0633", dataMode = "dub"))
    }

    test("recognises soft subtitles") {
        // Real label: «زیرنویس سافت‌ساب»
        val label = "\u0642\u0633\u0645\u062A 151\u0632\u06CC\u0631\u0646\u0648\u06CC\u0633 \u0633\u0627\u0641\u062A\u200C\u0633\u0627\u0628"
        assertEquals(PlaybackMode.SOFTSUB, HolySectExtractors.deriveMode(label))
    }

    test("recognises hard subtitles") {
        // Real label: «زیرنویس چسبیده»
        val label = "\u062F\u0627\u0646\u0644\u0648\u062F \u0641\u06CC\u0644\u0645\u0632\u06CC\u0631\u0646\u0648\u06CC\u0633 \u0686\u0633\u0628\u06CC\u062F\u0647"
        assertEquals(PlaybackMode.HARDSUB, HolySectExtractors.deriveMode(label))
    }

    test("recognises dub") {
        assertEquals(PlaybackMode.DUB, HolySectExtractors.deriveMode("\u062F\u0648\u0628\u0644\u0647"))
    }

    test("bare subtitle label maps to SUB, not SOFTSUB") {
        assertEquals(PlaybackMode.SUB, HolySectExtractors.deriveMode("\u0632\u06CC\u0631\u0646\u0648\u06CC\u0633"))
    }

    test("documented fallback applies when no signal exists") {
        assertEquals(PlaybackMode.DEFAULT, HolySectExtractors.deriveMode("Episode 12"))
        assertEquals(PlaybackMode.DEFAULT, HolySectExtractors.deriveMode(null))
        assertEquals(PlaybackMode.DEFAULT, HolySectExtractors.deriveMode(""))
        assertEquals(PlaybackMode.SUB, PlaybackMode.DEFAULT, "documented default is SUB")
    }

    test("invalid data-mode falls through to label derivation") {
        assertEquals(PlaybackMode.DUB, HolySectExtractors.deriveMode("\u062F\u0648\u0628\u0644\u0647", dataMode = "garbage"))
    }
}

internal val numberDerivationTests = suite("Season and episode number derivation") {

    test("explicit attributes win") {
        assertEquals(3, HolySectExtractors.deriveSeasonNumber("3", "\u0641\u0635\u0644 1", ordinalFallback = 9))
        assertEquals(42, HolySectExtractors.deriveEpisodeNumber("42", "\u0642\u0633\u0645\u062A 7"))
    }

    test("falls back to a validated label") {
        assertEquals(2, HolySectExtractors.deriveSeasonNumber(null, "\u0641\u0635\u0644 2", ordinalFallback = 9))
        assertEquals(151, HolySectExtractors.deriveEpisodeNumber(null, "\u0642\u0633\u0645\u062A 151"))
        assertEquals(151, HolySectExtractors.deriveEpisodeNumber(null, "\u0642\u0633\u0645\u062A \u06F1\u06F5\u06F1"))
    }

    test("season falls back to its ordinal position") {
        assertEquals(4, HolySectExtractors.deriveSeasonNumber(null, "unparseable", ordinalFallback = 4))
        assertEquals(1, HolySectExtractors.deriveSeasonNumber(null, null, ordinalFallback = 0), "never below 1")
    }

    test("episode returns null rather than guessing - a wrong number breaks the playback key") {
        assertNull(HolySectExtractors.deriveEpisodeNumber(null, "\u0642\u0633\u0645\u062A"))
        assertNull(HolySectExtractors.deriveEpisodeNumber(null, null))
        assertNull(HolySectExtractors.deriveEpisodeNumber(null, ""))
    }

    test("rejects zero and negative numbers from attributes") {
        assertEquals(5, HolySectExtractors.deriveSeasonNumber("0", null, ordinalFallback = 5))
        assertNull(HolySectExtractors.deriveEpisodeNumber("0", null))
        assertNull(HolySectExtractors.deriveEpisodeNumber("-3", null))
    }

    test("english labels also parse") {
        assertEquals(2, HolySectExtractors.deriveSeasonNumber(null, "Season 2", ordinalFallback = 9))
        assertEquals(12, HolySectExtractors.deriveEpisodeNumber(null, "Episode 12"))
        assertEquals(12, HolySectExtractors.deriveEpisodeNumber(null, "EP 12"))
    }
}

internal val authGateTests = suite("Authorization gate detection (CAPTURED strings)") {

    test("detects the real player gate body") {
        val captured = "\u0644\u06CC\u0646\u06A9 \u067E\u062E\u0634 \u06CC\u0627\u0641\u062A \u0646\u0634\u062F \u06CC\u0627 \u062F\u0633\u062A\u0631\u0633\u06CC \u0645\u0633\u062F\u0648\u062F \u0627\u0633\u062A."
        assertTrue(HolySectExtractors.requiresAuthorization(captured))
    }

    test("detects the real episode-row gate") {
        val captured = "\u0628\u0631\u0627\u06CC \u062F\u0627\u0646\u0644\u0648\u062F/\u067E\u062E\u0634 \u0628\u0627\u06CC\u062F \u062B\u0628\u062A\u200C\u0646\u0627\u0645 \u06A9\u0646\u06CC\u062F \u06CC\u0627 \u0648\u0627\u0631\u062F \u0634\u0648\u06CC\u062F"
        assertTrue(HolySectExtractors.requiresAuthorization(captured))
    }

    test("detects a sign-in link") {
        assertTrue(HolySectExtractors.requiresAuthorization("""<a href="/sign-in/">login</a>"""))
    }

    test("does not false-positive on ordinary content") {
        assertFalse(HolySectExtractors.requiresAuthorization("<html><body>normal page</body></html>"))
        assertFalse(HolySectExtractors.requiresAuthorization(""))
    }
}
