package com.argon.luvionxt.playback.audio.bitperfect.route

/** Per-device quirks as data, so a new one never becomes a branch in the planner. */
internal data class DeviceProfile(
    /** Direct PCM depths to try first; null keeps the default ladder. */
    val depthOrder: List<Int>? = null,
    /** How long an AudioTrack may go without presenting frames before the route is abandoned. */
    val progressTimeoutMs: Long = 1_500L,
)

internal object DeviceProfiles {
    /** Keyed by Android product name. Empty: the default ladder fits every device seen so far. */
    private val overrides = emptyMap<String, DeviceProfile>()

    fun forDevice(productName: String): DeviceProfile = overrides[productName] ?: DeviceProfile()
}
