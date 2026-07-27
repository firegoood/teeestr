package ir.sectstream.test

import ir.sectstream.core.model.ContentType
import ir.sectstream.data.source.holysect.CatalogFilters
import ir.sectstream.data.source.holysect.CatalogOrder
import ir.sectstream.data.source.holysect.HolySectUrlBuilder

private val builder = HolySectUrlBuilder("https://animeandsubholysect.top")

internal val urlBuilderTests = suite("HolySect URL builder") {

    test("builds a first-page catalog url") {
        val url = builder.catalog(CatalogFilters(type = ContentType.SERIES), page = 1)
        assertContains(url, "https://animeandsubholysect.top/?")
        assertContains(url, "ad-s=1")
        assertContains(url, "type=series")
        assertContains(url, "order=updated")
        assertDoesNotContain(url, "/page/")
    }

    test("page 2 uses the canonical /page/N/ form the source redirects to") {
        // Observed: ?paged=2 is 302'd to /page/2/. Building it directly saves a round trip.
        val url = builder.catalog(CatalogFilters(type = ContentType.SERIES), page = 2)
        assertContains(url, "/page/2/?")
        assertDoesNotContain(url, "paged=")
    }

    test("movies use the plural catalog wire value") {
        val url = builder.catalog(CatalogFilters(type = ContentType.MOVIE), page = 1)
        assertContains(url, "type=movies")
    }

    test("boolean facets render as on or off") {
        val url = builder.catalog(
            CatalogFilters(hasDub = true, hasSub = true, hasPlay = false),
            page = 1,
        )
        assertContains(url, "hasdub=on")
        assertContains(url, "hassub=on")
        assertContains(url, "hasplay=off")
    }

    test("null booleans default to off rather than being omitted") {
        val url = builder.catalog(CatalogFilters(), page = 1)
        assertContains(url, "hasdub=off")
    }

    test("order maps to the documented wire values") {
        assertContains(builder.catalog(CatalogFilters(order = CatalogOrder.NEWEST), 1), "order=news")
        assertContains(builder.catalog(CatalogFilters(order = CatalogOrder.RECENTLY_UPDATED), 1), "order=updated")
    }

    test("rejects a page below one") {
        assertThrows<IllegalArgumentException> { builder.catalog(CatalogFilters(), page = 0) }
    }

    test("encodes a persian search query") {
        // «نژا» must be percent-encoded, not sent raw or form-encoded.
        val url = builder.search("\u0646\u0698\u0627")
        assertContains(url, "?s=%D9%86%DA%98%D8%A7")
    }

    test("encodes spaces as %20, never as plus") {
        val url = builder.search("ne zha")
        assertContains(url, "%20")
        assertDoesNotContain(url, "+")
    }

    test("trims the query before encoding") {
        assertContains(builder.search("  nezha  "), "?s=nezha")
    }

    test("builds a player url with the correct type for a movie") {
        // Guards the brief's rule: never hard-code 'series' for a movie.
        val url = builder.player(postId = 4242, contentType = ContentType.MOVIE, season = 1, episode = 1, mode = "sub")
        assertContains(url, "player.php?post_id=4242")
        assertContains(url, "type=movie")
        assertDoesNotContain(url, "type=series")
        assertContains(url, "&t=1")
        assertContains(url, "s=1")
        assertContains(url, "e=1")
    }

    test("builds a player url for a series episode") {
        val url = builder.player(postId = 7, contentType = ContentType.SERIES, season = 2, episode = 151, mode = "softsub")
        assertContains(url, "type=series")
        assertContains(url, "&s=2")
        assertContains(url, "&e=151")
        assertContains(url, "mode=softsub")
    }

    test("rejects invalid player arguments") {
        assertThrows<IllegalArgumentException> {
            builder.player(0, ContentType.SERIES, 1, 1, "sub")
        }
        assertThrows<IllegalArgumentException> {
            builder.player(1, ContentType.SERIES, 0, 1, "sub")
        }
        assertThrows<IllegalArgumentException> {
            builder.player(1, ContentType.SERIES, 1, 0, "sub")
        }
    }

    test("rest types endpoint is built for capability detection only") {
        assertEquals("https://animeandsubholysect.top/wp-json/wp/v2/types", builder.restTypes())
    }

    test("tolerates a base url with a trailing slash") {
        val trailing = HolySectUrlBuilder("https://animeandsubholysect.top/")
        assertDoesNotContain(trailing.search("x"), "//?")
    }
}

internal val catalogFiltersTests = suite("Catalog filter identity") {

    test("identity is stable across calls") {
        val filters = CatalogFilters(type = ContentType.SERIES, genre = "action", hasSub = true)
        assertEquals(filters.identity(), filters.copy().identity())
    }

    test("different filters produce different identities so pagination cannot collide") {
        val a = CatalogFilters(type = ContentType.SERIES).identity()
        val b = CatalogFilters(type = ContentType.MOVIE).identity()
        val c = CatalogFilters(type = ContentType.SERIES, order = CatalogOrder.NEWEST).identity()
        assertNotEquals(a, b)
        assertNotEquals(a, c)
        assertNotEquals(b, c)
    }

    test("identity contains no raw url and is safe as a database key") {
        val identity = CatalogFilters(type = ContentType.SERIES, genre = "\u0627\u06A9\u0634\u0646").identity()
        assertDoesNotContain(identity, "https://")
    }

    test("default detection drives the home feed shortcut") {
        assertTrue(CatalogFilters.RECENTLY_UPDATED.isDefault)
        assertTrue(CatalogFilters.NEWEST.isDefault, "order alone is not a facet")
        assertFalse(CatalogFilters(type = ContentType.SERIES).isDefault)
    }

    test("counts active facets for the filter badge") {
        assertEquals(0, CatalogFilters().activeFacetCount)
        assertEquals(2, CatalogFilters(type = ContentType.SERIES, genre = "action").activeFacetCount)
        // False toggles are not "active" - they are simply not requested.
        assertEquals(1, CatalogFilters(hasSub = true, hasDub = false).activeFacetCount)
    }
}
