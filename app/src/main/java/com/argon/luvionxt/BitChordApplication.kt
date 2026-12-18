package com.argon.luvionxt

import android.app.Application
import android.app.ActivityManager
import android.content.ComponentCallbacks2
import java.util.concurrent.FutureTask
import java.util.concurrent.ExecutionException
import androidx.annotation.OptIn
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okhttp3.OkHttpClient
import com.argon.luvionxt.auth.AuthStore
import com.argon.luvionxt.data.DebugLog
import com.argon.luvionxt.data.YouTubeThumbnailFallback
import com.argon.luvionxt.data.lyrics.LyricsTranslation
import androidx.appcompat.app.AppCompatDelegate
import com.argon.luvionxt.ui.player.AndroidPlayerHost
import com.argon.luvionxt.ui.player.PlayerPlatform
import com.argon.luvionxt.data.canvas.CanvasCache
import com.argon.luvionxt.data.smb.SmbCoverFetcher
import com.argon.luvionxt.data.webdav.WebDavCoilAuth
import com.argon.luvionxt.data.canvas.SpotifyToken
import com.argon.luvionxt.data.spotify.SpotifyLibrary
import com.argon.luvionxt.playback.AudioCache
import com.argon.luvionxt.playback.LastPlayed
import com.argon.luvionxt.playback.BoundedContextPersistence
import com.argon.luvionxt.playback.OriginalVersion
import com.argon.luvionxt.data.innertube.Innertube
import com.argon.luvionxt.data.innertube.AndroidStreamHooks
import com.argon.luvionxt.data.listentogether.ListenTogether
import com.argon.luvionxt.data.scrobbling.ScrobbleRetry
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.SearchHistory
import com.argon.luvionxt.data.sources.SourceRegistry
import com.argon.luvionxt.data.stats.ArtistFacts
import com.argon.luvionxt.data.stats.ListeningStats
import com.argon.luvionxt.download.Downloads
import com.argon.luvionxt.download.PlaylistSync
import androidx.work.Configuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.concurrent.thread

class BitChordApplication : Application(), SingletonImageLoader.Factory, Configuration.Provider {

    init {
        if (!BuildConfig.DEBUG) System.setProperty("slf4j.internal.verbosity", "ERROR")
    }

    /** Asked for on first use rather than at launch; see [PlaylistSync.init]. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    @OptIn(UnstableApi::class)
    @kotlin.OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate() {
        super.onCreate()
        com.argon.luvionxt.data.AppDiagnostics.install(this)
        // Begin preference parsing before the first dependent read, as in Auris.
        listOf("bitchord_auth", "bitchord_auth_plain", "bitchord_settings",
            "bitchord_last_played", "bitchord_bounded_context", "bitchord_listen_together",
            "bitchord_original_versions", "audio_cache_state").forEach {
            getSharedPreferences(it, MODE_PRIVATE)
        }
        val authOpen = FutureTask { AuthStore(this) }
        thread(name = "startup-auth") { authOpen.run() }
        // The player is drawn by the shared UI module; this is what it reads
        // underneath — settings, the Canvas decoder, outputs, the party.
        AndroidStreamHooks.installEarly()
        PlayerPlatform.install(AndroidPlayerHost(this))
        com.argon.luvionxt.ui.AppUi.install(com.argon.luvionxt.ui.AndroidAppUiHost)
        DebugLog.sink = DebugLog.Sink { level, tag, message, error ->
            if (error != null && (level == 'W' || level == 'E')) {
                com.argon.luvionxt.data.AppDiagnostics.record("Shared app exception", error)
            }
            if (BuildConfig.DEBUG) {
                when (level) {
                    'D' -> android.util.Log.d(tag, message, error)
                    'I' -> android.util.Log.i(tag, message, error)
                    'W' -> android.util.Log.w(tag, message, error)
                    else -> android.util.Log.e(tag, message, error)
                }
            }
        }
        if (!BuildConfig.DEBUG) {
            // R8 strips android.util.Log from a release build (proguard-rules.pro);
            // this stops Media3 composing the lines it would have handed it.
            androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF)
            // java.util.logging reaches logcat without android.util.Log, through
            // the handler Android installs on its root logger — the Discord
            // gateway's connection chatter went out that way.
            java.util.logging.LogManager.getLogManager().reset()
            java.util.logging.Logger.getLogger("").level = java.util.logging.Level.OFF
        }
        // Compose re-votes the window's frame rate from dispatchDraw on every
        // frame (API 35+), and Samsung's View logs each vote together with a
        // stack walk of its caller: measured on an S22, 8,000 lines in two
        // minutes, two stack traces built on the main thread per frame. The app
        // asks for its refresh rate itself (MainActivity.applyPerformanceMode),
        // so those votes buy nothing — and they kept resetting that request.
        ComposeUiFlags.isAdaptiveRefreshRateEnabled = false
        // The Spotify library and import live in the shared module; the tokens are the WebView's.
        SpotifyLibrary.auth = SpotifyLibrary.Auth {
            SpotifyToken.accessToken()?.let { SpotifyLibrary.Tokens(it, SpotifyToken.clientToken()) }
        }
        // The per-app language picker, which YouTube Music's `hl` follows.
        // Full tag (zh-Hant / zh-Hans preserved); Innertube maps to hl/gl.
        Innertube.appLanguage = { AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag() }
        Innertube.configureParseConcurrency(memoryBudget.innertubeParsePermits)
        com.argon.luvionxt.data.PlaylistSnapshotCache.configureMemoryLimit(memoryBudget.playlistSnapshotCacheEntries)
        com.argon.luvionxt.data.spotify.SpotifySnapshotCache.configureMemoryLimit(memoryBudget.playlistSnapshotCacheEntries)
        migrateScriptOnlyAppLocale()
        LyricsTranslation.cacheDir = cacheDir
        // PlaybackService shares this process, so seeding the cookie here means
        // stream resolution is authenticated from the first play onwards.
        authStore = try {
            authOpen.get()
        } catch (e: ExecutionException) {
            throw (e.cause ?: e)
        }
        // Opened off the main thread, alongside everything below: none of these
        // reads a setting or the session, and between them they are the slowest
        // opens at startup — SourceRegistry's encrypted store most of all.
        // Started only once [AuthStore] exists, because both encrypted stores
        // share one keystore master key and a first launch must not have two
        // threads racing to create it. Joined before onCreate returns, so
        // nothing that runs after startup can see any of them half open.
        val backgroundInit = thread(name = "startup-init") {
            SourceRegistry.init(this)
            AndroidStreamHooks.initInnerTubeX(this)
            // Its own directory: canvas clips are looping video, not audio, and
            // belong in a cache AudioCache's own limit and eviction policy were
            // never sized for. See CanvasCache's doc for why this one exists at
            // all — it is the fix for canvas clips re-fetching the same few
            // seconds of video from the network on every loop.
            CanvasCache.init(this)
            com.argon.luvionxt.data.smb.SmbTagCache.init(this)
            com.argon.luvionxt.data.LocalArtwork.warmAbsentCovers(this)
        }
        // Migration-safe: an old single cookie becomes the first encrypted
        // session, while newer installs restore the profile the listener chose.
        val restoredSession = authStore.activeSession
        if (restoredSession != null && authStore.activeAccountId == null) {
            authStore.select(restoredSession.accountId, restoredSession.activeProfileId)
        }
        authStore.cookie = restoredSession?.cookie
        Innertube.cookie = restoredSession?.cookie
        // Which account that cookie actually acts as. Read here rather than on
        // demand so the answer is usually in hand before the first request needs
        // it: a play registered under the wrong account is indistinguishable, to
        // the listener, from one that was never registered at all. Fire and
        // forget — every caller works without it, just less precisely.
        if (restoredSession != null) {
            // After the cookie, never before: setting the cookie clears any
            // channel the last session was acting as, so restoring the choice
            // first would restore it into the value about to be wiped.
            restoredSession.profiles.firstOrNull { it.profileId == restoredSession.activeProfileId }
                ?.let { Innertube.selectChannel(it.pageId, it.dataSyncId, it.authUser) }
            CoroutineScope(Dispatchers.IO).launch { Innertube.ensureSessionScope() }
        }
        AppSettings.init(this, authStore)
        if (!AppSettings.reduceDynamicBlur.value) {
            com.argon.luvionxt.ui.components.backdrop.GlassShaderWarmup.warmUp()
        }
        // Run playback-critical I/O (AudioCache SQLite, Downloads JSON,
        // LosslessOutput AudioManager) in parallel off the main thread while
        // lightweight prefs/hooks initialize here.
        val cacheInit = thread(name = "startup-cache") {
            AudioCache.init(this)
        }
        val recordInit = thread(name = "startup-records") {
            com.argon.luvionxt.playback.audio.LosslessOutput.init(this)
            Downloads.init(this)
        }
        ScrobbleRetry.install(this)
        com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDirectDevices.installForegroundPrompt(this)
        ListenTogether.init(this)
        LastPlayed.init(this)
        com.argon.luvionxt.data.LocalPlayHistory.init(this)
        BoundedContextPersistence.init(this)
        com.argon.luvionxt.playback.PartyPersonalQueueStash.init(this)
        OriginalVersion.init(this)
        SpotifyToken.init(this)
        com.argon.luvionxt.data.presence.AndroidPresence.install(this)
        val versionUpdated = AppSettings.consumeVersionUpdate(BuildConfig.VERSION_CODE)
        // Join the 3 parallel critical workers so playback/resolution/offline
        // queues never see half-open state.
        recordInit.join()
        PlaylistSync.init(this)
        // Bind listening and peer directories synchronously (lightweight; month warm-up
        // runs on ListeningStats' background writer) before DriveBackup registers its
        // foreground catch-up worker so a cold-start sync never sees an uninitialized store.
        ListeningStats.init(this)
        com.argon.luvionxt.data.backup.DriveBackup.init(this)
        cacheInit.join()
        backgroundInit.join()
        // Non-critical stats, search history, version-bump image cache clear,
        // and orphan cleanup run completely off the startup critical path.
        CoroutineScope(Dispatchers.IO).launch {
            SearchHistory.init(this@BitChordApplication)
            com.argon.luvionxt.data.stats.TimeOfDayTasteStore.init(this@BitChordApplication)
            com.argon.luvionxt.data.stats.PersistentTasteStore.init(this@BitChordApplication)
            ArtistFacts.init(this@BitChordApplication)
            if (versionUpdated) {
                runCatching {
                    SingletonImageLoader.get(this@BitChordApplication).let { loader ->
                        loader.memoryCache?.clear()
                        loader.diskCache?.clear()
                    }
                }
            }
            Downloads.reclaimOrphanedPackages(this@BitChordApplication)
            Downloads.reclaimOrphanedArtwork(this@BitChordApplication)
        }
        ScrobbleRetry.flushAsync()
    }

    /**
     * Coil's own transport, separate from [Http][com.argon.luvionxt.data.Http]'s
     * playback-tuned client.
     *
     * Wikimedia (which serves signature art) answers generic clients with
     * HTTP 403 under its User-Agent policy, so every image request carries an
     * identifying agent. Anything else falls through to Coil's own fetchers.
     */
    private val coilHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header(
                            "User-Agent",
                            "LuvioNext/${BuildConfig.VERSION_NAME} (Android)",
                        )
                        .build(),
                )
            }
            .build()
    }

    /**
     * Artwork loading, which was previously left entirely on Coil's defaults.
     *
     * The defaults aren't unreasonable, but the disk cache is sized at 2% of
     * free space — which on a full phone is the 10MB floor, a few screens of
     * covers, and covers are exactly the thing worth still having tomorrow.
     * Naming a directory alongside it keeps that cache somewhere identifiable
     * rather than in the process's temp dir.
     */
    private val memoryBudget by lazy {
        com.argon.luvionxt.playback.PlaybackMemoryBudget(
            Runtime.getRuntime().maxMemory(),
            getSystemService(ActivityManager::class.java)?.isLowRamDevice == true,
        )
    }

    private val artworkMemoryCache by lazy {
        MemoryCache.Builder().maxSizeBytes(memoryBudget.artworkCacheBytes).build()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (shouldTrimUiMemory(level)) {
            val backgrounded = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
            trimUiCaches(includeVisualSurfaces = backgrounded)
        } else if (level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            artworkMemoryCache.trimToSize(artworkMemoryCache.maxSize / 2)
            com.argon.luvionxt.ui.player.trimSharedUiPlayerCaches()
        }
    }

    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        trimUiCaches(includeVisualSurfaces = true)
    }

    private fun trimUiCaches(includeVisualSurfaces: Boolean) {
        artworkMemoryCache.clear()
        com.argon.luvionxt.ui.theme.clearArtworkAnalysisCache()
        com.argon.luvionxt.widget.MediaWidgetArt.clear()
        if (includeVisualSurfaces) {
            // Only drop live animated-cover stills and widget fallback bitmaps once the UI is
            // backgrounded (or onLowMemory) so foreground gestures and widgets never flash blank.
            com.argon.luvionxt.ui.player.trimSharedUiPlayerCaches()
            com.argon.luvionxt.widget.MediaWidget.trimMemory()
            com.argon.luvionxt.widget.MediaWidgetPill.trimMemory()
            com.argon.luvionxt.data.LocalArtwork.trimMemory()
            com.argon.luvionxt.data.backup.DriveBackup.trimMemory()
        }
        com.argon.luvionxt.data.LocalGroups.clearCaches()
        com.argon.luvionxt.data.LocalLibraryIndex.trimMemory()
        com.argon.luvionxt.data.smb.SmbTagCache.trimMemory()
        com.argon.luvionxt.data.discord.DiscordArtworkLookup.trimMemory()
        com.my.kizzy.rpc.KizzyRPC.trimArtworkCache()
        com.argon.luvionxt.data.PlaylistSnapshotCache.trimMemory()
        com.argon.luvionxt.data.spotify.SpotifySnapshotCache.trimMemory()
        com.argon.luvionxt.data.YtMusicRepository.trimMemory()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            // Covers on the WebDAV server need the credential or every one
            // of them 401s — which reads as "this track has no artwork".
            // Coil's own transport never sees Http.client's interceptor, so
            // the header is attached per request instead. See WebDavCoilAuth.
            .components {
                add(WebDavCoilAuth())
                // A larger YouTube cover than the video has 404s; this
                // falls back to the size every video has.
                add(YouTubeThumbnailFallback())
                // Covers filed on the SMB share; anything else falls
                // through to Coil's own fetchers. See SmbCoverFetcher.
                add(SmbCoverFetcher.Factory())
                add(com.argon.luvionxt.data.LocalArtwork.Keyer())
                add(com.argon.luvionxt.data.LocalArtwork.Factory(context))
                // Artist signatures are usually SVG, which Coil can't
                // decode without this. See ArtistSignatureRepository.
                add(SvgDecoder.Factory())
                // Wikimedia 403s Coil's default client; see [coilHttpClient].
                add(OkHttpNetworkFetcherFactory(callFactory = { coilHttpClient }))
            }
            .memoryCache { artworkMemoryCache }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(100L * 1024 * 1024)
                    .build()
            }
            // Default cover crossfade; browseArtworkRequest overrides this live
            // per-request when reduceAnimation is toggled (no restart needed).
            .crossfade(200)
            .allowHardware(!emulatedGpu)
            .build()

    /**
     * Whether graphics here go through an emulator's GL translator rather than
     * a real GPU driver — see [newImageLoader].
     *
     * On BlueStacks (Android 9) uploading a hardware bitmap aborts the whole
     * process: the renderer turns a cover into a texture, the translator
     * answers GL_INVALID_ENUM, and hwui's own error check kills the app —
     * `glGenTextures error! GL_INVALID_ENUM`, from RenderThread, each time the
     * app came back to the foreground with a 640px cover to decode. Covers in
     * ordinary bitmaps never take that path.
     *
     * Asked of the driver on disk rather than of build properties, because
     * emulators spoof those — BlueStacks reports itself as a Qualcomm Galaxy
     * S22. `libEGL_emulation` is the AOSP emulator's translator, which no
     * phone ships.
     */
    private val emulatedGpu: Boolean by lazy {
        listOf("/vendor/lib64", "/vendor/lib", "/system/lib64", "/system/lib")
            .any { java.io.File("$it/egl/libEGL_emulation.so").exists() }
    }

    companion object {
        lateinit var authStore: AuthStore
            private set

        /**
         * One-time move from region-less script tags to regional ones.
         *
         * Early builds of the Simplified/Traditional picker stored `zh-Hant` /
         * `zh-Hans`. Android Views resolve those (script qualifiers), but the
         * shared Compose resources only match language + region — so Settings
         * read Traditional while the player read Simplified. Regional tags
         * match on both systems. Bare `zh` is left alone: it historically
         * meant Simplified.
         */
        private fun migrateScriptOnlyAppLocale() {
            val current = AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag()
            val replacement = when (current) {
                "zh-Hant" -> "zh-TW"
                "zh-Hans" -> "zh-CN"
                else -> return
            }
            AppCompatDelegate.setApplicationLocales(
                androidx.core.os.LocaleListCompat.forLanguageTags(replacement),
            )
        }
    }
}

/** Switching apps alone must not discard artwork needed by playback and widgets. */
@Suppress("DEPRECATION")
internal fun shouldTrimUiMemory(level: Int): Boolean =
    level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
        level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW..ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
