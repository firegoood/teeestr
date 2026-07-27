package ir.sectstream.data.source.holysect

import ir.sectstream.core.model.ContentType

/**
 * Builds every request URL for the source.
 *
 * Dependency-free so URL construction - including the pagination quirk described below - is
 * covered by executable tests in the verified logic core.
 */
public class HolySectUrlBuilder(private val baseUrl: String) {

    private val normalizedBase: String = baseUrl.trimEnd('/')

    /**
     * Catalog / advanced-search URL.
     *
     * PAGINATION QUIRK (observed 2026-07-27): requesting `?...&paged=2` is redirected by the
     * source to the canonical `/page/2/?...` form. Building that form directly avoids a wasted
     * round trip on every page beyond the first. See docs/SOURCE_CONTRACT.md section 2.1.
     */
    public fun catalog(filters: CatalogFilters, page: Int): String {
        require(page >= 1) { "page must be >= 1, was $page" }

        val query = buildList {
            add("ad-s" to "1")
            filters.type?.let { add("type" to it.catalogWireValue) }
            filters.genre?.let { add("genr" to it) }
            filters.country?.let { add("countr" to it) }
            filters.category?.let { add("cat" to it) }
            add("hasdub" to filters.hasDub.toToggle())
            add("hassub" to filters.hasSub.toToggle())
            add("hasplay" to filters.hasPlay.toToggle())
            add("order" to filters.order.wire)
        }.joinToString("&") { (key, value) -> "$key=${encode(value)}" }

        return if (page == 1) {
            "$normalizedBase/?$query"
        } else {
            "$normalizedBase/page/$page/?$query"
        }
    }

    /** Search URL. The query is percent-encoded, so Persian queries work unchanged. */
    public fun search(query: String, page: Int = 1): String {
        val encoded = encode(query.trim())
        return if (page == 1) {
            "$normalizedBase/?s=$encoded"
        } else {
            "$normalizedBase/page/$page/?s=$encoded"
        }
    }

    /**
     * Player URL.
     *
     * `type` is derived from the content type of the item - it is never hard-coded to `series`.
     */
    public fun player(
        postId: Long,
        contentType: ContentType,
        season: Int,
        episode: Int,
        mode: String,
    ): String {
        require(postId > 0) { "postId must be positive, was $postId" }
        require(season >= 1) { "season must be >= 1, was $season" }
        require(episode >= 1) { "episode must be >= 1, was $episode" }
        return buildString {
            append(normalizedBase)
            append('/')
            append(ParserContract.Paths.PLAYER)
            append("?post_id=").append(postId)
            append("&type=").append(contentType.playerWireValue)
            append("&t=1")
            append("&s=").append(season)
            append("&e=").append(episode)
            append("&mode=").append(encode(mode))
        }
    }

    /** WordPress REST types endpoint, used only for capability detection. */
    public fun restTypes(): String = normalizedBase + ParserContract.Paths.REST_TYPES

    private fun Boolean?.toToggle(): String = if (this == true) "on" else "off"

    /**
     * Percent-encodes a query component per RFC 3986.
     *
     * `java.net.URLEncoder` is deliberately avoided: it encodes spaces as `+`, which is form
     * encoding rather than URI encoding, and it is not available in a pure-JVM test context
     * without pulling in platform behaviour differences.
     */
    private fun encode(value: String): String {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(bytes.size * 3)
        for (byte in bytes) {
            val ch = byte.toInt().toChar()
            if (ch.isUnreservedUriChar()) {
                sb.append(ch)
            } else {
                sb.append('%')
                sb.append(HEX[(byte.toInt() shr 4) and 0x0F])
                sb.append(HEX[byte.toInt() and 0x0F])
            }
        }
        return sb.toString()
    }

    private fun Char.isUnreservedUriChar(): Boolean =
        this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9' || this in "-_.~"

    private companion object {
        private val HEX = "0123456789ABCDEF".toCharArray()
    }
}

/** Sort order supported by the catalog endpoint. */
public enum class CatalogOrder(public val wire: String) {
    RECENTLY_UPDATED("updated"),
    NEWEST("news"),
    ;

    public companion object {
        public fun fromWire(value: String?): CatalogOrder =
            entries.firstOrNull { it.wire == value } ?: RECENTLY_UPDATED
    }
}

/**
 * Catalog facets (F-07).
 *
 * Null means "no constraint". Booleans are tri-state for the same reason: `null` leaves the
 * facet off rather than actively requesting `off`.
 */
public data class CatalogFilters(
    public val type: ContentType? = null,
    public val genre: String? = null,
    public val country: String? = null,
    public val category: String? = null,
    public val hasDub: Boolean? = null,
    public val hasSub: Boolean? = null,
    public val hasPlay: Boolean? = null,
    public val order: CatalogOrder = CatalogOrder.RECENTLY_UPDATED,
) {
    /**
     * Stable identity for this filter set.
     *
     * Used as the Paging remote-key partition, so two different filter combinations never share
     * or corrupt each other's pagination. Deterministic across processes - it must not use
     * hashCode(), whose value is not stable across JVM runs for all types.
     */
    public fun identity(): String = buildString {
        append("t=").append(type?.catalogWireValue ?: "-")
        append("|g=").append(genre ?: "-")
        append("|c=").append(country ?: "-")
        append("|cat=").append(category ?: "-")
        append("|dub=").append(hasDub?.toString() ?: "-")
        append("|sub=").append(hasSub?.toString() ?: "-")
        append("|play=").append(hasPlay?.toString() ?: "-")
        append("|o=").append(order.wire)
    }

    public val isDefault: Boolean
        get() = type == null && genre == null && country == null && category == null &&
            hasDub == null && hasSub == null && hasPlay == null

    /** Count of active facets, for the "filters applied" badge. */
    public val activeFacetCount: Int
        get() = listOfNotNull(type, genre, country, category).size +
            listOfNotNull(hasDub, hasSub, hasPlay).count { it }

    public companion object {
        public val RECENTLY_UPDATED: CatalogFilters = CatalogFilters(order = CatalogOrder.RECENTLY_UPDATED)
        public val NEWEST: CatalogFilters = CatalogFilters(order = CatalogOrder.NEWEST)
    }
}
