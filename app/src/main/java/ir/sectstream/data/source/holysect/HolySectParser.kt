package ir.sectstream.data.source.holysect

import ir.sectstream.core.common.ParsedDocument
import ir.sectstream.core.common.ParserHealth
import ir.sectstream.core.common.ParserHealthCollector
import ir.sectstream.core.model.AnimeId
import ir.sectstream.core.model.ContentType
import ir.sectstream.core.model.PlaybackMode
import ir.sectstream.core.model.SeasonKey
import ir.sectstream.core.model.TextNormalizer
import ir.sectstream.core.model.UrlPolicy
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * HTML adapter for the `holysect` source.
 *
 * Every selector comes from [ParserContract]; none is inlined here. All parsing is CPU work and
 * must be called from a background dispatcher - never the main thread.
 */
public class HolySectParser(
    private val baseUrl: String,
    private val sourceId: String,
    private val clock: () -> Long,
) {

    // -----------------------------------------------------------------------
    // Catalog / search
    // -----------------------------------------------------------------------

    public fun parseCatalog(html: String, documentKind: String = ParserHealth.KIND_CATALOG): ParsedDocument<List<CatalogItem>> {
        val health = ParserHealthCollector(ParserContract.VERSION, documentKind, clock())
        val document = Jsoup.parse(html, baseUrl)

        val anchors = document.select(ParserContract.Card.CANDIDATES)
        if (anchors.isEmpty()) health.selectorMissed("card.candidates")

        // De-duplication is required: the home page renders featured titles twice (carousel +
        // grid). Without this the feed shows visible duplicates.
        val seen = LinkedHashMap<String, CatalogItem>()

        for (anchor in anchors) {
            val item = parseCard(anchor, health) ?: continue
            seen.putIfAbsent(item.canonicalDetailUrl, item)
        }

        return ParsedDocument(seen.values.toList(), health.build(seen.size, clock()))
    }

    private fun parseCard(anchor: Element, health: ParserHealthCollector): CatalogItem? {
        val href = anchor.attr("href")
        if (href.isBlank()) return null

        val canonical = UrlPolicy.resolveCanonicalDetailUrl(baseUrl, href) ?: return null

        // Reject archive roots such as /series/ and /movies/, which appear in the site's own nav.
        val path = UrlPolicy.pathOf(canonical)
        if (path in ParserContract.Paths.ARCHIVE_ROOTS) return null

        val contentType = ContentType.fromCanonicalUrl(canonical) ?: return null

        val title = extractTitle(anchor)
        if (title.isNullOrBlank()) {
            health.fieldMissing("title")
            return null
        }

        val poster = extractPoster(anchor)
        if (poster == null) health.fieldMissing("poster")

        val statusLabel = ParserContract.Card.STATUS_SELECTORS
            .firstNotNullOfOrNull { selector -> anchor.selectFirst(selector)?.text()?.trim()?.takeIf { it.isNotEmpty() } }

        val cardText = anchor.text()
        // Two independent scales; neither is ever derived from the other.
        val score = HolySectExtractors.extractScoreOutOfTen(cardText)
        val percent = HolySectExtractors.extractApprovalPercent(cardText)

        return CatalogItem(
            animeId = AnimeId.from(sourceId, canonical),
            canonicalDetailUrl = canonical,
            contentType = contentType,
            title = title,
            normalizedTitle = TextNormalizer.normalizeTitle(title),
            posterUrl = poster,
            latestEpisodeLabel = statusLabel,
            rating = score,
            approvalPercent = percent,
            hasDub = cardText.contains(ParserContract.ModeLabels.DUB).takeIf { it },
            hasSub = cardText.contains(ParserContract.ModeLabels.SUB).takeIf { it },
        )
    }

    /**
     * Title fallback order: h2, h3, h4, .title/.name, anchor text, then the anchor's title
     * attribute. The last resort matters: on this source the full Persian+English title is
     * frequently only in `title="..."`.
     */
    private fun extractTitle(anchor: Element): String? {
        ParserContract.Card.TITLE_SELECTORS.forEach { selector ->
            anchor.selectFirst(selector)?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        anchor.selectFirst("strong, b")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        anchor.ownText().trim().takeIf { it.isNotEmpty() }?.let { return it }
        anchor.attr("title").trim().takeIf { it.isNotEmpty() }?.let { return it }
        anchor.selectFirst(ParserContract.Card.IMAGE_SELECTOR)
            ?.attr("alt")?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return anchor.text().trim().takeIf { it.isNotEmpty() }
    }

    /** Poster fallback: data-src, data-lazy-src, data-original, best srcset candidate, then src. */
    private fun extractPoster(scope: Element): String? {
        val img = scope.selectFirst(ParserContract.Card.IMAGE_SELECTOR) ?: return null
        return extractPosterFromImage(img)
    }

    private fun extractPosterFromImage(img: Element): String? {
        ParserContract.Card.POSTER_ATTRIBUTES.forEach { attribute ->
            val value = img.attr(attribute).trim()
            if (HolySectExtractors.isUsableImageUrl(value)) return absolutize(value)
        }
        img.attr(ParserContract.Card.POSTER_SRCSET_ATTRIBUTE)
            .takeIf { it.isNotBlank() }
            ?.let { srcset ->
                HolySectExtractors.bestSrcsetCandidate(srcset)?.let { return absolutize(it) }
            }
        val src = img.attr(ParserContract.Card.POSTER_SRC_ATTRIBUTE).trim()
        if (HolySectExtractors.isUsableImageUrl(src)) return absolutize(src)
        return null
    }

    private fun absolutize(url: String): String? {
        if (url.startsWith("http://", true) || url.startsWith("https://", true)) return url
        if (url.startsWith("//")) return "https:$url"
        val base = UrlPolicy.parse(baseUrl) ?: return null
        return if (url.startsWith("/")) "${base.scheme}://${base.host}$url" else "${base.scheme}://${base.host}/$url"
    }

    // -----------------------------------------------------------------------
    // Detail
    // -----------------------------------------------------------------------

    public fun parseDetail(html: String, canonicalDetailUrl: String): ParsedDocument<DetailPayload> {
        val contentType = ContentType.fromCanonicalUrl(canonicalDetailUrl) ?: ContentType.SERIES
        val kind = if (contentType == ContentType.MOVIE) {
            ParserHealth.KIND_MOVIE_DETAIL
        } else {
            ParserHealth.KIND_SERIES_DETAIL
        }
        val health = ParserHealthCollector(ParserContract.VERSION, kind, clock())
        val document = Jsoup.parse(html, baseUrl)

        val title = extractDetailTitle(document) ?: run {
            health.fieldMissing("title")
            ""
        }
        val postId = extractPostId(document)
        if (postId == null) health.fieldMissing("postId")

        val poster = extractDetailPoster(document)
        if (poster == null) health.fieldMissing("poster")

        val synopsis = extractSynopsis(document)
        if (synopsis == null) health.fieldMissing("synopsis")

        val genres = extractGenres(document)
        if (genres.isEmpty()) health.selectorMissed("detail.genreLinks")

        val ratingText = ParserContract.Detail.RATING_SELECTORS
            .firstNotNullOfOrNull { document.selectFirst(it)?.text() }
        val rating = HolySectExtractors.extractScoreOutOfTen(ratingText)
            ?: HolySectExtractors.extractBareScore(ratingText)
            ?: HolySectExtractors.extractScoreOutOfTen(document.body()?.text())

        val requiresAuthorization = HolySectExtractors.requiresAuthorization(html)

        val seasons = if (contentType == ContentType.MOVIE) {
            listOf(movieUnit(document))
        } else {
            val parsed = parseSeasons(document, health)
            parsed.ifEmpty {
                health.selectorMissed("detail.seasonBlock")
                emptyList()
            }
        }

        val payload = DetailPayload(
            animeId = AnimeId.from(sourceId, canonicalDetailUrl),
            canonicalDetailUrl = canonicalDetailUrl,
            contentType = contentType,
            postId = postId,
            title = title,
            normalizedTitle = TextNormalizer.normalizeTitle(title),
            posterUrl = poster,
            synopsis = synopsis,
            rating = rating,
            genres = genres,
            seasons = seasons,
            requiresAuthorization = requiresAuthorization,
        )
        return ParsedDocument(payload, health.build(seasons.sumOf { it.episodes.size }, clock()))
    }

    private fun extractDetailTitle(document: Document): String? {
        ParserContract.Detail.TITLE_SELECTORS.forEach { selector ->
            document.selectFirst(selector)?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return document.selectFirst(ParserContract.Detail.OG_TITLE)
            ?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** postId fallback order: body class, shortlink, then a data-post attribute. */
    internal fun extractPostId(document: Document): Long? {
        document.body()?.className()?.let { classes ->
            ParserContract.Patterns.BODY_POST_ID.find(classes)?.groupValues?.get(1)?.toLongOrNull()
                ?.let { return it }
        }
        document.selectFirst(ParserContract.Detail.SHORTLINK)?.attr("href")?.let { href ->
            ParserContract.Patterns.SHORTLINK_POST_ID.find(href)?.groupValues?.get(1)?.toLongOrNull()
                ?.let { return it }
        }
        document.selectFirst(ParserContract.Detail.DATA_POST_SELECTOR)
            ?.attr(ParserContract.Detail.DATA_POST_ATTRIBUTE)
            ?.trim()?.toLongOrNull()
            ?.let { return it }
        return null
    }

    private fun extractDetailPoster(document: Document): String? {
        ParserContract.Detail.POSTER_SELECTORS.forEach { selector ->
            document.selectFirst(selector)?.let { img ->
                extractPosterFromImage(img)?.let { return it }
            }
        }
        return document.selectFirst(ParserContract.Detail.OG_IMAGE)
            ?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { absolutize(it) }
    }

    private fun extractSynopsis(document: Document): String? {
        ParserContract.Detail.SYNOPSIS_SELECTORS.forEach { selector ->
            document.selectFirst(selector)?.text()?.trim()?.takeIf { it.length > MIN_SYNOPSIS_LENGTH }
                ?.let { return it }
        }
        return document.selectFirst(ParserContract.Detail.META_DESCRIPTION)
            ?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Genres from BOTH taxonomies.
     *
     * Series use `/seriegenre/`, movies use `/genre/`. Category (`/movie_cats/`), country and
     * release links are deliberately excluded - they are different taxonomies.
     */
    internal fun extractGenres(document: Document): List<Genre> {
        val result = LinkedHashMap<String, Genre>()
        for (link in document.select(ParserContract.Detail.GENRE_LINKS)) {
            val label = link.text().trim()
            if (label.isEmpty()) continue
            val slug = HolySectExtractors.genreSlugOf(link.attr("href")) ?: continue
            result.putIfAbsent(slug, Genre(slug = slug, label = label))
        }
        return result.values.toList()
    }

    /** Synthesises the single playback unit of a movie - never a meaningless season UI. */
    private fun movieUnit(document: Document): SeasonPayload {
        val label = ParserContract.Detail.MOVIE_DOWNLOAD_BOX
            .firstNotNullOfOrNull { document.selectFirst(it)?.text() }
            ?: document.body()?.text().orEmpty()
        val mode = HolySectExtractors.deriveMode(label)
        return SeasonPayload(
            seasonKey = SeasonKey.MOVIE,
            seasonNumber = 1,
            label = "",
            mode = mode,
            sortOrder = 0,
            episodes = listOf(EpisodePayload(episodeNumber = 1, mode = mode, title = null, sortOrder = 0)),
        )
    }

    private fun parseSeasons(document: Document, health: ParserHealthCollector): List<SeasonPayload> {
        val blocks = document.select(ParserContract.Detail.SEASON_BLOCK)
        if (blocks.isEmpty()) {
            // Some layouts render episode rows without a season wrapper: treat them as season 1.
            val rows = document.select(ParserContract.Detail.EPISODE_ROW)
            if (rows.isEmpty()) return emptyList()
            health.selectorMissed("detail.seasonBlock")
            val episodes = rows.mapIndexedNotNull { index, row -> parseEpisodeRow(row, index) }
            if (episodes.isEmpty()) return emptyList()
            return listOf(
                SeasonPayload(
                    seasonKey = SeasonKey.forSeason(1),
                    seasonNumber = 1,
                    label = "",
                    mode = episodes.first().mode,
                    sortOrder = 0,
                    episodes = episodes,
                ),
            )
        }

        return blocks.mapIndexedNotNull { index, block ->
            val summary = block.selectFirst(ParserContract.Detail.SEASON_SUMMARY)
            val labelText = summary?.text()?.trim().orEmpty()

            // Prefer an explicit data attribute, then a validated regex fallback.
            val seasonNumber = HolySectExtractors.deriveSeasonNumber(
                dataSeason = block.attr(ParserContract.Detail.DATA_SEASON_ATTRIBUTE),
                label = labelText,
                ordinalFallback = index + 1,
            )

            val episodes = block.select(ParserContract.Detail.EPISODE_ROW)
                .mapIndexedNotNull { rowIndex, row -> parseEpisodeRow(row, rowIndex) }
            if (episodes.isEmpty()) return@mapIndexedNotNull null

            SeasonPayload(
                seasonKey = SeasonKey.forSeason(seasonNumber),
                seasonNumber = seasonNumber,
                label = labelText,
                mode = episodes.first().mode,
                sortOrder = index,
                episodes = episodes,
            )
        }
    }

    private fun parseEpisodeRow(row: Element, index: Int): EpisodePayload? {
        val text = row.text().trim()
        val number = HolySectExtractors.deriveEpisodeNumber(
            dataEpisode = row.attr(ParserContract.Detail.DATA_EPISODE_ATTRIBUTE),
            label = text,
        ) ?: return null

        val mode = HolySectExtractors.deriveMode(text, row.attr(ParserContract.Detail.DATA_MODE_ATTRIBUTE))
        return EpisodePayload(
            episodeNumber = number,
            mode = mode,
            title = text.takeIf { it.isNotEmpty() },
            sortOrder = index,
        )
    }

    private companion object {
        private const val MIN_SYNOPSIS_LENGTH = 20
    }
}

// ---------------------------------------------------------------------------
// Parser output models (immutable, Android-free)
// ---------------------------------------------------------------------------

public data class CatalogItem(
    val animeId: AnimeId,
    val canonicalDetailUrl: String,
    val contentType: ContentType,
    val title: String,
    val normalizedTitle: String,
    val posterUrl: String?,
    val latestEpisodeLabel: String?,
    /** Out-of-ten score. Null when the source published none - never derived from a percentage. */
    val rating: Double?,
    /** Site approval percentage, a separate scale from [rating]. */
    val approvalPercent: Int?,
    val hasDub: Boolean?,
    val hasSub: Boolean?,
)

public data class Genre(val slug: String, val label: String)

public data class EpisodePayload(
    val episodeNumber: Int,
    val mode: PlaybackMode,
    val title: String?,
    val sortOrder: Int,
)

public data class SeasonPayload(
    val seasonKey: String,
    val seasonNumber: Int,
    val label: String,
    val mode: PlaybackMode,
    val sortOrder: Int,
    val episodes: List<EpisodePayload>,
)

public data class DetailPayload(
    val animeId: AnimeId,
    val canonicalDetailUrl: String,
    val contentType: ContentType,
    val postId: Long?,
    val title: String,
    val normalizedTitle: String,
    val posterUrl: String?,
    val synopsis: String?,
    val rating: Double?,
    val genres: List<Genre>,
    val seasons: List<SeasonPayload>,
    /** True when the page shows the source's sign-in gate for playback/downloads. */
    val requiresAuthorization: Boolean,
)
