package com.my.kizzy.rpc

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class RpcImageTest {

    @Before
    fun setUp() {
        ArtworkCache.clear()
    }

    @Test
    fun externalImage_returnsNullInsteadOfRawHttpUrlWhenMirrorFails() = runBlocking {
        val url = "https://yt3.googleusercontent.com/test-cover=w480-h480-l90-rj"
        val resolved = RpcImage.ExternalImage(url).resolveImage { null }
        assertNull(resolved)
    }

    @Test
    fun externalImage_doesNotCacheNullFailureAndRetriesOnNextPush() = runBlocking {
        val url = "https://yt3.googleusercontent.com/retry-cover=w480-h480-l90-rj"
        var calls = 0

        val first = RpcImage.ExternalImage(url).resolveImage {
            calls++
            null
        }
        assertNull(first)
        assertEquals(1, calls)

        val second = RpcImage.ExternalImage(url).resolveImage {
            calls++
            "mp:external/abc123/https/yt3.googleusercontent.com/retry-cover"
        }
        assertEquals("mp:external/abc123/https/yt3.googleusercontent.com/retry-cover", second)
        assertEquals(2, calls)

        // Third call hits cache without invoking resolver again.
        val third = RpcImage.ExternalImage(url).resolveImage {
            calls++
            "mp:external/should-not-be-called"
        }
        assertEquals("mp:external/abc123/https/yt3.googleusercontent.com/retry-cover", third)
        assertEquals(2, calls)
    }

    @Test
    fun trimArtworkCache_evictsCachedAsset() = runBlocking {
        val url = "https://example.com/clear-me.jpg"
        var calls = 0
        RpcImage.ExternalImage(url).resolveImage {
            calls++
            "mp:external/v1"
        }
        KizzyRPC.trimArtworkCache()
        val afterClear = RpcImage.ExternalImage(url).resolveImage {
            calls++
            "mp:external/v2"
        }
        assertEquals("mp:external/v2", afterClear)
        assertEquals(2, calls)
    }
}
