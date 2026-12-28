package dev.anilbeesetti.nextplayer.feature.player.service

import android.os.Bundle
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderMode
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderRecoveryStatus
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderTrackType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class DecoderServiceStateTest {
    @Test
    fun initializedDolbyAudioDecodersUseSystemMode() {
        assertEquals(
            DecoderMode.HARDWARE,
            "c2.dolby.eac3.decoder.eac3".audioDecoderMode(),
        )
        assertEquals(
            DecoderMode.HARDWARE,
            "c2.dolby.eac3.decoder.eac3-joc".audioDecoderMode(),
        )
        assertEquals(
            DecoderMode.FFMPEG,
            "ffmpeg8.0-eac3".audioDecoderMode(),
        )
    }

    @Test
    fun legacySoftwareModeUsesSystemDecoding() {
        val key = CustomCommands.VIDEO_DECODER_MODE_KEY
        val extras = Bundle().apply {
            putString(
                key,
                "SOFTWARE",
            )
        }
        assertEquals(
            DecoderMode.HARDWARE,
            extras.decoderMode(key),
        )
    }

    @Test
    fun extrasCarryActiveModesAndRecoveryWithoutPlayerEvents() {
        val extras = Bundle().apply {
            putString(
                CustomCommands.VIDEO_DECODER_MODE_KEY,
                DecoderMode.FFMPEG.name,
            )
            putString(
                CustomCommands.AUDIO_DECODER_MODE_KEY,
                DecoderMode.HW_PLUS.name,
            )
            putString(
                CustomCommands.DECODER_RECOVERY_STATUS_KEY,
                DecoderRecoveryStatus.AWAITING_CONFIRMATION.name,
            )
            putString(
                CustomCommands.DECODER_RECOVERY_TRACK_TYPE_KEY,
                DecoderTrackType.VIDEO.name,
            )
            putString(
                CustomCommands.UNSUPPORTED_DECODER_MODE_KEY,
                DecoderMode.HARDWARE.name,
            )
        }
        val state = extras.decoderServiceState()
        assertEquals(
            DecoderMode.FFMPEG,
            state.videoMode,
        )
        assertEquals(
            DecoderMode.HW_PLUS,
            state.audioMode,
        )
        assertEquals(
            DecoderRecoveryStatus.AWAITING_CONFIRMATION,
            state.recoveryState.status,
        )
        assertEquals(
            DecoderTrackType.VIDEO,
            state.recoveryState.trackType,
        )
        assertEquals(
            DecoderMode.HARDWARE,
            state.recoveryState.unsupportedMode,
        )

        extras.putString(
            CustomCommands.VIDEO_DECODER_MODE_KEY,
            null,
        )
        assertNull(extras.decoderServiceState().videoMode)
        extras.putString(
            CustomCommands.AUDIO_DECODER_MODE_KEY,
            "invalid",
        )
        assertNull(extras.decoderMode(CustomCommands.AUDIO_DECODER_MODE_KEY))
    }

    @Test
    fun unchangedExtrasNeedNoUpdate() {
        val current = Bundle().apply {
            putBoolean(
                CustomCommands.HDR_ENABLED_KEY,
                false,
            )
            putString(
                CustomCommands.VIDEO_DECODER_MODE_KEY,
                null,
            )
            putBoolean(
                CustomCommands.SKIP_SILENCE_ENABLED_KEY,
                true,
            )
        }
        val update = Bundle().apply {
            putBoolean(
                CustomCommands.HDR_ENABLED_KEY,
                false,
            )
            putString(
                CustomCommands.VIDEO_DECODER_MODE_KEY,
                null,
            )
        }

        assertNull(current.updatedWith(update))
    }

    @Test
    fun missingExtrasAreAddedEvenWhenFalseOrNull() {
        val update = Bundle().apply {
            putBoolean(
                CustomCommands.HDR_ENABLED_KEY,
                false,
            )
        }
        val updated = Bundle().updatedWith(update)

        assertFalse(updated!!.decoderServiceState().hdrEnabled)

        update.putString(
            CustomCommands.VIDEO_DECODER_MODE_KEY,
            null,
        )
        assertNotNull(updated.updatedWith(update))
    }

    @Test
    fun changedAndClearedExtrasAreUpdatedWithoutLosingOthers() {
        val current = Bundle().apply {
            putString(
                CustomCommands.VIDEO_DECODER_MODE_KEY,
                DecoderMode.HARDWARE.name,
            )
            putBoolean(
                CustomCommands.SKIP_SILENCE_ENABLED_KEY,
                true,
            )
        }

        listOf(
            DecoderMode.FFMPEG,
            null,
        ).forEach { mode ->
            val updated = current.updatedWith(
                Bundle().apply {
                    putString(
                        CustomCommands.VIDEO_DECODER_MODE_KEY,
                        mode?.name,
                    )
                },
            )

            assertEquals(
                mode,
                updated!!.decoderServiceState().videoMode,
            )
            assertTrue(updated.getBoolean(CustomCommands.SKIP_SILENCE_ENABLED_KEY))
        }
        assertEquals(
            DecoderMode.HARDWARE,
            current.decoderServiceState().videoMode,
        )
    }
}
