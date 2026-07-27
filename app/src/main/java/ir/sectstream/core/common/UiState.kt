package ir.sectstream.core.common

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * The five distinguishable screen states required by the brief.
 *
 * Rule 9 forbids collapsing an exception into an empty list, so Empty and Error are separate
 * types and [Stale] carries real content *plus* the reason it could not be refreshed.
 *
 * `@Immutable` keeps Compose skipping correctly; [ImmutableList] avoids the instability that a
 * plain `List` introduces.
 */
@Immutable
public sealed interface UiState<out T> {

    /** First load, no content yet. Renders fixed-size skeletons to prevent layout shift. */
    public data object Loading : UiState<Nothing>

    /** Content is present and fresh. */
    public data class Content<T>(val data: T) : UiState<T>

    /** The request succeeded and there is genuinely nothing to show. Not an error. */
    public data class Empty(val reason: EmptyReason = EmptyReason.NO_RESULTS) : UiState<Nothing>

    /**
     * Cached content is shown because a refresh failed.
     *
     * The data is still usable; the banner explains why it may be out of date. This is what makes
     * offline-first honest instead of silently pretending stale data is current.
     */
    public data class Stale<T>(
        val data: T,
        val error: SourceError,
        val lastSuccessfulRefreshAt: Long?,
    ) : UiState<T>

    /** No usable content and the request failed. Always offers a retry. */
    public data class Error(val error: SourceError) : UiState<Nothing>

    public val dataOrNull: T?
        get() = when (this) {
            is Content -> data
            is Stale -> data
            else -> null
        }

    public val isLoading: Boolean get() = this is Loading

    /** True when the user should see a "showing saved data" indicator. */
    public val isStale: Boolean get() = this is Stale
}

public enum class EmptyReason {
    NO_RESULTS,
    NO_FAVORITES,
    NO_HISTORY,
    NO_DOWNLOADS,
    NO_COMPLETED_DOWNLOADS,
    SEARCH_NOT_STARTED,
}

/** Distinct states of the search field, so "typing" never looks like "no results". */
@Immutable
public sealed interface SearchUiState {
    public data object Initial : SearchUiState
    public data object Typing : SearchUiState
    public data object Loading : SearchUiState
    public data class Results<T>(val items: ImmutableList<T>, val query: String) : SearchUiState
    public data class Empty(val query: String) : SearchUiState
    public data class Stale<T>(val items: ImmutableList<T>, val query: String, val error: SourceError) : SearchUiState
    public data class Error(val error: SourceError, val query: String) : SearchUiState
}

/**
 * A one-shot event that must not be re-delivered on recomposition or configuration change
 * (snackbars, navigation, permission prompts).
 */
@Immutable
public data class UiEvent<out T>(private val content: T) {
    private var consumed: Boolean = false

    public fun consume(): T? = if (consumed) null else { consumed = true; content }

    public fun peek(): T = content
}

/** Convenience for building an empty immutable list without importing the collections module. */
public fun <T> emptyImmutableList(): ImmutableList<T> = persistentListOf()
