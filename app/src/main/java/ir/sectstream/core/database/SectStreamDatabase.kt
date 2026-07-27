package ir.sectstream.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import ir.sectstream.core.database.dao.AnimeDao
import ir.sectstream.core.database.dao.CatalogKeyDao
import ir.sectstream.core.database.dao.DownloadDao
import ir.sectstream.core.database.dao.EpisodeDao
import ir.sectstream.core.database.dao.FavoriteDao
import ir.sectstream.core.database.dao.GenreDao
import ir.sectstream.core.database.dao.ParserHealthDao
import ir.sectstream.core.database.dao.ResolvedLinkDao
import ir.sectstream.core.database.dao.SearchHistoryDao
import ir.sectstream.core.database.dao.SeasonDao
import ir.sectstream.core.database.dao.WatchProgressDao
import ir.sectstream.core.database.entity.AnimeEntity
import ir.sectstream.core.database.entity.CatalogCacheStateEntity
import ir.sectstream.core.database.entity.CatalogRemoteKeyEntity
import ir.sectstream.core.database.entity.DownloadBatchEntity
import ir.sectstream.core.database.entity.DownloadEntity
import ir.sectstream.core.database.entity.DownloadSegmentEntity
import ir.sectstream.core.database.entity.EpisodeEntity
import ir.sectstream.core.database.entity.FavoriteEntity
import ir.sectstream.core.database.entity.GenreEntity
import ir.sectstream.core.database.entity.ParserHealthEntity
import ir.sectstream.core.database.entity.ResolvedLinkEntity
import ir.sectstream.core.database.entity.SearchHistoryEntity
import ir.sectstream.core.database.entity.SeasonEntity
import ir.sectstream.core.database.entity.WatchProgressEntity

/**
 * The metadata and queue database.
 *
 * Schema export is enabled and every schema JSON is committed under `app/schemas/`, so each
 * migration can be tested with Room's MigrationTestHelper. Destructive migration is never
 * enabled: losing a user's download queue or history on upgrade is unacceptable.
 */
@Database(
    entities = [
        AnimeEntity::class,
        GenreEntity::class,
        SeasonEntity::class,
        EpisodeEntity::class,
        FavoriteEntity::class,
        WatchProgressEntity::class,
        DownloadEntity::class,
        DownloadSegmentEntity::class,
        DownloadBatchEntity::class,
        CatalogRemoteKeyEntity::class,
        CatalogCacheStateEntity::class,
        SearchHistoryEntity::class,
        ResolvedLinkEntity::class,
        ParserHealthEntity::class,
    ],
    version = SectStreamDatabase.VERSION,
    exportSchema = true,
)
@TypeConverters(SectStreamConverters::class)
public abstract class SectStreamDatabase : RoomDatabase() {

    public abstract fun animeDao(): AnimeDao
    public abstract fun genreDao(): GenreDao
    public abstract fun seasonDao(): SeasonDao
    public abstract fun episodeDao(): EpisodeDao
    public abstract fun favoriteDao(): FavoriteDao
    public abstract fun watchProgressDao(): WatchProgressDao
    public abstract fun downloadDao(): DownloadDao
    public abstract fun catalogKeyDao(): CatalogKeyDao
    public abstract fun searchHistoryDao(): SearchHistoryDao
    public abstract fun resolvedLinkDao(): ResolvedLinkDao
    public abstract fun parserHealthDao(): ParserHealthDao

    public companion object {
        public const val VERSION: Int = 1
        public const val NAME: String = "sectstream.db"
    }
}

/**
 * Converters.
 *
 * Kept intentionally minimal: complex types are stored as explicit columns rather than blobs so
 * they remain queryable and migratable.
 */
public class SectStreamConverters {

    @TypeConverter
    public fun fromStringList(value: List<String>?): String? =
        value?.joinToString(SEPARATOR)

    @TypeConverter
    public fun toStringList(value: String?): List<String>? =
        value?.takeIf { it.isNotEmpty() }?.split(SEPARATOR)

    private companion object {
        // Unit separator: cannot occur in a title, slug or selector name.
        private const val SEPARATOR = "\u001F"
    }
}
