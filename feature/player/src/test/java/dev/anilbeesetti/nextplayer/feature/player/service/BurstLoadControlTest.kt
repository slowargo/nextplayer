package dev.anilbeesetti.nextplayer.feature.player.service

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
    manifest = Config.NONE,
    sdk = [28],
)
class BurstLoadControlTest {
    private val playerId = PlayerId("test")

    @Test
    fun networkBufferDrainsBeforeLoadingStartsAgain() {
        val control = burstLoadControl().prepared()

        assertTrue(control.loadsAt(bufferedSeconds = 0))
        assertTrue(control.loadsAt(bufferedSeconds = 89))
        assertFalse(control.loadsAt(bufferedSeconds = 90))
        assertFalse(control.loadsAt(bufferedSeconds = 36))
        assertTrue(control.loadsAt(bufferedSeconds = 34))
    }

    @Test
    fun defaultControlRefillsTheNetworkBufferImmediately() {
        val control = DefaultLoadControl().prepared()

        assertFalse(control.loadsAt(bufferedSeconds = 50))
        assertTrue(control.loadsAt(bufferedSeconds = 49))
    }

    @Test
    fun fasterPlaybackStartsLoadingEarlier() {
        val control = burstLoadControl().prepared()

        assertFalse(
            control.loadsAt(
                bufferedSeconds = 90,
                speed = 1.5f,
            ),
        )
        assertFalse(
            control.loadsAt(
                bufferedSeconds = 53,
                speed = 1.5f,
            ),
        )
        assertTrue(
            control.loadsAt(
                bufferedSeconds = 52,
                speed = 1.5f,
            ),
        )
    }

    @Test
    fun tripleSpeedRefillsImmediately() {
        val control = burstLoadControl().prepared()

        assertFalse(
            control.loadsAt(
                bufferedSeconds = 90,
                speed = 3f,
            ),
        )
        assertTrue(
            control.loadsAt(
                bufferedSeconds = 89,
                speed = 3f,
            ),
        )
    }

    @Test
    fun fullMemoryStopsLoadingBelowTheMinimumDuration() {
        val control = burstLoadControl().prepared()
        assertTrue(control.loadsAt(bufferedSeconds = 10))

        val allocator = control.getAllocator(playerId)
        // Without selected tracks the limit is the smallest one Media3 uses.
        repeat(DefaultLoadControl.DEFAULT_MIN_BUFFER_SIZE / C.DEFAULT_BUFFER_SEGMENT_SIZE) {
            allocator.allocate()
        }

        assertFalse(control.loadsAt(bufferedSeconds = 10))
    }

    @Test
    fun localVideosKeepTheDefaultLimits() {
        listOf(
            burstLoadControl(),
            DefaultLoadControl(),
        ).forEach { control ->
            control.prepared()

            assertTrue(
                control.loadsAt(
                    bufferedSeconds = 0,
                    uri = LOCAL_URI,
                ),
            )
            assertFalse(
                control.loadsAt(
                    bufferedSeconds = 50,
                    uri = LOCAL_URI,
                ),
            )
            assertFalse(
                control.loadsAt(
                    bufferedSeconds = 2,
                    uri = LOCAL_URI,
                ),
            )
        }
    }

    private fun DefaultLoadControl.prepared() = apply { onPrepared(playerId) }

    private fun DefaultLoadControl.loadsAt(
        bufferedSeconds: Long,
        speed: Float = 1f,
        uri: String = "smb://server/Media/movie.mkv",
    ): Boolean {
        val timeline = SinglePeriodTimeline(
            C.MICROS_PER_SECOND * 3_600,
            true,
            false,
            false,
            null,
            MediaItem.fromUri(uri),
        )
        return shouldContinueLoading(
            LoadControl.Parameters(
                playerId,
                timeline,
                MediaPeriodId(timeline.getUidOfPeriod(0)),
                0,
                bufferedSeconds * C.MICROS_PER_SECOND,
                speed,
                true,
                false,
                C.TIME_UNSET,
                C.TIME_UNSET,
            ),
        )
    }

    private companion object {
        const val LOCAL_URI = "content://media/external/video/media/1"
    }
}
