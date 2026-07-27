package ir.sectstream.test

import ir.sectstream.core.model.AnimeId
import ir.sectstream.core.model.EpisodeId
import ir.sectstream.core.model.PlaybackMode
import ir.sectstream.core.model.PlaybackRules
import ir.sectstream.core.model.SeasonKey
import ir.sectstream.core.model.WatchKey
import ir.sectstream.core.model.WatchProgress

private const val BASE = "https://animeandsubholysect.top"
private val ANIME = AnimeId.from("holysect", "$BASE/series/renegade-immortal/")

private fun progress(positionMs: Long, durationMs: Long, completed: Boolean = false) = WatchProgress(
    key = WatchKey("holysect", ANIME, SeasonKey.forSeason(1), 1, PlaybackMode.SOFTSUB),
    positionMs = positionMs,
    durationMs = durationMs,
    completed = completed,
    lastWatchedAt = 0,
)

internal val watchKeyTests = suite("Watch progress composite keys") {

    test("each episode has an independent key") {
        val e1 = WatchKey("holysect", ANIME, SeasonKey.forSeason(1), 1, PlaybackMode.SOFTSUB)
        val e2 = WatchKey("holysect", ANIME, SeasonKey.forSeason(1), 2, PlaybackMode.SOFTSUB)
        assertNotEquals(e1, e2)
        assertNotEquals(e1.asString(), e2.asString())
    }

    test("mode is part of identity so dub and sub track separately") {
        val sub = WatchKey("holysect", ANIME, SeasonKey.forSeason(1), 1, PlaybackMode.SOFTSUB)
        val dub = WatchKey("holysect", ANIME, SeasonKey.forSeason(1), 1, PlaybackMode.DUB)
        assertNotEquals(sub, dub)
    }

    test("season is part of identity") {
        val s1 = WatchKey("holysect", ANIME, SeasonKey.forSeason(1), 1, PlaybackMode.SUB)
        val s2 = WatchKey("holysect", ANIME, SeasonKey.forSeason(2), 1, PlaybackMode.SUB)
        assertNotEquals(s1, s2)
    }

    test("never permits an empty global key - the offline playback bug") {
        assertThrows<IllegalArgumentException> {
            WatchKey("", ANIME, SeasonKey.forSeason(1), 1, PlaybackMode.SUB)
        }
        assertThrows<IllegalArgumentException> {
            WatchKey("holysect", ANIME, "", 1, PlaybackMode.SUB)
        }
        assertThrows<IllegalArgumentException> {
            WatchKey("holysect", ANIME, SeasonKey.forSeason(1), 0, PlaybackMode.SUB)
        }
    }

    test("movies use the movie season key rather than a fake season") {
        val movieKey = WatchKey("holysect", ANIME, SeasonKey.MOVIE, 1, PlaybackMode.HARDSUB)
        assertEquals("movie", SeasonKey.MOVIE)
        assertContains(movieKey.asString(), "movie")
    }

    test("episode ids are stable and distinct") {
        val a = EpisodeId.from(ANIME, SeasonKey.forSeason(1), 5, PlaybackMode.SUB)
        val b = EpisodeId.from(ANIME, SeasonKey.forSeason(1), 5, PlaybackMode.SUB)
        val c = EpisodeId.from(ANIME, SeasonKey.forSeason(1), 6, PlaybackMode.SUB)
        assertEquals(a, b)
        assertNotEquals(a, c)
    }

    test("season key rejects nonsense season numbers") {
        assertThrows<IllegalArgumentException> { SeasonKey.forSeason(0) }
        assertThrows<IllegalArgumentException> { SeasonKey.forSeason(-3) }
    }
}

internal val playbackRulesTests = suite("Playback resume and completion rules") {

    test("does not offer resume below 30 seconds") {
        assertNull(PlaybackRules.resumePositionMs(progress(10_000, 1_400_000)))
        assertNull(PlaybackRules.resumePositionMs(progress(29_999, 1_400_000)))
        assertEquals(30_000L, PlaybackRules.resumePositionMs(progress(30_000, 1_400_000)))
    }

    test("offers resume for genuine mid-episode progress") {
        assertEquals(600_000L, PlaybackRules.resumePositionMs(progress(600_000, 1_400_000)))
    }

    test("removes near-end resume") {
        // 96% watched: resuming here would drop the user into the credits.
        assertNull(PlaybackRules.resumePositionMs(progress(1_344_000, 1_400_000)))
    }

    test("never resumes a completed episode") {
        assertNull(PlaybackRules.resumePositionMs(progress(600_000, 1_400_000, completed = true)))
    }

    test("null progress means start from zero") {
        assertNull(PlaybackRules.resumePositionMs(null))
    }

    test("completion threshold is 95 percent") {
        assertFalse(PlaybackRules.isCompleted(1_329_999, 1_400_000), "94.99%")
        assertTrue(PlaybackRules.isCompleted(1_330_000, 1_400_000), "exactly 95%")
        assertTrue(PlaybackRules.isCompleted(1_400_000, 1_400_000), "100%")
    }

    test("unknown duration is never treated as completed") {
        assertFalse(PlaybackRules.isCompleted(500_000, 0))
        assertEquals(0f, progress(500_000, 0).fraction)
    }

    test("progress writes are throttled but forced on lifecycle events") {
        assertFalse(PlaybackRules.shouldWrite(PlaybackRules.WriteTrigger.PERIODIC, lastWriteAtMs = 0, nowMs = 4_999))
        assertTrue(PlaybackRules.shouldWrite(PlaybackRules.WriteTrigger.PERIODIC, lastWriteAtMs = 0, nowMs = 5_000))
        listOf(
            PlaybackRules.WriteTrigger.PAUSE,
            PlaybackRules.WriteTrigger.STOP,
            PlaybackRules.WriteTrigger.MEDIA_TRANSITION,
            PlaybackRules.WriteTrigger.LIFECYCLE_STOP,
            PlaybackRules.WriteTrigger.SEEK_COMPLETED,
        ).forEach { trigger ->
            assertTrue(
                PlaybackRules.shouldWrite(trigger, lastWriteAtMs = 0, nowMs = 1),
                "$trigger must force an immediate write",
            )
        }
    }

    test("fraction is clamped") {
        assertClose(0.5, progress(700_000, 1_400_000).fraction.toDouble(), 0.001)
        assertEquals(1f, progress(2_000_000, 1_400_000).fraction, "over-run clamps to 1")
    }
}

internal val autoPlayTests = suite("Auto-play bounds") {

    val season = listOf(1, 2, 3)

    test("advances within the season") {
        assertEquals(2, PlaybackRules.nextEpisodeNumber(1, season))
        assertEquals(3, PlaybackRules.nextEpisodeNumber(2, season))
    }

    test("cannot advance past the final episode") {
        assertNull(PlaybackRules.nextEpisodeNumber(3, season))
        assertFalse(PlaybackRules.shouldOfferAutoPlayNext(true, 3, season))
    }

    test("handles sparse and unsorted episode numbering") {
        val sparse = listOf(5, 1, 12, 7)
        assertEquals(5, PlaybackRules.nextEpisodeNumber(1, sparse))
        assertEquals(7, PlaybackRules.nextEpisodeNumber(5, sparse))
        assertEquals(12, PlaybackRules.nextEpisodeNumber(7, sparse))
        assertNull(PlaybackRules.nextEpisodeNumber(12, sparse))
    }

    test("a movie never auto-advances") {
        assertNull(PlaybackRules.nextEpisodeNumber(1, listOf(1)))
        assertFalse(PlaybackRules.shouldOfferAutoPlayNext(true, 1, listOf(1)))
    }

    test("unknown current episode does not advance") {
        assertNull(PlaybackRules.nextEpisodeNumber(99, season))
    }

    test("empty season does not advance") {
        assertNull(PlaybackRules.nextEpisodeNumber(1, emptyList()))
    }

    test("respects the auto-play setting") {
        assertFalse(PlaybackRules.shouldOfferAutoPlayNext(false, 1, season))
        assertTrue(PlaybackRules.shouldOfferAutoPlayNext(true, 1, season))
    }

    test("previous episode is bounded at the start") {
        assertNull(PlaybackRules.previousEpisodeNumber(1, season))
        assertEquals(1, PlaybackRules.previousEpisodeNumber(2, season))
    }
}
