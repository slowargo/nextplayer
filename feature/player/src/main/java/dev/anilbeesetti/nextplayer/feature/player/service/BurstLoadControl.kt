package dev.anilbeesetti.nextplayer.feature.player.service

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl

// Longer than the 30 seconds after which an unanswered SMB request fails and is retried.
private const val MIN_BUFFER_MS = 35_000
private const val MAX_BUFFER_MS = 90_000

/**
 * Fills the buffer of network videos in bursts and then pauses loading, so that Wi-Fi can rest.
 * By default Media3 tops the buffer up all the time. Local videos keep the default behavior.
 */
@UnstableApi
internal fun burstLoadControl(): DefaultLoadControl = DefaultLoadControl.Builder()
    .setBufferDurationsMsForStreaming(
        MIN_BUFFER_MS,
        MAX_BUFFER_MS,
        DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
        DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
    )
    .build()
