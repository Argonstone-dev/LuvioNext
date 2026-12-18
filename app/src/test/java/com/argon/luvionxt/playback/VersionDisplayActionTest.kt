package com.argon.luvionxt.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionDisplayActionTest {
    @Test
    fun committedAudioCanOnlyShowOrHideItsCompanionPicture() {
        assertEquals(
            VersionDisplayAction.SHOW_PICTURE,
            VersionDisplayAction.forPlayback(isVideo = false, hasCompanionPicture = false),
        )
        assertEquals(
            VersionDisplayAction.HIDE_PICTURE,
            VersionDisplayAction.forPlayback(isVideo = false, hasCompanionPicture = true),
        )
    }

    @Test
    fun nativeVideoDisablesAudioSwapWhenPreferMusicOnlyIsOff() {
        assertEquals(
            VersionDisplayAction.AUDIO_UNAVAILABLE,
            VersionDisplayAction.forPlayback(
                isVideo = true,
                hasCompanionPicture = false,
                preferMusicOnlyActive = false,
                showsNativePicture = true,
            ),
        )
        assertEquals(
            VersionDisplayAction.HIDE_PICTURE,
            VersionDisplayAction.forPlayback(
                isVideo = true,
                hasCompanionPicture = true,
                preferMusicOnlyActive = false,
                showsNativePicture = true,
            ),
        )
    }

    @Test
    fun nativeVideoTogglesPictureWithoutSwappingWhenPreferMusicOnlyIsOn() {
        assertEquals(
            VersionDisplayAction.SHOW_PICTURE,
            VersionDisplayAction.forPlayback(
                isVideo = true,
                hasCompanionPicture = false,
                preferMusicOnlyActive = true,
                showsNativePicture = false,
            ),
        )
        assertEquals(
            VersionDisplayAction.HIDE_NATIVE_PICTURE,
            VersionDisplayAction.forPlayback(
                isVideo = true,
                hasCompanionPicture = false,
                preferMusicOnlyActive = true,
                showsNativePicture = true,
            ),
        )
    }
}
