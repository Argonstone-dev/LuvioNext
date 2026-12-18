package com.argon.luvionxt

import com.argon.luvionxt.data.settings.AppTelemetry
import com.argon.luvionxt.data.settings.AppTelemetryEngine
import com.argon.luvionxt.data.settings.TelemetryStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTelemetryTest {
    private class FakeStore(
        private val id: String = "a".repeat(64),
        override var lastPingMs: Long = 0L,
    ) : TelemetryStore {
        override fun deviceId(): String = id
    }

    @Test
    fun hashDeviceSeedIsDeterministicAnd64Hex() {
        val h1 = AppTelemetry.hashDeviceSeed("android-id-1234")
        val h2 = AppTelemetry.hashDeviceSeed("android-id-1234")
        val h3 = AppTelemetry.hashDeviceSeed("android-id-5678")
        assertEquals(64, h1.length)
        assertTrue(h1.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(h1, h2)
        assertNotEquals(h1, h3)
    }

    @Test
    fun pingThrottlesForTwelveHoursAndRetriesAfterFailure() = runBlocking {
        var clock = 1_000_000_000L
        var calls = 0
        var succeed = false
        val store = FakeStore()
        val engine = AppTelemetryEngine(store, sendPing = { calls++; succeed }, now = { clock })

        // Failed ping does not record lastPingMs, so next launch retries.
        assertFalse(engine.pingIfDue())
        assertEquals(1, calls)
        assertEquals(0L, store.lastPingMs)

        // Successful ping records timestamp and suppresses pings within same UTC day / 12h.
        succeed = true
        assertTrue(engine.pingIfDue())
        assertEquals(2, calls)
        assertEquals(clock, store.lastPingMs)

        clock += 2L * 60 * 60 * 1000
        assertFalse(engine.pingIfDue())
        assertEquals(2, calls)

        // Crossing into the next UTC day triggers a ping even if < 12h elapsed.
        clock += 24L * 60 * 60 * 1000
        assertTrue(engine.pingIfDue())
        assertEquals(3, calls)

        // Backward clock adjustment is treated as due instead of stalling.
        clock -= 5L * 60 * 60 * 1000
        assertTrue(engine.pingIfDue())
        assertEquals(4, calls)
    }
}
