package com.argon.luvionxt.ui.player

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class ShortPortraitBannerTest {
    private val credits = 56.dp

    private fun assertDp(expected: Float, actual: Dp) = assertEquals(expected, actual.value, 0.01f)

    @Test fun aWindowThatIsNotShortPortraitKeepsTheBannerBottomExactly() {
        assertDp(475f, shortPortraitBannerBottom(475.dp, 411.dp, credits, shortPortrait = false))
        assertDp(270f, shortPortraitBannerBottom(270.dp, 360.dp, credits, shortPortrait = false))
    }

    @Test fun anUnmeasuredWidthKeepsTheBannerBottom() {
        assertDp(270f, shortPortraitBannerBottom(270.dp, 0.dp, credits, shortPortrait = true))
    }

    @Test fun aShortSixteenByNineWindowRunsTheBannerOnTowardsNinetyPercentOfTheWidth() {
        // 360 dp wide: 90% is 324 dp; the sleeve leaves 270 dp, so it runs on by 54 dp.
        assertDp(324f, shortPortraitBannerBottom(270.dp, 360.dp, credits, shortPortrait = true))
    }

    @Test fun theBannerNeverRunsOnPastTheCreditsRow() {
        // 90% of 360 dp is 324 dp, but 74 dp away: capped at the credits' own 56 dp.
        assertDp(306f, shortPortraitBannerBottom(250.dp, 360.dp, credits, shortPortrait = true))
    }

    @Test fun aBannerAlreadyTallEnoughIsNotShortened() {
        assertDp(340f, shortPortraitBannerBottom(340.dp, 360.dp, credits, shortPortrait = true))
    }
}
