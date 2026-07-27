package ir.sectstream.navigation

import androidx.navigation3.runtime.NavKey
import ir.sectstream.core.model.PlaybackMode
import kotlinx.serialization.Serializable

/**
 * Type-safe Navigation 3 destination keys.
 *
 * RULE (ADR 0003): a key carries an **opaque stable id** and nothing else. No raw URL, no
 * absolute path, and never a numeric `postId` masquerading as a detail URL. The canonical detail
 * URL is resolved from Room by the ViewModel that needs it.
 *
 * Keys are `@Serializable` so the back stack survives process death within the saved-state size
 * budget - another reason not to embed URLs.
 */
public sealed interface SectKey : NavKey

// --- top-level destinations -------------------------------------------------

@Serializable
public data object HomeKey : SectKey

@Serializable
public data object ExploreKey : SectKey

@Serializable
public data object DownloadsKey : SectKey

@Serializable
public data object LibraryKey : SectKey

/** Top-level destinations, in RTL display order. Each keeps its own back stack. */
public enum class TopLevelDestination(public val key: SectKey) {
    HOME(HomeKey),
    EXPLORE(ExploreKey),
    DOWNLOADS(DownloadsKey),
    LIBRARY(LibraryKey),
    ;

    public companion object {
        public fun forKey(key: SectKey): TopLevelDestination? = entries.firstOrNull { it.key == key }
    }
}

// --- detail destinations ----------------------------------------------------

@Serializable
public data class SearchKey(val initialQuery: String = "") : SectKey

/**
 * Details.
 *
 * Carries only the opaque [animeId]. This is what makes the "favorite opens with a postId as a
 * URL" defect class structurally impossible.
 */
@Serializable
public data class DetailsKey(val animeId: String) : SectKey

@Serializable
public data class PlayerKey(
    val animeId: String,
    val seasonKey: String,
    val episodeNumber: Int,
    val mode: String,
    /** Play a locally downloaded file instead of streaming. */
    val offline: Boolean = false,
) : SectKey {
    public val playbackMode: PlaybackMode
        get() = PlaybackMode.fromWire(mode) ?: PlaybackMode.DEFAULT
}

@Serializable
public data class SeeAllKey(val order: String) : SectKey

@Serializable
public data object HistoryKey : SectKey

@Serializable
public data object SettingsKey : SectKey

@Serializable
public data object DownloadSettingsKey : SectKey

@Serializable
public data object AboutKey : SectKey

@Serializable
public data object DiagnosticsKey : SectKey

@Serializable
public data class ExportLinksKey(val animeId: String, val seasonKey: String) : SectKey
