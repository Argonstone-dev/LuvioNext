package com.argon.luvionxt.data.settings

import com.argon.luvionxt.data.webdav.update
import com.argon.luvionxt.ui.components.VideoThumbnails
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.media3.common.Player
import com.argon.luvionxt.BuildConfig
import com.argon.luvionxt.auth.AuthStore
import com.argon.luvionxt.data.scrobbling.ScrobbleRetry
import com.argon.luvionxt.data.canvas.SpotifyToken
import com.argon.luvionxt.data.innertube.StreamResolver
import com.argon.luvionxt.data.lyrics.LyricsSource
import com.argon.luvionxt.data.sources.SourceKind
import com.argon.luvionxt.download.DownloadPathTemplate
import com.argon.luvionxt.playback.AutoMixVisualFeed
import com.argon.luvionxt.playback.EqLayout
import com.argon.luvionxt.playback.EqualizerPreset
import com.argon.luvionxt.ui.player.AutoMixArtworkPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File


/**
 * Whether a stream started under this ceiling may be served by [kind].
 *
 * Asked per stream rather than written into
 * [SourceConfig.enabled][com.argon.luvionxt.data.sources.SourceConfig.enabled],
 * which is what this used to do — an `applyQualityPreset` call flipped the
 * module and JioSaavn switches the moment a rung was picked. Two things
 * were wrong with that and both were reported together: picking a rung for
 * *mobile data* turned the sources off while sitting on Wi-Fi, and nothing
 * turned them back on when the connection changed, so a Wi-Fi ceiling of
 * Lossless still had no lossless source to reach. A ceiling is a property
 * of the connection in force; the switches on the Sources screen are the
 * user's standing choice. Storing the first in the second lost the second.
 *
 * [SourceKind.YOUTUBE] is permitted on every rung: it is what [maxKbps]
 * caps, and it is the only source that can answer at all when the ones
 * above it are skipped.
 */
fun AudioQuality.permits(kind: SourceKind): Boolean = when (this) {
    AudioQuality.LOSSLESS -> true
    // No lossless answer is wanted here, and a source that can serve one is
    // the slow half of the list: an addon fronting several catalogues walks
    // all of them before it answers, which is seconds spent to land on a
    // transcode JioSaavn already has at 320.
    AudioQuality.HIGH -> !kind.canServeLossless
    AudioQuality.MEDIUM, AudioQuality.LOW -> kind == SourceKind.YOUTUBE
}

enum class DownloadSaveMode {
    MUSIC,
    CUSTOM,
    PRIVATE,
}

/**
 * PCM format requested from Media3's AudioTrack sink.
 *
 * FLOAT_32 is not a cosmetic "hi-res" switch: it makes Media3 convert
 * high-resolution integer PCM to IEEE-754 float and configure AudioTrack for
 * PCM_FLOAT. Android may still route/resample it according to the selected
 * output device, which is why the player exposes the negotiated format.
 */
enum class OutputPcmMode(val label: String) {
    AUTO("Auto"),
    PCM_16("16-bit PCM"),
    FLOAT_32("32-bit float"),
}

/**
 * Which exclusive output, if any, a track is sent to unchanged. Declared in
 * the order the settings picker lists them; persisted by name, so the order
 * can change freely.
 *
 * Bit-perfect output bypasses the equalizer, loudness normalization,
 * crossfade, Automix, playback speed and software volume: any of them would
 * change the samples. Volume belongs to the DAC.
 *
 * See [com.argon.luvionxt.playback.audio.bitperfect.BitPerfectOutput].
 */
/** Preferred output driver for wired headphone / DAP built-in jacks. */
enum class WiredHiResDriver {
    /** Automatically uses AAudio Exclusive or Direct Hi-Res PCM when supported. */
    AUTO,

    /** Skips exclusive/direct and uses standard AudioTrack with full 32-bit float precision. */
    STANDARD_AUDIO_TRACK,
}

enum class BitPerfectMode {
    OFF,

    /**
     * BitChord's own USB Audio Class driver on libusb: any Android version,
     * volume set on the DAC itself. Requires USB permission.
     */
    USB_DIRECT,

    /** An AAudio exclusive stream to a built-in DAC, for digital audio players. */
    DAP_EXCLUSIVE,

    /** Android 14's bit-perfect mixer for a USB DAC. */
    USB_ANDROID,
}

/**
 * What to keep when a track is saved to the device.
 *
 * Deliberately not [AudioQuality]. That enum budgets a *stream*, and is priced
 * per hour because the same bytes are spent again on every replay. A download is
 * the opposite trade — paid for once, kept, played from disk forever after — so
 * the figure that decides it is what one track costs, and the rung worth
 * defaulting to is the top one rather than the cheap one.
 *
 * The rungs themselves differ too. On the YouTube fallback path a download is
 * Opus-in-WebM (see
 * [StreamResolver.resolveForDownload][com.argon.luvionxt.data.innertube.StreamResolver.resolveForDownload]),
 * while configured sources can supply their own AAC or lossless copy. And
 * [LOSSLESS] has no streaming counterpart at all: it is the only rung that lets
 * a configured source's bit-exact file end up as a file on disk.
 */
enum class DownloadQuality(
    /** Ceiling for the YouTube Opus ladder. [Int.MAX_VALUE] means "whichever rung is best". */
    val maxKbps: Int,
    val label: String,
    val detail: String,
    /** Roughly what one four-minute track costs at this rung, sans unit context. */
    val perTrack: String,
    /** Whether a source's bit-exact file is worth keeping, or a transcode will do. */
    val keepsLossless: Boolean,
) {
    STANDARD(128, "Standard", "~128 kbps Opus · fits more on the device", "~4 MB", false),
    HIGH(Int.MAX_VALUE, "High", "Best audio on offer; source quality first", "~8 MB", false),
    LOSSLESS(
        Int.MAX_VALUE,
        "Lossless",
        "Bit-exact if a source has it, best Opus if not",
        "~35 MB",
        true,
    ),
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"), LIGHT("Light"), DARK("Dark"), AMOLED("AMOLED")
}

/** Whether ReChord holds the screen awake beyond Android's normal display timeout. */
enum class KeepScreenOnMode {
    OFF, NOW_PLAYING, ALWAYS
}

/**
 * How the app's SF Pro Display is set. [DEFAULT] draws each weight one cut
 * lighter and spaces it to Apple Music's own screens; [LEGACY] is the cut the
 * app shipped with before that, every weight its own and spaced tight.
 */
enum class AppFont { DEFAULT, LEGACY }

/**
 * Which of the equaliser's two tabs is driving the sound.
 *
 * One at a time rather than both at once: they are two ways of describing the
 * same curve, and summing them would mean a tone pad sitting at dead centre
 * still quietly altering whatever the sliders said.
 */
enum class EqualizerMode {
    /** The tone pad: tilt, contour, and how wide each is. */
    DYNAMIC,

    /** Seven sliders and a preset list. */
    MANUAL,
}

/** Stable persisted ordering for each on-device music library. */
enum class LocalMusicSort {
    TITLE_ASC,
    TITLE_DESC,
    DATE_ADDED,
    DATE_ADDED_OLDEST,
    DATE_MODIFIED,
    DATE_MODIFIED_OLDEST,
    ARTIST_ASC,
    ARTIST_DESC,
    ALBUM_ASC,
    ALBUM_DESC,
    GENRE_ASC,
    GENRE_DESC,
    YEAR_DESC,
    YEAR_ASC,
    DURATION_DESC,
    DURATION_ASC,
    FILENAME_ASC,
    FILENAME_DESC,
    SAMPLE_RATE_DESC,
    SAMPLE_RATE_ASC,
    TRACK_NUMBER_ASC,
    TRACK_NUMBER_DESC,
    TRACK_COUNT_DESC,
    TRACK_COUNT_ASC,
}

/** Whether Local Music uses the A–Z letter index rail or a continuous fast scroll bar. */
enum class LibraryScrollStyle {
    ALPHABET,
    SCROLL_BAR,
}

/** Whether Local Music's root view shows the 2-column category menu or classic horizontal tab pills. */
enum class LocalMusicLayout {
    HUB,
    TABS,
}

/** ReplayGain normalization strategy for local files carrying RG tags (bypassed during Bit-Perfect output). */
enum class ReplayGainMode {
    OFF,
    TRACK,
    ALBUM,
    SMART,
}

/** Whether Local Music has been configured and how it scans storage. */
enum class LocalMusicScanMode {
    NOT_CONFIGURED,
    ALL_FOLDERS,
    SPECIFIC_FOLDERS,
}

/** Whether direct legacy/external filesystem scanning runs alongside MediaStore and SAF. */
enum class LocalLegacyScanMode {
    AUTO,
    ENABLED,
    DISABLED,
}

/** Top-level app experience mode: combined online + local or strictly local-only. */
enum class AppMode {
    ONLINE_AND_LOCAL,
    LOCAL_ONLY,
}

/** One user-selected or excluded folder for Local Music scanning. */
@Serializable
data class LocalScanFolder(
    /** SAF tree URI string when [isTreeUri] is true, or canonical absolute path otherwise. */
    val id: String,
    val isTreeUri: Boolean,
    val label: String,
    val includeSubfolders: Boolean = true,
)

/** App-only metadata override for formats without safe in-place tag writers (WAV/AIFF/WV/APE/DSF). */
@Serializable
data class LocalTagOverride(
    val title: String? = null,
    val artist: String? = null,
    val albumName: String? = null,
    val albumArtist: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val genre: String? = null,
    val year: Int? = null,
    val customArtworkPath: String? = null,
    val preferEmbeddedCover: Boolean = false,
)

/**
 * Ordering for the track list on an album or playlist page — the same idea as
 * the Downloads folder's sort, with a date option for the one thing a
 * catalogue row can still be dated by: the position it sits at. A playlist's
 * running order is the order songs were added in — YouTube Music appends each
 * addition at the foot — so read backwards it *is* a date order, newest first.
 * DetailScreen.kt holds the sort itself. Persisted app-wide rather than per
 * page: one choice, kept until the user makes another.
 */
enum class SongSort {
    DEFAULT,

    /**
     * By the file's own track-number tag — only offered on a page whose rows
     * carry one, which in practice means an album off the device's files.
     */
    TRACK_NUMBER,
    TITLE_ASC,
    TITLE_DESC,
    ARTIST_ASC,
    ARTIST_DESC,
    ALBUM_ASC,
    ALBUM_DESC,
    GENRE_ASC,
    GENRE_DESC,
    YEAR_DESC,
    YEAR_ASC,
    DATE_ADDED_ASC,
    DATE_ADDED_DESC,
    DATE_MODIFIED_ASC,
    DATE_MODIFIED_DESC,
    DURATION_DESC,
    DURATION_ASC,
    FILENAME_ASC,
    FILENAME_DESC,
    SAMPLE_RATE_DESC,
    SAMPLE_RATE_ASC,
}

/**
 * App settings, backed by SharedPreferences and exposed as flows.
 *
 * PlaybackService runs in the same process as the UI, so it observes these
 * same flows and applies changes to the live ExoPlayer instance immediately —
 * no restart, no rebinding.
 */
object AppSettings {

    private lateinit var prefs: SharedPreferences

    /** Only for the Discord, WebDAV and SMB secrets — everything else on here is plain prefs. */
    private lateinit var authStore: AuthStore

    /**
     * Quality ceilings, one per kind of connection — the point of the split is
     * that Wi-Fi can stay on Lossless while mobile data is capped. Both
     * default to Lossless; the mobile plan is the user's to budget, not ours
     * to assume.
     */
    val audioQualityWifi = MutableStateFlow(AudioQuality.LOSSLESS)
    val audioQualityCellular = MutableStateFlow(AudioQuality.LOSSLESS)

    /** Allowed duration difference when replacing a playing stream with one from a source. */
    val upgradeLengthSlackSeconds = MutableStateFlow(DEFAULT_UPGRADE_LENGTH_SLACK_SECONDS)

    /**
     * What a saved file should be, answered on its own terms.
     *
     * Kept apart from the two ceilings above on purpose. Those are about what
     * this minute's connection costs, and a download outlives the minute it was
     * started in — capping a permanent file at whichever network happened to be
     * in hand bakes a temporary decision into a lasting artefact, and the
     * reverse (a High ceiling on Wi-Fi implying 35MB FLACs of everything) is
     * just as wrong in the other direction.
     *
     * Data spend on a download is [wifiOnlyDownloads]' problem, not this
     * setting's, which is what lets this one be purely about the file.
     *
     * Defaults to [DownloadQuality.LOSSLESS] because that is what the download
     * path already did on an uncapped connection, and [migrateDownloadQuality]
     * keeps it that way for the people it didn't.
     */
    val downloadQuality = MutableStateFlow(DownloadQuality.LOSSLESS)

    /**
     * Refuse to start a download while the connection charges for data.
     *
     * Metered rather than literally-Wi-Fi, the same test [effectiveAudioQuality]
     * makes, because the thing worth protecting is the bill and not the radio: a
     * tethered hotspot is Wi-Fi that costs money, and an unmetered home
     * connection is worth using whether or not it arrives over Wi-Fi.
     *
     * On by default, and that is a deliberate change of behaviour for anyone
     * updating. [downloadQuality] defaulting to Lossless means a tap that used
     * to spend four megabytes of mobile data can now spend thirty-five, and of
     * the two ways to get that wrong — silently overspending a data plan, or
     * refusing with a sentence naming the switch that would allow it — only the
     * second is recoverable by the person it happens to.
     */
    val wifiOnlyDownloads = MutableStateFlow(true)

    /**
     * Where new downloads are stored: Music/ReChord (default), a user-picked
     * SAF folder, or app-private storage. Offline HLS/DASH packages always stay
     * private regardless of this setting.
     */
    val downloadSaveMode = MutableStateFlow(DownloadSaveMode.MUSIC)

    /** Persisted SAF tree URI when [downloadSaveMode] is [DownloadSaveMode.CUSTOM]. */
    val downloadFolderUri = MutableStateFlow<String?>(null)

    /** Path template for single songs, albums, and artist downloads. */
    val downloadTemplate = MutableStateFlow(DownloadPathTemplate.DEFAULT_TEMPLATE)

    /** Path template for playlist downloads. */
    val downloadPlaylistTemplate = MutableStateFlow(DownloadPathTemplate.DEFAULT_PLAYLIST_TEMPLATE)

    /** Whether downloads go to visible user storage (Music/ReChord or custom folder). */
    val downloadsUseVisibleStorage: Boolean
        get() = downloadSaveMode.value != DownloadSaveMode.PRIVATE

    /**
     * Legacy compatibility mirror of [downloadsUseVisibleStorage].
     * Kept in sync so existing callers and tests keep working.
     */
    val exportDownloads = MutableStateFlow(true)

    /**
     * Check the playlists downloaded whole for newly added songs and download
     * them, in the background. Off by default: it spends data and storage
     * without being asked each time. See [com.argon.luvionxt.download.PlaylistSync].
     */
    val syncDownloadedPlaylists = MutableStateFlow(false)

    /**
     * Keep every liked song downloaded: the account's Liked Music is fetched
     * whole once, then each new like follows it. Off by default for the same
     * reason as [syncDownloadedPlaylists], which does the work for it — see
     * [com.argon.luvionxt.download.PlaylistSync].
     */
    val downloadLikedSongs = MutableStateFlow(false)

    /** Whether the active network charges for data. `null` while offline. */
    val meteredConnection = MutableStateFlow<Boolean?>(null)

    // `losslessAudio` used to live here, behind a "Prefer lossless" switch on
    // the Sources screen. It is gone: sources are asked for their best and each
    // degrades on its own terms, so the switch's only real effect was to ask a
    // module for a worse file than it was holding. See
    // [SourceResolver.requestForNow][com.argon.luvionxt.data.sources.SourceResolver.requestForNow],
    // which now reads [effectiveAudioQuality] and nothing else.

    val crossfadeSeconds = MutableStateFlow(0)
    /** Smooth volume fade duration (ms) for play, pause, next, and previous (0 = off, 100..1000 ms). */
    val playbackFadeMs = MutableStateFlow(0)

    /**
     * Lets Automix's analyzer decide the transition's timing and length
     * from each track's tempo, energy and structure, replacing the fixed
     * [crossfadeSeconds] window rather than needing it set to anything first
     * — [crossfadeSeconds] only matters here as a fallback while a pair is
     * still being analysed. Off by default: analysis costs a background
     * decode per track.
     *
     * See [com.argon.luvionxt.playback.smart.TransitionPlanner].
     */
    val smartFadeEnabled = MutableStateFlow(false)
    private val _autoMixArtwork = MutableStateFlow(AutoMixArtworkPreferences())
    val autoMixArtwork = _autoMixArtwork.asStateFlow()
    val sleepTimerFadeOut = MutableStateFlow(true)

    /** The CPU budget used by Beat This! and vocal analysis for Automix. */
    val automixPerformanceMode = MutableStateFlow(AutomixPerformanceMode.BALANCED)
    val skipSilence = MutableStateFlow(false)

    /** Requested PCM representation at the Android AudioTrack boundary. */
    val outputPcmMode = MutableStateFlow(OutputPcmMode.AUTO)

    /**
     * Android 14+ defaults to Android USB bit-perfect; Android 13 and below
     * (most DAPs) default to Direct USB. Both active modes also automatically
     * engage the built-in Hi-Res DAC on wired/DAP outputs when no USB DAC is routed.
     */
    private fun defaultBitPerfectMode(): BitPerfectMode =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) BitPerfectMode.USB_ANDROID
        else BitPerfectMode.USB_DIRECT

    private fun compatibleBitPerfectMode(mode: BitPerfectMode): BitPerfectMode = when {
        mode == BitPerfectMode.DAP_EXCLUSIVE -> defaultBitPerfectMode()
        mode == BitPerfectMode.USB_ANDROID &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> BitPerfectMode.USB_DIRECT
        else -> mode
    }

    /** Unprocessed output to a DAC; see [BitPerfectMode]. */
    val bitPerfectMode = MutableStateFlow(defaultBitPerfectMode())

    /** Preferred driver for wired / DAP built-in headphone jacks. */
    val wiredHiResDriver = MutableStateFlow(WiredHiResDriver.AUTO)

    /** Remembers the user's chosen USB driver across Bit-Perfect Off/On toggles. */
    val usbBitPerfectDriver = MutableStateFlow(defaultBitPerfectMode())

    /**
     * Lets direct USB play to a DAC with no volume control BitChord can set:
     * full scale, with the DAC's own knob (if any) the only volume. Off by
     * default; enable explicitly only when the listener accepts the risk.
     */
    val usbSoftwareVolume = MutableStateFlow(false)
    val usbAllowFixedVolume = MutableStateFlow(false)

    /**
     * Lets the exclusive output convert a track its DAC can't take as it is, to
     * the DAC's highest format. Off, such a track goes to normal output and no
     * sample on the exclusive path is ever changed.
     */
    val convertForLimitedDac = MutableStateFlow(true)

    /**
     * YouTube's normalization gain, when available. Off by default to preserve
     * decoded PCM for listeners preferring bit-perfect playback. The user can
     * enable normalization explicitly; exclusive output bypasses DSP regardless.
     */
    val loudnessNormalization = MutableStateFlow(false)

    /** Skip loudness normalization while the active output is the phone's own speaker. */
    val loudnessOffOnSpeaker = MutableStateFlow(true)
    val replayGainMode = MutableStateFlow(ReplayGainMode.OFF)
    val replayGainPreampDb = MutableStateFlow(0f)
    val replayGainPreventClipping = MutableStateFlow(true)

    /**
     * Whether a source offering a Dolby Atmos rendition is allowed to serve it.
     *
     * On by default: where the device can decode it, Atmos is the premium
     * rendition the catalogue holds and the one most people are paying a
     * subscription for.
     *
     * Off is a real preference and not just a safety valve. Atmos is E-AC-3,
     * which is *lossy* — a track with an Atmos master is frequently also held
     * as a FLAC, and someone listening on wired headphones may well prefer the
     * bit-exact stereo copy to a spatial mix their output can't render. Turning
     * this off is how they say so; see
     * [ModuleSource.unplayable][com.argon.luvionxt.data.sources.ModuleSource],
     * which is where the refusal is applied.
     *
     * Independent of whether the device *can* decode it — that question is
     * [DeviceCodecs.playsDolbyAtmos][com.argon.luvionxt.data.sources.DeviceCodecs],
     * and the two are deliberately not folded together: this one is the
     * listener's answer, is persisted, and must survive being read on a phone
     * that cannot honour it (a restored backup, a swapped device) without
     * quietly rewriting itself.
     */
    /**
     * Request Dolby Atmos renditions when available: skips platform E-AC-3 decoder
     * gating, overrides Bit-Perfect USB mode so Atmos plays through Android's
     * mixer/spatializer, and asks add-ons for Atmos renditions.
     */
    val dolbyAtmos = MutableStateFlow(false)

    /** Resolve addons before playback; prepare only the current and next queued tracks. */
    val directSourceStream = MutableStateFlow(false)

    /** Opt-in seamless mid-track rendition handoff; disabled for existing installs. */
    val seamlessQualityUpgrade = MutableStateFlow(false)


    /**
     * Widens stereo output via [com.argon.luvionxt.playback.SpatialAudioProcessor],
     * a stereo widening + cross-feed effect running inside ExoPlayer's own
     * pipeline. Not true object-based spatial audio — YouTube only ever hands
     * us a stereo stream, so there's no Atmos-style source to render.
     */
    val spatialAudio = MutableStateFlow(false)

    /**
     * The app's own equaliser, master switch.
     *
     * Separate from the system equaliser row beside it, which is still there and
     * still opens the device's panel. The two stack rather than compete — this
     * one runs inside ExoPlayer before the sink, that one hangs off the audio
     * session after it — so someone who prefers their OEM's can leave this off
     * and lose nothing.
     */
    val equalizerEnabled = MutableStateFlow(false)

    /** Which tab is driving it. */
    val equalizerMode = MutableStateFlow(EqualizerMode.DYNAMIC)

    /** Tone pad, horizontal: warm at -5, bright at +5. */
    val equalizerToneX = MutableStateFlow(0)

    /** Tone pad, vertical: scooped at -5, mid-forward at +5. */
    val equalizerToneY = MutableStateFlow(0)

    /** Tone pad bandwidth: Broad when false, Focused when true. */
    val equalizerFocused = MutableStateFlow(false)

    /** Left/right trim, -1 hard left to +1 hard right. Applies to both tabs. */
    val equalizerBalance = MutableStateFlow(0f)

    /** The manual tab's twelve gains, in decibels, low to high. */
    val equalizerBands = MutableStateFlow(EqualizerPreset.FLAT.bands)

    /** Manual preamp trim, -12 dB to +12 dB. */
    val equalizerPreampDb = MutableStateFlow(0f)

    /** Whether automatic boost headroom compensation is added on top of [equalizerPreampDb]. */
    val equalizerAutoPreamp = MutableStateFlow(true)

    /** Whether the EQ peak limiter protects against clipping past 0 dBFS. */
    val equalizerLimiter = MutableStateFlow(true)

    /** User-saved custom equalizer presets (bands + preamp). */
    val equalizerCustomPresets = MutableStateFlow<List<com.argon.luvionxt.playback.CustomEqualizerPreset>>(emptyList())

    /**
     * Which preset the bands currently are, or [EqualizerPreset.CUSTOM].
     *
     * Derived from [equalizerBands] rather than independent of it — see
     * [setEqualizerBands] — so a slider dragged back to where a preset left it
     * makes the row say that preset's name again instead of "Custom" forever.
     */
    val equalizerPreset = MutableStateFlow(EqualizerPreset.FLAT)

    val playbackSpeed = MutableStateFlow(1.0f)
    val themeMode = MutableStateFlow(ThemeMode.DARK)
    val appFont = MutableStateFlow(AppFont.DEFAULT)

    /** Keep playing similar music once the queue runs out. */
    val autoplay = MutableStateFlow(true)

    /** Autoplay balance: Familiar (closer to known artists/tracks) vs Discovery (fresh relevant tracks). */
    val autoplayMode = MutableStateFlow(com.argon.luvionxt.data.model.AutoplayMode.FAMILIAR)

    /** Whether the queue is held in shuffled order (Mix button). */
    val shuffleEnabled = MutableStateFlow(false)

    /**
     * Whether the Play button on an album or playlist turns shuffle off so the
     * release plays in order. Off by default: shuffle stays as the listener left it.
     */
    val playResetsShuffle = MutableStateFlow(false)

    /**
     * When an album finishes (with Repeat Off), automatically queue the next album
     * (local library order or online artist discography) before falling back to Autoplay.
     */
    val continueNextAlbum = MutableStateFlow(false)

    /** Repeat mode for the player — Off, All, or One. */
    val repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)

    /** Put the playing track's codec, bitrate and sample rate on the player. */
    val showNerdStats = MutableStateFlow(false)

    /**
     * The "Best Part" button on the player's artwork, which skips to the part of
     * the song listeners replay most. On unless turned off.
     */
    val showBestPart = MutableStateFlow(false)

    /** Show the output / Listen Together pill under the player's transport. */
    val showListenTogetherButton = MutableStateFlow(false)

    /** Freezes the main player's mesh gradient instead of letting it drift/crossfade. */
    val reduceAnimation = MutableStateFlow(false)

    /** Keeps the display awake on Now Playing or across the entire app while foregrounded. */
    val keepScreenOn = MutableStateFlow(KeepScreenOnMode.OFF)

    /**
     * Whether the welcome pages (party name, then YouTube sign-in) have been
     * through. Absent rather than true for anyone updating from a build that
     * had no onboarding, so they get it once too — they have no party name yet.
     */
    val onboardingComplete = MutableStateFlow(false)

    /** Requests a sustained high-refresh UI. Off keeps Android's automatic policy. */
    val highPerformanceMode = MutableStateFlow(false)

    /** Preferred UI refresh rate while [highPerformanceMode] is enabled. */
    val performanceRefreshRate = MutableStateFlow(DEFAULT_PERFORMANCE_REFRESH_RATE)

    /** Stop playback when the app is swiped away from the recent apps screen. */
    val stopOnTaskRemoved = MutableStateFlow(true)

    /** Hides the volume slider on the main player, leaving the rest of the layout to reflow. */
    val hideVolumeBar = MutableStateFlow(false)
    val hideVinylVolumeBar = MutableStateFlow(false)
    val hidePosterVolumeBar = MutableStateFlow(false)
    val posterVisualizer = MutableStateFlow(false)
    val posterInteractiveLyrics = MutableStateFlow(true)
    val vinylLandscapeFullDisc = MutableStateFlow(false)
    /** Per-song lyrics timing offsets in milliseconds, keyed by song videoId. */
    val perSongLyricsOffsets = MutableStateFlow<Map<String, Int>>(emptyMap())

    /** Hides the device status bar (clock, battery, notifications) while the main player is open. */
    val hideStatusBarInPlayer = MutableStateFlow(false)

    /** Hides the "Playing from" / "Played by" caption at the top of the main player. */
    val hideSongStatus = MutableStateFlow(false)

    /** Hides the lyrics preview strip on the main and mini player screens. */
    val hideLyricsPreview = MutableStateFlow(false)

    /** Draws the BitChord mark at the top of a shared lyrics card. */
    val lyricsCardLogo = MutableStateFlow(true)

    val showQueueHistory = MutableStateFlow(false)

    /** Swiping a song row plays it next instead of adding it to the end of the queue. */
    val swipeToPlayNext = MutableStateFlow(false)

    /** Once a song has been suggested or played this session, AutoPlay won't offer it again. */
    val dontRepeatSuggestions = MutableStateFlow(false)

    /** Music videos play as their audio version — see [com.argon.luvionxt.playback.MusicOnlyPlayback]. */
    val preferMusicOnly = MutableStateFlow(false)

    /** Home's Recents shelf. */
    val hideRecents = MutableStateFlow(false)

    /** Music videos come off the Home feed, along with any shelf left with nothing else on it. */
    val hideHomeVideos = MutableStateFlow(false)

    /** Home's Top Picks for You shelf. */
    val hideTopPicks = MutableStateFlow(false)
    val homeSectionOverrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val homeShelfCatalog = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Home's Find Your Mood shelf. Explore's moods are a page the listener opened, so they stay. */
    val hideHomeMoods = MutableStateFlow(false)

    /** Music videos are square wherever they show — see [com.argon.luvionxt.ui.components.VideoThumbnails]. */
    val squareVideoThumbnails = MutableStateFlow(false)

    /** Analyzes audio waveform/envelope to align matching playback moment between versions. */
    val smartVersionAlignment = MutableStateFlow(true)

    /** Drops haze blur (status bar, mini player, bottom fade, lyrics focus) for a solid-fill look. */
    val reduceDynamicBlur = MutableStateFlow(false)

    /**
     * Draws the player's glyphs and text, and the dark menus' rows, in plain white
     * over what is behind them instead of blending the artwork's colour into them.
     */
    val disableBlendEffects = MutableStateFlow(false)

    /** Real backdrop-sampled glass (blur, lens refraction) on the floating nav bar, Android 12+ only. */
    val liquidGlass = MutableStateFlow(false)

    /**
     * Frosts the glass instead of refracting it, for phones the lens shader is too
     * much for: the bar's rim, shadow, tint and motion all stay. A Liquid Glass
     * option, honoured only while [liquidGlass] is on.
     */
    val glassPerformance = MutableStateFlow(false)

    /**
     * Blurs what scrolls under the status bar and the top controls, easing out
     * just below them, instead of fading it to the page colour. A Liquid Glass
     * option, honoured only while [liquidGlass] is on. Off by default: it costs
     * frames. Reduce dynamic blur overrides it.
     */
    val progressiveBlur = MutableStateFlow(false)

    /** Blurs unfocused lyric lines, keeping the active line sharp. */
    val lyricsBlur = MutableStateFlow(true)

    /** Positive values delay synced lyrics; negative values bring them forward. */
    val lyricsOffsetMs = MutableStateFlow(0)

    /**
     * Which language the lyrics translate button translates *into*.
     *
     * Blank — the default — means "whatever the app is set to", and is stored
     * as blank rather than resolved once: someone who has never touched this
     * has expressed no preference, and switching the app to Spanish should
     * carry their lyrics with it rather than leaving them on the English they
     * happened to be reading the day the setting was written.
     */
    val translationLanguage = MutableStateFlow("")

    /** Automatically romanizes non-Latin lyrics when loaded. Seeded on for fresh installs. */
    val autoRomanizeLyrics = MutableStateFlow(false)

    /**
     * Plays a looping video behind the cover art on the player when one is
     * published for the track — Spotify's Canvas, Apple's motion artwork.
     *
     * Costs a video stream on top of the audio one and reaches three
     * services that have nothing to do with playback, so it stays a switch —
     * but it is the better default, and most tracks resolve to no canvas at
     * all. See [CanvasRepository][com.argon.luvionxt.data.canvas.CanvasRepository].
     */
    val animatedCanvas = MutableStateFlow(true)

    /**
     * Whether [animatedCanvas] is allowed to actually stream on a metered
     * connection, as distinct from the switch that turns the feature off
     * altogether.
     *
     * Off by default. A canvas clip loops for as long as its track plays,
     * and every loop past the first re-fetches the same few seconds of video
     * — see [CanvasCache][com.argon.luvionxt.data.canvas.CanvasCache] for why
     * that costs network at all rather than being answered from a buffer —
     * so a few-second clip behind a four-minute track on cellular is not a
     * flat video cost, it is that cost repeated dozens of times per song.
     * That is the shape of the reported 8GB day: still art costs nothing
     * here and stays up regardless of this setting.
     */
    val canvasOverCellular = MutableStateFlow(false)

    val disableSpotifyCanvas = MutableStateFlow(false)

    /** Automatically collapses the lower controls after Spotify Canvas settles. */
    val spotifyCanvasAutoHide = MutableStateFlow(true)

    /** Tries Spotify before Apple Music and the other animated-art providers. */
    val prioritizeSpotifyCanvas = MutableStateFlow(false)
    val effectiveSpotifyCanvasAutoHide = MutableStateFlow(true)
    val effectivePrioritizeSpotifyCanvas = MutableStateFlow(false)

    private fun updateEffectiveSpotifyCanvasSettings() {
        effectiveSpotifyCanvasAutoHide.value = spotifyCanvasAutoHide.value && !disableSpotifyCanvas.value
        effectivePrioritizeSpotifyCanvas.value = prioritizeSpotifyCanvas.value && !disableSpotifyCanvas.value
    }

    /**
     * Secondary artist art: a user-hosted artist-signature API used only when
     * Apple Music has no title logo. Blank URL means unconfigured and the
     * lookup is skipped entirely — there is no hosted default.
     */
    val signatureApiEnabled = MutableStateFlow(false)
    val signatureApiUrl = MutableStateFlow("")

    /**
     * Blows the player's cover art out to a full-bleed banner running off the
     * top of the screen, rather than sitting it in a square card.
     *
     * The treatment motion artwork has always had, applied to still sleeves too.
     * Off restores the card: the sleeve keeps its corners, its shadow and its
     * shrink-while-paused, and only a clip goes full-bleed. Phones only either
     * way — see the hero notes in
     * [NowPlayingScreen][com.argon.luvionxt.ui.player.NowPlayingScreen].
     */
    val fullBleedArtwork = MutableStateFlow(true)

    /**
     * The album and playlist page's answer to [fullBleedArtwork]: the sleeve
     * runs edge to edge off the top of the screen and dissolves into the page
     * colour, instead of sitting framed in the middle. Everything under it —
     * the page colour, title, credit and buttons — stays as it is. Off by
     * default, the framed sleeve being the page's own look.
     */
    val fullBleedDetailArtwork = MutableStateFlow(false)
    /** Use Now Playing's spatial multi-color artwork mesh behind album and artist pages. */
    val detailMeshBackground = MutableStateFlow(true)

    /** Shows the track's total duration at the end of the player scrubber. */
    val showTotalDuration = MutableStateFlow(false)

    /**
     * What the main player stands on below the artwork.
     *
     * [PlayerTheme.DEFAULT] because that is the look people asked to have back,
     * and because the alternatives each give something up: see
     * [ArtworkMesh][com.argon.luvionxt.ui.player.ArtworkMesh] for what
     * [PlayerTheme.LEGACY]'s quantiser does to a cover that is nine-tenths black
     * with a red stripe (a red screen), and
     * [ArtworkMeshBackdrop][com.argon.luvionxt.ui.player.ArtworkMeshBackdrop] for
     * its cost (blobs that drift are a full-screen blur redrawn while they move,
     * where a mesh is drawn once per track and then composited).
     */
    val nowPlayingLayout = MutableStateFlow(NowPlayingLayout.DEFAULT)
    val lyricsStyle = MutableStateFlow(LyricsStyle.MOTION)
    val vinylAppearance = MutableStateFlow(VinylAppearance())
    private const val VINYL_COLOR_MODE = "vinyl_color_mode"
    private const val VINYL_FINISH = "vinyl_finish"
    private const val VINYL_CUSTOM_COLOR = "vinyl_custom_color"
    private const val VINYL_SECONDARY_COLOR = "vinyl_secondary_color"
    val playerTheme = MutableStateFlow(PlayerTheme.DEFAULT)

    /** Restores the expanded player to the surface the listener left open. */
    val lastPlayerScreen = MutableStateFlow(LastPlayerScreen.MAIN)

    /**
     * Time-synced lyrics on the player, lit up as they are sung.
     *
     * On by default — it is most of the point of the player screen — but it
     * reaches third-party lyric databases for every track played, so it stays
     * a switch, and [lyricsSources] narrows which of them get asked.
     */
    val syncedLyrics = MutableStateFlow(true)

    /** The databases [syncedLyrics] may ask. Empty is the same as off. */
    val lyricsSources = MutableStateFlow(LyricsSource.offered.toSet())

    /**
     * The order [lyricsSources] are asked in — see [LyricsRepository][com.argon.luvionxt.data.lyrics.LyricsRepository]:
     * every enabled source is asked at once, but a higher-priority one still
     * pending is never preempted by a lower one that happened to answer first.
     * Reordered from Settings, so this is a full permutation of
     * [LyricsSource.offered] rather than a subset — enabling and ordering are
     * independent choices.
     */
    val lyricsSourceOrder = MutableStateFlow<List<LyricsSource>>(LyricsSource.offered)

    /**
     * Disk budget for cached audio. [AudioCache][com.argon.luvionxt.playback.AudioCache] evicts past it.
     * [UNLIMITED_CACHE_LIMIT_BYTES] means no ceiling of the app's own.
     */
    val audioCacheLimitBytes = MutableStateFlow(DEFAULT_CACHE_LIMIT_BYTES)

    /**
     * Whether Library's "On device" shelf carries the Cached songs folder —
     * the YouTube and JioSaavn tracks the song cache is holding. Off by
     * default: the cache is an implementation detail most people never need
     * to look inside.
     */
    val showCacheFolder = MutableStateFlow(false)

    // ── Replay ──────────────────────────────────────────────────────────────

    /**
     * Whether Replay may work out a genre chart.
     *
     * Its own switch because it is the one part of Replay that isn't purely
     * local: everything else on that page is counted on this device and never
     * leaves it, while a genre has to be looked up by artist name — see
     * [ArtistFacts][com.argon.luvionxt.data.stats.ArtistFacts]. On by default,
     * since it sends a name and nothing else and the answer is what makes a
     * quarter of the page exist; off, the genre chart simply isn't drawn.
     */
    val replayGenres = MutableStateFlow(true)

    // ── Library ─────────────────────────────────────────────────────────────

    /** Hides short clips, recorder output and non-music formats from Local Music. */
    val filterNonMusicAudio = MutableStateFlow(true)

    val localMusicSort = MutableStateFlow(LocalMusicSort.TITLE_ASC)
    val downloadedMusicSort = MutableStateFlow(LocalMusicSort.TITLE_ASC)
    val localMusicViewType = MutableStateFlow(LibraryViewType.LIST)
    val downloadedMusicViewType = MutableStateFlow(LibraryViewType.LIST)
    /** Layout used by the Recents shelf on Play; compact tracks are the default. */
    val librarySort = MutableStateFlow(LibrarySort.DEFAULT)

    /**
     * Each album/playlist page's track-list order, keyed by browse id —
     * Spotify-style, every page keeps its own. A page never touched reads as
     * [SongSort.DEFAULT].
     */
    val detailSongSorts = MutableStateFlow<Map<String, SongSort>>(emptyMap())

    /** Empty means every MediaStore folder; otherwise this is a persisted SAF tree URI. */
    val localMusicFolderUri = MutableStateFlow("")

    val localMusicScanMode = MutableStateFlow(LocalMusicScanMode.NOT_CONFIGURED)
    val localMusicFolders = MutableStateFlow<List<LocalScanFolder>>(emptyList())
    val localMusicExcludedFolders = MutableStateFlow<List<LocalScanFolder>>(emptyList())
    val localLegacyScanMode = MutableStateFlow(LocalLegacyScanMode.AUTO)
    val libraryScrollStyle = MutableStateFlow(LibraryScrollStyle.ALPHABET)
    val localMusicLayout = MutableStateFlow(LocalMusicLayout.HUB)
    /** Top-level app mode: ONLINE_AND_LOCAL (default) or LOCAL_ONLY. */
    val appMode = MutableStateFlow(AppMode.ONLINE_AND_LOCAL)
    /** Skip folders containing a `.nomedia` marker during direct/SAF scans (true on fresh installs, preserved for upgrades). */
    val localMusicRespectNomedia = MutableStateFlow(false)
    /** `LocalFolderTab.name` entries hidden by the user in Local Music (never hides all categories). */
    val localHubHiddenCategories = MutableStateFlow<Set<String>>(emptySet())
    /** Minimum audio duration in seconds (0..60, step 5) when [filterNonMusicAudio] is enabled. */
    val localMusicMinDurationSec = MutableStateFlow(DEFAULT_LOCAL_MIN_DURATION_SEC)
    /** Local song URIs hidden via "Remove from library" (survives rescans, never deletes files). */
    val localMusicIgnoredUris = MutableStateFlow<Set<String>>(emptySet())
    /** App-only tag overrides keyed by song localUri (survives rescans, never modifies file). */
    val localMusicTagOverrides = MutableStateFlow<Map<String, LocalTagOverride>>(emptyMap())
    /** True once the optional All-files access prompt has been shown for tag edit / delete. */
    val localAllFilesPromptShown = MutableStateFlow(false)

    // ── WebDAV ────────────────────────────────────────────────────────────

    /**
     * Remote music library over WebDAV (e.g. Nextcloud's Music folder).
     *
     * The URL and username live in plain prefs like every other setting; the
     * password is mirrored out of [AuthStore] so it stays encrypted at rest
     * and out of backup exports — see [exportPrefs]. Empty URL means
     * unconfigured, and the library simply reads as empty.
     */
    val webdavUrl = MutableStateFlow("")
    val webdavUsername = MutableStateFlow("")
    val webdavPassword = MutableStateFlow("")

    // ── SMB ───────────────────────────────────────────────────────────────

    /**
     * Remote music library on an SMB file share (a NAS, a Windows box).
     *
     * Stored like the WebDAV settings: host, share, base folder and username
     * in plain prefs, the password mirrored out of [AuthStore] so it stays
     * encrypted at rest and out of backup exports. Empty host or share means
     * unconfigured, and the library simply reads as empty.
     */
    val smbHost = MutableStateFlow("")
    val smbShare = MutableStateFlow("")
    val smbBasePath = MutableStateFlow("")
    val smbUsername = MutableStateFlow("")
    val smbPassword = MutableStateFlow("")

    /**
     * Browse ids of the playlists pinned to the top of the Library tab, in the
     * order they were pinned.
     *
     * A [List] rather than a [Set]: pin order is part of what a pin means here —
     * the whole point is a small, hand-picked front row, and a set would leave
     * that order to hash iteration. Capped at [MAX_PINNED_PLAYLISTS] by
     * [togglePinnedPlaylist], the only way this is ever written.
     */
    val pinnedPlaylists = MutableStateFlow<List<String>>(emptyList())

    /** How many playlists [pinnedPlaylists] can hold at once. */
    const val MAX_PINNED_PLAYLISTS = 5

    // ── Scrobbling ──────────────────────────────────────────────────────

    /** One release gate shared by the settings UI and the playback service. */
    val scrobblingAvailable = true

    val listenBrainzEnabled = MutableStateFlow(false)
    val listenBrainzToken = MutableStateFlow("")
    val listenBrainzPrimaryArtistOnly = MutableStateFlow(false)
    val spotifySpdcToken = MutableStateFlow("")

    // ── Discord Rich Presence ───────────────────────────────────────────

    /**
     * The connected Discord account's token, mirrored out of [AuthStore] so
     * [PlaybackService][com.argon.luvionxt.playback.PlaybackService] can pick
     * up a login without polling for one. Empty means not connected.
     *
     * Only the mirror is here — the persisted copy is encrypted, because unlike
     * a scrobbler key this one is the account itself.
     */
    val discordToken = MutableStateFlow("")

    /**
     * Who the token belongs to, cached at login. Kept so the settings screen
     * can show the account without a round trip every time it opens, and can
     * still show it offline.
     */
    val discordUsername = MutableStateFlow("")
    val discordName = MutableStateFlow("")
    val discordAvatar = MutableStateFlow("")

    val discordRpcEnabled = MutableStateFlow(true)

    /** Put the track title on the bold profile line, in place of the artist. */
    val discordUseDetails = MutableStateFlow(false)

    /** Show measured Hi-Res, Lossless, or Dolby specs on the presence card. */
    val discordShowAudioQuality = MutableStateFlow(true)

    /** Online catalog used to look up album covers for local tracks on Discord. */
    val discordArtworkSource = MutableStateFlow("auto")

    /** Reveals the presence-shape controls: status, activity type/name, buttons. */
    val discordAdvancedMode = MutableStateFlow(false)

    val discordStatus = MutableStateFlow("online")
    val discordActivityType = MutableStateFlow("listening")

    /** Overrides the "Listening to ___" line; empty means the app's own name. */
    val discordActivityName = MutableStateFlow("")

    val discordButton1Text = MutableStateFlow("")
    val discordButton1Visible = MutableStateFlow(true)
    val discordButton2Text = MutableStateFlow("")
    val discordButton2Visible = MutableStateFlow(true)

    /** The notice about what connecting an account actually does has been read. */
    val discordInfoDismissed = MutableStateFlow(false)

    /** Published by PlaybackService so the UI can open the system equalizer. */
    val audioSessionId = MutableStateFlow(0)

    /**
     * True only while a Automix transition that is actually *mixing* is
     * audible — one that beat-matched, cued the incoming track into its
     * arrangement, or rode a filter.
     *
     * Deliberately not "a crossfade is running". The fallback case, where
     * neither track was analysed in time and the incoming one starts from 0:00
     * under a plain equal-power fade, is exactly what this must stay dark for:
     * the whole point is that seeing it means the analysis landed and did
     * something a plain crossfade could not.
     */
    val smartMixInProgress = MutableStateFlow(false)

    /**
     * The Automix blend in flight — its progress and the beat it runs on — or
     * null between blends. Published by the crossfade controller every fade
     * tick; read it in draw, not in composition.
     */
    val smartMixBlend = MutableStateFlow<MixBlend?>(null)

    /** The Automix blend in flight laid out for the mix popup, or null between blends. */
    val smartMixView = MutableStateFlow<MixTransitionView?>(null)

    /** How far through [smartMixView]'s blend playback is, 0..1. Read it in draw. */
    val smartMixProgress = MutableStateFlow(0f)

    /**
     * The *next* Automix transition laid out for the mix popup, as the plan
     * stands right now — for a popup opened by hand from the player's menu
     * between blends. Only published while [mixViewOpen], and null whenever
     * [smartMixView] has a blend to show instead.
     */
    val smartMixPreview = MutableStateFlow<MixTransitionView?>(null)

    /** The mix popup is up. Written by the player; tells the crossfade controller someone is looking. */
    val mixViewOpen = MutableStateFlow(false)

    /**
     * True while a version switch is fetching and analysing the other cut
     * before playback actually moves. Drains into the loading bar drawn along
     * the scrubber itself — `ThinSlider.loading` — so the wait reads as work
     * in progress rather than as a player frozen on a version that is about to
     * change, and lights the toggle button's spinner through the half of the
     * switch that has nothing else showing.
     */
    val versionAlignmentInProgress = MutableStateFlow(false)


    /**
     * How much of the *upcoming* transition has been analysed, for stats for
     * nerds. Published by the crossfade controller, which is the only thing
     * that knows which two tracks the next transition is between.
     */
    val smartAnalysis = MutableStateFlow(SmartAnalysis())

    /**
     * Automix's detailed line for stats for nerds: each song's analysis while
     * it waits, then the planned mix (a loop mix's loops and tempo ramp, a
     * blend's length and stretch, or why the pair isn't beatmatched). Published
     * by the crossfade controller; null while Automix is off.
     */
    val automixDetail = MutableStateFlow<String?>(null)

    /**
     * Where on the *playing* track the next transition is planned to happen, as
     * fractions of its duration, or null when there is nothing worth drawing.
     *
     * Only published once both tracks are measured. Before that the planner is
     * still working from a fallback window that moves as evidence arrives, and
     * a marker that slides around the bar would be worse than no marker.
     */
    val smartTransitionWindow = MutableStateFlow<TransitionWindow?>(null)

    /**
     * A temporary cap on [effectiveAudioQuality], for as long as something other
     * than this phone's own speaker is playing — the BitChord watch app, whose
     * audio goes over a Bluetooth link that cannot keep up with lossless. Never
     * persisted, never shown: the listener's own settings are untouched, and
     * apply again the moment the phone takes the music back.
     */
    val streamCeilingOverride = MutableStateFlow<AudioQuality?>(null)

    /** The ceiling that applies to a stream started right now. */
    val effectiveAudioQuality: AudioQuality
        get() = ceilingFor(
            wifi = audioQualityWifi.value,
            cellular = audioQualityCellular.value,
            metered = meteredConnection.value,
            override = streamCeilingOverride.value,
        )

    /**
     * [effectiveAudioQuality] from values a caller already holds — a screen
     * that collected the four flows so it recomposes when any of them moves.
     */
    fun ceilingFor(
        wifi: AudioQuality,
        cellular: AudioQuality,
        metered: Boolean?,
        override: AudioQuality?,
    ): AudioQuality {
        val chosen = if (metered == true) cellular else wifi
        val cap = override ?: return chosen
        return if (chosen.ordinal > cap.ordinal) cap else chosen
    }

    /**
     * Whether a download may start on the connection in hand.
     *
     * A null [meteredConnection] means there is no active network, and that is
     * deliberately allowed through: a download with nothing to download over
     * fails on the network and says so, which is true, where refusing it here
     * would blame a Wi-Fi setting for an outage.
     */
    val downloadsAllowedNow: Boolean
        get() = !wifiOnlyDownloads.value || meteredConnection.value != true

    /**
     * [authStore] is the application's own, passed in rather than opened again:
     * each open of the encrypted store is a keystore round trip, and a second
     * one here was a measurable slice of cold start.
     */
    fun init(context: Context, authStore: AuthStore) {
        prefs = context.getSharedPreferences("bitchord_settings", Context.MODE_PRIVATE)
        this.authStore = authStore
        if (prefs.all.isEmpty()) {
            val isCarMode = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
                android.content.res.Configuration.UI_MODE_TYPE_CAR
            val isLowRam = context.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
            val editor = prefs.edit()
                .putBoolean(KEY_NERD_STATS, true)
                .putBoolean(KEY_AUTO_ROMANIZE_LYRICS, true)
                .putString(KEY_LOCAL_MUSIC_SCAN_MODE, LocalMusicScanMode.NOT_CONFIGURED.name)
                .putInt(KEY_LOCAL_MUSIC_MIN_DURATION_SEC, DEFAULT_LOCAL_MIN_DURATION_SEC)
                .putBoolean(KEY_LOCAL_MUSIC_RESPECT_NOMEDIA, true)
            if (isCarMode || isLowRam) {
                editor.putBoolean(KEY_REDUCE_BLUR, true)
            }
            editor.apply()
        } else if (!prefs.contains(KEY_LOCAL_MUSIC_SCAN_MODE)) {
            migrateLegacyLocalMusicConfig(context)
        }
        moveSecretsOutOfSettings()
        com.argon.luvionxt.data.spotify.LocalPlaylistStore.init(context)
        com.argon.luvionxt.data.OfflinePlaylists.init(
            context,
            likedTitle = context.getString(com.argon.luvionxt.R.string.auto_liked),
        )
        readAll()
        watchConnection(context)
    }

    /**
     * Re-reads every setting off disk.
     *
     * The one caller is an import ([Backup][com.argon.luvionxt.data.stats.Backup]),
     * which writes the whole preference file underneath these flows. Nothing
     * else in the app changes a preference without going through the setter
     * beside it, so nothing else has a reason to ask.
     *
     * Deliberately not re-registering the network callback: that watches the
     * device, not the preferences, and a second one would have both firing.
     */
    fun reload() {
        if (!this::prefs.isInitialized) return
        readAll()
    }

    /**
     * Credentials ([SECRETS]) live in [authStore]'s encrypted file, not this
     * one: this file is in Android's Auto Backup, so a scrobbler session key or
     * the Spotify cookie kept here was copied to the cloud in plain text and
     * came back on any phone restored from it.
     *
     * Older versions kept them here, so they are moved once — and also after an
     * Auto Backup restore from such a version, which writes them back. A value
     * already in the encrypted store wins: it is the one written since.
     */
    private fun moveSecretsOutOfSettings() {
        val stale = SECRETS.filter { prefs.contains(it) }
        if (stale.isEmpty()) return
        stale.forEach { key ->
            val value = prefs.getString(key, null)
            if (!value.isNullOrEmpty() && !authStore.hasSettingSecret(key)) {
                authStore.setSettingSecret(key, value)
            }
        }
        prefs.edit().apply { stale.forEach { remove(it) } }.apply()
    }

    private fun secret(key: String): String = authStore.settingSecret(key).orEmpty()

    private fun putSecret(key: String, value: String) = authStore.setSettingSecret(key, value)

    private fun readAll() {
        migrateSingleQuality()
        audioQualityWifi.value = readQuality(KEY_QUALITY_WIFI)
        audioQualityCellular.value = readQuality(KEY_QUALITY_CELLULAR)
        upgradeLengthSlackSeconds.value = prefs.getInt(
            KEY_UPGRADE_LENGTH_SLACK_SECONDS,
            DEFAULT_UPGRADE_LENGTH_SLACK_SECONDS,
        ).coerceIn(MIN_UPGRADE_LENGTH_SLACK_SECONDS, MAX_UPGRADE_LENGTH_SLACK_SECONDS)
        migrateDownloadQuality()
        downloadQuality.value = readDownloadQuality()
        wifiOnlyDownloads.value = prefs.getBoolean(KEY_WIFI_ONLY_DOWNLOADS, true)
        val folderUri = prefs.getString(KEY_DOWNLOAD_FOLDER_URI, null)?.takeIf { it.isNotBlank() }
        downloadFolderUri.value = folderUri
        val resolvedMode = resolveDownloadSaveMode(
            storedMode = prefs.getString(KEY_DOWNLOAD_SAVE_MODE, null),
            hasLegacyExportKey = prefs.contains(KEY_EXPORT_DOWNLOADS),
            legacyExportValue = prefs.getBoolean(KEY_EXPORT_DOWNLOADS, false),
            folderUri = folderUri,
        )
        downloadSaveMode.value = resolvedMode
        exportDownloads.value = resolvedMode != DownloadSaveMode.PRIVATE
        downloadTemplate.value = DownloadPathTemplate.effective(
            prefs.getString(KEY_DOWNLOAD_TEMPLATE, null),
            isPlaylist = false,
        )
        downloadPlaylistTemplate.value = DownloadPathTemplate.effective(
            prefs.getString(KEY_DOWNLOAD_PLAYLIST_TEMPLATE, null),
            isPlaylist = true,
        )
        syncDownloadedPlaylists.value = prefs.getBoolean(KEY_SYNC_DOWNLOADED_PLAYLISTS, false)
        downloadLikedSongs.value = prefs.getBoolean(KEY_DOWNLOAD_LIKED_SONGS, false)
        crossfadeSeconds.value = prefs.getInt(KEY_CROSSFADE, 0)
        playbackFadeMs.value = sanitizePlaybackFadeMs(prefs.getInt(KEY_PLAYBACK_FADE_MS, 0))
        smartFadeEnabled.value = prefs.getBoolean(KEY_SMART_FADE, false)
        _autoMixArtwork.value = AutoMixArtworkPreferences(
            artTransition = prefs.getBoolean(KEY_AUTOMIX_ART_TRANSITION, false),
            miniPlayerTransition = prefs.getBoolean(KEY_AUTOMIX_MINI_ART_TRANSITION, false),
        )
        sleepTimerFadeOut.value = prefs.getBoolean(KEY_SLEEP_TIMER_FADE_OUT, true)
        automixPerformanceMode.value = runCatching {
            AutomixPerformanceMode.valueOf(
                prefs.getString(KEY_AUTOMIX_PERFORMANCE_MODE, null) ?: AutomixPerformanceMode.BALANCED.name,
            )
        }.getOrDefault(AutomixPerformanceMode.BALANCED)
        skipSilence.value = prefs.getBoolean(KEY_SKIP_SILENCE, false)
        outputPcmMode.value = runCatching {
            OutputPcmMode.valueOf(
                prefs.getString(KEY_OUTPUT_PCM_MODE, OutputPcmMode.AUTO.name)
                    ?: OutputPcmMode.AUTO.name,
            )
        }.getOrDefault(OutputPcmMode.AUTO)
        bitPerfectMode.value = compatibleBitPerfectMode(runCatching {
            BitPerfectMode.valueOf(prefs.getString(KEY_BIT_PERFECT_MODE, null) ?: defaultBitPerfectMode().name)
        }.getOrDefault(defaultBitPerfectMode()))
        usbBitPerfectDriver.value = bitPerfectMode.value.takeIf { it != BitPerfectMode.OFF }
            ?: compatibleBitPerfectMode(runCatching {
                BitPerfectMode.valueOf(prefs.getString(KEY_LAST_USB_DRIVER, null) ?: defaultBitPerfectMode().name)
            }.getOrDefault(defaultBitPerfectMode()))
        wiredHiResDriver.value = runCatching {
            WiredHiResDriver.valueOf(prefs.getString(KEY_WIRED_HIRES_DRIVER, null) ?: WiredHiResDriver.AUTO.name)
        }.getOrDefault(WiredHiResDriver.AUTO)
        usbSoftwareVolume.value = prefs.getBoolean("usb_software_volume", false)
        usbAllowFixedVolume.value = prefs.getBoolean(KEY_USB_ALLOW_FIXED_VOLUME, false)
        convertForLimitedDac.value = prefs.getBoolean(KEY_CONVERT_FOR_LIMITED_DAC, true)
        loudnessNormalization.value = prefs.getBoolean(KEY_LOUDNESS_NORMALIZATION, false)
        loudnessOffOnSpeaker.value = prefs.getBoolean(KEY_LOUDNESS_OFF_ON_SPEAKER, true)
        replayGainMode.value = prefs.getString(KEY_REPLAYGAIN_MODE, null)
            ?.let { raw -> ReplayGainMode.entries.firstOrNull { it.name == raw } }
            ?: ReplayGainMode.OFF
        replayGainPreampDb.value = prefs.getFloat(KEY_REPLAYGAIN_PREAMP_DB, 0f).coerceIn(-6f, 6f)
        replayGainPreventClipping.value = prefs.getBoolean(KEY_REPLAYGAIN_PREVENT_CLIPPING, true)
        if (!prefs.getBoolean(KEY_ATMOS_FOLDED_MIGRATED, false)) {
            val legacyForcedAtmos = prefs.getBoolean(KEY_FORCE_DOLBY_ATMOS, false)
            dolbyAtmos.value = when {
                legacyForcedAtmos -> true
                bitPerfectMode.value != BitPerfectMode.OFF -> false
                else -> prefs.getBoolean(KEY_DOLBY_ATMOS, false)
            }
            prefs.edit()
                .putBoolean(KEY_DOLBY_ATMOS, dolbyAtmos.value)
                .putBoolean(KEY_ATMOS_FOLDED_MIGRATED, true)
                .remove(KEY_FORCE_DOLBY_ATMOS)
                .apply()
        } else {
            dolbyAtmos.value = prefs.getBoolean(KEY_DOLBY_ATMOS, false)
        }
        directSourceStream.value = prefs.getBoolean(KEY_DIRECT_SOURCE_STREAM, false)
        val savedSeamlessUpgrade = prefs.getBoolean(KEY_SEAMLESS_QUALITY_UPGRADE, false)
        seamlessQualityUpgrade.value = savedSeamlessUpgrade && !directSourceStream.value
        if (savedSeamlessUpgrade && directSourceStream.value) {
            prefs.edit().putBoolean(KEY_SEAMLESS_QUALITY_UPGRADE, false).apply()
        }
        spatialAudio.value = prefs.getBoolean(KEY_SPATIAL_AUDIO, false)
        equalizerEnabled.value = prefs.getBoolean(KEY_EQ_ENABLED, false)
        equalizerMode.value = runCatching {
            EqualizerMode.valueOf(prefs.getString(KEY_EQ_MODE, null) ?: EqualizerMode.DYNAMIC.name)
        }.getOrDefault(EqualizerMode.DYNAMIC)
        equalizerToneX.value = prefs.getInt(KEY_EQ_TONE_X, 0).coerceIn(-EqLayout.TONE_STEPS, EqLayout.TONE_STEPS)
        equalizerToneY.value = prefs.getInt(KEY_EQ_TONE_Y, 0).coerceIn(-EqLayout.TONE_STEPS, EqLayout.TONE_STEPS)
        equalizerFocused.value = prefs.getBoolean(KEY_EQ_FOCUSED, false)
        equalizerBalance.value = prefs.getFloat(KEY_EQ_BALANCE, 0f).coerceIn(-1f, 1f)
        equalizerBands.value = readEqualizerBands()
        equalizerPreampDb.value = prefs.getFloat(KEY_EQ_PREAMP_DB, 0f)
            .coerceIn(-EqLayout.PREAMP_RANGE_DB, EqLayout.PREAMP_RANGE_DB)
        equalizerAutoPreamp.value = prefs.getBoolean(KEY_EQ_AUTO_PREAMP, true)
        equalizerLimiter.value = prefs.getBoolean(KEY_EQ_LIMITER, true)
        equalizerCustomPresets.value = readCustomEqualizerPresets()
        equalizerPreset.value = EqualizerPreset.matching(equalizerBands.value)
        playbackSpeed.value = prefs.getFloat(KEY_SPEED, 1.0f)
        themeMode.value = runCatching {
            ThemeMode.valueOf(prefs.getString(KEY_THEME, null) ?: "DARK")
        }.getOrDefault(ThemeMode.DARK)
        appFont.value = runCatching {
            AppFont.valueOf(prefs.getString(KEY_APP_FONT, null) ?: AppFont.DEFAULT.name)
        }.getOrDefault(AppFont.DEFAULT)
        autoplay.value = prefs.getBoolean(KEY_AUTOPLAY, true)
        autoplayMode.value = runCatching {
            com.argon.luvionxt.data.model.AutoplayMode.valueOf(
                prefs.getString("autoplay_mode", null) ?: com.argon.luvionxt.data.model.AutoplayMode.FAMILIAR.name,
            )
        }.getOrDefault(com.argon.luvionxt.data.model.AutoplayMode.FAMILIAR)
        shuffleEnabled.value = prefs.getBoolean(KEY_SHUFFLE_ENABLED, false)
        playResetsShuffle.value = prefs.getBoolean(KEY_PLAY_RESETS_SHUFFLE, false)
        continueNextAlbum.value = prefs.getBoolean(KEY_CONTINUE_NEXT_ALBUM, false)
        repeatMode.value = prefs.getInt(KEY_REPEAT_MODE, Player.REPEAT_MODE_OFF)
        showNerdStats.value = prefs.getBoolean(KEY_NERD_STATS, false)
        showBestPart.value = prefs.getBoolean(KEY_BEST_PART, false)
        showListenTogetherButton.value = prefs.getBoolean(KEY_LISTEN_TOGETHER_BUTTON, false)
        reduceAnimation.value = prefs.getBoolean(KEY_REDUCE_ANIMATION, false)
        keepScreenOn.value = runCatching {
            KeepScreenOnMode.valueOf(prefs.getString(KEY_KEEP_SCREEN_ON, null) ?: KeepScreenOnMode.OFF.name)
        }.getOrDefault(KeepScreenOnMode.OFF)
        onboardingComplete.value = prefs.getBoolean(KEY_ONBOARDING_COMPLETE, false)
        highPerformanceMode.value = prefs.getBoolean(KEY_HIGH_PERFORMANCE_MODE, false)
        performanceRefreshRate.value = normalizePerformanceRefreshRate(
            prefs.getInt(KEY_PERFORMANCE_REFRESH_RATE, DEFAULT_PERFORMANCE_REFRESH_RATE),
        )
        stopOnTaskRemoved.value = prefs.getBoolean(KEY_STOP_ON_TASK_REMOVED, true)
        hideVolumeBar.value = prefs.getBoolean(KEY_HIDE_VOLUME_BAR, false)
        hideVinylVolumeBar.value = prefs.getBoolean(KEY_HIDE_VINYL_VOLUME_BAR, false)
        hidePosterVolumeBar.value = prefs.getBoolean(KEY_HIDE_POSTER_VOLUME_BAR, false)
        posterVisualizer.value = prefs.getBoolean(KEY_POSTER_VISUALIZER, false)
        posterInteractiveLyrics.value = prefs.getBoolean(KEY_POSTER_INTERACTIVE_LYRICS, true)
        vinylLandscapeFullDisc.value = prefs.getBoolean(KEY_VINYL_LANDSCAPE_FULL_DISC, false)
        perSongLyricsOffsets.value = parsePerSongOffsets(prefs.getString(KEY_PER_SONG_LYRICS_OFFSETS, null))
        hideStatusBarInPlayer.value = prefs.getBoolean(KEY_HIDE_STATUS_BAR_IN_PLAYER, false)
        hideSongStatus.value = prefs.getBoolean(KEY_HIDE_SONG_STATUS, false)
        hideLyricsPreview.value = prefs.getBoolean(KEY_HIDE_LYRICS_PREVIEW, false)
        lyricsCardLogo.value = prefs.getBoolean(KEY_LYRICS_CARD_LOGO, true)
        showQueueHistory.value = prefs.getBoolean(KEY_SHOW_QUEUE_HISTORY, false)
        swipeToPlayNext.value = prefs.getBoolean(KEY_SWIPE_TO_PLAY_NEXT, false)
        dontRepeatSuggestions.value = prefs.getBoolean(KEY_DONT_REPEAT_SUGGESTIONS, false)
        preferMusicOnly.value = prefs.getBoolean(KEY_PREFER_MUSIC_ONLY, false)
        hideRecents.value = prefs.getBoolean(KEY_HIDE_RECENTS, false)
        hideHomeVideos.value = prefs.getBoolean(KEY_HIDE_HOME_VIDEOS, false)
        hideTopPicks.value = prefs.getBoolean(KEY_HIDE_TOP_PICKS, false)
        hideHomeMoods.value = prefs.getBoolean(KEY_HIDE_HOME_MOODS, false)
        homeSectionOverrides.value = mapOf(
            "carousel" to !hideTopPicks.value,
            "recents" to !hideRecents.value,
            "moods" to !hideHomeMoods.value,
        ) + prefs.getStringSet("home_section_overrides", emptySet()).orEmpty()
            .associate { it.drop(1) to it.startsWith("+") }
        homeShelfCatalog.value = runCatching {
            val catalogKey = "home_shelf_category_catalog"
            val legacy = !prefs.contains(catalogKey)
            val json = org.json.JSONObject(
                prefs.getString(if (legacy) "home_shelf_catalog" else catalogKey, "{}").orEmpty(),
            )
            val labels = json.keys().asSequence().associateWith { json.getString(it) }
            if (legacy) labels.filter { (key, title) ->
                com.argon.luvionxt.data.model.HomeSections.retainLegacyLabel(key, title)
            } else labels
        }.getOrDefault(emptyMap())
        val retiredHomeKeys = homeShelfCatalog.value.filterValues(com.argon.luvionxt.data.model.HomeSections::removed).keys
        if (retiredHomeKeys.isNotEmpty()) {
            homeShelfCatalog.value = homeShelfCatalog.value - retiredHomeKeys
            homeSectionOverrides.value = homeSectionOverrides.value - retiredHomeKeys
            prefs.edit()
                .putString("home_shelf_category_catalog", org.json.JSONObject(homeShelfCatalog.value).toString())
                .putStringSet("home_section_overrides", homeSectionOverrides.value.mapTo(mutableSetOf()) {
                    (if (it.value) "+" else "-") + it.key
                }).apply()
        }
        squareVideoThumbnails.value = prefs.getBoolean(KEY_SQUARE_VIDEO_THUMBNAILS, false)
        VideoThumbnails.square = squareVideoThumbnails.value
        smartVersionAlignment.value = prefs.getBoolean(KEY_SMART_VERSION_ALIGNMENT, true)
        reduceDynamicBlur.value = prefs.getBoolean(KEY_REDUCE_BLUR, false)
        disableBlendEffects.value = prefs.getBoolean(KEY_DISABLE_BLEND_EFFECTS, false)
        liquidGlass.value = prefs.getBoolean(KEY_LIQUID_GLASS, false)
        glassPerformance.value = prefs.getBoolean(KEY_GLASS_PERFORMANCE, false)
        progressiveBlur.value = prefs.getBoolean(KEY_PROGRESSIVE_BLUR, false)
        lyricsBlur.value = prefs.getBoolean(KEY_LYRICS_BLUR, true)
        lyricsOffsetMs.value = prefs.getInt(KEY_LYRICS_OFFSET_MS, 0)
            .coerceIn(MIN_LYRICS_OFFSET_MS, MAX_LYRICS_OFFSET_MS)
        translationLanguage.value = prefs.getString(KEY_TRANSLATION_LANGUAGE, "").orEmpty()
        autoRomanizeLyrics.value = prefs.getBoolean(KEY_AUTO_ROMANIZE_LYRICS, false)
        if (highPerformanceMode.value) {
            reduceAnimation.value = false
            reduceDynamicBlur.value = false
        }
        animatedCanvas.value = prefs.getBoolean(KEY_ANIMATED_CANVAS, true)
        canvasOverCellular.value = prefs.getBoolean(KEY_CANVAS_OVER_CELLULAR, false)
        disableSpotifyCanvas.value = prefs.getBoolean(KEY_DISABLE_SPOTIFY_CANVAS, false)
        spotifyCanvasAutoHide.value = prefs.getBoolean(KEY_SPOTIFY_CANVAS_AUTO_HIDE, true)
        prioritizeSpotifyCanvas.value = prefs.getBoolean(KEY_PRIORITIZE_SPOTIFY_CANVAS, false)
        updateEffectiveSpotifyCanvasSettings()
        signatureApiEnabled.value = prefs.getBoolean(KEY_SIGNATURE_API_ENABLED, false)
        signatureApiUrl.value = normalizeSignatureApiUrl(prefs.getString(KEY_SIGNATURE_API_URL, "").orEmpty())
        fullBleedArtwork.value = prefs.getBoolean(KEY_FULL_BLEED_ARTWORK, true)
        fullBleedDetailArtwork.value = prefs.getBoolean(KEY_FULL_BLEED_DETAIL_ARTWORK, false)
        detailMeshBackground.value = prefs.getBoolean(KEY_DETAIL_MESH_BACKGROUND, true)
        showTotalDuration.value = prefs.getBoolean(KEY_SHOW_TOTAL_DURATION, false)
        // The old legacy mesh switch answers until a theme has been picked.
        val savedLayout = prefs.getString(KEY_NOW_PLAYING_LAYOUT, null)
        nowPlayingLayout.value = NowPlayingLayout.entries.firstOrNull { it.name == savedLayout }
            ?: NowPlayingLayout.DEFAULT
        val defaultVinyl = VinylAppearance()
        val vinylColor = prefs.getString(VINYL_COLOR_MODE, null)
        val vinylFinish = prefs.getString(VINYL_FINISH, null)
        vinylAppearance.value = VinylAppearance(
            colorMode = VinylColorMode.entries.firstOrNull { it.name == vinylColor } ?: defaultVinyl.colorMode,
            finish = VinylFinish.entries.firstOrNull { it.name == vinylFinish } ?: defaultVinyl.finish,
            customColor = prefs.getInt(VINYL_CUSTOM_COLOR, defaultVinyl.customColor),
            secondaryColor = if (prefs.contains(VINYL_SECONDARY_COLOR)) prefs.getInt(VINYL_SECONDARY_COLOR, 0) else null,
        )
        val savedLyricsStyle = prefs.getString(KEY_LYRICS_STYLE, null)
        lyricsStyle.value = LyricsStyle.entries.firstOrNull { it.name == savedLyricsStyle && it != LyricsStyle.DEFAULT }
            ?: LyricsStyle.MOTION
        playerTheme.value = runCatching {
            PlayerTheme.valueOf(prefs.getString(KEY_PLAYER_THEME, null).orEmpty())
        }.getOrElse {
            if (prefs.getBoolean(KEY_LEGACY_MESH_GRADIENT, false)) PlayerTheme.LEGACY else PlayerTheme.DEFAULT
        }
        lastPlayerScreen.value = runCatching {
            LastPlayerScreen.valueOf(
                prefs.getString(KEY_LAST_PLAYER_SCREEN, null) ?: LastPlayerScreen.MAIN.name,
            )
        }.getOrDefault(LastPlayerScreen.MAIN)
        syncedLyrics.value = prefs.getBoolean(KEY_SYNCED_LYRICS, true)
        lyricsSources.value = readLyricsSources()
        lyricsSourceOrder.value = readLyricsSourceOrder()
        // PaxSenix was removed upstream (1.10.1): drop any credential an older build saved.
        if (prefs.contains(KEY_PAXSENIX_API_KEY) || secret(KEY_PAXSENIX_API_KEY).isNotBlank()) {
            prefs.edit().remove(KEY_PAXSENIX_API_KEY).apply()
            putSecret(KEY_PAXSENIX_API_KEY, "")
        }
        audioCacheLimitBytes.value = clampCacheLimit(prefs.getLong(KEY_CACHE_LIMIT, DEFAULT_CACHE_LIMIT_BYTES))
        showCacheFolder.value = prefs.getBoolean(KEY_SHOW_CACHE_FOLDER, false)
        listenBrainzEnabled.value = prefs.getBoolean(KEY_LISTENBRAINZ_ENABLED, false)
        listenBrainzToken.value = secret(KEY_LISTENBRAINZ_TOKEN)
        listenBrainzPrimaryArtistOnly.value = prefs.getBoolean(KEY_LISTENBRAINZ_PRIMARY_ARTIST_ONLY, false)
        spotifySpdcToken.value = secret(KEY_SPOTIFY_SPDC_TOKEN)
        replayGenres.value = prefs.getBoolean(KEY_REPLAY_GENRES, true)
        filterNonMusicAudio.value = prefs.getBoolean(KEY_FILTER_NON_MUSIC_AUDIO, true)
        localMusicSort.value = readLocalMusicSort(KEY_LOCAL_MUSIC_SORT)
        downloadedMusicSort.value = readLocalMusicSort(KEY_DOWNLOADED_MUSIC_SORT)
        localMusicViewType.value = readLibraryViewType(KEY_LOCAL_MUSIC_VIEW_TYPE)
        downloadedMusicViewType.value = readLibraryViewType(KEY_DOWNLOADED_MUSIC_VIEW_TYPE)
        librarySort.value = prefs.getString(KEY_LIBRARY_SORT, null)
            ?.let { saved -> LibrarySort.entries.firstOrNull { it.name == saved } }
            ?: LibrarySort.DEFAULT
        detailSongSorts.value = readDetailSongSorts()
        localMusicFolderUri.value = prefs.getString(KEY_LOCAL_MUSIC_FOLDER_URI, "").orEmpty()
        localMusicScanMode.value = prefs.getString(KEY_LOCAL_MUSIC_SCAN_MODE, null)
            ?.let { saved -> LocalMusicScanMode.entries.firstOrNull { it.name == saved } }
            ?: LocalMusicScanMode.NOT_CONFIGURED
        localMusicFolders.value = readScanFolders(KEY_LOCAL_MUSIC_FOLDERS)
        localMusicExcludedFolders.value = readScanFolders(KEY_LOCAL_MUSIC_EXCLUDED_FOLDERS)
        localLegacyScanMode.value = prefs.getString(KEY_LOCAL_LEGACY_SCAN_MODE, null)
            ?.let { saved -> LocalLegacyScanMode.entries.firstOrNull { it.name == saved } }
            ?: LocalLegacyScanMode.AUTO
        libraryScrollStyle.value = prefs.getString(KEY_LIBRARY_SCROLL_STYLE, null)
            ?.let { saved -> LibraryScrollStyle.entries.firstOrNull { it.name == saved } }
            ?: LibraryScrollStyle.ALPHABET
        localMusicLayout.value = prefs.getString(KEY_LOCAL_MUSIC_LAYOUT, null)
            ?.let { saved -> LocalMusicLayout.entries.firstOrNull { it.name == saved } }
            ?: LocalMusicLayout.HUB
        appMode.value = prefs.getString(KEY_APP_MODE, null)
            ?.let { saved -> AppMode.entries.firstOrNull { it.name == saved } }
            ?: AppMode.ONLINE_AND_LOCAL
        localMusicRespectNomedia.value = prefs.getBoolean(KEY_LOCAL_MUSIC_RESPECT_NOMEDIA, false)
        localHubHiddenCategories.value = prefs.getStringSet(KEY_LOCAL_HUB_HIDDEN_CATEGORIES, emptySet())
            ?.filter { it.isNotBlank() }?.toSet().orEmpty()
        localMusicMinDurationSec.value = normalizeLocalMinDurationSec(
            prefs.getInt(KEY_LOCAL_MUSIC_MIN_DURATION_SEC, DEFAULT_LOCAL_MIN_DURATION_SEC),
        )
        localMusicIgnoredUris.value = prefs.getStringSet(KEY_LOCAL_MUSIC_IGNORED_URIS, emptySet())
            ?.filter { it.isNotBlank() }?.toSet().orEmpty()
        localMusicTagOverrides.value = readTagOverrides()
        localAllFilesPromptShown.value = prefs.getBoolean(KEY_LOCAL_ALL_FILES_PROMPT_SHOWN, false)
        webdavUrl.value = prefs.getString(KEY_WEBDAV_URL, "").orEmpty()
        webdavUsername.value = prefs.getString(KEY_WEBDAV_USERNAME, "").orEmpty()
        webdavPassword.value = authStore.webdavPassword.orEmpty()
        smbHost.value = prefs.getString(KEY_SMB_HOST, "").orEmpty()
        smbShare.value = prefs.getString(KEY_SMB_SHARE, "").orEmpty()
        smbBasePath.value = prefs.getString(KEY_SMB_BASE_PATH, "").orEmpty()
        smbUsername.value = prefs.getString(KEY_SMB_USERNAME, "").orEmpty()
        smbPassword.value = authStore.smbPassword.orEmpty()
        com.argon.luvionxt.data.smb.SmbAuth.update(
            smbHost.value,
            smbShare.value,
            smbBasePath.value,
            smbUsername.value,
            smbPassword.value,
        )
        com.argon.luvionxt.data.webdav.WebDavAuth.update(
            webdavUrl.value,
            webdavUsername.value,
            webdavPassword.value,
        )
        pinnedPlaylists.value = readPinnedPlaylists()
        discordToken.value = authStore.discordToken.orEmpty()
        discordUsername.value = prefs.getString(KEY_DISCORD_USERNAME, "").orEmpty()
        discordName.value = prefs.getString(KEY_DISCORD_NAME, "").orEmpty()
        discordAvatar.value = prefs.getString(KEY_DISCORD_AVATAR, "").orEmpty()
        discordRpcEnabled.value = prefs.getBoolean(KEY_DISCORD_RPC_ENABLED, true)
        discordUseDetails.value = prefs.getBoolean(KEY_DISCORD_USE_DETAILS, false)
        discordShowAudioQuality.value = prefs.getBoolean(KEY_DISCORD_SHOW_AUDIO_QUALITY, true)
        discordArtworkSource.value = prefs.getString(KEY_DISCORD_ARTWORK_SOURCE, "auto").orEmpty()
        discordAdvancedMode.value = prefs.getBoolean(KEY_DISCORD_ADVANCED_MODE, false)
        discordStatus.value = prefs.getString(KEY_DISCORD_STATUS, "online").orEmpty()
        discordActivityType.value = prefs.getString(KEY_DISCORD_ACTIVITY_TYPE, "listening").orEmpty()
        discordActivityName.value = prefs.getString(KEY_DISCORD_ACTIVITY_NAME, "").orEmpty()
        discordButton1Text.value = prefs.getString(KEY_DISCORD_BUTTON_1_TEXT, "").orEmpty()
        discordButton1Visible.value = prefs.getBoolean(KEY_DISCORD_BUTTON_1_VISIBLE, true)
        discordButton2Text.value = prefs.getString(KEY_DISCORD_BUTTON_2_TEXT, "").orEmpty()
        discordButton2Visible.value = prefs.getBoolean(KEY_DISCORD_BUTTON_2_VISIBLE, true)
        discordInfoDismissed.value = prefs.getBoolean(KEY_DISCORD_INFO_DISMISSED, false)
    }

    /**
     * True the first time this is called after [currentVersionCode] rises above
     * whatever was last recorded — i.e. once per update, on the first launch
     * after it installs. A fresh install has nothing to compare against, so
     * the very first call seeds the stored value from [currentVersionCode]
     * rather than reporting an update.
     *
     * BitChord ships sideloaded (see [com.argon.luvionxt.data.AppUpdateChecker]),
     * so installing a new APK over the old one is the only "update" there is —
     * app data, this pref included, survives it exactly like a Play Store
     * update. Call once per process start, before anything reads a cache that
     * an update should invalidate.
     */
    fun consumeVersionUpdate(currentVersionCode: Int): Boolean {
        val last = prefs.getInt(KEY_LAST_VERSION_CODE, currentVersionCode)
        if (last != currentVersionCode) {
            prefs.edit().putInt(KEY_LAST_VERSION_CODE, currentVersionCode).apply()
        }
        return currentVersionCode > last
    }

    /**
     * A ceiling saved when there was only one applies to both connections.
     * Someone who picked Low to protect a data plan would not thank us for
     * quietly putting Wi-Fi *and* mobile back on High.
     */
    private fun migrateSingleQuality() {
        val legacy = prefs.getString(KEY_QUALITY_LEGACY, null) ?: return
        prefs.edit()
            .putString(KEY_QUALITY_WIFI, legacy)
            .putString(KEY_QUALITY_CELLULAR, legacy)
            .remove(KEY_QUALITY_LEGACY)
            .apply()
    }

    private fun readQuality(key: String): AudioQuality {
        val stored = prefs.getString(key, null) ?: return AudioQuality.LOSSLESS
        return runCatching { AudioQuality.valueOf(stored) }.getOrDefault(AudioQuality.LOSSLESS)
    }

    /**
     * Write down what the download path was already doing, before it starts
     * being asked instead.
     *
     * Download quality used to be derived rather than chosen: a lossless copy
     * was kept when `SourceResolver.requestForNow()` said Lossless, which meant
     * a download quietly turned on the lossless preference and off again with
     * it. Someone who switched that off on the Sources screen was getting AAC
     * downloads on purpose, and defaulting them to Lossless now would answer a
     * question they had already answered — with thirty-five megabytes a track.
     *
     * The ceilings are deliberately *not* consulted. They were only in that
     * derivation because there was nowhere else to say "not on mobile data",
     * and [wifiOnlyDownloads] is now where that is said.
     */
    private fun migrateDownloadQuality() {
        if (prefs.contains(KEY_QUALITY_DOWNLOAD)) return
        // Was derived from the old `losslessAudio` switch, which defaulted to
        // on; LOSSLESS is what that produced for all but the few installs that
        // had turned it off, and is the default a fresh install gets anyway.
        prefs.edit().putString(KEY_QUALITY_DOWNLOAD, DownloadQuality.LOSSLESS.name).apply()
    }

    private fun readDownloadQuality(): DownloadQuality {
        val stored = prefs.getString(KEY_QUALITY_DOWNLOAD, null) ?: return DownloadQuality.LOSSLESS
        return runCatching { DownloadQuality.valueOf(stored) }.getOrDefault(DownloadQuality.LOSSLESS)
    }

    /**
     * Track the active network so [effectiveAudioQuality] can answer without
     * touching ConnectivityManager. Stream resolution happens off the main
     * thread mid-playback; a callback keeps that lookup off the hot path and
     * lets the settings page show which ceiling is currently in force.
     */
    private fun watchConnection(context: Context) {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        val refresh = {
            meteredConnection.value = runCatching {
                if (manager.activeNetwork == null) null else manager.isActiveNetworkMetered
            }.getOrNull()
        }
        refresh()
        runCatching {
            manager.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) = refresh()
                    override fun onLost(network: Network) = refresh()
                    override fun onCapabilitiesChanged(
                        network: Network,
                        capabilities: NetworkCapabilities,
                    ) = refresh()
                },
            )
        }
    }

    fun setAutoplay(value: Boolean) {
        autoplay.value = value
        prefs.edit().putBoolean(KEY_AUTOPLAY, value).apply()
    }

    fun setShuffleEnabled(value: Boolean) {
        shuffleEnabled.value = value
        prefs.edit().putBoolean(KEY_SHUFFLE_ENABLED, value).apply()
    }

    fun setPlayResetsShuffle(value: Boolean) {
        playResetsShuffle.value = value
        prefs.edit().putBoolean(KEY_PLAY_RESETS_SHUFFLE, value).apply()
    }

    fun setContinueNextAlbum(value: Boolean) {
        continueNextAlbum.value = value
        prefs.edit().putBoolean(KEY_CONTINUE_NEXT_ALBUM, value).apply()
    }

    fun setRepeatMode(value: Int) {
        repeatMode.value = value
        prefs.edit().putInt(KEY_REPEAT_MODE, value).apply()
    }

    fun setAudioQualityWifi(value: AudioQuality) {
        audioQualityWifi.value = value
        prefs.edit().putString(KEY_QUALITY_WIFI, value.name).apply()
    }

    fun setAudioQualityCellular(value: AudioQuality) {
        audioQualityCellular.value = value
        prefs.edit().putString(KEY_QUALITY_CELLULAR, value.name).apply()
    }

    fun setUpgradeLengthSlackSeconds(value: Int) {
        val normalized = value.coerceIn(
            MIN_UPGRADE_LENGTH_SLACK_SECONDS,
            MAX_UPGRADE_LENGTH_SLACK_SECONDS,
        )
        upgradeLengthSlackSeconds.value = normalized
        prefs.edit().putInt(KEY_UPGRADE_LENGTH_SLACK_SECONDS, normalized).apply()
    }

    fun setDownloadQuality(value: DownloadQuality) {
        downloadQuality.value = value
        prefs.edit().putString(KEY_QUALITY_DOWNLOAD, value.name).apply()
    }

    fun setWifiOnlyDownloads(value: Boolean) {
        wifiOnlyDownloads.value = value
        prefs.edit().putBoolean(KEY_WIFI_ONLY_DOWNLOADS, value).apply()
    }

    fun setCrossfadeSeconds(value: Int) {
        crossfadeSeconds.value = value
        prefs.edit().putInt(KEY_CROSSFADE, value).apply()
    }

    fun setPlaybackFadeMs(value: Int) {
        val clamped = sanitizePlaybackFadeMs(value)
        playbackFadeMs.value = clamped
        prefs.edit().putInt(KEY_PLAYBACK_FADE_MS, clamped).apply()
    }

    private fun sanitizePlaybackFadeMs(value: Int): Int {
        val bounded = value.coerceIn(0, 1000)
        return ((bounded + 50) / 100) * 100
    }

    fun setSmartFadeEnabled(value: Boolean) {
        if (smartFadeEnabled.value != value) {
            val previous = _autoMixArtwork.value
            _autoMixArtwork.value = previous.copy(
                skipArtworkThrough = artworkCutoff(previous.skipArtworkThrough),
                skipMiniThrough = artworkCutoff(previous.skipMiniThrough),
            )
        }
        smartFadeEnabled.value = value
        prefs.edit().putBoolean(KEY_SMART_FADE, value).apply()
    }

    fun setAutoMixArtTransition(value: Boolean) {
        val previous = _autoMixArtwork.value
        if (previous.artTransition == value) return
        _autoMixArtwork.value = previous.copy(
            artTransition = value,
            skipArtworkThrough = artworkCutoff(previous.skipArtworkThrough),
        )
        prefs.edit().putBoolean(KEY_AUTOMIX_ART_TRANSITION, value).apply()
    }

    fun setAutoMixMiniPlayerTransition(value: Boolean) {
        val previous = _autoMixArtwork.value
        if (previous.miniPlayerTransition == value) return
        _autoMixArtwork.value = previous.copy(
            miniPlayerTransition = value,
            skipMiniThrough = artworkCutoff(previous.skipMiniThrough),
        )
        prefs.edit().putBoolean(KEY_AUTOMIX_MINI_ART_TRANSITION, value).apply()
    }

    // At either edge, skip the generation already in flight. Even a rapid
    // off/on round trip cannot revive the artwork on a renderer just mounting.
    private fun artworkCutoff(previous: Long): Long =
        maxOf(previous, AutoMixVisualFeed.state.value?.generation ?: 0L)

    fun setSleepTimerFadeOut(value: Boolean) {
        sleepTimerFadeOut.value = value
        prefs.edit().putBoolean(KEY_SLEEP_TIMER_FADE_OUT, value).apply()
    }

    fun setAutomixPerformanceMode(value: AutomixPerformanceMode) {
        automixPerformanceMode.value = value
        prefs.edit().putString(KEY_AUTOMIX_PERFORMANCE_MODE, value.name).apply()
    }

    fun setSkipSilence(value: Boolean) {
        skipSilence.value = value
        prefs.edit().putBoolean(KEY_SKIP_SILENCE, value).apply()
    }

    fun setDolbyAtmos(value: Boolean) {
        dolbyAtmos.value = value
        prefs.edit().putBoolean(KEY_DOLBY_ATMOS, value).apply()
    }

    fun effectiveBitPerfectMode(): BitPerfectMode =
        if (dolbyAtmos.value) BitPerfectMode.OFF else bitPerfectMode.value

    fun setDirectSourceStream(value: Boolean) {
        val edit = prefs.edit().putBoolean(KEY_DIRECT_SOURCE_STREAM, value)
        if (value) {
            seamlessQualityUpgrade.value = false
            edit.putBoolean(KEY_SEAMLESS_QUALITY_UPGRADE, false)
        }
        directSourceStream.value = value
        edit.apply()
    }

    fun setSeamlessQualityUpgrade(value: Boolean) {
        val edit = prefs.edit().putBoolean(KEY_SEAMLESS_QUALITY_UPGRADE, value)
        if (value) {
            directSourceStream.value = false
            edit.putBoolean(KEY_DIRECT_SOURCE_STREAM, false)
        }
        seamlessQualityUpgrade.value = value
        edit.apply()
    }

    fun setSpatialAudio(value: Boolean) {
        spatialAudio.value = value
        prefs.edit().putBoolean(KEY_SPATIAL_AUDIO, value).apply()
    }

    fun setEqualizerEnabled(value: Boolean) {
        equalizerEnabled.value = value
        prefs.edit().putBoolean(KEY_EQ_ENABLED, value).apply()
    }

    fun setEqualizerMode(value: EqualizerMode) {
        equalizerMode.value = value
        prefs.edit().putString(KEY_EQ_MODE, value.name).apply()
    }

    fun setEqualizerTone(x: Int, y: Int) {
        val steps = EqLayout.TONE_STEPS
        val clampedX = x.coerceIn(-steps, steps)
        val clampedY = y.coerceIn(-steps, steps)
        equalizerToneX.value = clampedX
        equalizerToneY.value = clampedY
        prefs.edit().putInt(KEY_EQ_TONE_X, clampedX).putInt(KEY_EQ_TONE_Y, clampedY).apply()
    }

    fun setEqualizerFocused(value: Boolean) {
        equalizerFocused.value = value
        prefs.edit().putBoolean(KEY_EQ_FOCUSED, value).apply()
    }

    fun setEqualizerBalance(value: Float) {
        val clamped = if (!value.isFinite()) 0f else value.coerceIn(-1f, 1f)
        equalizerBalance.value = clamped
        prefs.edit().putFloat(KEY_EQ_BALANCE, clamped).apply()
    }

    fun setEqualizerBands(values: List<Float>) {
        val clamped = List(EqLayout.MANUAL_COUNT) {
            val raw = values.getOrElse(it) { 0f }
            if (!raw.isFinite()) 0f else raw.coerceIn(-EqLayout.MANUAL_RANGE_DB, EqLayout.MANUAL_RANGE_DB)
        }
        equalizerBands.value = clamped
        equalizerPreset.value = EqualizerPreset.matching(clamped)
        prefs.edit().putString(KEY_EQ_BANDS, clamped.joinToString(",")).apply()
    }

    fun setEqualizerPreampDb(value: Float) {
        val clamped = if (!value.isFinite()) 0f else value.coerceIn(-EqLayout.PREAMP_RANGE_DB, EqLayout.PREAMP_RANGE_DB)
        equalizerPreampDb.value = clamped
        prefs.edit().putFloat(KEY_EQ_PREAMP_DB, clamped).apply()
    }

    fun setEqualizerAutoPreamp(value: Boolean) {
        equalizerAutoPreamp.value = value
        prefs.edit().putBoolean(KEY_EQ_AUTO_PREAMP, value).apply()
    }

    fun setEqualizerLimiter(value: Boolean) {
        equalizerLimiter.value = value
        prefs.edit().putBoolean(KEY_EQ_LIMITER, value).apply()
    }

    /** Applies a built-in preset's curve (and resets manual preamp to 0 dB). */
    fun setEqualizerPreset(preset: EqualizerPreset) {
        if (preset == EqualizerPreset.CUSTOM) return
        setEqualizerPreampDb(0f)
        setEqualizerBands(preset.bands)
    }

    fun saveCustomEqualizerPreset(name: String, bands: List<Float> = equalizerBands.value, preampDb: Float = equalizerPreampDb.value): com.argon.luvionxt.playback.CustomEqualizerPreset? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val clampedBands = com.argon.luvionxt.playback.migrateEqualizerBands(bands)
        val clampedPreamp = preampDb.coerceIn(-EqLayout.PREAMP_RANGE_DB, EqLayout.PREAMP_RANGE_DB)
        val existing = equalizerCustomPresets.value.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
        val preset = com.argon.luvionxt.playback.CustomEqualizerPreset(
            id = existing?.id ?: "eq_${System.currentTimeMillis()}_${(trimmed.hashCode().toUInt()).toString(36)}",
            name = trimmed,
            bandsDb = clampedBands,
            preampDb = clampedPreamp,
        )
        val updated = listOf(preset) + equalizerCustomPresets.value.filterNot { it.id == preset.id }
        equalizerCustomPresets.value = updated
        persistCustomEqualizerPresets(updated)
        return preset
    }

    fun renameCustomEqualizerPreset(id: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        if (equalizerCustomPresets.value.any { it.id != id && it.name.equals(trimmed, ignoreCase = true) }) return
        val updated = equalizerCustomPresets.value.map {
            if (it.id == id) it.copy(name = trimmed) else it
        }
        equalizerCustomPresets.value = updated
        persistCustomEqualizerPresets(updated)
    }

    fun deleteCustomEqualizerPreset(id: String) {
        val updated = equalizerCustomPresets.value.filterNot { it.id == id }
        equalizerCustomPresets.value = updated
        persistCustomEqualizerPresets(updated)
    }

    fun applyCustomEqualizerPreset(preset: com.argon.luvionxt.playback.CustomEqualizerPreset) {
        setEqualizerPreampDb(preset.preampDb)
        setEqualizerBands(preset.bandsDb)
    }

    private fun readEqualizerBands(): List<Float> {
        val raw = prefs.getString(KEY_EQ_BANDS, null)
        val stored = raw
            ?.split(",")
            ?.mapNotNull { it.trim().toFloatOrNull() }
            .orEmpty()
        val migrated = com.argon.luvionxt.playback.migrateEqualizerBands(stored)
        if (stored.size == EqLayout.LEGACY_7_BANDS_HZ.size && raw != null) {
            val edit = prefs.edit().putString(KEY_EQ_BANDS, migrated.joinToString(","))
            if (!prefs.contains(KEY_EQ_BANDS_LEGACY_7)) {
                edit.putString(KEY_EQ_BANDS_LEGACY_7, raw)
            }
            edit.apply()
        }
        return migrated
    }

    private fun readCustomEqualizerPresets(): List<com.argon.luvionxt.playback.CustomEqualizerPreset> {
        val raw = prefs.getString(KEY_EQ_CUSTOM_PRESETS, null) ?: return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optString("id", "").takeIf { it.isNotBlank() } ?: continue
                    val name = obj.optString("name", "").takeIf { it.isNotBlank() } ?: continue
                    val bandsArr = obj.optJSONArray("bands") ?: continue
                    val rawBands = List(bandsArr.length()) { idx -> bandsArr.optDouble(idx, 0.0).toFloat() }
                    val bands = com.argon.luvionxt.playback.migrateEqualizerBands(rawBands)
                    val rawPreamp = obj.optDouble("preamp", 0.0).toFloat()
                    val preamp = if (!rawPreamp.isFinite()) 0f else rawPreamp.coerceIn(-EqLayout.PREAMP_RANGE_DB, EqLayout.PREAMP_RANGE_DB)
                    add(com.argon.luvionxt.playback.CustomEqualizerPreset(id, name, bands, preamp))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistCustomEqualizerPresets(list: List<com.argon.luvionxt.playback.CustomEqualizerPreset>) {
        if (!this::prefs.isInitialized) return
        runCatching {
            val arr = org.json.JSONArray()
            for (preset in list) {
                val obj = org.json.JSONObject()
                obj.put("id", preset.id)
                obj.put("name", preset.name)
                obj.put("preamp", preset.preampDb.toDouble())
                val bandsArr = org.json.JSONArray()
                preset.bandsDb.forEach { bandsArr.put(it.toDouble()) }
                obj.put("bands", bandsArr)
                arr.put(obj)
            }
            prefs.edit().putString(KEY_EQ_CUSTOM_PRESETS, arr.toString()).apply()
        }
    }

    fun setPlaybackSpeed(value: Float) {
        playbackSpeed.value = value
        prefs.edit().putFloat(KEY_SPEED, value).apply()
    }

    fun setShowNerdStats(value: Boolean) {
        showNerdStats.value = value
        prefs.edit().putBoolean(KEY_NERD_STATS, value).apply()
    }

    fun setShowBestPart(value: Boolean) {
        showBestPart.value = value
        prefs.edit().putBoolean(KEY_BEST_PART, value).apply()
    }

    fun setShowListenTogetherButton(value: Boolean) {
        showListenTogetherButton.value = value
        prefs.edit().putBoolean(KEY_LISTEN_TOGETHER_BUTTON, value).apply()
    }

    fun setThemeMode(value: ThemeMode) {
        themeMode.value = value
        prefs.edit().putString(KEY_THEME, value.name).apply()
    }

    fun setAppFont(value: AppFont) {
        appFont.value = value
        prefs.edit().putString(KEY_APP_FONT, value.name).apply()
    }

    fun setKeepScreenOn(value: KeepScreenOnMode) {
        keepScreenOn.value = value
        prefs.edit().putString(KEY_KEEP_SCREEN_ON, value.name).apply()
    }

    fun setReduceAnimation(value: Boolean) {
        reduceAnimation.value = value
        if (value) highPerformanceMode.value = false
        val editor = prefs.edit().putBoolean(KEY_REDUCE_ANIMATION, value)
        if (value) editor.putBoolean(KEY_HIGH_PERFORMANCE_MODE, false)
        editor.apply()
    }

    fun setOnboardingComplete() {
        onboardingComplete.value = true
        prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETE, true).apply()
    }

    fun setStopOnTaskRemoved(value: Boolean) {
        stopOnTaskRemoved.value = value
        prefs.edit().putBoolean(KEY_STOP_ON_TASK_REMOVED, value).apply()
    }

    fun setHideVolumeBar(value: Boolean) {
        hideVolumeBar.value = value
        prefs.edit().putBoolean(KEY_HIDE_VOLUME_BAR, value).apply()
    }

    fun setHideStatusBarInPlayer(value: Boolean) {
        hideStatusBarInPlayer.value = value
        prefs.edit().putBoolean(KEY_HIDE_STATUS_BAR_IN_PLAYER, value).apply()
    }

    fun setHideSongStatus(value: Boolean) {
        hideSongStatus.value = value
        prefs.edit().putBoolean(KEY_HIDE_SONG_STATUS, value).apply()
    }

    fun setHideLyricsPreview(value: Boolean) {
        hideLyricsPreview.value = value
        prefs.edit().putBoolean(KEY_HIDE_LYRICS_PREVIEW, value).apply()
    }

    fun setLyricsCardLogo(value: Boolean) {
        lyricsCardLogo.value = value
        prefs.edit().putBoolean(KEY_LYRICS_CARD_LOGO, value).apply()
    }

    fun setShowQueueHistory(value: Boolean) {
        showQueueHistory.value = value
        prefs.edit().putBoolean(KEY_SHOW_QUEUE_HISTORY, value).apply()
    }

    fun setSwipeToPlayNext(value: Boolean) {
        swipeToPlayNext.value = value
        prefs.edit().putBoolean(KEY_SWIPE_TO_PLAY_NEXT, value).apply()
    }

    fun setDontRepeatSuggestions(value: Boolean) {
        dontRepeatSuggestions.value = value
        prefs.edit().putBoolean(KEY_DONT_REPEAT_SUGGESTIONS, value).apply()
    }

    fun setPreferMusicOnly(value: Boolean) {
        preferMusicOnly.value = value
        prefs.edit().putBoolean(KEY_PREFER_MUSIC_ONLY, value).apply()
    }

    fun setHideRecents(value: Boolean) {
        hideRecents.value = value
        prefs.edit().putBoolean(KEY_HIDE_RECENTS, value).apply()
    }

    fun setAutoplayMode(mode: com.argon.luvionxt.data.model.AutoplayMode) {
        autoplayMode.value = mode
        prefs.edit().putString("autoplay_mode", mode.name).apply()
    }

    fun setHideHomeVideos(value: Boolean) {
        hideHomeVideos.value = value
        prefs.edit().putBoolean(KEY_HIDE_HOME_VIDEOS, value).apply()
    }

    fun setHomeSectionVisible(key: String, visible: Boolean) {
        val updated = homeSectionOverrides.value + (key to visible)
        homeSectionOverrides.value = updated
        prefs.edit().putStringSet("home_section_overrides", updated.mapTo(mutableSetOf()) {
            (if (it.value) "+" else "-") + it.key
        }).apply()
    }

    fun rememberHomeShelves(shelves: Map<String, String>) {
        val updated = homeShelfCatalog.value + shelves
        if (updated == homeShelfCatalog.value) return
        homeShelfCatalog.value = updated
        prefs.edit().putString("home_shelf_category_catalog", org.json.JSONObject(updated).toString()).apply()
    }

    fun setHideTopPicks(value: Boolean) {
        hideTopPicks.value = value
        prefs.edit().putBoolean(KEY_HIDE_TOP_PICKS, value).apply()
    }

    fun setHideHomeMoods(value: Boolean) {
        hideHomeMoods.value = value
        prefs.edit().putBoolean(KEY_HIDE_HOME_MOODS, value).apply()
    }

    fun setSquareVideoThumbnails(value: Boolean) {
        squareVideoThumbnails.value = value
        VideoThumbnails.square = value
        prefs.edit().putBoolean(KEY_SQUARE_VIDEO_THUMBNAILS, value).apply()
    }

    fun setSmartVersionAlignment(value: Boolean) {
        smartVersionAlignment.value = value
        prefs.edit().putBoolean(KEY_SMART_VERSION_ALIGNMENT, value).apply()
    }

    fun setDisableBlendEffects(value: Boolean) {
        disableBlendEffects.value = value
        prefs.edit().putBoolean(KEY_DISABLE_BLEND_EFFECTS, value).apply()
    }

    fun setReduceDynamicBlur(value: Boolean) {
        reduceDynamicBlur.value = value
        if (value) highPerformanceMode.value = false
        val editor = prefs.edit().putBoolean(KEY_REDUCE_BLUR, value)
        if (value) editor.putBoolean(KEY_HIGH_PERFORMANCE_MODE, false)
        editor.apply()
    }

    fun setLiquidGlass(value: Boolean) {
        liquidGlass.value = value
        prefs.edit().putBoolean(KEY_LIQUID_GLASS, value).apply()
    }

    fun setGlassPerformance(value: Boolean) {
        glassPerformance.value = value
        prefs.edit().putBoolean(KEY_GLASS_PERFORMANCE, value).apply()
    }

    fun setProgressiveBlur(value: Boolean) {
        progressiveBlur.value = value
        prefs.edit().putBoolean(KEY_PROGRESSIVE_BLUR, value).apply()
    }

    fun setHighPerformanceMode(value: Boolean) {
        highPerformanceMode.value = value
        if (value) {
            reduceAnimation.value = false
            reduceDynamicBlur.value = false
        }
        val editor = prefs.edit().putBoolean(KEY_HIGH_PERFORMANCE_MODE, value)
        if (value) {
            editor.putBoolean(KEY_REDUCE_ANIMATION, false)
            editor.putBoolean(KEY_REDUCE_BLUR, false)
        }
        editor.apply()
    }

    fun setPerformanceRefreshRate(value: Int) {
        val normalized = normalizePerformanceRefreshRate(value)
        performanceRefreshRate.value = normalized
        prefs.edit().putInt(KEY_PERFORMANCE_REFRESH_RATE, normalized).apply()
    }

    fun setLyricsBlur(value: Boolean) {
        lyricsBlur.value = value
        prefs.edit().putBoolean(KEY_LYRICS_BLUR, value).apply()
    }

    fun setLyricsOffsetMs(value: Int) {
        val normalized = value.coerceIn(MIN_LYRICS_OFFSET_MS, MAX_LYRICS_OFFSET_MS)
        if (lyricsOffsetMs.value == normalized) return
        lyricsOffsetMs.value = normalized
        prefs.edit().putInt(KEY_LYRICS_OFFSET_MS, normalized).apply()
    }

    /** Blank restores "follow the app language"; see [translationLanguage]. */
    fun setTranslationLanguage(value: String) {
        translationLanguage.value = value
        prefs.edit().putString(KEY_TRANSLATION_LANGUAGE, value).apply()
    }

    fun setAutoRomanizeLyrics(value: Boolean) {
        autoRomanizeLyrics.value = value
        prefs.edit().putBoolean(KEY_AUTO_ROMANIZE_LYRICS, value).apply()
    }

    fun setSyncedLyrics(value: Boolean) {
        syncedLyrics.value = value
        prefs.edit().putBoolean(KEY_SYNCED_LYRICS, value).apply()
    }

    fun setLyricsSources(value: Set<LyricsSource>) {
        lyricsSources.value = value
        prefs.edit()
            .putString(KEY_LYRICS_SOURCES, value.joinToString(",") { it.name })
            // Everything that was on the list this choice was made from, so a
            // later build can tell a source the user turned off from one they
            // have never been shown. See [readLyricsSources].
            .putString(KEY_LYRICS_SOURCES_SEEN, LyricsSource.offered.joinToString(",") { it.name })
            .apply()
    }

    /**
     * Stored as a joined list of names rather than a string set: a name that
     * no longer exists — a source dropped in a later build — has to fall out
     * quietly, and the default when nothing has been saved is "all of them",
     * which a missing key and an empty set would otherwise be unable to tell
     * apart.
     *
     * A source *added* by an upgrade is enabled rather than left out. Absence
     * from a saved list is a decision only about the sources that list was
     * chosen from; a new one was never on it, so its absence says nothing, and
     * treating it as "off" would ship a source nobody could discover without
     * first going and looking for it. [KEY_LYRICS_SOURCES_SEEN] is what makes
     * the two cases distinguishable — before it existed, [LEGACY_SOURCES]
     * stands in as the list of everything there was to have an opinion about.
     */
    private fun readLyricsSources(): Set<LyricsSource> {
        val stored = prefs.getString(KEY_LYRICS_SOURCES, null)
            ?: return LyricsSource.offered.toSet()
        val chosen = stored.split(",").toSources()
        val seen = prefs.getString(KEY_LYRICS_SOURCES_SEEN, null)
            ?.split(",")?.toSources()
            ?: LEGACY_SOURCES
        return (chosen + LyricsSource.entries.filter { it !in seen }).filterNot { it.hidden }.toSet()
    }

    private fun List<String>.toSources(): Set<LyricsSource> =
        mapNotNull { name -> LyricsSource.entries.firstOrNull { it.name == name } }.toSet()

    /**
     * The sources that existed before [KEY_LYRICS_SOURCES_SEEN] was written.
     * Fixed forever: it describes what an old build could have saved, so it
     * does not grow when [LyricsSource] does.
     */
    private val LEGACY_SOURCES = setOf(
        LyricsSource.LYRICS_PLUS,
        LyricsSource.BETTER_LYRICS,
        LyricsSource.SIMP_MUSIC,
        LyricsSource.KUGOU,
        LyricsSource.LRCLIB,
        LyricsSource.GENIUS,
    )

    fun setLyricsSourceOrder(value: List<LyricsSource>) {
        lyricsSourceOrder.value = value
        prefs.edit().putString(KEY_LYRICS_SOURCE_ORDER, value.joinToString(",") { it.name }).apply()
    }

    /**
     * A named source dropped from the stored order — an upgrade removed or
     * hid it since it was saved — falls out on read; one added since slots in
     * after its declared neighbour (see [LyricsSource.ordered]), so a fresh
     * install and an upgraded one agree on where a new source lands until the
     * user says otherwise.
     */
    private fun readLyricsSourceOrder(): List<LyricsSource> {
        val stored = prefs.getString(KEY_LYRICS_SOURCE_ORDER, null)
            ?: return LyricsSource.offered
        val saved = stored.split(",")
            .mapNotNull { name -> LyricsSource.entries.firstOrNull { it.name == name } }
        return LyricsSource.ordered(saved)
    }

    /**
     * Restores the source list and order from a fresh install. [syncedLyrics] itself is left alone —
     * this is "start over on *which* lyrics", not "turn lyrics off".
     */
    fun resetLyricsSourceSettings() {
        setLyricsSources(LyricsSource.offered.toSet())
        setLyricsSourceOrder(LyricsSource.offered)
    }

    fun setAnimatedCanvas(value: Boolean) {
        animatedCanvas.value = value
        prefs.edit().putBoolean(KEY_ANIMATED_CANVAS, value).apply()
    }

    fun setCanvasOverCellular(value: Boolean) {
        canvasOverCellular.value = value
        prefs.edit().putBoolean(KEY_CANVAS_OVER_CELLULAR, value).apply()
    }

    fun setDisableSpotifyCanvas(value: Boolean) {
        disableSpotifyCanvas.value = value
        updateEffectiveSpotifyCanvasSettings()
        prefs.edit().putBoolean(KEY_DISABLE_SPOTIFY_CANVAS, value).apply()
    }

    fun setSpotifyCanvasAutoHide(value: Boolean) {
        spotifyCanvasAutoHide.value = value
        updateEffectiveSpotifyCanvasSettings()
        prefs.edit().putBoolean(KEY_SPOTIFY_CANVAS_AUTO_HIDE, value).apply()
    }

    fun setPrioritizeSpotifyCanvas(value: Boolean) {
        prioritizeSpotifyCanvas.value = value
        updateEffectiveSpotifyCanvasSettings()
        prefs.edit().putBoolean(KEY_PRIORITIZE_SPOTIFY_CANVAS, value).apply()
    }

    fun setSignatureApiEnabled(value: Boolean) {
        signatureApiEnabled.value = value
        prefs.edit().putBoolean(KEY_SIGNATURE_API_ENABLED, value).apply()
    }

    /** Normalizes (trim + strip trailing slash); blank forgets the provider. */
    fun setSignatureApiUrl(value: String) {
        val normalized = normalizeSignatureApiUrl(value)
        signatureApiUrl.value = normalized
        prefs.edit().putString(KEY_SIGNATURE_API_URL, normalized).apply()
    }

    fun setFullBleedArtwork(value: Boolean) {
        fullBleedArtwork.value = value
        prefs.edit().putBoolean(KEY_FULL_BLEED_ARTWORK, value).apply()
    }

    fun setFullBleedDetailArtwork(value: Boolean) {
        fullBleedDetailArtwork.value = value
        prefs.edit().putBoolean(KEY_FULL_BLEED_DETAIL_ARTWORK, value).apply()
    }

    fun setDetailMeshBackground(value: Boolean) {
        detailMeshBackground.value = value
        prefs.edit().putBoolean(KEY_DETAIL_MESH_BACKGROUND, value).apply()
    }

    fun applyNowPlayingLayoutSettings(
        layout: NowPlayingLayout,
        defaultHideVolume: Boolean,
        vinylHideVolume: Boolean,
        posterHideVolume: Boolean,
        fullBleed: Boolean,
        theme: PlayerTheme,
        coverOverCellular: Boolean,
        canvasAutoHide: Boolean,
    ) {
        prefs.edit()
            .putString(KEY_NOW_PLAYING_LAYOUT, layout.name)
            .putBoolean(KEY_HIDE_VOLUME_BAR, defaultHideVolume)
            .putBoolean(KEY_HIDE_VINYL_VOLUME_BAR, vinylHideVolume)
            .putBoolean(KEY_HIDE_POSTER_VOLUME_BAR, posterHideVolume)
            .putBoolean(KEY_FULL_BLEED_ARTWORK, fullBleed)
            .putString(KEY_PLAYER_THEME, theme.name)
            .putBoolean(KEY_CANVAS_OVER_CELLULAR, coverOverCellular)
            .putBoolean(KEY_SPOTIFY_CANVAS_AUTO_HIDE, canvasAutoHide)
            .apply()
        hideVolumeBar.value = defaultHideVolume
        hideVinylVolumeBar.value = vinylHideVolume
        hidePosterVolumeBar.value = posterHideVolume
        fullBleedArtwork.value = fullBleed
        playerTheme.value = theme
        canvasOverCellular.value = coverOverCellular
        spotifyCanvasAutoHide.value = canvasAutoHide
        nowPlayingLayout.value = layout
    }

    fun setNowPlayingLayout(value: NowPlayingLayout) {
        if (nowPlayingLayout.value == value) return
        nowPlayingLayout.value = value
        prefs.edit().putString(KEY_NOW_PLAYING_LAYOUT, value.name).apply()
    }

    fun setPosterVisualizer(enabled: Boolean) {
        if (posterVisualizer.value == enabled) return
        posterVisualizer.value = enabled
        prefs.edit().putBoolean(KEY_POSTER_VISUALIZER, enabled).apply()
    }

    fun setPosterInteractiveLyrics(enabled: Boolean) {
        if (posterInteractiveLyrics.value == enabled) return
        posterInteractiveLyrics.value = enabled
        prefs.edit().putBoolean(KEY_POSTER_INTERACTIVE_LYRICS, enabled).apply()
    }

    fun setVinylLandscapeFullDisc(enabled: Boolean) {
        if (vinylLandscapeFullDisc.value == enabled) return
        vinylLandscapeFullDisc.value = enabled
        prefs.edit().putBoolean(KEY_VINYL_LANDSCAPE_FULL_DISC, enabled).apply()
    }

    fun setLyricsOffsetFor(songId: String, offsetMs: Int) {
        if (songId.isBlank()) return
        val clamped = offsetMs.coerceIn(-5_000, 5_000)
        val updated = LinkedHashMap(perSongLyricsOffsets.value)
        updated.remove(songId)
        if (clamped != 0) {
            updated[songId] = clamped
            while (updated.size > 500) {
                val oldest = updated.keys.firstOrNull() ?: break
                updated.remove(oldest)
            }
        }
        perSongLyricsOffsets.value = updated
        val serialized = updated.entries.joinToString("\n") { "${it.key}=${it.value}" }
        prefs.edit().putString(KEY_PER_SONG_LYRICS_OFFSETS, serialized).apply()
    }

    private fun parsePerSongOffsets(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Int>()
        raw.lineSequence().forEach { line ->
            val sep = line.lastIndexOf('=')
            if (sep > 0) {
                val id = line.substring(0, sep)
                val value = line.substring(sep + 1).toIntOrNull()
                if (id.isNotBlank() && value != null && value != 0) {
                    out[id] = value.coerceIn(-5_000, 5_000)
                }
            }
        }
        return out
    }

    fun setVinylAppearance(value: VinylAppearance) {
        if (vinylAppearance.value == value) return
        vinylAppearance.value = value
        val editor = prefs.edit()
            .putString(VINYL_COLOR_MODE, value.colorMode.name)
            .putString(VINYL_FINISH, value.finish.name)
            .putInt(VINYL_CUSTOM_COLOR, value.customColor)
        val secondary = value.secondaryColor
        if (secondary == null) editor.remove(VINYL_SECONDARY_COLOR) else editor.putInt(VINYL_SECONDARY_COLOR, secondary)
        editor.apply()
    }

    fun setLyricsStyle(value: LyricsStyle) {
        if (lyricsStyle.value == value) return
        lyricsStyle.value = value
        prefs.edit().putString(KEY_LYRICS_STYLE, value.name).apply()
    }

    fun setShowTotalDuration(value: Boolean) {
        showTotalDuration.value = value
        prefs.edit().putBoolean(KEY_SHOW_TOTAL_DURATION, value).apply()
    }

    fun setPlayerTheme(value: PlayerTheme) {
        playerTheme.value = value
        prefs.edit().putString(KEY_PLAYER_THEME, value.name).apply()
    }

    fun setLastPlayerScreen(value: LastPlayerScreen) {
        if (lastPlayerScreen.value == value) return
        lastPlayerScreen.value = value
        prefs.edit().putString(KEY_LAST_PLAYER_SCREEN, value.name).apply()
    }

    /**
     * Clamped to [DEFAULT_CACHE_LIMIT_BYTES]..[MAX_CACHE_LIMIT_BYTES] — the floor is the default, not zero.
     * Anything past [MAX_CACHE_LIMIT_BYTES] is [UNLIMITED_CACHE_LIMIT_BYTES].
     */
    fun setAudioCacheLimitBytes(value: Long) {
        val clamped = clampCacheLimit(value)
        audioCacheLimitBytes.value = clamped
        prefs.edit().putLong(KEY_CACHE_LIMIT, clamped).apply()
    }

    private fun clampCacheLimit(value: Long): Long =
        if (value > MAX_CACHE_LIMIT_BYTES) UNLIMITED_CACHE_LIMIT_BYTES
        else value.coerceAtLeast(DEFAULT_CACHE_LIMIT_BYTES)

    fun setShowCacheFolder(value: Boolean) {
        showCacheFolder.value = value
        prefs.edit().putBoolean(KEY_SHOW_CACHE_FOLDER, value).apply()
    }

    fun setSpotifySpdcToken(value: String) {
        spotifySpdcToken.value = value
        putSecret(KEY_SPOTIFY_SPDC_TOKEN, value)
        SpotifyToken.invalidate()
    }

    fun setOutputPcmMode(value: OutputPcmMode) {
        outputPcmMode.value = value
        prefs.edit().putString(KEY_OUTPUT_PCM_MODE, value.name).apply()
    }

    fun setBitPerfectMode(value: BitPerfectMode) {
        val compatible = compatibleBitPerfectMode(value)
        if (compatible != BitPerfectMode.OFF) {
            usbBitPerfectDriver.value = compatible
            prefs.edit().putString(KEY_LAST_USB_DRIVER, compatible.name).apply()
        }
        bitPerfectMode.value = compatible
        prefs.edit().putString(KEY_BIT_PERFECT_MODE, compatible.name).apply()
    }

    fun setBitPerfectEnabled(enabled: Boolean) {
        setBitPerfectMode(if (enabled) usbBitPerfectDriver.value else BitPerfectMode.OFF)
    }

    fun setUsbBitPerfectDriver(driver: BitPerfectMode) {
        val compatible = compatibleBitPerfectMode(driver).takeIf { it != BitPerfectMode.OFF }
            ?: defaultBitPerfectMode()
        usbBitPerfectDriver.value = compatible
        prefs.edit().putString(KEY_LAST_USB_DRIVER, compatible.name).apply()
        if (bitPerfectMode.value != BitPerfectMode.OFF) {
            bitPerfectMode.value = compatible
            prefs.edit().putString(KEY_BIT_PERFECT_MODE, compatible.name).apply()
        }
    }

    fun setWiredHiResDriver(value: WiredHiResDriver) {
        wiredHiResDriver.value = value
        prefs.edit().putString(KEY_WIRED_HIRES_DRIVER, value.name).apply()
    }

    fun setUsbSoftwareVolume(value: Boolean) {
        usbSoftwareVolume.value = value
        prefs.edit().putBoolean("usb_software_volume", value).apply()
    }

    fun setUsbAllowFixedVolume(value: Boolean) {
        usbAllowFixedVolume.value = value
        prefs.edit().putBoolean(KEY_USB_ALLOW_FIXED_VOLUME, value).apply()
    }

    fun setConvertForLimitedDac(value: Boolean) {
        convertForLimitedDac.value = value
        prefs.edit().putBoolean(KEY_CONVERT_FOR_LIMITED_DAC, value).apply()
    }

    fun setLoudnessOffOnSpeaker(value: Boolean) {
        loudnessOffOnSpeaker.value = value
        prefs.edit().putBoolean(KEY_LOUDNESS_OFF_ON_SPEAKER, value).apply()
    }

    fun setLoudnessNormalization(value: Boolean) {
        loudnessNormalization.value = value
        prefs.edit().putBoolean(KEY_LOUDNESS_NORMALIZATION, value).apply()
    }

    fun setReplayGainMode(mode: ReplayGainMode) {
        replayGainMode.value = mode
        prefs.edit().putString(KEY_REPLAYGAIN_MODE, mode.name).apply()
    }

    fun setReplayGainPreampDb(db: Float) {
        // Snap cleanly to 0.5 dB steps within [-6.0, +6.0].
        val snapped = (kotlin.math.round(db.coerceIn(-6f, 6f) * 2f) / 2f)
        replayGainPreampDb.value = snapped
        prefs.edit().putFloat(KEY_REPLAYGAIN_PREAMP_DB, snapped).apply()
    }

    fun setReplayGainPreventClipping(value: Boolean) {
        replayGainPreventClipping.value = value
        prefs.edit().putBoolean(KEY_REPLAYGAIN_PREVENT_CLIPPING, value).apply()
    }

    fun setExportDownloads(value: Boolean) {
        setDownloadSaveMode(if (value) DownloadSaveMode.MUSIC else DownloadSaveMode.PRIVATE)
    }

    fun setDownloadSaveMode(mode: DownloadSaveMode) {
        val effective = if (mode == DownloadSaveMode.CUSTOM && downloadFolderUri.value.isNullOrBlank()) {
            DownloadSaveMode.MUSIC
        } else {
            mode
        }
        downloadSaveMode.value = effective
        exportDownloads.value = effective != DownloadSaveMode.PRIVATE
        prefs.edit()
            .putString(KEY_DOWNLOAD_SAVE_MODE, effective.name)
            .putBoolean(KEY_EXPORT_DOWNLOADS, effective != DownloadSaveMode.PRIVATE)
            .apply()
    }

    fun setDownloadFolderUri(uri: String?) {
        val cleaned = uri?.takeIf { it.isNotBlank() }
        downloadFolderUri.value = cleaned
        prefs.edit().apply {
            if (cleaned == null) remove(KEY_DOWNLOAD_FOLDER_URI) else putString(KEY_DOWNLOAD_FOLDER_URI, cleaned)
        }.apply()
        if (cleaned == null && downloadSaveMode.value == DownloadSaveMode.CUSTOM) {
            setDownloadSaveMode(DownloadSaveMode.MUSIC)
        }
    }

    fun setDownloadTemplate(template: String) {
        val valid = DownloadPathTemplate.effective(template, isPlaylist = false)
        downloadTemplate.value = valid
        prefs.edit().putString(KEY_DOWNLOAD_TEMPLATE, valid).apply()
    }

    fun setDownloadPlaylistTemplate(template: String) {
        val valid = DownloadPathTemplate.effective(template, isPlaylist = true)
        downloadPlaylistTemplate.value = valid
        prefs.edit().putString(KEY_DOWNLOAD_PLAYLIST_TEMPLATE, valid).apply()
    }

    internal fun resolveDownloadSaveMode(
        storedMode: String?,
        hasLegacyExportKey: Boolean,
        legacyExportValue: Boolean,
        folderUri: String?,
    ): DownloadSaveMode {
        val parsed = storedMode?.let { raw ->
            runCatching { DownloadSaveMode.valueOf(raw) }.getOrNull()
        }
        val mode = when {
            parsed != null -> parsed
            hasLegacyExportKey -> if (legacyExportValue) DownloadSaveMode.MUSIC else DownloadSaveMode.PRIVATE
            else -> DownloadSaveMode.MUSIC
        }
        return if (mode == DownloadSaveMode.CUSTOM && folderUri.isNullOrBlank()) {
            DownloadSaveMode.MUSIC
        } else {
            mode
        }
    }

    fun setSyncDownloadedPlaylists(value: Boolean) {
        syncDownloadedPlaylists.value = value
        prefs.edit().putBoolean(KEY_SYNC_DOWNLOADED_PLAYLISTS, value).apply()
    }

    fun setDownloadLikedSongs(value: Boolean) {
        downloadLikedSongs.value = value
        prefs.edit().putBoolean(KEY_DOWNLOAD_LIKED_SONGS, value).apply()
    }

    fun setListenBrainzEnabled(value: Boolean) {
        listenBrainzEnabled.value = value
        prefs.edit().putBoolean(KEY_LISTENBRAINZ_ENABLED, value).apply()
    }

    fun setListenBrainzToken(value: String) {
        val previous = listenBrainzToken.value
        val trimmed = value.trim()
        listenBrainzToken.value = trimmed
        putSecret(KEY_LISTENBRAINZ_TOKEN, trimmed)
        if (trimmed.isBlank()) {
            setListenBrainzEnabled(false)
            ScrobbleRetry.clearListenBrainz()
        } else {
            if (previous.isNotBlank() && previous != trimmed) {
                ScrobbleRetry.clearListenBrainz()
            }
            setListenBrainzEnabled(true)
        }
    }

    fun setListenBrainzPrimaryArtistOnly(value: Boolean) {
        listenBrainzPrimaryArtistOnly.value = value
        prefs.edit().putBoolean(KEY_LISTENBRAINZ_PRIMARY_ARTIST_ONLY, value).apply()
    }

    /** Writes through to the encrypted store; pass "" to disconnect. */
    fun setDiscordToken(value: String) {
        discordToken.value = value
        authStore.discordToken = value.ifEmpty { null }
    }

    fun setDiscordAccount(username: String, name: String, avatar: String?) {
        discordUsername.value = username
        discordName.value = name
        discordAvatar.value = avatar.orEmpty()
        prefs.edit()
            .putString(KEY_DISCORD_USERNAME, username)
            .putString(KEY_DISCORD_NAME, name)
            .putString(KEY_DISCORD_AVATAR, avatar.orEmpty())
            .apply()
    }

    fun setDiscordRpcEnabled(value: Boolean) {
        discordRpcEnabled.value = value
        prefs.edit().putBoolean(KEY_DISCORD_RPC_ENABLED, value).apply()
    }

    fun setDiscordUseDetails(value: Boolean) {
        discordUseDetails.value = value
        prefs.edit().putBoolean(KEY_DISCORD_USE_DETAILS, value).apply()
    }

    fun setDiscordShowAudioQuality(value: Boolean) {
        discordShowAudioQuality.value = value
        prefs.edit().putBoolean(KEY_DISCORD_SHOW_AUDIO_QUALITY, value).apply()
    }

    fun setDiscordArtworkSource(value: String) {
        discordArtworkSource.value = value
        prefs.edit().putString(KEY_DISCORD_ARTWORK_SOURCE, value).apply()
    }

    fun setDiscordAdvancedMode(value: Boolean) {
        discordAdvancedMode.value = value
        prefs.edit().putBoolean(KEY_DISCORD_ADVANCED_MODE, value).apply()
    }

    fun setDiscordStatus(value: String) {
        discordStatus.value = value
        prefs.edit().putString(KEY_DISCORD_STATUS, value).apply()
    }

    fun setDiscordActivityType(value: String) {
        discordActivityType.value = value
        prefs.edit().putString(KEY_DISCORD_ACTIVITY_TYPE, value).apply()
    }

    fun setDiscordActivityName(value: String) {
        discordActivityName.value = value
        prefs.edit().putString(KEY_DISCORD_ACTIVITY_NAME, value).apply()
    }

    fun setDiscordButton1Text(value: String) {
        discordButton1Text.value = value
        prefs.edit().putString(KEY_DISCORD_BUTTON_1_TEXT, value).apply()
    }

    fun setDiscordButton1Visible(value: Boolean) {
        discordButton1Visible.value = value
        prefs.edit().putBoolean(KEY_DISCORD_BUTTON_1_VISIBLE, value).apply()
    }

    fun setDiscordButton2Text(value: String) {
        discordButton2Text.value = value
        prefs.edit().putString(KEY_DISCORD_BUTTON_2_TEXT, value).apply()
    }

    fun setDiscordButton2Visible(value: Boolean) {
        discordButton2Visible.value = value
        prefs.edit().putBoolean(KEY_DISCORD_BUTTON_2_VISIBLE, value).apply()
    }

    fun setDiscordInfoDismissed(value: Boolean) {
        discordInfoDismissed.value = value
        prefs.edit().putBoolean(KEY_DISCORD_INFO_DISMISSED, value).apply()
    }

    fun setReplayGenres(value: Boolean) {
        replayGenres.value = value
        prefs.edit().putBoolean(KEY_REPLAY_GENRES, value).apply()
    }

    fun setFilterNonMusicAudio(value: Boolean) {
        filterNonMusicAudio.value = value
        prefs.edit().putBoolean(KEY_FILTER_NON_MUSIC_AUDIO, value).apply()
    }

    fun setLocalMusicSort(value: LocalMusicSort) {
        localMusicSort.value = value
        prefs.edit().putString(KEY_LOCAL_MUSIC_SORT, value.name).apply()
    }

    fun setDownloadedMusicSort(value: LocalMusicSort) {
        downloadedMusicSort.value = value
        prefs.edit().putString(KEY_DOWNLOADED_MUSIC_SORT, value.name).apply()
    }

    fun setLibrarySort(value: LibrarySort) {
        librarySort.value = value
        prefs.edit().putString(KEY_LIBRARY_SORT, value.name).apply()
    }

    fun setDetailSongSort(browseId: String, value: SongSort) {
        detailSongSorts.value = detailSongSorts.value + (browseId to value)
        prefs.edit().putString(
            KEY_DETAIL_SONG_SORTS,
            serializeDetailSongSorts(detailSongSorts.value),
        ).apply()
    }

    fun setLocalMusicViewType(value: LibraryViewType) {
        localMusicViewType.value = value
        prefs.edit().putString(KEY_LOCAL_MUSIC_VIEW_TYPE, value.name).apply()
    }

    fun setDownloadedMusicViewType(value: LibraryViewType) {
        downloadedMusicViewType.value = value
        prefs.edit().putString(KEY_DOWNLOADED_MUSIC_VIEW_TYPE, value.name).apply()
    }

    fun setLocalMusicFolderUri(value: String) {
        localMusicFolderUri.value = value
        prefs.edit().putString(KEY_LOCAL_MUSIC_FOLDER_URI, value).apply()
    }

    fun setLocalMusicScanMode(value: LocalMusicScanMode) {
        localMusicScanMode.value = value
        if (this::prefs.isInitialized) {
            prefs.edit().putString(KEY_LOCAL_MUSIC_SCAN_MODE, value.name).apply()
        }
    }

    fun setLibraryScrollStyle(value: LibraryScrollStyle) {
        libraryScrollStyle.value = value
        if (this::prefs.isInitialized) {
            prefs.edit().putString(KEY_LIBRARY_SCROLL_STYLE, value.name).apply()
        }
    }

    fun setLocalMusicLayout(value: LocalMusicLayout) {
        localMusicLayout.value = value
        if (this::prefs.isInitialized) {
            prefs.edit().putString(KEY_LOCAL_MUSIC_LAYOUT, value.name).apply()
        }
    }

    fun setAppMode(value: AppMode) {
        appMode.value = value
        if (this::prefs.isInitialized) {
            prefs.edit().putString(KEY_APP_MODE, value.name).apply()
        }
    }

    fun setLocalMusicRespectNomedia(value: Boolean) {
        localMusicRespectNomedia.value = value
        if (this::prefs.isInitialized) {
            prefs.edit().putBoolean(KEY_LOCAL_MUSIC_RESPECT_NOMEDIA, value).apply()
        }
    }

    /**
     * Toggles whether [tabName] (`LocalFolderTab.name`) is visible in Local Music's menu and tabs.
     * Refuses to hide the final remaining category when [totalCategories] is known.
     */
    fun setLocalHubCategoryVisible(tabName: String, visible: Boolean, totalCategories: Int = 12) {
        if (tabName.isBlank()) return
        val current = localHubHiddenCategories.value
        val next = if (visible) {
            current - tabName
        } else {
            val candidate = current + tabName
            if (totalCategories > 0 && candidate.size >= totalCategories) current else candidate
        }
        if (next == current) return
        localHubHiddenCategories.value = next
        if (this::prefs.isInitialized) {
            prefs.edit().putStringSet(KEY_LOCAL_HUB_HIDDEN_CATEGORIES, next).apply()
        }
    }

    fun resetLocalHubCategories() {
        localHubHiddenCategories.value = emptySet()
        if (this::prefs.isInitialized) {
            prefs.edit().remove(KEY_LOCAL_HUB_HIDDEN_CATEGORIES).apply()
        }
    }

    fun setLocalMusicFolders(folders: List<LocalScanFolder>) {
        val cleaned = folders.distinctBy { "${it.isTreeUri}:${it.id}" }
        localMusicFolders.value = cleaned
        if (this::prefs.isInitialized) {
            val encoded = localFoldersJson.encodeToString(ListSerializer(LocalScanFolder.serializer()), cleaned)
            prefs.edit().putString(KEY_LOCAL_MUSIC_FOLDERS, encoded).apply()
        }
    }

    fun setLocalMusicExcludedFolders(folders: List<LocalScanFolder>) {
        val cleaned = folders.distinctBy { "${it.isTreeUri}:${it.id}" }
        localMusicExcludedFolders.value = cleaned
        if (this::prefs.isInitialized) {
            val encoded = localFoldersJson.encodeToString(ListSerializer(LocalScanFolder.serializer()), cleaned)
            prefs.edit().putString(KEY_LOCAL_MUSIC_EXCLUDED_FOLDERS, encoded).apply()
        }
    }

    fun addLocalMusicExcludedFolder(folder: LocalScanFolder) {
        setLocalMusicExcludedFolders(localMusicExcludedFolders.value + folder)
    }

    fun setLocalLegacyScanMode(value: LocalLegacyScanMode) {
        localLegacyScanMode.value = value
        if (this::prefs.isInitialized) {
            prefs.edit().putString(KEY_LOCAL_LEGACY_SCAN_MODE, value.name).apply()
        }
    }

    fun setLocalMusicMinDurationSec(seconds: Int) {
        val clamped = normalizeLocalMinDurationSec(seconds)
        localMusicMinDurationSec.value = clamped
        if (this::prefs.isInitialized) {
            prefs.edit().putInt(KEY_LOCAL_MUSIC_MIN_DURATION_SEC, clamped).apply()
        }
    }

    fun addIgnoredLocalSongUris(uris: Collection<String>) {
        val next = localMusicIgnoredUris.value + uris.filter { it.isNotBlank() }
        localMusicIgnoredUris.value = next
        if (this::prefs.isInitialized) {
            prefs.edit().putStringSet(KEY_LOCAL_MUSIC_IGNORED_URIS, next).apply()
        }
    }

    fun removeIgnoredLocalSongUri(uri: String) {
        val next = localMusicIgnoredUris.value - uri
        localMusicIgnoredUris.value = next
        if (this::prefs.isInitialized) {
            prefs.edit().putStringSet(KEY_LOCAL_MUSIC_IGNORED_URIS, next).apply()
        }
    }

    fun clearIgnoredLocalSongUris() {
        localMusicIgnoredUris.value = emptySet()
        if (this::prefs.isInitialized) {
            prefs.edit().remove(KEY_LOCAL_MUSIC_IGNORED_URIS).apply()
        }
    }

    fun setLocalTagOverride(uri: String, override: LocalTagOverride) {
        if (uri.isBlank()) return
        val next = localMusicTagOverrides.value + (uri to override)
        localMusicTagOverrides.value = next
        if (this::prefs.isInitialized) {
            val encoded = localFoldersJson.encodeToString(
                MapSerializer(String.serializer(), LocalTagOverride.serializer()),
                next,
            )
            prefs.edit().putString(KEY_LOCAL_MUSIC_TAG_OVERRIDES, encoded).apply()
        }
    }

    fun removeLocalTagOverrides(uris: Collection<String>) {
        if (uris.isEmpty()) return
        val next = localMusicTagOverrides.value - uris.toSet()
        localMusicTagOverrides.value = next
        if (this::prefs.isInitialized) {
            val encoded = localFoldersJson.encodeToString(
                MapSerializer(String.serializer(), LocalTagOverride.serializer()),
                next,
            )
            prefs.edit().putString(KEY_LOCAL_MUSIC_TAG_OVERRIDES, encoded).apply()
        }
    }

    fun markLocalAllFilesPromptShown() {
        localAllFilesPromptShown.value = true
        if (this::prefs.isInitialized) {
            prefs.edit().putBoolean(KEY_LOCAL_ALL_FILES_PROMPT_SHOWN, true).apply()
        }
    }

    private fun readTagOverrides(): Map<String, LocalTagOverride> {
        val raw = prefs.getString(KEY_LOCAL_MUSIC_TAG_OVERRIDES, null).orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            localFoldersJson.decodeFromString(
                MapSerializer(String.serializer(), LocalTagOverride.serializer()),
                raw,
            )
        }.getOrDefault(emptyMap())
    }

    /** Resets Local Music scan configuration back to the first-time opt-in screen. */
    fun resetLocalMusicConfig() {
        localMusicScanMode.value = LocalMusicScanMode.NOT_CONFIGURED
        localMusicFolders.value = emptyList()
        localMusicExcludedFolders.value = emptyList()
        localMusicFolderUri.value = ""
        localMusicIgnoredUris.value = emptySet()
        localMusicTagOverrides.value = emptyMap()
        if (this::prefs.isInitialized) {
            prefs.edit()
                .putString(KEY_LOCAL_MUSIC_SCAN_MODE, LocalMusicScanMode.NOT_CONFIGURED.name)
                .remove(KEY_LOCAL_MUSIC_FOLDERS)
                .remove(KEY_LOCAL_MUSIC_EXCLUDED_FOLDERS)
                .remove(KEY_LOCAL_MUSIC_IGNORED_URIS)
                .remove(KEY_LOCAL_MUSIC_TAG_OVERRIDES)
                .putString(KEY_LOCAL_MUSIC_FOLDER_URI, "")
                .apply()
        }
    }

    internal fun normalizeLocalMinDurationSec(seconds: Int): Int {
        val clamped = seconds.coerceIn(0, MAX_LOCAL_MIN_DURATION_SEC)
        return ((clamped + LOCAL_MIN_DURATION_STEP_SEC / 2) / LOCAL_MIN_DURATION_STEP_SEC) * LOCAL_MIN_DURATION_STEP_SEC
    }

    private fun readScanFolders(key: String): List<LocalScanFolder> {
        val raw = prefs.getString(key, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            localFoldersJson.decodeFromString(ListSerializer(LocalScanFolder.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    private fun migrateLegacyLocalMusicConfig(context: Context) {
        val legacyUri = prefs.getString(KEY_LOCAL_MUSIC_FOLDER_URI, "").orEmpty()
        val editor = prefs.edit()
        when {
            legacyUri.isNotBlank() -> {
                val label = com.argon.luvionxt.data.LocalMediaRepository.selectedFolderLabel(legacyUri) ?: legacyUri
                val migrated = listOf(
                    LocalScanFolder(
                        id = legacyUri,
                        isTreeUri = true,
                        label = label,
                        includeSubfolders = true,
                    ),
                )
                editor.putString(KEY_LOCAL_MUSIC_SCAN_MODE, LocalMusicScanMode.SPECIFIC_FOLDERS.name)
                editor.putString(
                    KEY_LOCAL_MUSIC_FOLDERS,
                    localFoldersJson.encodeToString(ListSerializer(LocalScanFolder.serializer()), migrated),
                )
            }
            File(context.filesDir, "local-music-index-v1.json").exists() ||
                File(context.filesDir, "local-music-index-v2.json").exists() -> {
                editor.putString(KEY_LOCAL_MUSIC_SCAN_MODE, LocalMusicScanMode.ALL_FOLDERS.name)
            }
            else -> {
                editor.putString(KEY_LOCAL_MUSIC_SCAN_MODE, LocalMusicScanMode.NOT_CONFIGURED.name)
            }
        }
        editor.apply()
    }

    private val localFoldersJson = Json { ignoreUnknownKeys = true }

    fun setWebDavUrl(value: String) {
        val normalized = value.trim().trimEnd('/')
        webdavUrl.value = normalized
        prefs.edit().putString(KEY_WEBDAV_URL, normalized).apply()
        publishWebDavAuth()
    }

    fun setWebDavUsername(value: String) {
        val normalized = value.trim()
        webdavUsername.value = normalized
        prefs.edit().putString(KEY_WEBDAV_USERNAME, normalized).apply()
        publishWebDavAuth()
    }

    /** Writes through to the encrypted store; pass "" to forget. */
    fun setWebDavPassword(value: String) {
        webdavPassword.value = value
        authStore.webdavPassword = value.ifEmpty { null }
        publishWebDavAuth()
    }

    fun clearWebDav() {
        setWebDavUrl("")
        setWebDavUsername("")
        setWebDavPassword("")
    }

    fun setSmbHost(value: String) {
        val normalized = value.trim()
        smbHost.value = normalized
        prefs.edit().putString(KEY_SMB_HOST, normalized).apply()
        publishSmbAuth()
    }

    fun setSmbShare(value: String) {
        val normalized = value.trim().trim('/')
        smbShare.value = normalized
        prefs.edit().putString(KEY_SMB_SHARE, normalized).apply()
        publishSmbAuth()
    }

    fun setSmbBasePath(value: String) {
        val normalized = value.trim().trim('/')
        smbBasePath.value = normalized
        prefs.edit().putString(KEY_SMB_BASE_PATH, normalized).apply()
        publishSmbAuth()
    }

    fun setSmbUsername(value: String) {
        val normalized = value.trim()
        smbUsername.value = normalized
        prefs.edit().putString(KEY_SMB_USERNAME, normalized).apply()
        publishSmbAuth()
    }

    /** Writes through to the encrypted store; pass "" to forget. */
    fun setSmbPassword(value: String) {
        smbPassword.value = value
        authStore.smbPassword = value.ifEmpty { null }
        publishSmbAuth()
    }

    fun clearSmb() {
        setSmbHost("")
        setSmbShare("")
        setSmbBasePath("")
        setSmbUsername("")
        setSmbPassword("")
    }

    private fun publishSmbAuth() {
        if (!this::prefs.isInitialized || !this::authStore.isInitialized) return
        com.argon.luvionxt.data.smb.SmbAuth.update(
            smbHost.value,
            smbShare.value,
            smbBasePath.value,
            smbUsername.value,
            smbPassword.value,
        )
    }

    private fun publishWebDavAuth() {
        if (!this::prefs.isInitialized || !this::authStore.isInitialized) return
        com.argon.luvionxt.data.webdav.WebDavAuth.update(
            webdavUrl.value,
            webdavUsername.value,
            webdavPassword.value,
        )
    }

    private fun readLocalMusicSort(key: String): LocalMusicSort =
        when (val saved = prefs.getString(key, null)) {
            // Date modified is no longer a library ordering. Keep upgrades deterministic
            // instead of silently treating the removed value as alphabetical.
            "DATE_MODIFIED" -> LocalMusicSort.DATE_ADDED
            else -> LocalMusicSort.entries.firstOrNull { it.name == saved } ?: LocalMusicSort.TITLE_ASC
        }

    private fun readLibraryViewType(key: String): LibraryViewType =
        prefs.getString(key, null)
            ?.let { saved -> LibraryViewType.entries.firstOrNull { it.name == saved } }
            ?: LibraryViewType.LIST

    /**
     * Pins or unpins [browseId], returning whether it is pinned afterwards.
     *
     * Pinning past [MAX_PINNED_PLAYLISTS] is refused rather than evicting the
     * oldest pin: a silent swap would mean a playlist someone pinned on purpose
     * disappears from the row without them ever having touched it, the moment
     * they pin a sixth. Unpinning always succeeds.
     */
    fun togglePinnedPlaylist(browseId: String): Boolean {
        val current = pinnedPlaylists.value
        val updated = when {
            browseId in current -> current - browseId
            current.size >= MAX_PINNED_PLAYLISTS -> return false
            else -> current + browseId
        }
        pinnedPlaylists.value = updated
        prefs.edit().putString(KEY_PINNED_PLAYLISTS, updated.joinToString(",")).apply()
        return browseId in updated
    }

    private fun readDetailSongSorts(): Map<String, SongSort> =
        parseDetailSongSorts(prefs.getString(KEY_DETAIL_SONG_SORTS, null))

    internal fun serializeDetailSongSorts(map: Map<String, SongSort>): String =
        Json.encodeToString(
            MapSerializer(String.serializer(), String.serializer()),
            map.mapValues { (_, sort) -> sort.name },
        )

    internal fun parseDetailSongSorts(raw: String?): Map<String, SongSort> {
        if (raw.isNullOrBlank()) return emptyMap()
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) {
            val decoded = runCatching {
                Json.decodeFromString(
                    MapSerializer(String.serializer(), String.serializer()),
                    trimmed,
                )
            }.getOrNull()
            if (decoded != null) {
                return decoded.mapNotNull { (id, name) ->
                    val sort = SongSort.entries.firstOrNull { it.name == name }
                    if (id.isBlank() || sort == null) null else id to sort
                }.toMap()
            }
        }
        // Legacy comma-separated `id=SORT` fallback.
        return trimmed.split(",")
            .mapNotNull { entry ->
                val eq = entry.lastIndexOf('=')
                if (eq <= 0) return@mapNotNull null
                val id = entry.substring(0, eq)
                val sort = SongSort.entries.firstOrNull { it.name == entry.substring(eq + 1) }
                if (id.isBlank() || sort == null) null else id to sort
            }
            .toMap()
    }

    private fun readPinnedPlaylists(): List<String> {
        val stored = prefs.getString(KEY_PINNED_PLAYLISTS, null) ?: return emptyList()
        return stored.split(",").filter { it.isNotBlank() }
    }

    /** Forgets the account: token and cached profile. */
    fun clearDiscordAccount() {
        setDiscordToken("")
        setDiscordAccount("", "", null)
    }

    // ── Backup ──────────────────────────────────────────────────────────────

    /**
     * Every stored preference, for an export.
     *
     * Read off the preference file wholesale rather than assembled from the
     * flows above, so a setting added in a later build is in the backup the day
     * it is added instead of the day somebody remembers to list it here. What is
     * *left out* is therefore the part worth stating explicitly, and it is
     * [SECRETS]: an export is a file the user is about to put in Drive or a
     * chat, and a scrobbler session key or an API secret in it is a credential
     * that has left the device in plain text. Signing back in after a restore is
     * a minute; a leaked session key is not recoverable at all.
     *
     * The Discord token is not here for the same reason and one more: it never
     * reaches this file. It lives in the encrypted store — see [AuthStore] — and
     * so does the YouTube cookie, which means neither can be exported by
     * accident.
     */
    fun exportPrefs(): Map<String, Any?> {
        if (!this::prefs.isInitialized) return emptyMap()
        return prefs.all.filterKeys { it !in SECRETS && it !in DEVICE_LOCAL }
    }

    /**
     * Replaces the preference file with [values] and re-reads it.
     *
     * A replace, not a merge: a partial restore leaves a device holding half of
     * one configuration and half of another, which is the one outcome nobody
     * asked for. Keys in [SECRETS] survive untouched — they were never in the
     * file being restored from, and clearing them would sign the user out of
     * services the backup has nothing to say about.
     */
    fun importPrefs(values: Map<String, Any?>) {
        if (!this::prefs.isInitialized) return
        val existing = prefs.all
        val kept = existing.filterKeys { it in SECRETS || it in DEVICE_LOCAL }
        val merged = LinkedHashMap<String, Any?>()
        merged.putAll(kept)
        val incoming = LinkedHashMap<String, Any?>()
        values.forEach { (key, value) ->
            if (key in SECRETS || key in DEVICE_LOCAL) return@forEach
            val prior = existing[key]
            val typeMatches = value != null && (
                prior == null || prior::class == value::class || (prior is Set<*> && value is Set<*>)
            )
            if (typeMatches) {
                incoming[key] = value
                merged[key] = value
            } else if (prior != null) {
                // Keep the existing value if an incoming fork key is malformed or mismatched.
                merged[key] = prior
            }
        }
        fun writeMap(entries: Map<String, Any?>) {
            prefs.edit().apply {
                clear()
                entries.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        is Long -> putLong(key, value)
                        is Float -> putFloat(key, value)
                        is String -> putString(key, value)
                        is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                        else -> Unit
                    }
                }
            }.apply()
        }
        writeMap(merged)
        try {
            reload()
        } catch (_: ClassCastException) {
            // On a fresh install, another fork may store a known key with a different primitive
            // type. Re-apply incoming keys individually and drop only the colliding ones.
            val safe = LinkedHashMap<String, Any?>(kept)
            writeMap(safe)
            for ((key, value) in incoming) {
                safe[key] = value
                writeMap(safe)
                if (runCatching { reload() }.isFailure) {
                    safe.remove(key)
                    existing[key]?.let { safe[key] = it }
                    writeMap(safe)
                }
            }
            runCatching { reload() }
        }
    }

    /**
     * Preferences an export must not carry — credentials, not configuration.
     * See [exportPrefs].
     */
    private val SECRETS = setOf(
        // Legacy keys kept excluded from backups so old credentials are never exported.
        "lastfm_session_key",
        "lastfm_api_key",
        "lastfm_secret",
        KEY_LISTENBRAINZ_TOKEN,
        KEY_SPOTIFY_SPDC_TOKEN,
    )

    /**
     * Preferences that describe *this device* rather than this configuration,
     * and so are neither exported nor overwritten by an import.
     *
     * [Downloads][com.argon.luvionxt.download.Downloads] keeps its record of
     * what is saved in this same preference file, and that record is a list of
     * files on this phone's storage. Carrying it into a backup would restore a
     * folder full of tracks that are not here; clearing it on import would leave
     * the files on disk with nothing pointing at them, which is worse — the
     * Downloads page would read as empty while the space stayed used.
     */
    private val DEVICE_LOCAL = setOf(
        "downloaded_tracks",
        "downloaded_tracks_metadata",
        "downloaded_track_copies",
        "downloaded_collections",
        "pending_download_jobs_v1",
        KEY_DOWNLOAD_FOLDER_URI,
        KEY_LOCAL_MUSIC_FOLDER_URI,
        KEY_LOCAL_MUSIC_SCAN_MODE,
        KEY_LOCAL_MUSIC_FOLDERS,
        KEY_LOCAL_MUSIC_EXCLUDED_FOLDERS,
        KEY_LAST_VERSION_CODE,
        KEY_ONBOARDING_COMPLETE,
        "unlock_fingerprint",
        "unlock_checked_at",
        "unlock_device_id",
        "telemetry_last_ping_ms",
        "telemetry_fallback_id",
        KEY_FORCE_DOLBY_ATMOS,
        KEY_LOCAL_ALL_FILES_PROMPT_SHOWN,
    )

    const val DEFAULT_LOCAL_MIN_DURATION_SEC = 30
    const val MAX_LOCAL_MIN_DURATION_SEC = 60
    const val LOCAL_MIN_DURATION_STEP_SEC = 5

    const val DEFAULT_CACHE_LIMIT_BYTES = 512L * 1024 * 1024
    const val MAX_CACHE_LIMIT_BYTES = 10L * 1024 * 1024 * 1024

    /** The cache limit with no ceiling: only free storage bounds it. */
    const val UNLIMITED_CACHE_LIMIT_BYTES = Long.MAX_VALUE

    const val MIN_LYRICS_OFFSET_MS = -5_000
    const val MAX_LYRICS_OFFSET_MS = 5_000

    const val DEFAULT_UPGRADE_LENGTH_SLACK_SECONDS = 5
    const val MIN_UPGRADE_LENGTH_SLACK_SECONDS = 0
    const val MAX_UPGRADE_LENGTH_SLACK_SECONDS = 10

    private const val DEFAULT_PERFORMANCE_REFRESH_RATE = 120

    private fun normalizePerformanceRefreshRate(value: Int): Int =
        value.takeIf { it in 50..240 } ?: DEFAULT_PERFORMANCE_REFRESH_RATE

    fun normalizeSignatureApiUrl(raw: String): String =
        raw.trim().trimEnd('/').take(500)

    private const val KEY_QUALITY_LEGACY = "audio_quality"
    private const val KEY_QUALITY_WIFI = "audio_quality_wifi"
    private const val KEY_QUALITY_CELLULAR = "audio_quality_cellular"
    private const val KEY_UPGRADE_LENGTH_SLACK_SECONDS = "upgrade_length_slack_seconds"
    private const val KEY_QUALITY_DOWNLOAD = "audio_quality_download"
    private const val KEY_WIFI_ONLY_DOWNLOADS = "wifi_only_downloads"
    private const val KEY_EXPORT_DOWNLOADS = "export_downloads"
    private const val KEY_DOWNLOAD_SAVE_MODE = "download_save_mode"
    private const val KEY_DOWNLOAD_FOLDER_URI = "download_folder_uri"
    private const val KEY_DOWNLOAD_TEMPLATE = "download_template"
    private const val KEY_DOWNLOAD_PLAYLIST_TEMPLATE = "download_playlist_template"
    private const val KEY_SYNC_DOWNLOADED_PLAYLISTS = "sync_downloaded_playlists"
    private const val KEY_DOWNLOAD_LIKED_SONGS = "download_liked_songs"
    private const val KEY_CROSSFADE = "crossfade_seconds"
    private const val KEY_PLAYBACK_FADE_MS = "playback_fade_ms"
    private const val KEY_SMART_FADE = "smart_fade_enabled"
    private const val KEY_AUTOMIX_ART_TRANSITION = "automix_art_transition"
    private const val KEY_AUTOMIX_MINI_ART_TRANSITION = "automix_mini_art_transition"
    private const val KEY_SLEEP_TIMER_FADE_OUT = "sleep_timer_fade_out"
    private const val KEY_AUTOMIX_PERFORMANCE_MODE = "automix_performance_mode"
    private const val KEY_SKIP_SILENCE = "skip_silence"
    private const val KEY_OUTPUT_PCM_MODE = "output_pcm_mode"
    private const val KEY_BIT_PERFECT_MODE = "bit_perfect_mode"
    private const val KEY_LAST_USB_DRIVER = "last_usb_bit_perfect_driver"
    private const val KEY_WIRED_HIRES_DRIVER = "wired_hires_driver"
    private const val KEY_USB_ALLOW_FIXED_VOLUME = "usb_allow_fixed_volume"
    private const val KEY_CONVERT_FOR_LIMITED_DAC = "convert_for_limited_dac"
    private const val KEY_LOUDNESS_NORMALIZATION = "loudness_normalization"
    private const val KEY_REPLAYGAIN_MODE = "replaygain_mode"
    private const val KEY_REPLAYGAIN_PREAMP_DB = "replaygain_preamp_db"
    private const val KEY_REPLAYGAIN_PREVENT_CLIPPING = "replaygain_prevent_clipping"
    private const val KEY_LOUDNESS_OFF_ON_SPEAKER = "loudness_off_on_speaker"
    private const val KEY_DOLBY_ATMOS = "dolby_atmos"
    private const val KEY_FORCE_DOLBY_ATMOS = "force_dolby_atmos"
    private const val KEY_ATMOS_FOLDED_MIGRATED = "dolby_atmos_folded_v1"
    private const val KEY_DIRECT_SOURCE_STREAM = "direct_source_stream"
    private const val KEY_SEAMLESS_QUALITY_UPGRADE = "seamless_quality_upgrade"
    private const val KEY_SPATIAL_AUDIO = "spatial_audio"
    private const val KEY_EQ_ENABLED = "equalizer_enabled"
    private const val KEY_EQ_MODE = "equalizer_mode"
    private const val KEY_EQ_TONE_X = "equalizer_tone_x"
    private const val KEY_EQ_TONE_Y = "equalizer_tone_y"
    private const val KEY_EQ_FOCUSED = "equalizer_focused"
    private const val KEY_EQ_BALANCE = "equalizer_balance"
    private const val KEY_EQ_BANDS = "equalizer_bands"
    private const val KEY_EQ_BANDS_LEGACY_7 = "equalizer_bands_legacy_7"
    private const val KEY_EQ_PREAMP_DB = "equalizer_preamp_db"
    private const val KEY_EQ_AUTO_PREAMP = "equalizer_auto_preamp"
    private const val KEY_EQ_LIMITER = "equalizer_limiter"
    private const val KEY_EQ_CUSTOM_PRESETS = "equalizer_custom_presets"
    private const val KEY_SPEED = "playback_speed"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_APP_FONT = "app_font"
    private const val KEY_AUTOPLAY = "autoplay"
    private const val KEY_SHUFFLE_ENABLED = "shuffle_enabled"
    private const val KEY_PLAY_RESETS_SHUFFLE = "play_resets_shuffle"
    private const val KEY_CONTINUE_NEXT_ALBUM = "continue_next_album"
    private const val KEY_REPEAT_MODE = "repeat_mode"
    private const val KEY_NERD_STATS = "show_nerd_stats"
    private const val KEY_BEST_PART = "show_best_part"
    private const val KEY_LISTEN_TOGETHER_BUTTON = "show_listen_together_button"
    private const val KEY_CACHE_LIMIT = "audio_cache_limit_bytes"
    private const val KEY_REDUCE_ANIMATION = "reduce_animation"
    private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
    private const val KEY_ONBOARDING_COMPLETE = "onboarding_complete"
    private const val KEY_HIGH_PERFORMANCE_MODE = "high_performance_mode"
    private const val KEY_PERFORMANCE_REFRESH_RATE = "performance_refresh_rate"
    private const val KEY_STOP_ON_TASK_REMOVED = "stop_on_task_removed"
    private const val KEY_HIDE_VOLUME_BAR = "hide_volume_bar"
    private const val KEY_HIDE_VINYL_VOLUME_BAR = "hide_vinyl_volume_bar"
    private const val KEY_HIDE_POSTER_VOLUME_BAR = "hide_poster_volume_bar"
    private const val KEY_POSTER_VISUALIZER = "poster_visualizer"
    private const val KEY_POSTER_INTERACTIVE_LYRICS = "poster_interactive_lyrics"
    private const val KEY_VINYL_LANDSCAPE_FULL_DISC = "vinyl_landscape_full_disc"
    private const val KEY_PER_SONG_LYRICS_OFFSETS = "per_song_lyrics_offsets"
    private const val KEY_HIDE_STATUS_BAR_IN_PLAYER = "hide_status_bar_in_player"
    private const val KEY_HIDE_SONG_STATUS = "hide_song_status"
    private const val KEY_HIDE_LYRICS_PREVIEW = "hide_lyrics_preview"
    private const val KEY_LYRICS_CARD_LOGO = "lyrics_card_logo"
    private const val KEY_SHOW_QUEUE_HISTORY = "show_queue_history"
    private const val KEY_SWIPE_TO_PLAY_NEXT = "swipe_to_play_next"
    private const val KEY_DONT_REPEAT_SUGGESTIONS = "dont_repeat_suggestions"
    private const val KEY_PREFER_MUSIC_ONLY = "prefer_music_only"
    private const val KEY_HIDE_RECENTS = "hide_recents"
    private const val KEY_HIDE_HOME_VIDEOS = "hide_home_videos"
    private const val KEY_HIDE_TOP_PICKS = "hide_top_picks"
    private const val KEY_HIDE_HOME_MOODS = "hide_home_moods"
    private const val KEY_SQUARE_VIDEO_THUMBNAILS = "square_video_thumbnails"
    private const val KEY_SMART_VERSION_ALIGNMENT = "smart_version_alignment"
    private const val KEY_REDUCE_BLUR = "reduce_dynamic_blur"
    private const val KEY_DISABLE_BLEND_EFFECTS = "disable_blend_effects"
    private const val KEY_LIQUID_GLASS = "liquid_glass"
    private const val KEY_GLASS_PERFORMANCE = "glass_performance"
    private const val KEY_PROGRESSIVE_BLUR = "progressive_blur"
    private const val KEY_LYRICS_BLUR = "lyrics_blur"
    private const val KEY_LYRICS_OFFSET_MS = "lyrics_offset_ms"
    private const val KEY_TRANSLATION_LANGUAGE = "translation_language"
    private const val KEY_AUTO_ROMANIZE_LYRICS = "auto_romanize_lyrics"
    private const val KEY_ANIMATED_CANVAS = "animated_canvas"
    private const val KEY_CANVAS_OVER_CELLULAR = "canvas_over_cellular"
    private const val KEY_DISABLE_SPOTIFY_CANVAS = "disable_spotify_canvas"
    private const val KEY_SPOTIFY_CANVAS_AUTO_HIDE = "spotify_canvas_auto_hide"
    private const val KEY_PRIORITIZE_SPOTIFY_CANVAS = "prioritize_spotify_canvas"
    private const val KEY_SIGNATURE_API_ENABLED = "signature_api_enabled"
    private const val KEY_SIGNATURE_API_URL = "signature_api_url"
    private const val KEY_FULL_BLEED_ARTWORK = "full_bleed_artwork"
    private const val KEY_FULL_BLEED_DETAIL_ARTWORK = "full_bleed_detail_artwork"
    private const val KEY_DETAIL_MESH_BACKGROUND = "detail_mesh_background"
    private const val KEY_NOW_PLAYING_LAYOUT = "now_playing_layout"
    private const val KEY_LYRICS_STYLE = "lyrics_style"
    private const val KEY_SHOW_TOTAL_DURATION = "show_total_duration"
    private const val KEY_PLAYER_THEME = "player_theme"
    private const val KEY_LEGACY_MESH_GRADIENT = "legacy_mesh_gradient"
    private const val KEY_LAST_PLAYER_SCREEN = "last_player_screen"
    private const val KEY_SYNCED_LYRICS = "synced_lyrics"
    private const val KEY_LYRICS_SOURCES = "lyrics_sources"
    private const val KEY_LYRICS_SOURCES_SEEN = "lyrics_sources_seen"
    private const val KEY_LYRICS_SOURCE_ORDER = "lyrics_source_order"
    private const val KEY_PAXSENIX_API_KEY = "paxsenix_api_key"
    private const val KEY_REPLAY_GENRES = "replay_genres"
    private const val KEY_FILTER_NON_MUSIC_AUDIO = "filter_non_music_audio"
    private const val KEY_SHOW_CACHE_FOLDER = "show_cache_folder"
    private const val KEY_LOCAL_MUSIC_SORT = "local_music_sort"
    private const val KEY_DOWNLOADED_MUSIC_SORT = "downloaded_music_sort"
    private const val KEY_LIBRARY_SORT = "library_sort"
    private const val KEY_DETAIL_SONG_SORTS = "detail_song_sorts"
    private const val KEY_LOCAL_MUSIC_VIEW_TYPE = "local_music_view_type"
    private const val KEY_DOWNLOADED_MUSIC_VIEW_TYPE = "downloaded_music_view_type"
    private const val KEY_LOCAL_MUSIC_FOLDER_URI = "local_music_folder_uri"
    private const val KEY_LOCAL_MUSIC_SCAN_MODE = "local_music_scan_mode"
    private const val KEY_LOCAL_MUSIC_FOLDERS = "local_music_folders"
    private const val KEY_LOCAL_MUSIC_EXCLUDED_FOLDERS = "local_music_excluded_folders"
    private const val KEY_LOCAL_LEGACY_SCAN_MODE = "local_legacy_scan_mode"
    private const val KEY_LOCAL_MUSIC_MIN_DURATION_SEC = "local_music_min_duration_sec"
    private const val KEY_LOCAL_MUSIC_IGNORED_URIS = "local_music_ignored_uris"
    private const val KEY_LOCAL_MUSIC_TAG_OVERRIDES = "local_music_tag_overrides"
    private const val KEY_LOCAL_ALL_FILES_PROMPT_SHOWN = "local_all_files_prompt_shown"
    private const val KEY_WEBDAV_URL = "webdav_url"
    private const val KEY_WEBDAV_USERNAME = "webdav_username"
    private const val KEY_SMB_HOST = "smb_host"
    private const val KEY_SMB_SHARE = "smb_share"
    private const val KEY_SMB_BASE_PATH = "smb_base_path"
    private const val KEY_SMB_USERNAME = "smb_username"
    private const val KEY_PINNED_PLAYLISTS = "pinned_playlists"

    private const val KEY_LISTENBRAINZ_ENABLED = "listenbrainz_enabled"
    private const val KEY_LISTENBRAINZ_TOKEN = "listenbrainz_token"
    private const val KEY_LISTENBRAINZ_PRIMARY_ARTIST_ONLY = "listenbrainz_primary_artist_only"
    private const val KEY_SPOTIFY_SPDC_TOKEN = "spotify_spdc_token"

    private const val KEY_DISCORD_USERNAME = "discord_username"
    private const val KEY_DISCORD_NAME = "discord_name"
    private const val KEY_DISCORD_AVATAR = "discord_avatar"
    private const val KEY_DISCORD_RPC_ENABLED = "discord_rpc_enabled"
    private const val KEY_DISCORD_USE_DETAILS = "discord_use_details"
    private const val KEY_DISCORD_SHOW_AUDIO_QUALITY = "discord_show_audio_quality"
    private const val KEY_DISCORD_ARTWORK_SOURCE = "discord_artwork_source"
    private const val KEY_DISCORD_ADVANCED_MODE = "discord_advanced_mode"
    private const val KEY_DISCORD_STATUS = "discord_status"
    private const val KEY_DISCORD_ACTIVITY_TYPE = "discord_activity_type"
    private const val KEY_DISCORD_ACTIVITY_NAME = "discord_activity_name"
    private const val KEY_DISCORD_BUTTON_1_TEXT = "discord_button_1_text"
    private const val KEY_DISCORD_BUTTON_1_VISIBLE = "discord_button_1_visible"
    private const val KEY_DISCORD_BUTTON_2_TEXT = "discord_button_2_text"
    private const val KEY_DISCORD_BUTTON_2_VISIBLE = "discord_button_2_visible"
    private const val KEY_DISCORD_INFO_DISMISSED = "discord_info_dismissed"
    private const val KEY_LAST_VERSION_CODE = "last_version_code"
    private const val KEY_LIBRARY_SCROLL_STYLE = "library_scroll_style"
    private const val KEY_LOCAL_MUSIC_LAYOUT = "local_music_layout"
    private const val KEY_LOCAL_HUB_HIDDEN_CATEGORIES = "local_hub_hidden_categories"
    private const val KEY_APP_MODE = "app_mode"
    private const val KEY_LOCAL_MUSIC_RESPECT_NOMEDIA = "local_music_respect_nomedia"
}



