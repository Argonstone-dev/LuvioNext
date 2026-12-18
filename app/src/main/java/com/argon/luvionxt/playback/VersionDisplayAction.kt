package com.argon.luvionxt.playback

/** The Now Playing version button's label and click action come from one choice. */
internal enum class VersionDisplayAction {
    SHOW_PICTURE,
    HIDE_PICTURE,
    HIDE_NATIVE_PICTURE,
    AUDIO_UNAVAILABLE;

    companion object {
        fun forPlayback(
            isVideo: Boolean,
            hasCompanionPicture: Boolean,
            preferMusicOnlyActive: Boolean = false,
            showsNativePicture: Boolean = isVideo,
        ): VersionDisplayAction = when {
            hasCompanionPicture -> HIDE_PICTURE
            isVideo && !showsNativePicture -> SHOW_PICTURE
            isVideo && preferMusicOnlyActive -> HIDE_NATIVE_PICTURE
            isVideo -> AUDIO_UNAVAILABLE
            else -> SHOW_PICTURE
        }
    }
}
