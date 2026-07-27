package ir.sectstream.data.source.holysect

import ir.sectstream.core.model.ContentType
import ir.sectstream.core.model.HostAllowlist
import ir.sectstream.core.model.PlaybackMode
import ir.sectstream.core.model.QualityDecodeResult
import ir.sectstream.core.model.QualityPayloadDecoder
import ir.sectstream.core.model.SeasonKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parser contract tests against the committed fixtures.
 *
 * These run under Gradle (`:app:testDebugUnitTest`) because they need Jsoup. The
 * dependency-free half of the parser is additionally executed by `tools/verify-logic-core.sh`.
 *
 * Fixture provenance - CAPTURED vs SYNTHETIC - is documented in
 * `app/src/test/resources/fixtures/README.md`. Tests that rely on contract-derived fixtures say
 * so, so nobody mistakes them for evidence about the live source.
 */
class HolySectParserFixtureTest {

    private val baseUrl = "https://animeandsubholysect.top"
    private var now = 1_000L
    private val parser = HolySectParser(baseUrl = baseUrl, sourceId = "holysect", clock = { now })
    private val allowlist = HostAllowlist.of("animeandsubholysect.top", "cdn.holysect.example")

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/$name")) {
            "missing fixture: $name"
        }.bufferedReader().use { it.readText() }

    // -----------------------------------------------------------------
    // Catalog
    // -----------------------------------------------------------------

    @Test
    fun `catalog parses cards and derives content type from the url`() {
        val result = parser.parseCatalog(fixture("catalog_page.html"))
        val items = result.value

        assertTrue("expected at least 3 items, got ${items.size}", items.size >= 3)

        val series = items.first { it.canonicalDetailUrl.contains("/series/renegade-immortal/") }
        assertEquals(ContentType.SERIES, series.contentType)
        assertEquals("Renegade Immortal", series.title)

        val movie = items.first { it.canonicalDetailUrl.contains("/movies/") }
        assertEquals(ContentType.MOVIE, movie.contentType)
    }

    @Test
    fun `catalog rejects archive roots and junk anchors`() {
        val items = parser.parseCatalog(fixture("catalog_page.html")).value
        assertTrue(
            "archive roots must never appear as catalog entries",
            items.none { it.canonicalDetailUrl.endsWith("/series/") || it.canonicalDetailUrl.endsWith("/movies/") },
        )
    }

    @Test
    fun `catalog de-duplicates the featured carousel against the grid`() {
        val items = parser.parseCatalog(fixture("catalog_page.html")).value
        val urls = items.map { it.canonicalDetailUrl }
        assertEquals("duplicate cards must be collapsed", urls.size, urls.toSet().size)
    }

    @Test
    fun `catalog resolves relative urls and preserves percent-encoded persian slugs`() {
        val items = parser.parseCatalog(fixture("catalog_page.html")).value
        val ancientLords = items.first { it.title == "Ancient Lords" }
        assertTrue(ancientLords.canonicalDetailUrl.startsWith("https://animeandsubholysect.top/series/"))
        assertTrue(
            "percent-encoding must survive canonicalisation",
            ancientLords.canonicalDetailUrl.contains("%d8%a7%d8%b1%d8%a8%d8%a7%d8%a8%d8%a7%d9%86"),
        )
    }

    @Test
    fun `catalog rejects data uri posters and prefers lazy-load attributes`() {
        val items = parser.parseCatalog(fixture("catalog_page.html")).value
        items.forEach { item ->
            item.posterUrl?.let { poster ->
                assertFalse("data: placeholder leaked into poster", poster.startsWith("data:"))
            }
        }
        val renegade = items.first { it.title == "Renegade Immortal" }
        assertEquals(
            "https://animeandsubholysect.top/wp-content/uploads/2026/01/IMG_20260314_054932_362.jpg",
            renegade.posterUrl,
        )
    }

    @Test
    fun `catalog picks the widest srcset candidate`() {
        val items = parser.parseCatalog(fixture("catalog_page.html")).value
        val ancientLords = items.first { it.title == "Ancient Lords" }
        assertEquals(
            "https://animeandsubholysect.top/wp-content/uploads/2026/07/a-2048x2048.jpeg",
            ancientLords.posterUrl,
        )
    }

    @Test
    fun `catalog never fabricates a rating from an approval percentage`() {
        val items = parser.parseCatalog(fixture("catalog_page.html")).value

        val ancientLords = items.first { it.title == "Ancient Lords" }
        assertNull("84% must not become 8.4/10", ancientLords.rating)
        assertEquals(84, ancientLords.approvalPercent)

        val renegade = items.first { it.title == "Renegade Immortal" }
        assertEquals(9.9, renegade.rating!!, 0.001)
        assertEquals(98, renegade.approvalPercent)
    }

    @Test
    fun `changed markup degrades to an empty result with a health report, not a crash`() {
        val result = parser.parseCatalog(fixture("catalog_changed_markup.html"))
        assertTrue(result.value.isEmpty())
        assertFalse("health must record the selector miss", result.health.isHealthy)
        assertTrue(result.health.selectorFailures.contains("card.candidates"))
        // The health summary is shown in diagnostics and must never contain a URL.
        assertFalse(result.health.summary().contains("http"))
    }

    // -----------------------------------------------------------------
    // Search
    // -----------------------------------------------------------------

    @Test
    fun `search parses results`() {
        val items = parser.parseCatalog(fixture("search_results.html")).value
        assertEquals(2, items.size)
        assertTrue(items.all { it.contentType == ContentType.MOVIE })
    }

    @Test
    fun `empty search is an empty result, not an error`() {
        val result = parser.parseCatalog(fixture("search_empty.html"))
        assertTrue(result.value.isEmpty())
    }

    // -----------------------------------------------------------------
    // Series detail
    // -----------------------------------------------------------------

    @Test
    fun `series detail extracts postId title poster and synopsis`() {
        val payload = parser.parseDetail(
            fixture("series_detail.html"),
            "$baseUrl/series/renegade-immortal/",
        ).value

        assertEquals(9421L, payload.postId)
        assertEquals(ContentType.SERIES, payload.contentType)
        assertTrue(payload.title.contains("Renegade Immortal"))
        assertNotNull(payload.posterUrl)
        assertNotNull(payload.synopsis)
        assertEquals(9.9, payload.rating!!, 0.001)
    }

    @Test
    fun `series genres come from the seriegenre taxonomy`() {
        val payload = parser.parseDetail(
            fixture("series_detail.html"),
            "$baseUrl/series/renegade-immortal/",
        ).value

        assertEquals(
            "a /genre/-only selector would have returned zero genres here",
            3,
            payload.genres.size,
        )
        val labels = payload.genres.map { it.label }
        assertTrue(labels.contains("اکشن"))
    }

    @Test
    fun `category country and release links are not treated as genres`() {
        val payload = parser.parseDetail(
            fixture("series_detail.html"),
            "$baseUrl/series/renegade-immortal/",
        ).value
        val slugs = payload.genres.map { it.slug }
        assertFalse(slugs.contains("donghua"))
        assertFalse(slugs.contains("2023"))
    }

    @Test
    fun `series seasons and episodes parse with attribute and regex fallbacks`() {
        val payload = parser.parseDetail(
            fixture("series_detail.html"),
            "$baseUrl/series/renegade-immortal/",
        ).value

        assertEquals(2, payload.seasons.size)

        val first = payload.seasons[0]
        assertEquals(SeasonKey.forSeason(1), first.seasonKey)
        assertEquals(3, first.episodes.size)
        assertEquals(151, first.episodes[0].episodeNumber)
        // Third row has no data-episode and uses Persian digits: «قسمت ۱۴۹».
        assertEquals(149, first.episodes[2].episodeNumber)
        assertEquals(PlaybackMode.SOFTSUB, first.episodes[0].mode)

        val second = payload.seasons[1]
        assertEquals(SeasonKey.forSeason(2), second.seasonKey)
        assertEquals(PlaybackMode.DUB, second.episodes[0].mode)
    }

    @Test
    fun `series detail reports the authorization gate`() {
        val payload = parser.parseDetail(
            fixture("episode_row_auth_gate.html"),
            "$baseUrl/series/renegade-immortal/",
        ).value
        assertTrue("CAPTURED gate string must be recognised", payload.requiresAuthorization)
    }

    // -----------------------------------------------------------------
    // Movie detail
    // -----------------------------------------------------------------

    @Test
    fun `movie detail creates one playback unit and no meaningless season ui`() {
        val payload = parser.parseDetail(
            fixture("movie_detail.html"),
            "$baseUrl/movies/%d9%86%da%98%d8%a7-ne-zha/",
        ).value

        assertEquals(ContentType.MOVIE, payload.contentType)
        assertEquals(1, payload.seasons.size)
        assertEquals(SeasonKey.MOVIE, payload.seasons[0].seasonKey)
        assertEquals(1, payload.seasons[0].episodes.size)
        assertEquals(1, payload.seasons[0].episodes[0].episodeNumber)
    }

    @Test
    fun `movie genres come from the genre taxonomy`() {
        val payload = parser.parseDetail(
            fixture("movie_detail.html"),
            "$baseUrl/movies/%d9%86%da%98%d8%a7-ne-zha/",
        ).value
        assertEquals(2, payload.genres.size)
    }

    @Test
    fun `movie without a rating keeps it null`() {
        val payload = parser.parseDetail(
            fixture("movie_detail.html"),
            "$baseUrl/movies/%d9%86%da%98%d8%a7-ne-zha/",
        ).value
        assertNull("absent rating must stay null, never zero", payload.rating)
    }

    @Test
    fun `movie hardsub mode is derived from the download box label`() {
        val payload = parser.parseDetail(
            fixture("movie_detail.html"),
            "$baseUrl/movies/%d9%86%da%98%d8%a7-ne-zha/",
        ).value
        assertEquals(PlaybackMode.HARDSUB, payload.seasons[0].episodes[0].mode)
    }

    @Test
    fun `movie postId is derived from the body class`() {
        val payload = parser.parseDetail(
            fixture("movie_detail.html"),
            "$baseUrl/movies/%d9%86%da%98%d8%a7-ne-zha/",
        ).value
        assertEquals(1337L, payload.postId)
    }

    // -----------------------------------------------------------------
    // Player payload (CONTRACT-DERIVED fixtures - see fixtures/README.md)
    // -----------------------------------------------------------------

    @Test
    fun `player valid payload decodes three renditions`() {
        val result = QualityPayloadDecoder.decode(fixture("player_valid.html"), allowlist)
        val success = result as QualityDecodeResult.Success
        assertEquals(3, success.options.size)
        assertEquals("1080p", success.options[0].label)
        assertTrue(success.options[1].isDefault)
        assertEquals(734003200L, success.options[0].sizeBytes)
    }

    @Test
    fun `player empty array is NoQualities`() {
        assertEquals(
            QualityDecodeResult.NoQualities,
            QualityPayloadDecoder.decode(fixture("player_no_quality.html"), allowlist),
        )
    }

    @Test
    fun `player malformed base64 is reported distinctly`() {
        val failure = QualityPayloadDecoder.decode(fixture("player_malformed_base64.html"), allowlist)
            as QualityDecodeResult.Failure
        assertEquals(QualityDecodeResult.Failure.Reason.INVALID_BASE64, failure.reason)
    }

    @Test
    fun `player malformed json is reported distinctly`() {
        val failure = QualityPayloadDecoder.decode(fixture("player_malformed_json.html"), allowlist)
            as QualityDecodeResult.Failure
        assertEquals(QualityDecodeResult.Failure.Reason.INVALID_JSON, failure.reason)
    }

    @Test
    fun `player non-array payload is reported distinctly`() {
        val failure = QualityPayloadDecoder.decode(fixture("player_not_array.html"), allowlist)
            as QualityDecodeResult.Failure
        assertEquals(QualityDecodeResult.Failure.Reason.NOT_A_JSON_ARRAY, failure.reason)
    }

    @Test
    fun `player changed markup is reported distinctly`() {
        val failure = QualityPayloadDecoder.decode(fixture("player_changed_markup.html"), allowlist)
            as QualityDecodeResult.Failure
        assertEquals(QualityDecodeResult.Failure.Reason.EXPRESSION_NOT_FOUND, failure.reason)
    }

    @Test
    fun `player entries on an untrusted host are dropped`() {
        val failure = QualityPayloadDecoder.decode(fixture("player_untrusted_host.html"), allowlist)
            as QualityDecodeResult.Failure
        assertEquals(QualityDecodeResult.Failure.Reason.NO_VALID_ENTRY, failure.reason)
    }

    @Test
    fun `player authorization gate is a first-class state, not a parse failure`() {
        // CAPTURED fixture: the real body an unauthenticated user receives.
        assertEquals(
            QualityDecodeResult.AuthorizationRequired,
            QualityPayloadDecoder.decode(fixture("player_auth_gate.html"), allowlist),
        )
    }
}
