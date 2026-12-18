package com.argon.luvionxt.ui.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VolumeFollowsRouteTest {
    @Test
    fun aRouteChangeReadsTheVolumeNowAndAgainAsItSettles() {
        val scope = TestScope(StandardTestDispatcher())
        val route = MutableStateFlow(0)
        var reads = 0
        VolumeFollowsRoute(scope, route, { reads++ })
        scope.runCurrent()
        assertEquals(1, reads)
        scope.advanceTimeBy(300)
        scope.runCurrent()
        assertEquals(2, reads)
        scope.advanceTimeBy(900)
        scope.runCurrent()
        assertEquals(3, reads)
        scope.advanceTimeBy(10_000)
        scope.runCurrent()
        assertEquals(3, reads)
    }

    @Test
    fun aNewerChangeStartsTheReadsOver() {
        val scope = TestScope(StandardTestDispatcher())
        val route = MutableStateFlow(0)
        var reads = 0
        VolumeFollowsRoute(scope, route, { reads++ })
        scope.runCurrent()
        scope.advanceTimeBy(100)
        route.value = 1
        scope.runCurrent()
        assertEquals(2, reads)
        scope.advanceTimeBy(1_300)
        scope.runCurrent()
        assertEquals(4, reads)
    }
}
