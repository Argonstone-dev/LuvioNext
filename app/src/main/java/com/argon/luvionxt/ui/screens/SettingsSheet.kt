package com.argon.luvionxt.ui.screens

import com.argon.luvionxt.ui.icons.SfIcons
import com.argon.luvionxt.wear.WatchInstaller
import android.content.Context
import androidx.annotation.StringRes
import android.content.Intent
import android.media.AudioFormat
import android.media.audiofx.AudioEffect
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LightMode
import com.argon.luvionxt.data.settings.KeepScreenOnMode
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOff
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brightness4
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.MotionPhotosOff
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.WebAssetOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Wifi
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import com.argon.luvionxt.data.lyrics.translationLanguageName
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import com.argon.luvionxt.ui.components.IosSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.argon.luvionxt.data.model.HomeSections
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.abs
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import com.argon.luvionxt.ui.components.PillSegmentedControl
import com.argon.luvionxt.ui.components.isGlassSupported
import com.argon.luvionxt.ui.components.languageDisplayNameRes
import com.argon.luvionxt.ui.components.MessageState
import com.argon.luvionxt.ui.components.SearchField
import com.argon.luvionxt.ui.components.thumbnailBorder
import com.argon.luvionxt.ui.performance.resolvePerformanceRefreshRate
import com.argon.luvionxt.ui.performance.supportedPerformanceRefreshRates
import com.argon.luvionxt.data.model.Account
import com.argon.luvionxt.data.LocalMediaRepository
import com.argon.luvionxt.data.NerdStats
import com.argon.luvionxt.data.listentogether.ListenTogether
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.OutputPcmMode
import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.playback.AudioOutputStatus
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectDriver
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectOutput
import com.argon.luvionxt.playback.audio.bitperfect.DacMemory
import com.argon.luvionxt.data.settings.AutomixPerformanceMode
import com.argon.luvionxt.R
import com.argon.luvionxt.data.sources.DeviceCodecs
import com.argon.luvionxt.data.settings.AudioQuality
import com.argon.luvionxt.data.settings.DownloadQuality
import com.argon.luvionxt.data.settings.ThemeMode
import com.argon.luvionxt.data.settings.AppFont
import com.argon.luvionxt.data.settings.LyricsStyle
import com.argon.luvionxt.data.settings.NowPlayingLayout
import com.argon.luvionxt.data.settings.PlayerTheme
import com.argon.luvionxt.data.stats.Backup
import com.argon.luvionxt.playback.AudioCache
import com.argon.luvionxt.ui.player.LyricsStyleSample
import com.argon.luvionxt.ui.player.NowPlayingLayoutPicker
import com.argon.luvionxt.ui.player.lyricsStyleLabel
import com.argon.luvionxt.ui.player.nowPlayingLayoutLabel
import com.argon.luvionxt.ui.player.VinylAppearanceEditor
import com.argon.luvionxt.ui.player.fullBleedArtworkAvailable
import com.argon.luvionxt.data.AppDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import java.util.Locale

/**
 * Grouped settings, in the shape phones have taught people to expect: inset
 * cards of rows, a leading glyph per row, the current value on the right, and a
 * plain-language footer under any group whose effect isn't obvious from its
 * title. Anything with more than two choices opens a sheet rather than pushing
 * a row of chips into the layout.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    /** The window's width, for the gates that depend on it. */
    windowWidth: Dp,
    signedIn: Boolean,
    account: Account?,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onAccountScrobbling: () -> Unit,
    onEqualizer: () -> Unit,
    onOpenReplay: () -> Unit,
    /** Opens [DriveBackupScreen], under Backup and Restore. */
    onDriveBackup: () -> Unit,
    onLyricsSources: () -> Unit,
    onTranslationLanguage: () -> Unit,
    onSources: () -> Unit,
    onListenTogether: () -> Unit,
    onWearOs: () -> Unit,
    onSpotifyCanvasAuth: () -> Unit,
    onAppLanguage: () -> Unit,
    onEditSignatureApi: () -> Unit,
    /**
     * Asks before [mode] is turned on: it hands volume to the DAC at full
     * scale. Shown in the app's frosted alert, which needs the app's blur.
     */
    onConfirmBitPerfect: (BitPerfectMode) -> Unit,
    /** Asks before a DAC with no settable volume may play at full scale. */
    onConfirmFixedVolume: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    /**
     * The category this page is, or null for the main page — which lists the
     * categories rather than their rows, until something is typed into its
     * search field.
     */
    section: SettingsCategory? = null,
    /** Opens one category as a page of its own. */
    onOpenSection: (SettingsCategory) -> Unit = {},
    /** Opens a choice with more options than its row can show, as a page. */
    onOpenChoice: (SettingsChoiceKind) -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = rememberSettingsPrefs()
    with(prefs) {
    val liquidGlassSupported = isGlassSupported()
    val playingDolbyAtmos = playingFormat?.isDolbyAtmos == true
    val localOnly = appMode == com.argon.luvionxt.data.settings.AppMode.LOCAL_ONLY
    var showLocalFolderPicker by remember { mutableStateOf(false) }
    var confirmClearLocalLibrary by remember { mutableStateOf(false) }
    val currentDisplay = LocalView.current.display
    val supportedRefreshRates = remember(currentDisplay) {
        currentDisplay.supportedPerformanceRefreshRates()
    }
    val selectedPerformanceRefreshRate = remember(currentDisplay, performanceRefreshRate) {
        currentDisplay.resolvePerformanceRefreshRate(performanceRefreshRate)
    }

    LaunchedEffect(selectedPerformanceRefreshRate, performanceRefreshRate) {
        if (selectedPerformanceRefreshRate != performanceRefreshRate) {
            AppSettings.setPerformanceRefreshRate(selectedPerformanceRefreshRate)
        }
    }

    // Filters the rows below — see [SettingsSearch]. Blank shows everything,
    // exactly as if the field weren't there.
    // Saveable so a search survives a trip into one of the pages it found.
    var searchQuery by rememberSaveable { mutableStateOf("") }
    // What the last export or import did, shown on the row that did it rather
    // than as a toast: a backup is the one action here whose outcome nobody can
    // check by looking at the app afterwards. Held per direction, or an import's
    // result reports itself under the word "Export".
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var importStatus by remember { mutableStateOf<String?>(null) }
    var resetStatsStatus by remember { mutableStateOf<String?>(null) }
    var confirmImport by remember { mutableStateOf(false) }
    var confirmResetStats by remember { mutableStateOf(false) }
    var resetLocalHistoryChecked by remember { mutableStateOf(false) }
    var confirmClearSongCache by remember { mutableStateOf(false) }
    var confirmResetDacSettings by remember { mutableStateOf(false) }
    val dacAttached by BitPerfectOutput.dacAttached.collectAsStateWithLifecycle()
    val leadInChoice by BitPerfectOutput.leadInChoice.collectAsStateWithLifecycle()
    val reconnectOnRateChange by BitPerfectOutput.reconnectOnRateChange.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { BitPerfectOutput.refreshDacAttached(context) }
    // An unplug closes the question for good: it must not come back with the next DAC.
    LaunchedEffect(dacAttached) { if (!dacAttached) confirmResetDacSettings = false }
    var showPerformanceWarning by remember { mutableStateOf(false) }
    var showPerformanceConfirmation by remember { mutableStateOf(false) }
    val backupScope = rememberCoroutineScope()

    val batterySettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        showPerformanceConfirmation = true
    }
    val localMusicFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { folder ->
        if (folder == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                folder,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        AppSettings.setLocalMusicFolderUri(folder.toString())
    }

    /**
     * Both halves go through the system document picker rather than a path of
     * this app's own choosing. That is what puts the file somewhere the user can
     * actually find it — Drive, Files, a folder they already back up — and it
     * means neither direction needs a storage permission, since the grant
     * arrives with the document they picked.
     */
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { target ->
        if (target == null) return@rememberLauncherForActivityResult
        backupScope.launch {
            exportStatus = Backup.exportTo(context, target).fold(
                onSuccess = { months ->
                    context.getString(R.string.export_succeeded, context.countOfMonths(months))
                },
                onFailure = {
                    context.getString(R.string.export_failed, it.message ?: context.getString(R.string.unknown_error))
                },
            )
        }
    }
    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { source ->
        if (source == null) return@rememberLauncherForActivityResult
        backupScope.launch {
            importStatus = Backup.importFrom(context, source).fold(
                onSuccess = {
                    context.getString(R.string.import_succeeded, context.countOfMonths(it.months), it.from)
                },
                onFailure = {
                    context.getString(R.string.import_failed, it.message ?: context.getString(R.string.unknown_error))
                },
            )
        }
    }
    var showListenBrainzTokenDialog by remember { mutableStateOf(false) }
    val scrobbleScope = rememberCoroutineScope()

    val version = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.0"
    }

    // Made fresh on every pass rather than remembered: it tallies the rows
    // that answered to the query, and that tally has to start from zero each
    // time the query changes.
    //
    // A category page shows all of its rows, so it searches for nothing. The
    // main page searches every category at once: typed into, it lays out the
    // rows that answer from all of them, as the single page Settings once was.
    val search = SettingsSearch(if (section == null) searchQuery else "", inPage = section != null)
    val searching = section == null && searchQuery.isNotBlank()
    val hiddenLocalOnlyCategories = setOf(
        SettingsCategory.DOWNLOADS,
        SettingsCategory.CONTENT_PREFERENCES,
    )
    fun shows(category: SettingsCategory) =
        (!localOnly || category !in hiddenLocalOnlyCategories) && (section == category || searching)
    val watchAvailable = remember { WatchInstaller.available(context) }

    // What is left after a keystroke is a different list, and the offset the
    // last one was scrolled to means nothing in it.
    val scrollState = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
    var isFirstSearchComposition by remember { mutableStateOf(true) }
    LaunchedEffect(searchQuery) {
        if (isFirstSearchComposition) {
            // Skip the initial composition — on Activity recreation, and on
            // coming back from a page opened here: rememberSaveable already
            // restored the scroll position and the query it belongs to.
            isFirstSearchComposition = false
        } else {
            isFirstSearchComposition = false
            scrollState.scrollTo(0)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .padding(contentPadding),
    ) {
        SettingsPageTitle(stringResource(section?.title ?: R.string.settings))
        if (section == null) {
            SearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                onSubmit = {},
                placeholder = stringResource(R.string.settings_search_hint),
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
            )

            SearchableSettingsGroup(search) {
                val appModeTitle = stringResource(R.string.app_mode_title)
                row(appModeTitle, "offline", "local", "online", "mode", "streaming") {
                    Column {
                        SettingsRow(
                            icon = SfIcons.Tune,
                            title = appModeTitle,
                            subtitle = stringResource(R.string.app_mode_subtitle),
                        )
                        val modes = listOf(
                            com.argon.luvionxt.data.settings.AppMode.ONLINE_AND_LOCAL,
                            com.argon.luvionxt.data.settings.AppMode.LOCAL_ONLY,
                        )
                        SegmentedControl(
                            options = listOf(
                                stringResource(R.string.app_mode_online_local),
                                stringResource(R.string.app_mode_local_only),
                            ),
                            selectedIndex = modes.indexOf(appMode).coerceAtLeast(0),
                            onSelect = { AppSettings.setAppMode(modes[it]) },
                            modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                        )
                    }
                }
            }

            SearchableSettingsGroup(search) {
                val accountTitle = stringResource(R.string.account_integrations)
                // What the row opens is the scrobbling screen, so the services it
                // signs into are worth typing at this field even though none of
                // them is named on the row itself.
                row(accountTitle, "discord", "scrobbling", "last.fm", "listenbrainz") {
                    val avatarUrl = account?.thumbnailUrl?.takeIf { signedIn && !localOnly }
                    SettingsRow(
                        icon = SfIcons.Person,
                        iconContent = avatarUrl?.let { url ->
                            {
                                AsyncImage(
                                    model = url,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(ICON_SIZE).clip(CircleShape),
                                )
                            }
                        },
                        title = accountTitle,
                        subtitle = if (localOnly) {
                            if (AppSettings.scrobblingAvailable) {
                                "${stringResource(R.string.discord)} · ListenBrainz"
                            } else {
                                stringResource(R.string.discord)
                            }
                        } else {
                            account?.email?.takeIf { it.isNotBlank() }
                                ?: stringResource(if (signedIn) R.string.signed_in else R.string.not_signed_in)
                        },
                        onClick = onAccountScrobbling,
                    )
                }
                if (!localOnly) {
                    // Sits with the account rather than with Playback: a party is up to
                    // five signed-in people, and being signed in is the whole of what
                    // the row needs before it will do anything.
                    val listenTogetherTitle = stringResource(R.string.listen_together)
                    row(listenTogetherTitle, "jam", "party", "sync", "friends") {
                        SettingsRow(
                            icon = SfIcons.Groups,
                            title = listenTogetherTitle,
                            subtitle = party.code?.let {
                                stringResource(R.string.listen_together_in_party, it)
                            } ?: stringResource(R.string.listen_together_subtitle),
                            badge = party.members.size.takeIf { party.inParty && it > 1 }?.toString(),
                            onClick = onListenTogether,
                        )
                    }
                }
            }

            // The row that used to sit at the top of this group was called
            // "Lossless / HQ Audio" and toggled `SourceRegistry.setModuleEnabled` —
            // it switched the *module source* on and off, not lossless. Sources
            // above lists that as the module's own row now. Lossless itself is no
            // longer a setting at all — see
            // [SourceResolver.requestForNow][com.argon.luvionxt.data.sources.SourceResolver.requestForNow].
            SearchableSettingsGroup(
                search,
                header = stringResource(if (localOnly) R.string.source else R.string.audio_quality),
            ) {
                val sourceTitle = stringResource(R.string.source)
                val sourceSubtitle = if (localOnly) {
                    "${stringResource(R.string.webdav)} · ${stringResource(R.string.smb)}"
                } else {
                    stringResource(R.string.sources_subtitle)
                }
                row(
                    sourceTitle,
                    sourceSubtitle,
                    if (localOnly) "webdav" else "addon",
                    if (localOnly) "smb" else "lossless",
                ) {
                    SettingsRow(
                        icon = SfIcons.Extension,
                        title = sourceTitle,
                        subtitle = sourceSubtitle,
                        onClick = onSources,
                    )
                }
                // One line on purpose: it qualifies the row above rather than
                // being a setting of its own, so it reads as part of Sources.
                if (!localOnly) {
                val directSourceTitle = stringResource(R.string.direct_source_stream)
                // Drawn like the animated-cover cellular line: no icon, no divider.
                row(directSourceTitle, "addon", "direct", "prefetch", "read-ahead", divided = false) {
                    // Off for the length of a party: holding every fetch until a
                    // track is about to play would leave this phone behind the
                    // others at each sync — see [DirectSourceGate.isActive].
                    SettingsSubRow(
                        icon = SfIcons.Cloud,
                        title = directSourceTitle,
                        checked = directSourceStream && !party.inParty,
                        onCheckedChange = AppSettings::setDirectSourceStream,
                        subtitle = stringResource(R.string.direct_source_stream_in_party).takeIf { party.inParty },
                        enabled = !party.inParty,
                    )
                }
                row("Seamless Quality Upgrade", "quality", "upgrade", "crossfade", "gapless", divided = false) {
                    SettingsSubRow(
                        icon = SfIcons.Upgrade,
                        title = "Seamless Quality Upgrade",
                        checked = seamlessQualityUpgrade,
                        onCheckedChange = AppSettings::setSeamlessQualityUpgrade,
                        subtitle = "Keep music playing while a better addon stream is prepared. Exclusive DAC output stays Bit-Perfect.",
                    )
                }
                val onWifiTitle = stringResource(R.string.on_wifi)
                row(onWifiTitle, "wi-fi", "streaming quality") {
                    SettingsRow(
                        icon = SfIcons.Wifi,
                        title = onWifiTitle,
                        badge = stringResource(R.string.in_use).takeIf { metered == false },
                        value = wifiQuality.localizedLabel(),
                        onClick = { onOpenChoice(SettingsChoiceKind.AUDIO_QUALITY_WIFI) },
                    )
                }
                val onMobileDataTitle = stringResource(R.string.on_mobile_data)
                row(onMobileDataTitle, "cellular", "streaming quality") {
                    SettingsRow(
                        icon = SfIcons.SignalCellularAlt,
                        title = onMobileDataTitle,
                        badge = stringResource(R.string.in_use).takeIf { metered == true },
                        value = cellularQuality.localizedLabel(),
                        onClick = { onOpenChoice(SettingsChoiceKind.AUDIO_QUALITY_CELLULAR) },
                    )
                }
                // Sits with the quality ceilings rather than with Playback: it
                // decides which version of a track gets fetched, the same question
                // the two rows above answer, and not how one is played back.
                //
                // Greyed rather than hidden where the device can't decode E-AC-3.
                // A missing row reads as a feature the app doesn't have; a disabled
                // one with a reason under it is the difference between "BitChord
                // has no Atmos" and "this phone has no Dolby decoder", and only the
                // second is true. The stored preference is left untouched either
                // way — see [AppSettings.dolbyAtmos].
                val dolbyAtmosTitle = stringResource(R.string.dolby_atmos)
                row(dolbyAtmosTitle, "dolby", "atmos", "surround", "e-ac-3", "usb", "bitperfect", "addon", divided = false) {
                    SettingsRow(
                        iconPainter = painterResource(R.drawable.ic_dolby_atmos),
                        title = dolbyAtmosTitle,
                        subtitle = stringResource(R.string.dolby_atmos_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = dolbyAtmos,
                                onCheckedChange = AppSettings::setDolbyAtmos,
                            )
                        },
                        onClick = { AppSettings.setDolbyAtmos(!dolbyAtmos) },
                    )
                }
                }
            }

            // The categories, each a page of its own — until there is a query,
            // when their rows answer here instead (below).
            if (!searching) {
                SettingsCategoryList(localOnly = localOnly, onOpen = onOpenSection)
                if (watchAvailable) {
                    SettingsGroup {
                        WearOsSettingsRow(onClick = onWearOs)
                    }
                }
            }
            SupportDeveloperGroup(search)
        }

        // Its own group rather than rows bolted onto the two above, because a
        // download is not a third kind of connection. The ceilings answer "what
        // does this minute cost"; these answer "what am I keeping, and when may
        // it be fetched" — and those two questions only make sense read
        // together, which is what puts them side by side here.
        if (shows(SettingsCategory.DOWNLOADS)) SearchableSettingsGroup(search, header = stringResource(R.string.downloads)) {
            val downloadQualityTitle = stringResource(R.string.download_quality)
            row(downloadQualityTitle, "offline", "lossless") {
                SettingsRow(
                    icon = SfIcons.Download,
                    title = downloadQualityTitle,
                    subtitle = stringResource(R.string.download_quality_subtitle, downloadQuality.perTrack),
                    value = downloadQuality.localizedLabel(),
                    onClick = { onOpenChoice(SettingsChoiceKind.DOWNLOAD_QUALITY) },
                )
            }
            // Reads as part of Download quality above it, not as a setting
            // of its own — same treatment as Play animated cover over
            // cellular gets under Animated cover art.
            val downloadWifiOnlyTitle = stringResource(R.string.download_wifi_only)
            row(downloadWifiOnlyTitle, "wi-fi", "cellular", divided = false) {
                SettingsSubRow(
                    icon = SfIcons.Wifi,
                    title = downloadWifiOnlyTitle,
                    checked = wifiOnlyDownloads,
                    onCheckedChange = AppSettings::setWifiOnlyDownloads,
                    badge = stringResource(R.string.blocking).takeIf { wifiOnlyDownloads && metered == true },
                )
            }
            val saveToTitle = stringResource(R.string.download_save_to)
            row(saveToTitle, "music folder", "storage", "sd card", "folder", "private") {
                SettingsRow(
                    icon = SfIcons.Folder,
                    title = saveToTitle,
                    subtitle = stringResource(R.string.download_save_to_subtitle),
                    value = downloadSaveModeValueLabel(downloadSaveMode, downloadFolderUri),
                    onClick = { onOpenChoice(SettingsChoiceKind.DOWNLOAD_SAVE_TO) },
                )
            }
            val songTemplateTitle = stringResource(R.string.download_template_title)
            row(songTemplateTitle, "template", "folder", "naming", "album", "artist") {
                SettingsRow(
                    icon = SfIcons.FileUpload,
                    title = songTemplateTitle,
                    subtitle = downloadTemplate,
                    onClick = { onOpenChoice(SettingsChoiceKind.DOWNLOAD_TEMPLATE) },
                )
            }
            val playlistTemplateTitle = stringResource(R.string.download_playlist_template_title)
            row(playlistTemplateTitle, "playlist", "template", "folder", "naming") {
                SettingsRow(
                    icon = SfIcons.PlaylistPlay,
                    title = playlistTemplateTitle,
                    subtitle = downloadPlaylistTemplate,
                    onClick = { onOpenChoice(SettingsChoiceKind.DOWNLOAD_PLAYLIST_TEMPLATE) },
                )
            }
            val syncPlaylistsTitle = stringResource(R.string.sync_downloaded_playlists)
            row(syncPlaylistsTitle, "playlist", "new songs", "background", "automatic") {
                SettingsSubRow(
                    icon = SfIcons.PlaylistPlay,
                    title = syncPlaylistsTitle,
                    checked = syncDownloadedPlaylists,
                    onCheckedChange = AppSettings::setSyncDownloadedPlaylists,
                    subtitle = stringResource(R.string.sync_downloaded_playlists_subtitle),
                )
            }
            val downloadLikedTitle = stringResource(R.string.download_liked_songs)
            row(downloadLikedTitle, "liked", "favorites", "offline", "automatic") {
                SettingsSubRow(
                    icon = SfIcons.Heart,
                    title = downloadLikedTitle,
                    checked = downloadLikedSongs,
                    onCheckedChange = AppSettings::setDownloadLikedSongs,
                    subtitle = stringResource(R.string.download_liked_songs_subtitle),
                )
            }
        }

        if (shows(SettingsCategory.PLAYBACK)) {
            var advancedAudioExpanded by rememberSaveable { mutableStateOf(false) }
            val showAdvancedAudio = advancedAudioExpanded || searching
            SearchableSettingsGroup(
                search,
                header = stringResource(R.string.playback),
                footer = stringResource(R.string.bit_perfect_bypassed_footer).takeIf { bitPerfectReady },
            ) {
                val bitPerfectEnabled = bitPerfectMode != BitPerfectMode.OFF
                val bitPerfectTitle = stringResource(R.string.bit_perfect_output)
                row(bitPerfectTitle, "usb", "dac", "exclusive", "hi-res", "bitperfect") {
                    SettingsRow(
                        icon = SfIcons.Usb,
                        title = bitPerfectTitle,
                        subtitle = when {
                            !bitPerfectEnabled -> stringResource(R.string.bit_perfect_off_summary)
                            softwareVolume != null && bitPerfectStatus.driver == BitPerfectDriver.USB_DIRECT.label ->
                                stringResource(R.string.usb_volume_software_inexact)
                            bitPerfectStatus.dacOutputVerified || bitPerfectStatus.exclusiveOutputVerified ||
                                bitPerfectStatus.androidMixerOutputVerified ->
                                bitPerfectSubtitle(bitPerfectMode, bitPerfectStatus)
                            bitPerfectStatus.fallbackReason != null ->
                                bitPerfectSubtitle(bitPerfectMode, bitPerfectStatus)
                            outputStatus.deviceName.isNotBlank() ->
                                "${stringResource(R.string.bit_perfect_standard_output)} · ${outputStatus.deviceName}"
                            else -> bitPerfectSubtitle(bitPerfectMode, bitPerfectStatus)
                        },
                        trailing = {
                            IosSwitch(
                                checked = bitPerfectEnabled,
                                onCheckedChange = AppSettings::setBitPerfectEnabled,
                            )
                        },
                        onClick = { AppSettings.setBitPerfectEnabled(!bitPerfectEnabled) },
                    )
                }
                val hasVerifiedUsbHardwareVolume = dacVolume != null || usbHasHardwareVolume
                if ((fixedVolumeDevice != null || outputStatus.isUsb) && !hasVerifiedUsbHardwareVolume) {
                    val level = softwareVolume
                    val title = stringResource(R.string.dac_volume)
                    row(title, "volume", "usb", "dac", divided = false) {
                        if (level != null) {
                            SliderRow(
                                icon = SfIcons.VolumeUp,
                                title = title,
                                subtitle = stringResource(
                                    if (bitPerfectStatus.driver == BitPerfectDriver.USB_DIRECT.label) {
                                        R.string.usb_volume_software_active
                                    } else {
                                        R.string.dac_volume_software
                                    },
                                ),
                                value = "${(level * 100).toInt()}%",
                                sliderValue = level,
                                onSliderValue = { com.argon.luvionxt.playback.audio.bitperfect.DacVolume.set(it) },
                                valueRange = 0f..1f,
                                steps = 0,
                            )
                        } else {
                            SettingsRow(
                                icon = SfIcons.VolumeUp,
                                title = title,
                                subtitle = stringResource(when {
                                    bitPerfectStatus.driver == BitPerfectDriver.USB_DIRECT.label &&
                                        bitPerfectStatus.active -> R.string.usb_volume_fixed
                                    bitPerfectStatus.active -> R.string.usb_volume_android
                                    bitPerfectMode == BitPerfectMode.USB_DIRECT -> R.string.usb_volume_waiting
                                    else -> R.string.usb_volume_android
                                }),
                            )
                        }
                    }
                }
                if (bitPerfectMode == BitPerfectMode.USB_DIRECT && fixedVolumeDevice != null && !hasVerifiedUsbHardwareVolume) {
                    val title = stringResource(R.string.usb_software_volume)
                    row(title, "volume", "usb", "dac", divided = false) {
                        SettingsSubRow(
                            icon = SfIcons.VolumeUp,
                            title = title,
                            subtitle = stringResource(R.string.usb_software_volume_subtitle),
                            checked = softwareVolumeEnabled,
                            onCheckedChange = AppSettings::setUsbSoftwareVolume,
                        )
                    }
                }
                if (dacAttached) {
                    val resetDacTitle = stringResource(R.string.reset_dac_settings)
                    row(resetDacTitle, "usb", "dac", "volume", "reset", divided = false) {
                        SettingsRow(
                            icon = SfIcons.Usb,
                            title = resetDacTitle,
                            subtitle = stringResource(R.string.reset_dac_settings_subtitle),
                            onClick = { confirmResetDacSettings = true },
                            titleMaxLines = 2,
                        )
                    }
                }
                val advancedAudioTitle = stringResource(R.string.advanced_audio)
                val advancedChevronRotation by animateFloatAsState(
                    targetValue = if (showAdvancedAudio) 90f else 0f,
                    animationSpec = tween(durationMillis = if (reduceAnimation) 0 else 220),
                    label = "advancedAudioChevron",
                )
                row(
                    advancedAudioTitle,
                    "usb",
                    "driver",
                    "android 14",
                    "direct",
                    "headphone",
                    "jack",
                    "dap",
                    "hi-res",
                    "audiotrack",
                    "precision",
                    "pcm",
                    "bit depth",
                    "sample rate",
                    "dac",
                    "convert",
                    "resample",
                    "bitperfect",
                    "lead-in",
                    "rate",
                    "pop",
                    "silence",
                    "delay",
                    "start",
                ) {
                    SettingsRow(
                        icon = SfIcons.Tune,
                        title = advancedAudioTitle,
                        subtitle = stringResource(R.string.advanced_audio_subtitle),
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.rotate(advancedChevronRotation),
                            )
                        },
                        onClick = { advancedAudioExpanded = !advancedAudioExpanded },
                    )
                    AnimatedVisibility(
                        visible = showAdvancedAudio,
                        enter = if (reduceAnimation) EnterTransition.None else expandVertically(tween(220)) + fadeIn(tween(180)),
                        exit = if (reduceAnimation) ExitTransition.None else shrinkVertically(tween(200)) + fadeOut(tween(140)),
                    ) {
                        Column {
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                val usbDriverTitle = stringResource(R.string.usb_dac_driver)
                                SettingsRow(
                                    icon = SfIcons.Usb,
                                    title = usbDriverTitle,
                                    subtitle = stringResource(
                                        if (dacAttached) R.string.usb_dac_driver_subtitle else R.string.usb_dac_driver_default_subtitle,
                                    ),
                                )
                                val usbDrivers = listOf(BitPerfectMode.USB_ANDROID, BitPerfectMode.USB_DIRECT)
                                val usbDriverLabels = listOf(
                                    stringResource(R.string.usb_dac_driver_android_14),
                                    stringResource(R.string.usb_dac_driver_direct),
                                )
                                SegmentedControl(
                                    options = usbDriverLabels,
                                    selectedIndex = usbDrivers.indexOf(usbBitPerfectDriver).coerceAtLeast(0),
                                    onSelect = { BitPerfectOutput.chooseUsbDriver(context, usbDrivers[it]) },
                                    modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                                )
                            }
                            val reconnect = reconnectOnRateChange
                            if (bitPerfectEnabled && bitPerfectMode == BitPerfectMode.USB_DIRECT && reconnect != null) {
                                SettingsRow(
                                    icon = SfIcons.Usb,
                                    title = stringResource(R.string.sample_rate_switching),
                                    subtitle = stringResource(R.string.sample_rate_switching_subtitle),
                                )
                                SegmentedControl(
                                    options = listOf(
                                        stringResource(R.string.sample_rate_keep_dac),
                                        stringResource(R.string.sample_rate_reconnect),
                                    ),
                                    selectedIndex = if (reconnect) 1 else 0,
                                    onSelect = { BitPerfectOutput.chooseRateSwitching(context, it == 1) },
                                    modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                                )
                            }
                            val leadIn = leadInChoice
                            if (bitPerfectEnabled && leadIn != null) {
                                SettingsRow(
                                    icon = SfIcons.Usb,
                                    title = stringResource(R.string.lead_in_silence),
                                    subtitle = stringResource(R.string.lead_in_silence_subtitle),
                                )
                                val offLabel = stringResource(R.string.off)
                                SegmentedControl(
                                    options = DacMemory.LEAD_IN_CHOICES_MS.map { millis ->
                                        when {
                                            millis == 0 -> offLabel
                                            millis % 1_000 == 0 -> "${millis / 1_000} s"
                                            else -> "%.1f s".format(millis / 1_000f)
                                        }
                                    },
                                    selectedIndex = DacMemory.LEAD_IN_CHOICES_MS.indexOf(leadIn).coerceAtLeast(0),
                                    onSelect = {
                                        BitPerfectOutput.chooseLeadIn(context, DacMemory.LEAD_IN_CHOICES_MS[it])
                                    },
                                    modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                                )
                            }
                            val wiredHiResTitle = stringResource(R.string.wired_hires_output)
                            SettingsRow(
                                icon = SfIcons.VolumeUp,
                                title = wiredHiResTitle,
                                subtitle = stringResource(R.string.wired_hires_output_subtitle),
                            )
                            val wiredModes = listOf(
                                com.argon.luvionxt.data.settings.WiredHiResDriver.AUTO,
                                com.argon.luvionxt.data.settings.WiredHiResDriver.STANDARD_AUDIO_TRACK,
                            )
                            val wiredLabels = listOf(
                                stringResource(R.string.wired_hires_auto),
                                stringResource(R.string.wired_hires_standard),
                            )
                            SegmentedControl(
                                options = wiredLabels,
                                selectedIndex = wiredModes.indexOf(wiredHiResDriver).coerceAtLeast(0),
                                onSelect = { AppSettings.setWiredHiResDriver(wiredModes[it]) },
                                modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                            )
                            val outputPrecisionTitle = stringResource(R.string.output_precision)
                            BypassedByBitPerfect(bitPerfectReady) {
                                SettingsRow(
                                    icon = SfIcons.GraphicEq,
                                    title = outputPrecisionTitle,
                                    subtitle = when {
                                        bitPerfectStatus.dacOutputVerified || bitPerfectStatus.exclusiveOutputVerified ||
                                            bitPerfectStatus.androidMixerOutputVerified ->
                                            "${bitPerfectStatus.outputBits}-bit PCM · " +
                                                "${bitPerfectStatus.sampleRateHz / 1000.0} kHz · ${bitPerfectStatus.driver}"
                                        !bitPerfectStatus.active && outputStatus.actualEncoding != null ->
                                            listOfNotNull(
                                                AudioOutputStatus.encodingLabel(outputStatus),
                                                outputStatus.actualSampleRateHz?.let { "${it / 1000.0} kHz" },
                                                outputStatus.deviceName,
                                            ).joinToString(" · ")
                                        else -> stringResource(R.string.output_precision_subtitle)
                                    },
                                )
                                SegmentedControl(
                                    options = OutputPcmMode.entries.map(OutputPcmMode::label),
                                    selectedIndex = OutputPcmMode.entries.indexOf(outputPcmMode),
                                    onSelect = { AppSettings.setOutputPcmMode(OutputPcmMode.entries[it]) },
                                    modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                                )
                            }
                            if (bitPerfectEnabled && bitPerfectMode.isSupported) {
                                val convertTitle = stringResource(R.string.convert_for_limited_dac)
                                SettingsSubRow(
                                    icon = SfIcons.Tune,
                                    title = convertTitle,
                                    subtitle = stringResource(R.string.convert_for_limited_dac_subtitle),
                                    checked = convertForLimitedDac,
                                    onCheckedChange = AppSettings::setConvertForLimitedDac,
                                )
                            }
                        }
                    }
                }
                val loudnessTitle = stringResource(R.string.loudness_normalization)
            row(loudnessTitle, "loudness", "volume", "normalize", "replaygain", "lufs") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.VolumeUp,
                        title = loudnessTitle,
                        subtitle = stringResource(R.string.loudness_normalization_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = loudnessNormalization,
                                onCheckedChange = AppSettings::setLoudnessNormalization,
                            )
                        },
                        onClick = { AppSettings.setLoudnessNormalization(!loudnessNormalization) },
                    )
                }
            }
            // It only qualifies loudness normalization, so it follows that switch.
            if (loudnessNormalization) {
                val loudnessSpeakerTitle = stringResource(R.string.loudness_off_on_speaker)
                row(loudnessSpeakerTitle, "loudness", "speaker", "normalize", divided = false) {
                    BypassedByBitPerfect(bitPerfectReady) {
                        SettingsSubRow(
                            icon = SfIcons.VolumeOff,
                            title = loudnessSpeakerTitle,
                            subtitle = stringResource(R.string.loudness_off_on_speaker_subtitle),
                            checked = loudnessOffOnSpeaker,
                            onCheckedChange = AppSettings::setLoudnessOffOnSpeaker,
                            titleMaxLines = 2,
                        )
                    }
                }
            }
            val replayGainTitle = stringResource(R.string.replaygain_title)
            row(replayGainTitle, "replaygain", "gain", "preamp", "clipping", "local", "album", "track", "volume") {
                ReplayGainSettingsControls(bitPerfectReady = bitPerfectReady)
            }
            val playResetsShuffleTitle = stringResource(R.string.play_resets_shuffle)
            row(playResetsShuffleTitle, "shuffle", "play", "album", "playlist", "order") {
                SettingsRow(
                    icon = SfIcons.Tune,
                    title = playResetsShuffleTitle,
                    subtitle = stringResource(R.string.play_resets_shuffle_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = playResetsShuffle,
                            onCheckedChange = AppSettings::setPlayResetsShuffle,
                        )
                    },
                    onClick = { AppSettings.setPlayResetsShuffle(!playResetsShuffle) },
                    titleMaxLines = 2,
                )
            }
            val continueNextAlbumTitle = stringResource(R.string.continue_next_album)
            row(continueNextAlbumTitle, "album", "next", "continue", "autoplay", "queue", "advance") {
                SettingsRow(
                    icon = SfIcons.Album,
                    title = continueNextAlbumTitle,
                    subtitle = stringResource(R.string.continue_next_album_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = continueNextAlbum,
                            onCheckedChange = AppSettings::setContinueNextAlbum,
                        )
                    },
                    onClick = { AppSettings.setContinueNextAlbum(!continueNextAlbum) },
                    titleMaxLines = 2,
                )
            }
            // Automix decides its own length from each pair of tracks —
            // tempo, key, structure — so it replaces the manual slider rather
            // than needing it set to anything first.
            if (!smartFade) {
                val crossfadeTitle = stringResource(R.string.crossfade)
                row(crossfadeTitle, "fade", "gapless") {
                    BypassedByBitPerfect(bitPerfectReady) {
                        SliderRow(
                            icon = SfIcons.Waves,
                            title = crossfadeTitle,
                            subtitle = stringResource(R.string.crossfade_subtitle),
                            value = if (crossfade == 0) stringResource(R.string.off) else "${crossfade}s",
                            sliderValue = crossfade.toFloat(),
                            onSliderValue = { AppSettings.setCrossfadeSeconds(it.roundToInt()) },
                            valueRange = 0f..12f,
                            steps = 11,
                        )
                    }
                }
            }
            val playbackFadeTitle = stringResource(R.string.playback_fade)
            row(playbackFadeTitle, "fade", "play", "pause", "skip", "next", "previous") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SliderRow(
                        icon = SfIcons.Waves,
                        title = playbackFadeTitle,
                        subtitle = stringResource(R.string.playback_fade_subtitle),
                        value = if (playbackFadeMs == 0) stringResource(R.string.off) else "${playbackFadeMs} ms",
                        sliderValue = (playbackFadeMs / 100).toFloat(),
                        onSliderValue = { AppSettings.setPlaybackFadeMs(it.roundToInt() * 100) },
                        valueRange = 0f..10f,
                        steps = 9,
                    )
                }
            }
            val automixTitle = stringResource(R.string.automix)
            val artTransitionTitle = stringResource(R.string.automix_art_transition)
            val miniArtTransitionTitle = stringResource(R.string.automix_mini_art_transition)
            row(
                automixTitle, "crossfade", "smart fade", "mix",
                artTransitionTitle.takeIf { smartFade }, miniArtTransitionTitle.takeIf { smartFade },
            ) {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.AutoAwesome,
                        title = automixTitle,
                        subtitle = stringResource(
                            if (smartFade) R.string.automix_enabled_subtitle else R.string.automix_disabled_subtitle,
                        ),
                        trailing = {
                            IosSwitch(
                                checked = smartFade,
                                onCheckedChange = AppSettings::setSmartFadeEnabled,
                            )
                        },
                        onClick = { AppSettings.setSmartFadeEnabled(!smartFade) },
                    )
                    if (smartFade) {
                        val artwork by AppSettings.autoMixArtwork.collectAsStateWithLifecycle()
                        SettingsSubRow(
                            icon = SfIcons.Animation,
                            title = artTransitionTitle,
                            subtitle = stringResource(R.string.automix_art_transition_subtitle),
                            checked = artwork.artTransition,
                            onCheckedChange = AppSettings::setAutoMixArtTransition,
                            enabled = !bitPerfectReady,
                            subtitleEndPadding = 12.dp,
                        )
                        SettingsSubRow(
                            icon = SfIcons.Animation,
                            title = miniArtTransitionTitle,
                            subtitle = stringResource(R.string.automix_mini_art_transition_subtitle),
                            checked = artwork.miniPlayerTransition,
                            onCheckedChange = AppSettings::setAutoMixMiniPlayerTransition,
                            enabled = !bitPerfectReady,
                            titleMaxLines = 2,
                            subtitleEndPadding = 12.dp,
                        )
                    }
                }
            }
            val automixPerformanceTitle = stringResource(R.string.automix_performance)
            row(automixPerformanceTitle, "cpu", "battery") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.Tune,
                        title = automixPerformanceTitle,
                        subtitle = stringResource(R.string.automix_performance_subtitle),
                        value = automixPerformance.localizedLabel(),
                        onClick = { onOpenChoice(SettingsChoiceKind.AUTOMIX_PERFORMANCE) },
                    )
                }
            }
            val skipSilenceTitle = stringResource(R.string.skip_silence)
            row(skipSilenceTitle, "silence") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.VolumeOff,
                        title = skipSilenceTitle,
                        // Silence skipping is Media3's own processor, and
                        // `DefaultAudioSink.configure` appends that processor list
                        // only on its 16-bit branch — the float branch gets the
                        // format converter and nothing else. So on a float track
                        // this switch really does nothing, and the row says so
                        // rather than letting someone toggle it and wonder. The
                        // equaliser is unaffected: it runs upstream of that sink.
                        subtitle = if (outputStatus.actualEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                            stringResource(R.string.skip_silence_float_subtitle)
                        } else {
                            stringResource(R.string.skip_silence_subtitle)
                        },
                        trailing = {
                            IosSwitch(
                                checked = skipSilence,
                                onCheckedChange = AppSettings::setSkipSilence,
                            )
                        },
                        onClick = { AppSettings.setSkipSilence(!skipSilence) },
                    )
                }
            }
            val sleepTimerFadeOutTitle = stringResource(R.string.sleep_timer_fade_out)
            row(sleepTimerFadeOutTitle, "sleep", "timer", "fade") {
                SettingsRow(
                    icon = SfIcons.SleepTimer,
                    title = sleepTimerFadeOutTitle,
                    subtitle = stringResource(R.string.sleep_timer_fade_out_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = sleepTimerFadeOut,
                            onCheckedChange = AppSettings::setSleepTimerFadeOut,
                        )
                    },
                    onClick = { AppSettings.setSleepTimerFadeOut(!sleepTimerFadeOut) },
                )
            }
            val spatialAudioTitle = stringResource(R.string.spatial_audio)
            row(spatialAudioTitle, "surround", "3d") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.SurroundSound,
                        title = spatialAudioTitle,
                        // Widening a JOC stream would fight the object-based mix
                        // Dolby has already spatialized, so the service holds this
                        // off for the duration of an Atmos track — see
                        // `PlaybackService.applySpatialAudioEnabled`. Said on the
                        // row because the switch stays where the listener left it,
                        // and a switch reading "on" over an effect that is not
                        // running is the same silent lie the equaliser screen used
                        // to tell.
                        subtitle = if (playingDolbyAtmos) {
                            stringResource(R.string.spatial_audio_atmos_subtitle)
                        } else {
                            stringResource(R.string.spatial_audio_subtitle)
                        },
                        trailing = {
                            IosSwitch(
                                checked = spatialAudio,
                                onCheckedChange = AppSettings::setSpatialAudio,
                            )
                        },
                        onClick = { AppSettings.setSpatialAudio(!spatialAudio) },
                    )
                }
            }
            // The system panel is not listed here as well. A device with a
            // Dolby or Dirac panel has something BitChord cannot reproduce and
            // keeps its row — but one level in, at the foot of the equaliser
            // screen, rather than as a second equaliser entry alongside ours.
            val equalizerTitle = stringResource(R.string.equalizer)
            row(equalizerTitle, "eq", "bass", "treble") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = SfIcons.Tune,
                        title = equalizerTitle,
                        subtitle = stringResource(R.string.equalizer_subtitle),
                        onClick = onEqualizer,
                    )
                }
            }
        }
        }

        if (shows(SettingsCategory.CONTENT_PREFERENCES)) SearchableSettingsGroup(search, header = stringResource(R.string.content_preferences)) {
            val preferMusicOnlyTitle = stringResource(R.string.prefer_music_only)
            row(preferMusicOnlyTitle, "video", "audio", "music video", "convert", "song") {
                SettingsRow(
                    icon = SfIcons.Video,
                    title = preferMusicOnlyTitle,
                    subtitle = stringResource(R.string.prefer_music_only_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = preferMusicOnly,
                            onCheckedChange = AppSettings::setPreferMusicOnly,
                        )
                    },
                    onClick = { AppSettings.setPreferMusicOnly(!preferMusicOnly) },
                )
            }
            val hideHomeVideosTitle = stringResource(R.string.hide_home_videos)
            row(hideHomeVideosTitle, "video", "music video", "feed", "home") {
                SettingsRow(
                    icon = SfIcons.VisibilityOff,
                    title = hideHomeVideosTitle,
                    subtitle = stringResource(R.string.hide_home_videos_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = hideHomeVideos,
                            onCheckedChange = AppSettings::setHideHomeVideos,
                        )
                    },
                    onClick = { AppSettings.setHideHomeVideos(!hideHomeVideos) },
                )
            }
            val squareVideoThumbnailsTitle = stringResource(R.string.square_video_thumbnails)
            row(squareVideoThumbnailsTitle, "video", "thumbnail", "cover", "artwork", "player") {
                SettingsRow(
                    icon = SfIcons.Apps,
                    title = squareVideoThumbnailsTitle,
                    subtitle = stringResource(R.string.square_video_thumbnails_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = squareVideoThumbnails,
                            onCheckedChange = AppSettings::setSquareVideoThumbnails,
                        )
                    },
                    onClick = { AppSettings.setSquareVideoThumbnails(!squareVideoThumbnails) },
                )
            }
        }

        if (shows(SettingsCategory.APPEARANCE)) {
            SearchableSettingsGroup(search, header = stringResource(R.string.appearance)) {
                val themeTitle = stringResource(R.string.theme)
                row(themeTitle, "dark mode", "light mode") {
                    SettingsRow(icon = Icons.Rounded.Brightness4, title = themeTitle)
                    SegmentedControl(
                        options = ThemeMode.entries.map { it.localizedLabel() },
                        selectedIndex = ThemeMode.entries.indexOf(theme),
                        onSelect = { AppSettings.setThemeMode(ThemeMode.entries[it]) },
                        modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
                val keepScreenOnTitle = stringResource(R.string.keep_screen_on)
                row(keepScreenOnTitle, "awake", "sleep", "timeout", "display", "now playing", "screen") {
                    KeepScreenOnSettingsRow(keepScreenOnTitle)
                }
                val fontTitle = stringResource(R.string.font)
                row(fontTitle, "typeface", "sf pro", "legacy") {
                    SettingsRow(
                        icon = SfIcons.Font,
                        title = fontTitle,
                        subtitle = appFont.description(),
                        value = appFont.localizedLabel(),
                        onClick = { onOpenChoice(SettingsChoiceKind.FONT) },
                    )
                }
                val reduceAnimationTitle = stringResource(R.string.reduce_animation)
                row(reduceAnimationTitle, "motion") {
                    SettingsRow(
                        icon = SfIcons.MotionPhotosOff,
                        title = reduceAnimationTitle,
                        subtitle = stringResource(R.string.reduce_animation_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = reduceAnimation,
                                onCheckedChange = AppSettings::setReduceAnimation,
                            )
                        },
                        onClick = { AppSettings.setReduceAnimation(!reduceAnimation) },
                    )
                }
                val reduceDynamicBlurTitle = stringResource(R.string.reduce_dynamic_blur)
                row(reduceDynamicBlurTitle, "blur", "performance") {
                    SettingsRow(
                        icon = SfIcons.BlurOff,
                        title = reduceDynamicBlurTitle,
                        subtitle = stringResource(R.string.reduce_dynamic_blur_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = reduceDynamicBlur,
                                onCheckedChange = AppSettings::setReduceDynamicBlur,
                            )
                        },
                        onClick = { AppSettings.setReduceDynamicBlur(!reduceDynamicBlur) },
                    )
                }
                val disableBlendEffectsTitle = stringResource(R.string.disable_blend_effects)
                row(disableBlendEffectsTitle, "blend", "blending", "colour", "color", "tint", "player", "menu") {
                    SettingsRow(
                        icon = SfIcons.Gradient,
                        title = disableBlendEffectsTitle,
                        subtitle = stringResource(R.string.disable_blend_effects_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = disableBlendEffects,
                                onCheckedChange = AppSettings::setDisableBlendEffects,
                            )
                        },
                        onClick = { AppSettings.setDisableBlendEffects(!disableBlendEffects) },
                    )
                }
                val liquidGlassTitle = stringResource(R.string.liquid_glass)
                row(liquidGlassTitle, "glass", "blur") {
                    SettingsRow(
                        icon = SfIcons.AutoAwesome,
                        title = liquidGlassTitle,
                        subtitle = stringResource(
                            if (liquidGlassSupported) {
                                R.string.liquid_glass_subtitle
                            } else {
                                R.string.liquid_glass_unavailable
                            },
                        ),
                        enabled = liquidGlassSupported,
                        trailing = {
                            IosSwitch(
                                checked = liquidGlass,
                                onCheckedChange = AppSettings::setLiquidGlass,
                                enabled = liquidGlassSupported,
                            )
                        },
                        onClick = { AppSettings.setLiquidGlass(!liquidGlass) },
                    )
                }
                // One line each, like Direct Source Stream under Sources, and only
                // while Liquid Glass is on: they qualify the glass rather than standing
                // on their own. Progressive Blur has its own switch because it costs
                // frames of its own. Reduce dynamic blur turns it off.
                if (liquidGlass && liquidGlassSupported) {
                    val glassPerformanceTitle = stringResource(R.string.glass_performance)
                    row(glassPerformanceTitle, "glass", "performance", "refraction", "frosted", "lag", divided = false) {
                        SettingsSubRow(
                            icon = SfIcons.Performance,
                            title = glassPerformanceTitle,
                            checked = glassPerformance,
                            onCheckedChange = AppSettings::setGlassPerformance,
                        )
                    }
                    val progressiveBlurTitle = stringResource(R.string.progressive_blur)
                    row(progressiveBlurTitle, "blur", "status bar", "top", divided = false) {
                        SettingsSubRow(
                            icon = SfIcons.BlurOn,
                            title = progressiveBlurTitle,
                            checked = progressiveBlur,
                            onCheckedChange = AppSettings::setProgressiveBlur,
                        )
                    }
                }
                // Listed at every width: the page itself keeps the framed sleeve
                // wherever a square the window's width wouldn't fit — see
                // [ReleaseHeader].
                val fullScreenDetailCoverTitle = stringResource(R.string.full_screen_detail_cover)
                row(fullScreenDetailCoverTitle, "artwork", "album", "playlist", "cover") {
                    SettingsRow(
                        icon = SfIcons.Fullscreen,
                        title = fullScreenDetailCoverTitle,
                        subtitle = stringResource(R.string.full_screen_detail_cover_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = fullBleedDetailArtwork,
                                onCheckedChange = AppSettings::setFullBleedDetailArtwork,
                            )
                        },
                        onClick = { AppSettings.setFullBleedDetailArtwork(!fullBleedDetailArtwork) },
                    )
                }
                val detailMeshBackgroundTitle = stringResource(R.string.detail_mesh_background)
                row(detailMeshBackgroundTitle, "mesh", "artwork", "album", "artist", "gradient", "blend") {
                    SettingsRow(
                        icon = SfIcons.Gradient,
                        title = detailMeshBackgroundTitle,
                        subtitle = stringResource(R.string.detail_mesh_background_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = detailMeshBackground,
                                onCheckedChange = AppSettings::setDetailMeshBackground,
                            )
                        },
                        onClick = { AppSettings.setDetailMeshBackground(!detailMeshBackground) },
                    )
                }
                if (!localOnly) {
                    val artistSignaturesTitle = stringResource(R.string.artist_signatures)
                    row(artistSignaturesTitle, "signature", "artist", "logo") {
                        SettingsRow(
                            icon = SfIcons.Draw,
                            title = artistSignaturesTitle,
                            subtitle = stringResource(R.string.artist_signatures_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = signatureApiEnabled,
                                    onCheckedChange = AppSettings::setSignatureApiEnabled,
                                )
                            },
                            onClick = { AppSettings.setSignatureApiEnabled(!signatureApiEnabled) },
                        )
                    }
                    if (signatureApiEnabled) {
                        val signatureUrlTitle = stringResource(R.string.artist_signatures_url)
                        row(signatureUrlTitle, "signature", "api", "url", divided = false) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onEditSignatureApi)
                                    .padding(start = TEXT_INSET, end = ROW_INSET, top = 4.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = signatureApiUrl.ifBlank {
                                        stringResource(R.string.artist_signatures_unconfigured)
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.width(16.dp))
                                Chevron()
                            }
                        }
                    }
                    val homeTitle = stringResource(R.string.home)
                    row(homeTitle, "carousel", "recommendations", "shelves", "home", "trending", "quick picks") {
                        SettingsRow(
                            icon = SfIcons.AutoAwesome,
                            title = homeTitle,
                            onClick = { onOpenChoice(SettingsChoiceKind.HOME) },
                        )
                    }
                }
                val layoutTitle = stringResource(R.string.now_playing_layout)
                row(layoutTitle, "player", "skin", "vinyl", "poster", "default") {
                    SettingsRow(
                        icon = SfIcons.Appearance,
                        title = layoutTitle,
                        subtitle = nowPlayingLayoutLabel(nowPlayingLayout),
                        onClick = { onOpenChoice(SettingsChoiceKind.NOW_PLAYING_LAYOUT) },
                    )
                }
                if (searching) {
                    val defaultOptions = buildList {
                        add(R.string.full_screen_cover_art to listOf("artwork", "cover", "player", "default"))
                        add(R.string.player_theme to listOf("theme", "player", "default"))
                        if (!localOnly) {
                            add(R.string.animated_cover_art to listOf("canvas", "video", "spotify", "default"))
                            add(R.string.integrate_spotify_canvas to listOf("spotify", "canvas", "default"))
                            add(R.string.animated_cover_cellular to listOf("canvas", "cellular", "mobile data", "default"))
                            add(R.string.spotify_canvas_auto_hide to listOf("spotify", "canvas", "auto hide", "default"))
                        }
                    }
                    for ((option, keywords) in defaultOptions) {
                        val label = stringResource(option)
                        row(label, *keywords.toTypedArray()) {
                            SettingsRow(
                                icon = SfIcons.Appearance,
                                title = label,
                                subtitle = nowPlayingLayoutLabel(NowPlayingLayout.DEFAULT),
                                onClick = {
                                    if (option == R.string.integrate_spotify_canvas) {
                                        onSpotifyCanvasAuth()
                                    } else {
                                        onOpenChoice(SettingsChoiceKind.DEFAULT_LAYOUT_SETTINGS)
                                    }
                                },
                            )
                        }
                    }
                    val vinylTitle = stringResource(R.string.vinyl_appearance)
                    row(vinylTitle, "vinyl", "record", "color", "finish", "disc", "pinwheel", "gold") {
                        SettingsRow(
                            icon = SfIcons.Appearance,
                            title = vinylTitle,
                            subtitle = nowPlayingLayoutLabel(NowPlayingLayout.VINYL),
                            onClick = { onOpenChoice(SettingsChoiceKind.VINYL_APPEARANCE) },
                        )
                    }
                    val posterVisTitle = stringResource(R.string.poster_visualizer)
                    row(posterVisTitle, "poster", "visualizer", "bars", "equalizer", "spectrum") {
                        SettingsRow(
                            icon = SfIcons.Appearance,
                            title = posterVisTitle,
                            subtitle = nowPlayingLayoutLabel(NowPlayingLayout.POSTER),
                            onClick = { onOpenChoice(SettingsChoiceKind.POSTER_LAYOUT_SETTINGS) },
                        )
                    }
                    val posterInteractiveLyricsTitle = stringResource(R.string.poster_interactive_lyrics)
                    row(posterInteractiveLyricsTitle, "poster", "interactive", "lyrics", "animated", "spotlight") {
                        SettingsRow(
                            icon = SfIcons.AutoAwesome,
                            title = posterInteractiveLyricsTitle,
                            subtitle = nowPlayingLayoutLabel(NowPlayingLayout.POSTER),
                            onClick = { onOpenChoice(SettingsChoiceKind.POSTER_LAYOUT_SETTINGS) },
                        )
                    }
                    for ((layout, page) in listOf(
                        NowPlayingLayout.DEFAULT to SettingsChoiceKind.DEFAULT_LAYOUT_SETTINGS,
                        NowPlayingLayout.VINYL to SettingsChoiceKind.VINYL_LAYOUT_SETTINGS,
                        NowPlayingLayout.POSTER to SettingsChoiceKind.POSTER_LAYOUT_SETTINGS,
                    )) {
                        val label = stringResource(R.string.hide_volume_bar)
                        val skin = nowPlayingLayoutLabel(layout)
                        row(label, skin, "$label $skin", "$skin $label", "volume") {
                            SettingsRow(
                                icon = SfIcons.VolumeOff,
                                title = label,
                                subtitle = skin,
                                onClick = { onOpenChoice(page) },
                            )
                        }
                    }
                }
                val showTotalDurationTitle = stringResource(R.string.show_total_duration)
                row(showTotalDurationTitle, "seek bar", "remaining time", "duration", "song length") {
                    SettingsRow(
                        icon = SfIcons.Clock,
                        title = showTotalDurationTitle,
                        subtitle = stringResource(R.string.show_total_duration_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = showTotalDuration,
                                onCheckedChange = AppSettings::setShowTotalDuration,
                            )
                        },
                        onClick = { AppSettings.setShowTotalDuration(!showTotalDuration) },
                    )
                }
                val syncedLyricsTitle = stringResource(R.string.synced_lyrics)
                // Carries the keywords of the rows that only appear once it is on,
                // so searching "lrclib" or "translation" while off still finds the toggle.
                row(syncedLyricsTitle, "lyrics", "translation", "lrclib", "poster") {
                    SettingsRow(
                        icon = SfIcons.Notes,
                        title = syncedLyricsTitle,
                        subtitle = stringResource(R.string.synced_lyrics_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = syncedLyrics,
                                onCheckedChange = AppSettings::setSyncedLyrics,
                            )
                        },
                        onClick = { AppSettings.setSyncedLyrics(!syncedLyrics) },
                    )
                }
                if (syncedLyrics) {
                    val hideLyricsTitle = stringResource(R.string.hide_lyrics_preview)
                    row(hideLyricsTitle, "lyrics", "hide", "preview") {
                        SettingsRow(
                            icon = SfIcons.VisibilityOff,
                            title = hideLyricsTitle,
                            subtitle = stringResource(R.string.hide_lyrics_preview_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = hideLyricsPreview,
                                    onCheckedChange = AppSettings::setHideLyricsPreview,
                                )
                            },
                            onClick = { AppSettings.setHideLyricsPreview(!hideLyricsPreview) },
                        )
                    }
                }
                val lyricsStyleTitle = stringResource(R.string.lyrics_style)
                row(lyricsStyleTitle, "lyrics", "motion", "karaoke") {
                    SettingsRow(
                        icon = SfIcons.MusicNote,
                        title = lyricsStyleTitle,
                        subtitle = lyricsStyleLabel(lyricsStyle),
                        onClick = { onOpenChoice(SettingsChoiceKind.LYRICS_STYLE) },
                    )
                }
                // Nothing to choose between while the feature is off, and the
                // sources are third-party services being reached on the user's
                // connection — which is the part worth being able to narrow.
                if (syncedLyrics) {
                    val lyricsBlurTitle = stringResource(R.string.blur_unfocused_lyrics)
                    row(lyricsBlurTitle, "lyrics", "blur") {
                        SettingsRow(
                            icon = SfIcons.BlurOn,
                            title = lyricsBlurTitle,
                            subtitle = stringResource(R.string.blur_unfocused_lyrics_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = lyricsBlur,
                                    onCheckedChange = AppSettings::setLyricsBlur,
                                )
                            },
                            onClick = { AppSettings.setLyricsBlur(!lyricsBlur) },
                        )
                    }
                    val lyricsSourcesTitle = stringResource(R.string.lyrics_sources)
                    row(lyricsSourcesTitle, "lyrics", "lrclib") {
                        SettingsRow(
                            icon = SfIcons.Language,
                            title = lyricsSourcesTitle,
                            subtitle = lyricsSources
                                .sortedBy { it.ordinal }
                                .joinToString(", ") { it.label }
                                .ifEmpty { stringResource(R.string.no_lyrics_sources_enabled) },
                            trailing = { Chevron() },
                            onClick = onLyricsSources,
                        )
                    }
                    val translationLanguageTitle = stringResource(R.string.translation_language)
                    row(translationLanguageTitle, "lyrics", "translate") {
                        SettingsRow(
                            icon = SfIcons.Translate,
                            title = translationLanguageTitle,
                            subtitle = if (translationLanguage.isBlank()) {
                                stringResource(R.string.translation_language_subtitle)
                            } else {
                                translationLanguageName(
                                    translationLanguage,
                                    AppCompatDelegate.getApplicationLocales().get(0) ?: Locale.getDefault(),
                                )
                            },
                            trailing = { Chevron() },
                            onClick = onTranslationLanguage,
                        )
                    }
                    val autoRomanizeTitle = stringResource(R.string.auto_romanize_lyrics)
                    row(autoRomanizeTitle, "lyrics", "romanize", "pronunciation") {
                        SettingsRow(
                            icon = SfIcons.Language,
                            title = autoRomanizeTitle,
                            subtitle = stringResource(R.string.auto_romanize_lyrics_subtitle),
                            trailing = {
                                IosSwitch(
                                    checked = autoRomanizeLyrics,
                                    onCheckedChange = AppSettings::setAutoRomanizeLyrics,
                                )
                            },
                            onClick = { AppSettings.setAutoRomanizeLyrics(!autoRomanizeLyrics) },
                        )
                    }
                }
            }
        }

        if (shows(SettingsCategory.PERFORMANCE)) SearchableSettingsGroup(search, header = stringResource(R.string.performance)) {
            val highPerformanceModeTitle = stringResource(R.string.high_performance_mode)
            row(highPerformanceModeTitle, "frame rate", "refresh rate", "hz", "battery", "smooth") {
                SettingsRow(
                    icon = SfIcons.Performance,
                    title = highPerformanceModeTitle,
                    subtitle = if (highPerformanceMode) {
                        stringResource(R.string.high_performance_active, selectedPerformanceRefreshRate)
                    } else {
                        stringResource(R.string.high_performance_subtitle)
                    },
                    trailing = {
                        IosSwitch(
                            checked = highPerformanceMode,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    showPerformanceWarning = true
                                } else {
                                    AppSettings.setHighPerformanceMode(false)
                                }
                            },
                        )
                    },
                    onClick = {
                        if (highPerformanceMode) {
                            AppSettings.setHighPerformanceMode(false)
                        } else {
                            showPerformanceWarning = true
                        }
                    },
                )
            }
            if (highPerformanceMode) {
                val refreshRateTitle = stringResource(R.string.refresh_rate)
                row(refreshRateTitle, "hz", "frame rate") {
                    SettingsRow(
                        icon = SfIcons.FrameRate,
                        title = refreshRateTitle,
                    )
                    SegmentedControl(
                        options = supportedRefreshRates.map { "$it Hz" },
                        selectedIndex = supportedRefreshRates.indexOf(selectedPerformanceRefreshRate),
                        onSelect = { index ->
                            AppSettings.setPerformanceRefreshRate(supportedRefreshRates[index])
                        },
                        modifier = Modifier.padding(
                            start = TEXT_INSET,
                            end = ROW_INSET,
                            bottom = 14.dp,
                        ),
                    )
                }
            }
        }

        if (shows(SettingsCategory.LOCAL_MUSIC)) SearchableSettingsGroup(search, header = stringResource(R.string.local_music)) {
            val localMusicFolderTitle = stringResource(R.string.local_music_folder)
            val folderSummary = when (localMusicScanMode) {
                com.argon.luvionxt.data.settings.LocalMusicScanMode.NOT_CONFIGURED ->
                    stringResource(R.string.local_not_scanned_yet)
                com.argon.luvionxt.data.settings.LocalMusicScanMode.ALL_FOLDERS ->
                    stringResource(R.string.all_audio_folders)
                com.argon.luvionxt.data.settings.LocalMusicScanMode.SPECIFIC_FOLDERS -> when (localMusicFolders.size) {
                    0 -> stringResource(R.string.local_no_folders_selected)
                    1 -> localMusicFolders.first().label
                    else -> stringResource(R.string.local_start_scan_folders, localMusicFolders.size)
                }
            }
            row(localMusicFolderTitle, "folder", "offline", "files", "sd", "usb", "ssd") {
                SettingsRow(
                    icon = SfIcons.Folder,
                    title = localMusicFolderTitle,
                    subtitle = folderSummary,
                    onClick = { showLocalFolderPicker = true },
                )
            }
            val legacyScanTitle = stringResource(R.string.local_legacy_scan_title)
            val internalLabel = stringResource(R.string.local_storage_internal)
            val legacyModeLabel = when (localLegacyScanMode) {
                com.argon.luvionxt.data.settings.LocalLegacyScanMode.AUTO -> stringResource(R.string.local_legacy_scan_auto)
                com.argon.luvionxt.data.settings.LocalLegacyScanMode.ENABLED -> stringResource(R.string.local_legacy_scan_enabled)
                com.argon.luvionxt.data.settings.LocalLegacyScanMode.DISABLED -> stringResource(R.string.local_legacy_scan_disabled)
            }
            val detectedSummary = remember(localLegacyScanMode, internalLabel) {
                com.argon.luvionxt.data.LocalStorageVolumes.readableVolumeSummary(context, internalLabel)
            }
            val legacyActive = remember(localLegacyScanMode) {
                com.argon.luvionxt.data.LocalStorageVolumes.shouldUseLegacyScan(context, localLegacyScanMode)
            }
            val legacySubtitle = if (legacyActive && detectedSummary != null) {
                stringResource(R.string.local_legacy_scan_subtitle_detected, legacyModeLabel, detectedSummary)
            } else {
                stringResource(R.string.local_legacy_scan_subtitle_standard, legacyModeLabel)
            }
            row(legacyScanTitle, "legacy", "external", "ssd", "sd", "usb", "car", "storage") {
                SettingsRow(
                    icon = SfIcons.Storage,
                    title = legacyScanTitle,
                    subtitle = legacySubtitle,
                    onClick = {
                        val next = when (localLegacyScanMode) {
                            com.argon.luvionxt.data.settings.LocalLegacyScanMode.AUTO ->
                                com.argon.luvionxt.data.settings.LocalLegacyScanMode.ENABLED
                            com.argon.luvionxt.data.settings.LocalLegacyScanMode.ENABLED ->
                                com.argon.luvionxt.data.settings.LocalLegacyScanMode.DISABLED
                            com.argon.luvionxt.data.settings.LocalLegacyScanMode.DISABLED ->
                                com.argon.luvionxt.data.settings.LocalLegacyScanMode.AUTO
                        }
                        AppSettings.setLocalLegacyScanMode(next)
                    },
                )
            }
            val localLayoutTitle = stringResource(R.string.local_music_layout)
            row(localLayoutTitle, "local", "menu", "tabs", "pills", "hub", "layout") {
                Column {
                    SettingsRow(
                        icon = SfIcons.Tune,
                        title = localLayoutTitle,
                        subtitle = stringResource(R.string.local_music_layout_subtitle),
                    )
                    val layouts = listOf(
                        com.argon.luvionxt.data.settings.LocalMusicLayout.HUB,
                        com.argon.luvionxt.data.settings.LocalMusicLayout.TABS,
                    )
                    SegmentedControl(
                        options = listOf(
                            stringResource(R.string.local_music_layout_hub),
                            stringResource(R.string.local_music_layout_tabs),
                        ),
                        selectedIndex = layouts.indexOf(localMusicLayout).coerceAtLeast(0),
                        onSelect = { AppSettings.setLocalMusicLayout(layouts[it]) },
                        modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
            }
            val filterNonMusicAudioTitle = stringResource(R.string.filter_non_music_audio)
            val scrollStyleTitle = stringResource(R.string.library_scroll_style_title)
            row(scrollStyleTitle, "scroll", "bar", "alphabet", "index", "fast", "a-z") {
                Column {
                    SettingsRow(
                        icon = SfIcons.Tune,
                        title = scrollStyleTitle,
                        subtitle = stringResource(R.string.library_scroll_style_subtitle),
                    )
                    val styles = listOf(
                        com.argon.luvionxt.data.settings.LibraryScrollStyle.ALPHABET,
                        com.argon.luvionxt.data.settings.LibraryScrollStyle.SCROLL_BAR,
                    )
                    SegmentedControl(
                        options = listOf(
                            stringResource(R.string.library_scroll_style_alphabet),
                            stringResource(R.string.library_scroll_style_bar),
                        ),
                        selectedIndex = styles.indexOf(libraryScrollStyle).coerceAtLeast(0),
                        onSelect = { AppSettings.setLibraryScrollStyle(styles[it]) },
                        modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
            }
            row(filterNonMusicAudioTitle, "podcast", "recording", "voice") {
                SettingsRow(
                    icon = SfIcons.FilterAlt,
                    title = filterNonMusicAudioTitle,
                    subtitle = stringResource(R.string.filter_non_music_audio_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = filterNonMusicAudio,
                            onCheckedChange = AppSettings::setFilterNonMusicAudio,
                        )
                    },
                    onClick = { AppSettings.setFilterNonMusicAudio(!filterNonMusicAudio) },
                )
            }
            if (filterNonMusicAudio) {
                val minDurTitle = stringResource(R.string.local_min_duration_title)
                val minDurLabel = if (localMusicMinDurationSec == 0) {
                    stringResource(R.string.local_min_duration_off)
                } else {
                    stringResource(R.string.local_min_duration_seconds, localMusicMinDurationSec)
                }
                row(minDurTitle, "duration", "short", "tolerance", "seconds", "recording") {
                    SliderRow(
                        icon = SfIcons.Clock,
                        title = minDurTitle,
                        subtitle = minDurLabel,
                        value = if (localMusicMinDurationSec == 0) {
                            stringResource(R.string.local_min_duration_off)
                        } else {
                            "${localMusicMinDurationSec}s"
                        },
                        sliderValue = localMusicMinDurationSec.toFloat(),
                        onSliderValue = { AppSettings.setLocalMusicMinDurationSec(it.roundToInt()) },
                        valueRange = 0f..AppSettings.MAX_LOCAL_MIN_DURATION_SEC.toFloat(),
                        steps = (AppSettings.MAX_LOCAL_MIN_DURATION_SEC / AppSettings.LOCAL_MIN_DURATION_STEP_SEC) - 1,
                    )
                }
            }
            val respectNomediaTitle = stringResource(R.string.local_respect_nomedia_title)
            row(respectNomediaTitle, "nomedia", "hidden", "scan", "folder", "skip") {
                SettingsRow(
                    icon = SfIcons.Folder,
                    title = respectNomediaTitle,
                    subtitle = stringResource(R.string.local_respect_nomedia_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = localMusicRespectNomedia,
                            onCheckedChange = AppSettings::setLocalMusicRespectNomedia,
                        )
                    },
                    onClick = { AppSettings.setLocalMusicRespectNomedia(!localMusicRespectNomedia) },
                )
            }
            if (localMusicScanMode != com.argon.luvionxt.data.settings.LocalMusicScanMode.NOT_CONFIGURED) {
                val fullRescanTitle = stringResource(R.string.local_full_rescan)
                row(fullRescanTitle, "rescan", "refresh", "index", "local") {
                    SettingsRow(
                        icon = SfIcons.Cached,
                        title = fullRescanTitle,
                        subtitle = stringResource(R.string.local_refresh_index),
                        onClick = {
                            com.argon.luvionxt.data.LocalLibraryIndex.startScan(context, forceFull = true)
                        },
                    )
                }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    val allFilesIntent = remember(context) {
                        android.content.Intent(
                            android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            android.net.Uri.parse("package:${context.packageName}"),
                        )
                    }
                    val canOpenAllFiles = remember(context) {
                        allFilesIntent.resolveActivity(context.packageManager) != null
                    }
                    if (canOpenAllFiles) {
                        val allFilesGranted = android.os.Environment.isExternalStorageManager()
                        val allFilesTitle = stringResource(R.string.local_all_files_access_title)
                        row(allFilesTitle, "all files", "storage", "permission", "tags", "local") {
                            SettingsRow(
                                icon = SfIcons.Folder,
                                title = allFilesTitle,
                                subtitle = stringResource(
                                    if (allFilesGranted) R.string.local_all_files_access_granted
                                    else R.string.local_all_files_access_not_granted,
                                ),
                                onClick = { runCatching { context.startActivity(allFilesIntent) } },
                            )
                        }
                    }
                }
                val ignoredLocalUris by AppSettings.localMusicIgnoredUris.collectAsStateWithLifecycle()
                if (ignoredLocalUris.isNotEmpty()) {
                    val restoreTitle = stringResource(R.string.local_restore_hidden_songs)
                    row(restoreTitle, "hidden", "ignored", "restore", "local") {
                        SettingsRow(
                            icon = SfIcons.Cached,
                            title = restoreTitle,
                            subtitle = stringResource(R.string.local_restore_hidden_subtitle, ignoredLocalUris.size),
                            onClick = {
                                backupScope.launch {
                                    com.argon.luvionxt.data.LocalLibraryIndex.restoreHiddenSongs(context)
                                    android.widget.Toast.makeText(
                                        context,
                                        R.string.local_hidden_songs_restored,
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                    }
                }
                val clearLocalTitle = stringResource(R.string.local_clear_library)
                val isClearingLocal by com.argon.luvionxt.data.LocalLibraryIndex.clearing.collectAsStateWithLifecycle()
                row(clearLocalTitle, "clear", "reset", "local", "library") {
                    SettingsRow(
                        icon = SfIcons.DeleteSweep,
                        title = if (isClearingLocal) stringResource(R.string.local_clearing_library) else clearLocalTitle,
                        subtitle = stringResource(R.string.local_clear_library_confirm_message),
                        onClick = { if (!isClearingLocal) confirmClearLocalLibrary = true },
                    )
                }
            }
        }

        if (showLocalFolderPicker) {
            LocalFolderPickerDialog(
                initialMode = localMusicScanMode,
                initialFolders = localMusicFolders,
                initialExcludedFolders = localMusicExcludedFolders,
                onConfirm = { mode, folders, excluded ->
                    showLocalFolderPicker = false
                    AppSettings.setLocalMusicFolders(folders)
                    AppSettings.setLocalMusicExcludedFolders(excluded)
                    AppSettings.setLocalMusicScanMode(mode)
                    com.argon.luvionxt.data.LocalLibraryIndex.startScan(context, forceFull = false, restart = true)
                },
                onDismiss = { showLocalFolderPicker = false },
            )
        }

        if (confirmClearLocalLibrary) {
            val scheme = MaterialTheme.colorScheme
            AlertDialog(
                onDismissRequest = { confirmClearLocalLibrary = false },
                containerColor = scheme.surface,
                titleContentColor = scheme.onSurface,
                textContentColor = scheme.onSurfaceVariant,
                tonalElevation = 0.dp,
                title = { Text(stringResource(R.string.local_clear_library_confirm_title)) },
                text = { Text(stringResource(R.string.local_clear_library_confirm_message)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmClearLocalLibrary = false
                            backupScope.launch {
                                com.argon.luvionxt.data.LocalLibraryIndex.clearLibrary(context)
                            }
                        },
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            contentColor = com.argon.luvionxt.ui.theme.AccentRed,
                        ),
                    ) {
                        Text(stringResource(R.string.local_clear_library))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { confirmClearLocalLibrary = false },
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            contentColor = scheme.onSurface,
                        ),
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }

        if (shows(SettingsCategory.STORAGE)) {
            StorageSettingsSection(
                search = search,
                localOnly = localOnly,
                cacheLimitBytes = cacheLimitBytes,
                showCacheFolder = showCacheFolder,
                onRequestClearSongCache = { confirmClearSongCache = true },
            )
        }

        // Only in a build that carries the watch app — see app/build.gradle.kts.
        // On the main page it is listed with the categories; here it answers
        // a search.
        if (searching && watchAvailable) {
            SearchableSettingsGroup(search) {
                row(stringResource(R.string.wear_os_section), "watch", "wear os", "galaxy watch", "pixel watch", "install") {
                    WearOsSettingsRow(onClick = onWearOs)
                }
            }
        }

        if (shows(SettingsCategory.YOUR_DATA)) SearchableSettingsGroup(search, header = stringResource(R.string.your_data)) {
            val replayTitle = stringResource(R.string.replay)
            row(replayTitle, "stats", "history", "wrapped") {
                SettingsRow(
                    icon = SfIcons.BarChart,
                    title = replayTitle,
                    subtitle = stringResource(R.string.replay_subtitle),
                    onClick = onOpenReplay,
                )
            }
            val workOutGenresTitle = stringResource(R.string.work_out_genres)
            row(workOutGenresTitle, "genre", "replay") {
                SettingsRow(
                    icon = SfIcons.LocalOffer,
                    title = workOutGenresTitle,
                    subtitle = if (replayGenres) {
                        stringResource(R.string.replay_genres_enabled_subtitle)
                    } else {
                        stringResource(R.string.replay_genres_disabled_subtitle)
                    },
                    trailing = {
                        IosSwitch(
                            checked = replayGenres,
                            onCheckedChange = AppSettings::setReplayGenres,
                        )
                    },
                    onClick = { AppSettings.setReplayGenres(!replayGenres) },
                )
            }
            val exportDataTitle = stringResource(R.string.export_data)
            row(exportDataTitle, "backup") {
                SettingsRow(
                    icon = SfIcons.FileUpload,
                    title = exportDataTitle,
                    subtitle = exportStatus ?: stringResource(R.string.export_data_subtitle),
                    onClick = { exportPicker.launch(Backup.suggestedName()) },
                )
            }
            val importDataTitle = stringResource(R.string.import_data)
            row(importDataTitle, "backup", "restore") {
                SettingsRow(
                    icon = SfIcons.FileDownload,
                    title = importDataTitle,
                    subtitle = importStatus ?: stringResource(R.string.import_data_subtitle),
                    onClick = { confirmImport = true },
                )
            }
            val driveBackupTitle = stringResource(R.string.drive_backup_title)
            row(driveBackupTitle, "backup", "restore", "google", "drive", "cloud", "sync") {
                DriveBackupSettingsRow(title = driveBackupTitle, onClick = onDriveBackup)
            }
            val resetStatsTitle = stringResource(R.string.reset_listening_stats)
            row(resetStatsTitle, "reset", "clear", "delete", "replay", "stats", "history") {
                SettingsRow(
                    icon = SfIcons.DeleteSweep,
                    title = resetStatsTitle,
                    subtitle = resetStatsStatus ?: stringResource(R.string.reset_listening_stats_subtitle),
                    onClick = {
                        resetLocalHistoryChecked = false
                        confirmResetStats = true
                    },
                )
            }
        }

        if (shows(SettingsCategory.DIAGNOSTICS)) {
            val exportTitle = stringResource(R.string.export_diagnostic_log)
            val reportError = stringResource(R.string.diagnostic_report_error)
            val diagnosticsScope = rememberCoroutineScope()
            val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
                if (uri != null) diagnosticsScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                                it.write(AppDiagnostics.report(context))
                            }
                        }
                    }
                    if (result.isFailure) Toast.makeText(context, reportError, Toast.LENGTH_SHORT).show()
                }
            }
            SearchableSettingsGroup(search, header = stringResource(R.string.diagnostics)) {
                row(exportTitle, "crash", "logs") {
                    SettingsRow(
                        icon = SfIcons.Download,
                        title = exportTitle,
                        onClick = {
                            runCatching { export.launch("rechord-diagnostics.txt") }
                                .onFailure { Toast.makeText(context, reportError, Toast.LENGTH_SHORT).show() }
                        },
                    )
                }
            }
        }

        // No footer: it only restated the stop-on-close row's own subtitle,
        // which sits four rows above it and says the same thing in fewer words.
        if (shows(SettingsCategory.MISCELLANEOUS)) SearchableSettingsGroup(search, header = stringResource(R.string.miscellaneous)) {
            val playNextOnSwipeTitle = stringResource(R.string.play_next_on_swipe)
            row(playNextOnSwipeTitle, "swipe", "queue") {
                SettingsRow(
                    icon = SfIcons.PlaylistPlay,
                    title = playNextOnSwipeTitle,
                    subtitle = if (swipeToPlayNext) {
                        stringResource(R.string.swipe_plays_next)
                    } else {
                        stringResource(R.string.swipe_adds_to_queue)
                    },
                    trailing = {
                        IosSwitch(
                            checked = swipeToPlayNext,
                            onCheckedChange = AppSettings::setSwipeToPlayNext,
                        )
                    },
                    onClick = { AppSettings.setSwipeToPlayNext(!swipeToPlayNext) },
                )
            }
            if (!localOnly) {
                val dontRepeatSongsTitle = stringResource(R.string.dont_repeat_songs)
                row(dontRepeatSongsTitle, "radio", "suggestions") {
                    SettingsRow(
                        icon = SfIcons.History,
                        title = dontRepeatSongsTitle,
                        subtitle = stringResource(R.string.dont_repeat_songs_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = dontRepeatSuggestions,
                                onCheckedChange = AppSettings::setDontRepeatSuggestions,
                            )
                        },
                        onClick = { AppSettings.setDontRepeatSuggestions(!dontRepeatSuggestions) },
                    )
                }
            }
            val stopMusicOnCloseTitle = stringResource(R.string.stop_music_on_close)
            row(stopMusicOnCloseTitle, "notification", "background") {
                SettingsRow(
                    icon = SfIcons.MusicOff,
                    title = stopMusicOnCloseTitle,
                    subtitle = stringResource(R.string.stop_music_on_close_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = stopOnTaskRemoved,
                            onCheckedChange = AppSettings::setStopOnTaskRemoved,
                        )
                    },
                    onClick = { AppSettings.setStopOnTaskRemoved(!stopOnTaskRemoved) },
                )
            }
            val hideStatusBarTitle = stringResource(R.string.hide_status_bar_in_player)
            row(hideStatusBarTitle, "status bar", "immersive", "fullscreen", "player") {
                SettingsRow(
                    icon = SfIcons.WebAssetOff,
                    title = hideStatusBarTitle,
                    subtitle = stringResource(R.string.hide_status_bar_in_player_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = hideStatusBarInPlayer,
                            onCheckedChange = AppSettings::setHideStatusBarInPlayer,
                        )
                    },
                    onClick = { AppSettings.setHideStatusBarInPlayer(!hideStatusBarInPlayer) },
                )
            }
            val showQueueHistoryTitle = stringResource(R.string.show_queue_history)
            row(showQueueHistoryTitle, "player", "queue", "history", "previously played") {
                SettingsRow(
                    icon = SfIcons.History,
                    title = showQueueHistoryTitle,
                    subtitle = stringResource(R.string.show_queue_history_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = showQueueHistory,
                            onCheckedChange = AppSettings::setShowQueueHistory,
                        )
                    },
                    onClick = { AppSettings.setShowQueueHistory(!showQueueHistory) },
                )
            }
            val hideSongStatusTitle = stringResource(R.string.hide_song_status)
            row(hideSongStatusTitle, "player", "playing from", "played by") {
                SettingsRow(
                    icon = SfIcons.VisibilityOff,
                    title = hideSongStatusTitle,
                    subtitle = stringResource(R.string.hide_song_status_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = hideSongStatus,
                            onCheckedChange = AppSettings::setHideSongStatus,
                        )
                    },
                    onClick = { AppSettings.setHideSongStatus(!hideSongStatus) },
                )
            }
            if (!localOnly) {
                val smartAlignmentTitle = stringResource(R.string.smart_version_alignment)
                row(smartAlignmentTitle, "alignment", "sync", "waveform", "video", "audio", "skit", "intro") {
                    SettingsRow(
                        icon = SfIcons.GraphicEq,
                        title = smartAlignmentTitle,
                        subtitle = stringResource(R.string.smart_version_alignment_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = smartVersionAlignment,
                                onCheckedChange = AppSettings::setSmartVersionAlignment,
                            )
                        },
                        onClick = { AppSettings.setSmartVersionAlignment(!smartVersionAlignment) },
                    )
                }
                val bestPartTitle = stringResource(R.string.show_best_part)
                row(bestPartTitle, "best part", "chorus", "skip", "replayed", "highlight") {
                    SettingsRow(
                        icon = SfIcons.MusicNote,
                        title = bestPartTitle,
                        subtitle = stringResource(R.string.show_best_part_subtitle),
                        trailing = {
                            IosSwitch(
                                checked = bestPart,
                                onCheckedChange = AppSettings::setShowBestPart,
                            )
                        },
                        onClick = { AppSettings.setShowBestPart(!bestPart) },
                    )
                }
            }
            val showNerdStatsTitle = stringResource(R.string.show_nerd_stats)
            row(showNerdStatsTitle, "debug", "bitrate", "codec") {
                SettingsRow(
                    icon = SfIcons.BarChart,
                    title = showNerdStatsTitle,
                    subtitle = stringResource(R.string.show_nerd_stats_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = nerdStats,
                            onCheckedChange = AppSettings::setShowNerdStats,
                        )
                    },
                    onClick = { AppSettings.setShowNerdStats(!nerdStats) },
                )
            }
        }

        if (shows(SettingsCategory.LANGUAGE)) SearchableSettingsGroup(search, header = stringResource(R.string.language)) {
            val appLanguageTitle = stringResource(R.string.app_language)
            row(appLanguageTitle, "locale", "translate") {
                val selectedLanguage = AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag()
                    ?: Locale.getDefault().toLanguageTag()
                SettingsRow(
                    icon = SfIcons.Language,
                    title = appLanguageTitle,
                    subtitle = stringResource(languageDisplayNameRes(selectedLanguage)),
                    onClick = onAppLanguage,
                )
            }
        }

        if (section == SettingsCategory.CREDITS) {
            CreditsSection()
        } else if (searching) {
            CreditsSearchGroup(search = search, onOpenSection = onOpenSection)
        }

        // Read after every group above has had its turn at the query, which is
        // what makes this an accurate "nothing here" rather than a guess.
        if (searching && !search.anyMatch) {
            MessageState(stringResource(R.string.settings_search_empty, searchQuery))
        }

        // The version line is the page's colophon, not a setting: it belongs to
        // the whole list, so it goes when the list is narrowed to a few rows.
        if (section == null && searchQuery.isBlank()) {
            SettingsColophon(
                version = version,
                onOpenCredits = { onOpenSection(SettingsCategory.CREDITS) },
            )
        }
    }

    // Everything in the Cached songs folder goes with it, so say so first.
    if (confirmClearSongCache) {
        AlertDialog(
            onDismissRequest = { confirmClearSongCache = false },
            title = { Text(stringResource(R.string.clear_song_cache_title)) },
            text = { Text(stringResource(R.string.clear_song_cache_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearSongCache = false
                    AudioCache.clear {
                        Toast.makeText(context, context.getString(R.string.song_cache_cleared), Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Text(stringResource(R.string.clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearSongCache = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (confirmResetDacSettings && dacAttached) {
        AlertDialog(
            onDismissRequest = { confirmResetDacSettings = false },
            title = { Text(stringResource(R.string.reset_dac_settings)) },
            text = { Text(stringResource(R.string.reset_dac_settings_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmResetDacSettings = false
                    BitPerfectOutput.resetSavedDacSettings(context)
                }) {
                    Text(stringResource(R.string.reset_dac_settings_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetDacSettings = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // Deleting also turns Automix off: left on, its next analysis pass would
    // simply download the model again.
    // Asked before the picker opens rather than after a file is chosen: the
    // thing being confirmed is that this device's own history is about to be
    // thrown away, and that is true whichever file gets picked.
    if (confirmImport) {
        AlertDialog(
            onDismissRequest = { confirmImport = false },
            title = { Text(stringResource(R.string.import_backup_title)) },
            text = {
                Text(stringResource(R.string.import_backup_warning))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmImport = false
                    importPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                }) {
                    Text(stringResource(R.string.choose_file))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmImport = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (confirmResetStats) {
        val resetDoneMessage = stringResource(R.string.reset_listening_stats_done)
        AlertDialog(
            onDismissRequest = { confirmResetStats = false },
            title = { Text(stringResource(R.string.reset_listening_stats_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.reset_listening_stats_warning))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { resetLocalHistoryChecked = !resetLocalHistoryChecked }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = resetLocalHistoryChecked,
                            onCheckedChange = { resetLocalHistoryChecked = it },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.reset_listening_stats_include_local),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val includeLocal = resetLocalHistoryChecked
                    confirmResetStats = false
                    backupScope.launch {
                        com.argon.luvionxt.data.stats.ListeningRecorder.resetSession()
                        com.argon.luvionxt.data.stats.ListeningStats.clearAll()
                        withContext(Dispatchers.IO) {
                            com.argon.luvionxt.data.backup.ReplaySync.clearSynced(context)
                            com.argon.luvionxt.data.stats.TimeOfDayTasteStore.clear(context)
                        }
                        if (includeLocal) {
                            com.argon.luvionxt.data.LocalPlayHistory.clear()
                        }
                        resetStatsStatus = resetDoneMessage
                    }
                }) {
                    Text(
                        text = stringResource(R.string.reset_listening_stats_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetStats = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showPerformanceWarning) {
        AlertDialog(
            onDismissRequest = { showPerformanceWarning = false },
            title = { Text(stringResource(R.string.high_performance_before_enabling)) },
            text = { Text(stringResource(R.string.high_performance_battery_warning)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPerformanceWarning = false
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                        val settingsIntent = intent.takeIf {
                            it.resolveActivity(context.packageManager) != null
                        } ?: Intent(Settings.ACTION_SETTINGS)
                        batterySettingsLauncher.launch(settingsIntent)
                    },
                ) {
                    Text(stringResource(R.string.open_battery_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPerformanceWarning = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showPerformanceConfirmation) {
        AlertDialog(
            onDismissRequest = { showPerformanceConfirmation = false },
            title = { Text(stringResource(R.string.enable_high_performance_title)) },
            text = { Text(stringResource(R.string.enable_high_performance_confirmation)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPerformanceConfirmation = false
                        AppSettings.setHighPerformanceMode(true)
                    },
                ) {
                    Text(stringResource(R.string.enable))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPerformanceConfirmation = false }) {
                    Text(stringResource(R.string.not_yet))
                }
            },
        )
    }

    if (showListenBrainzTokenDialog) {
        var tokenInput by remember { mutableStateOf(listenBrainzToken) }
        AlertDialog(
            onDismissRequest = { showListenBrainzTokenDialog = false },
            title = { Text(stringResource(R.string.listenbrainz_token)) },
            text = {
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text(stringResource(R.string.api_token)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    AppSettings.setListenBrainzToken(tokenInput.trim())
                    showListenBrainzTokenDialog = false
                }) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showListenBrainzTokenDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    }
}

private class SettingsPrefs(
    val wifiQuality: AudioQuality,
    val cellularQuality: AudioQuality,
    val metered: Boolean?,
    val crossfade: Int,
    val playbackFadeMs: Int,
    val smartFade: Boolean,
    val automixPerformance: AutomixPerformanceMode,
    val skipSilence: Boolean,
    val sleepTimerFadeOut: Boolean,
    val dolbyAtmos: Boolean,
    val directSourceStream: Boolean,
    val seamlessQualityUpgrade: Boolean,
    val spatialAudio: Boolean,
    val nerdStats: Boolean,
    val bestPart: Boolean,
    val reduceAnimation: Boolean,
    val reduceDynamicBlur: Boolean,
    val disableBlendEffects: Boolean,
    val liquidGlass: Boolean,
    val glassPerformance: Boolean,
    val progressiveBlur: Boolean,
    val lyricsBlur: Boolean,
    val signatureApiEnabled: Boolean,
    val signatureApiUrl: String,
    val fullBleedDetailArtwork: Boolean,
    val detailMeshBackground: Boolean,
    val nowPlayingLayout: com.argon.luvionxt.data.settings.NowPlayingLayout,
    val lyricsStyle: com.argon.luvionxt.data.settings.LyricsStyle,
    val showTotalDuration: Boolean,
    val syncedLyrics: Boolean,
    val hideLyricsPreview: Boolean,
    val lyricsSources: Set<com.argon.luvionxt.data.lyrics.LyricsSource>,
    val translationLanguage: String,
    val autoRomanizeLyrics: Boolean,
    val theme: ThemeMode,
    val appFont: AppFont,
    val sessionId: Int,
    val outputPcmMode: com.argon.luvionxt.data.settings.OutputPcmMode,
    val bitPerfectMode: BitPerfectMode,
    val usbBitPerfectDriver: BitPerfectMode,
    val wiredHiResDriver: com.argon.luvionxt.data.settings.WiredHiResDriver,
    val bitPerfectStatusState: androidx.compose.runtime.State<BitPerfectOutput.Status>,
    val bitPerfectReady: Boolean,
    val softwareVolumeEnabled: Boolean,
    val softwareVolumeState: androidx.compose.runtime.State<Float?>,
    val dacVolumeState: androidx.compose.runtime.State<com.argon.luvionxt.playback.audio.bitperfect.usb.UsbVolume.Snapshot?>,
    val usbHasHardwareVolume: Boolean,
    val fixedVolumeDevice: BitPerfectOutput.FixedVolumeDevice?,
    val convertForLimitedDac: Boolean,
    val loudnessNormalization: Boolean,
    val loudnessOffOnSpeaker: Boolean,
    val playResetsShuffle: Boolean,
    val continueNextAlbum: Boolean,
    val outputStatusState: androidx.compose.runtime.State<AudioOutputStatus.Snapshot>,
    val playingFormatState: androidx.compose.runtime.State<com.argon.luvionxt.data.NerdStats.Snapshot?>,
    val cacheLimitBytes: Long,
    val showCacheFolder: Boolean,
    val downloadQuality: DownloadQuality,
    val wifiOnlyDownloads: Boolean,
    val downloadSaveMode: com.argon.luvionxt.data.settings.DownloadSaveMode,
    val downloadFolderUri: String?,
    val downloadTemplate: String,
    val downloadPlaylistTemplate: String,
    val syncDownloadedPlaylists: Boolean,
    val downloadLikedSongs: Boolean,
    val stopOnTaskRemoved: Boolean,
    val hideStatusBarInPlayer: Boolean,
    val hideSongStatus: Boolean,
    val showQueueHistory: Boolean,
    val swipeToPlayNext: Boolean,
    val dontRepeatSuggestions: Boolean,
    val preferMusicOnly: Boolean,
    val squareVideoThumbnails: Boolean,
    val hideHomeVideos: Boolean,
    val smartVersionAlignment: Boolean,
    val filterNonMusicAudio: Boolean,
    val localMusicFolderUri: String?,
    val localMusicScanMode: com.argon.luvionxt.data.settings.LocalMusicScanMode,
    val localMusicFolders: List<com.argon.luvionxt.data.settings.LocalScanFolder>,
    val localMusicExcludedFolders: List<com.argon.luvionxt.data.settings.LocalScanFolder>,
    val localLegacyScanMode: com.argon.luvionxt.data.settings.LocalLegacyScanMode,
    val libraryScrollStyle: com.argon.luvionxt.data.settings.LibraryScrollStyle,
    val localMusicLayout: com.argon.luvionxt.data.settings.LocalMusicLayout,
    val appMode: com.argon.luvionxt.data.settings.AppMode,
    val localMusicRespectNomedia: Boolean,
    val localMusicMinDurationSec: Int,
    val highPerformanceMode: Boolean,
    val performanceRefreshRate: Int,
    val listenBrainzEnabled: Boolean,
    val listenBrainzToken: String,
    val replayGenres: Boolean,
    val partyState: androidx.compose.runtime.State<ListenTogether.State>,
) {
    val bitPerfectStatus by bitPerfectStatusState
    val softwareVolume by softwareVolumeState
    val dacVolume by dacVolumeState
    val outputStatus by outputStatusState
    val playingFormat by playingFormatState
    val party by partyState
}

@Composable
private fun rememberSettingsPrefs(): SettingsPrefs {
    val wifiQuality by AppSettings.audioQualityWifi.collectAsStateWithLifecycle()
    val cellularQuality by AppSettings.audioQualityCellular.collectAsStateWithLifecycle()
    val metered by AppSettings.meteredConnection.collectAsStateWithLifecycle()
    val crossfade by AppSettings.crossfadeSeconds.collectAsStateWithLifecycle()
    val playbackFadeMs by AppSettings.playbackFadeMs.collectAsStateWithLifecycle()
    val smartFade by AppSettings.smartFadeEnabled.collectAsStateWithLifecycle()
    val automixPerformance by AppSettings.automixPerformanceMode.collectAsStateWithLifecycle()
    val skipSilence by AppSettings.skipSilence.collectAsStateWithLifecycle()
    val sleepTimerFadeOut by AppSettings.sleepTimerFadeOut.collectAsStateWithLifecycle()
    val dolbyAtmos by AppSettings.dolbyAtmos.collectAsStateWithLifecycle()
    val directSourceStream by AppSettings.directSourceStream.collectAsStateWithLifecycle()
    val seamlessQualityUpgrade by AppSettings.seamlessQualityUpgrade.collectAsStateWithLifecycle()
    val spatialAudio by AppSettings.spatialAudio.collectAsStateWithLifecycle()
    val nerdStats by AppSettings.showNerdStats.collectAsStateWithLifecycle()
    val bestPart by AppSettings.showBestPart.collectAsStateWithLifecycle()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val disableBlendEffects by AppSettings.disableBlendEffects.collectAsStateWithLifecycle()
    val liquidGlass by AppSettings.liquidGlass.collectAsStateWithLifecycle()
    val glassPerformance by AppSettings.glassPerformance.collectAsStateWithLifecycle()
    val progressiveBlur by AppSettings.progressiveBlur.collectAsStateWithLifecycle()
    val lyricsBlur by AppSettings.lyricsBlur.collectAsStateWithLifecycle()
    val signatureApiEnabled by AppSettings.signatureApiEnabled.collectAsStateWithLifecycle()
    val signatureApiUrl by AppSettings.signatureApiUrl.collectAsStateWithLifecycle()
    val fullBleedDetailArtwork by AppSettings.fullBleedDetailArtwork.collectAsStateWithLifecycle()
    val detailMeshBackground by AppSettings.detailMeshBackground.collectAsStateWithLifecycle()
    val nowPlayingLayout by AppSettings.nowPlayingLayout.collectAsStateWithLifecycle()
    val lyricsStyle by AppSettings.lyricsStyle.collectAsStateWithLifecycle()
    val showTotalDuration by AppSettings.showTotalDuration.collectAsStateWithLifecycle()
    val syncedLyrics by AppSettings.syncedLyrics.collectAsStateWithLifecycle()
    val hideLyricsPreview by AppSettings.hideLyricsPreview.collectAsStateWithLifecycle()
    val lyricsSources by AppSettings.lyricsSources.collectAsStateWithLifecycle()
    val translationLanguage by AppSettings.translationLanguage.collectAsStateWithLifecycle()
    val autoRomanizeLyrics by AppSettings.autoRomanizeLyrics.collectAsStateWithLifecycle()
    val theme by AppSettings.themeMode.collectAsStateWithLifecycle()
    val appFont by AppSettings.appFont.collectAsStateWithLifecycle()
    val sessionId by AppSettings.audioSessionId.collectAsStateWithLifecycle()
    val outputPcmMode by AppSettings.outputPcmMode.collectAsStateWithLifecycle()
    val bitPerfectMode by AppSettings.bitPerfectMode.collectAsStateWithLifecycle()
    val usbBitPerfectDriver by AppSettings.usbBitPerfectDriver.collectAsStateWithLifecycle()
    val wiredHiResDriver by AppSettings.wiredHiResDriver.collectAsStateWithLifecycle()
    val bitPerfectStatusState = BitPerfectOutput.status.collectAsStateWithLifecycle()
    val bitPerfectReady by BitPerfectOutput.ready.collectAsStateWithLifecycle()
    val softwareVolumeEnabled by AppSettings.usbSoftwareVolume.collectAsStateWithLifecycle()
    val softwareVolumeState = com.argon.luvionxt.playback.audio.bitperfect.DacVolume.softwareLevel.collectAsStateWithLifecycle()
    val dacVolumeState = BitPerfectOutput.hardwareVolume.collectAsStateWithLifecycle()
    val usbHasHardwareVolume by BitPerfectOutput.usbHasHardwareVolume.collectAsStateWithLifecycle()
    val fixedVolumeDevice by BitPerfectOutput.fixedVolumeDevice.collectAsStateWithLifecycle()
    val convertForLimitedDac by AppSettings.convertForLimitedDac.collectAsStateWithLifecycle()
    val loudnessNormalization by AppSettings.loudnessNormalization.collectAsStateWithLifecycle()
    val loudnessOffOnSpeaker by AppSettings.loudnessOffOnSpeaker.collectAsStateWithLifecycle()
    val playResetsShuffle by AppSettings.playResetsShuffle.collectAsStateWithLifecycle()
    val continueNextAlbum by AppSettings.continueNextAlbum.collectAsStateWithLifecycle()
    val outputStatusState = AudioOutputStatus.current.collectAsStateWithLifecycle()
    val playingFormatState = NerdStats.current.collectAsStateWithLifecycle()
    val cacheLimitBytes by AppSettings.audioCacheLimitBytes.collectAsStateWithLifecycle()
    val showCacheFolder by AppSettings.showCacheFolder.collectAsStateWithLifecycle()
    val downloadQuality by AppSettings.downloadQuality.collectAsStateWithLifecycle()
    val wifiOnlyDownloads by AppSettings.wifiOnlyDownloads.collectAsStateWithLifecycle()
    val downloadSaveMode by AppSettings.downloadSaveMode.collectAsStateWithLifecycle()
    val downloadFolderUri by AppSettings.downloadFolderUri.collectAsStateWithLifecycle()
    val downloadTemplate by AppSettings.downloadTemplate.collectAsStateWithLifecycle()
    val downloadPlaylistTemplate by AppSettings.downloadPlaylistTemplate.collectAsStateWithLifecycle()
    val syncDownloadedPlaylists by AppSettings.syncDownloadedPlaylists.collectAsStateWithLifecycle()
    val downloadLikedSongs by AppSettings.downloadLikedSongs.collectAsStateWithLifecycle()
    val stopOnTaskRemoved by AppSettings.stopOnTaskRemoved.collectAsStateWithLifecycle()
    val hideStatusBarInPlayer by AppSettings.hideStatusBarInPlayer.collectAsStateWithLifecycle()
    val hideSongStatus by AppSettings.hideSongStatus.collectAsStateWithLifecycle()
    val showQueueHistory by AppSettings.showQueueHistory.collectAsStateWithLifecycle()
    val swipeToPlayNext by AppSettings.swipeToPlayNext.collectAsStateWithLifecycle()
    val dontRepeatSuggestions by AppSettings.dontRepeatSuggestions.collectAsStateWithLifecycle()
    val preferMusicOnly by AppSettings.preferMusicOnly.collectAsStateWithLifecycle()
    val squareVideoThumbnails by AppSettings.squareVideoThumbnails.collectAsStateWithLifecycle()
    val hideHomeVideos by AppSettings.hideHomeVideos.collectAsStateWithLifecycle()
    val smartVersionAlignment by AppSettings.smartVersionAlignment.collectAsStateWithLifecycle()
    val filterNonMusicAudio by AppSettings.filterNonMusicAudio.collectAsStateWithLifecycle()
    val localMusicFolderUri by AppSettings.localMusicFolderUri.collectAsStateWithLifecycle()
    val localMusicScanMode by AppSettings.localMusicScanMode.collectAsStateWithLifecycle()
    val localMusicFolders by AppSettings.localMusicFolders.collectAsStateWithLifecycle()
    val localMusicExcludedFolders by AppSettings.localMusicExcludedFolders.collectAsStateWithLifecycle()
    val localLegacyScanMode by AppSettings.localLegacyScanMode.collectAsStateWithLifecycle()
    val libraryScrollStyle by AppSettings.libraryScrollStyle.collectAsStateWithLifecycle()
    val localMusicLayout by AppSettings.localMusicLayout.collectAsStateWithLifecycle()
    val appMode by AppSettings.appMode.collectAsStateWithLifecycle()
    val localMusicRespectNomedia by AppSettings.localMusicRespectNomedia.collectAsStateWithLifecycle()
    val localMusicMinDurationSec by AppSettings.localMusicMinDurationSec.collectAsStateWithLifecycle()
    val highPerformanceMode by AppSettings.highPerformanceMode.collectAsStateWithLifecycle()
    val performanceRefreshRate by AppSettings.performanceRefreshRate.collectAsStateWithLifecycle()
    val listenBrainzEnabled by AppSettings.listenBrainzEnabled.collectAsStateWithLifecycle()
    val listenBrainzToken by AppSettings.listenBrainzToken.collectAsStateWithLifecycle()
    val replayGenres by AppSettings.replayGenres.collectAsStateWithLifecycle()
    val partyState = ListenTogether.state.collectAsStateWithLifecycle()
    return SettingsPrefs(
        wifiQuality = wifiQuality,
        cellularQuality = cellularQuality,
        metered = metered,
        crossfade = crossfade,
        playbackFadeMs = playbackFadeMs,
        smartFade = smartFade,
        automixPerformance = automixPerformance,
        skipSilence = skipSilence,
        sleepTimerFadeOut = sleepTimerFadeOut,
        dolbyAtmos = dolbyAtmos,
        directSourceStream = directSourceStream,
        seamlessQualityUpgrade = seamlessQualityUpgrade,
        spatialAudio = spatialAudio,
        nerdStats = nerdStats,
        bestPart = bestPart,
        reduceAnimation = reduceAnimation,
        reduceDynamicBlur = reduceDynamicBlur,
        disableBlendEffects = disableBlendEffects,
        liquidGlass = liquidGlass,
        glassPerformance = glassPerformance,
        progressiveBlur = progressiveBlur,
        lyricsBlur = lyricsBlur,
        signatureApiEnabled = signatureApiEnabled,
        signatureApiUrl = signatureApiUrl,
        fullBleedDetailArtwork = fullBleedDetailArtwork,
        detailMeshBackground = detailMeshBackground,
        nowPlayingLayout = nowPlayingLayout,
        lyricsStyle = lyricsStyle,
        showTotalDuration = showTotalDuration,
        syncedLyrics = syncedLyrics,
        hideLyricsPreview = hideLyricsPreview,
        lyricsSources = lyricsSources,
        translationLanguage = translationLanguage,
        autoRomanizeLyrics = autoRomanizeLyrics,
        theme = theme,
        appFont = appFont,
        sessionId = sessionId,
        outputPcmMode = outputPcmMode,
        bitPerfectMode = bitPerfectMode,
        usbBitPerfectDriver = usbBitPerfectDriver,
        wiredHiResDriver = wiredHiResDriver,
        bitPerfectStatusState = bitPerfectStatusState,
        bitPerfectReady = bitPerfectReady,
        softwareVolumeEnabled = softwareVolumeEnabled,
        softwareVolumeState = softwareVolumeState,
        dacVolumeState = dacVolumeState,
        usbHasHardwareVolume = usbHasHardwareVolume,
        fixedVolumeDevice = fixedVolumeDevice,
        convertForLimitedDac = convertForLimitedDac,
        loudnessNormalization = loudnessNormalization,
        loudnessOffOnSpeaker = loudnessOffOnSpeaker,
        playResetsShuffle = playResetsShuffle,
        continueNextAlbum = continueNextAlbum,
        outputStatusState = outputStatusState,
        playingFormatState = playingFormatState,
        cacheLimitBytes = cacheLimitBytes,
        showCacheFolder = showCacheFolder,
        downloadQuality = downloadQuality,
        wifiOnlyDownloads = wifiOnlyDownloads,
        downloadSaveMode = downloadSaveMode,
        downloadFolderUri = downloadFolderUri,
        downloadTemplate = downloadTemplate,
        downloadPlaylistTemplate = downloadPlaylistTemplate,
        syncDownloadedPlaylists = syncDownloadedPlaylists,
        downloadLikedSongs = downloadLikedSongs,
        stopOnTaskRemoved = stopOnTaskRemoved,
        hideStatusBarInPlayer = hideStatusBarInPlayer,
        hideSongStatus = hideSongStatus,
        showQueueHistory = showQueueHistory,
        swipeToPlayNext = swipeToPlayNext,
        dontRepeatSuggestions = dontRepeatSuggestions,
        preferMusicOnly = preferMusicOnly,
        squareVideoThumbnails = squareVideoThumbnails,
        hideHomeVideos = hideHomeVideos,
        smartVersionAlignment = smartVersionAlignment,
        filterNonMusicAudio = filterNonMusicAudio,
        localMusicFolderUri = localMusicFolderUri,
        localMusicScanMode = localMusicScanMode,
        localMusicFolders = localMusicFolders,
        localMusicExcludedFolders = localMusicExcludedFolders,
        localLegacyScanMode = localLegacyScanMode,
        libraryScrollStyle = libraryScrollStyle,
        localMusicLayout = localMusicLayout,
        appMode = appMode,
        localMusicRespectNomedia = localMusicRespectNomedia,
        localMusicMinDurationSec = localMusicMinDurationSec,
        highPerformanceMode = highPerformanceMode,
        performanceRefreshRate = performanceRefreshRate,
        listenBrainzEnabled = listenBrainzEnabled,
        listenBrainzToken = listenBrainzToken,
        replayGenres = replayGenres,
        partyState = partyState,
    )
}

/** "3 months of listening" — the unit a backup is actually measured in. */
internal fun Context.countOfMonths(months: Int): String = if (months == 0) {
    getString(R.string.no_listening_history)
} else {
    resources.getQuantityString(R.plurals.listening_month_count, months, months)
}

@Composable
private fun AudioQuality.localizedLabel(): String = stringResource(
    when (this) {
        AudioQuality.LOW -> R.string.low
        AudioQuality.MEDIUM -> R.string.medium
        AudioQuality.HIGH -> R.string.high
        AudioQuality.LOSSLESS -> R.string.lossless
    },
)

@Composable
private fun DownloadQuality.localizedLabel(): String = stringResource(
    when (this) {
        DownloadQuality.STANDARD -> R.string.standard
        DownloadQuality.HIGH -> R.string.high
        DownloadQuality.LOSSLESS -> R.string.lossless
    },
)

@Composable
private fun ReplayGainSettingsControls(bitPerfectReady: Boolean) {
    val mode by AppSettings.replayGainMode.collectAsStateWithLifecycle()
    val preampDb by AppSettings.replayGainPreampDb.collectAsStateWithLifecycle()
    val preventClipping by AppSettings.replayGainPreventClipping.collectAsStateWithLifecycle()
    val modes = listOf(
        com.argon.luvionxt.data.settings.ReplayGainMode.OFF,
        com.argon.luvionxt.data.settings.ReplayGainMode.TRACK,
        com.argon.luvionxt.data.settings.ReplayGainMode.ALBUM,
        com.argon.luvionxt.data.settings.ReplayGainMode.SMART,
    )
    val labels = listOf(
        stringResource(R.string.replaygain_mode_off),
        stringResource(R.string.replaygain_mode_track),
        stringResource(R.string.replaygain_mode_album),
        stringResource(R.string.replaygain_mode_smart),
    )
    BypassedByBitPerfect(bitPerfectReady) {
        Column(Modifier.fillMaxWidth()) {
            SettingsRow(
                icon = SfIcons.GraphicEq,
                title = stringResource(R.string.replaygain_title),
                subtitle = stringResource(R.string.replaygain_subtitle),
            )
            SegmentedControl(
                options = labels,
                selectedIndex = modes.indexOf(mode).coerceAtLeast(0),
                onSelect = { AppSettings.setReplayGainMode(modes[it]) },
                modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
            )
            if (mode != com.argon.luvionxt.data.settings.ReplayGainMode.OFF) {
                val formattedPreamp = if (preampDb >= 0f) {
                    String.format(java.util.Locale.US, "+%.1f dB", preampDb)
                } else {
                    String.format(java.util.Locale.US, "%.1f dB", preampDb)
                }
                SliderRow(
                    icon = SfIcons.Tune,
                    title = stringResource(R.string.replaygain_preamp),
                    subtitle = stringResource(R.string.replaygain_preamp_subtitle),
                    value = formattedPreamp,
                    sliderValue = preampDb,
                    onSliderValue = AppSettings::setReplayGainPreampDb,
                    valueRange = -6f..6f,
                    steps = 23,
                )
                SettingsSubRow(
                    icon = SfIcons.VolumeUp,
                    title = stringResource(R.string.replaygain_prevent_clipping),
                    subtitle = stringResource(R.string.replaygain_prevent_clipping_subtitle),
                    checked = preventClipping,
                    onCheckedChange = AppSettings::setReplayGainPreventClipping,
                    titleMaxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun KeepScreenOnSettingsRow(title: String) {
    val mode by AppSettings.keepScreenOn.collectAsStateWithLifecycle()
    SettingsRow(
        icon = Icons.Rounded.LightMode,
        title = title,
        subtitle = stringResource(R.string.keep_screen_on_subtitle),
    )
    SegmentedControl(
        options = KeepScreenOnMode.entries.map { it.localizedLabel() },
        selectedIndex = KeepScreenOnMode.entries.indexOf(mode),
        onSelect = { AppSettings.setKeepScreenOn(KeepScreenOnMode.entries[it]) },
        modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
    )
}

@Composable
private fun KeepScreenOnMode.localizedLabel(): String = stringResource(
    when (this) {
        KeepScreenOnMode.OFF -> R.string.keep_screen_on_off
        KeepScreenOnMode.NOW_PLAYING -> R.string.keep_screen_on_now_playing
        KeepScreenOnMode.ALWAYS -> R.string.keep_screen_on_always
    },
)

@Composable
private fun ThemeMode.localizedLabel(): String = if (this == ThemeMode.AMOLED) {
    "AMOLED"
} else stringResource(
    when (this) {
        ThemeMode.SYSTEM -> R.string.system
        ThemeMode.LIGHT -> R.string.light
        ThemeMode.DARK -> R.string.dark
        ThemeMode.AMOLED -> error("Handled above")
    },
)

@Composable
private fun PlayerTheme.localizedLabel(): String = stringResource(
    when (this) {
        PlayerTheme.DEFAULT -> R.string.player_theme_default
        PlayerTheme.LEGACY -> R.string.player_theme_legacy
        PlayerTheme.SIMPLE -> R.string.player_theme_simple
    },
)

@Composable
private fun PlayerTheme.description(): String = stringResource(
    when (this) {
        PlayerTheme.DEFAULT -> R.string.player_theme_default_subtitle
        PlayerTheme.LEGACY -> R.string.player_theme_legacy_subtitle
        PlayerTheme.SIMPLE -> R.string.player_theme_simple_subtitle
    },
)

@Composable
private fun AppFont.localizedLabel(): String = stringResource(
    when (this) {
        AppFont.DEFAULT -> R.string.font_default
        AppFont.LEGACY -> R.string.font_legacy
    },
)

/** The typeface each [AppFont] sets, named under its label. */
@Composable
private fun AppFont.description(): String = stringResource(
    when (this) {
        AppFont.DEFAULT -> R.string.font_default_subtitle
        AppFont.LEGACY -> R.string.font_legacy_subtitle
    },
)

@Composable
private fun AutomixPerformanceMode.localizedLabel(): String = stringResource(
    when (this) {
        AutomixPerformanceMode.EFFICIENT -> R.string.automix_mode_efficient
        AutomixPerformanceMode.BALANCED -> R.string.automix_mode_balanced
        AutomixPerformanceMode.PERFORMANCE -> R.string.automix_mode_performance
    },
)

/**
 * Hands the device's own effect panel this app's audio session.
 *
 * Shared with [EqualizerScreen], which offers the same escape hatch a second
 * time next to the equaliser it might be an alternative to.
 */
internal fun openEqualizer(context: Context, sessionId: Int) {
    val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
        putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
        putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
        putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
    }
    runCatching { context.startActivity(intent) }.onFailure {
        Toast.makeText(context, context.getString(R.string.no_equalizer), Toast.LENGTH_SHORT).show()
    }
}

/** Above this, the cache limit slider's subtitle warns rather than reassures. */
private const val CACHE_WARNING_MB = 2048

/**
 * Where the cache limit slider's "Unlimited" stop sits: one 512MB step past
 * [AppSettings.MAX_CACHE_LIMIT_BYTES], so the fixed sizes keep their positions.
 */
private const val CACHE_UNLIMITED_STOP_MB = 10 * 1024 + 512

/** "512 MB", "2 GB", "2.5 GB" — whichever reads more naturally at that size. */
private fun formatCacheSize(mb: Int): String {
    if (mb < 1024) return "$mb MB"
    val gb = mb / 1024f
    return if (gb == gb.toInt().toFloat()) "${gb.toInt()} GB" else "%.1f GB".format(Locale.ROOT, gb)
}

/** Who you're signed in as, straight from YouTube Music's account menu. */
@Composable
internal fun AccountCard(
    signedIn: Boolean,
    account: Account?,
    onSignIn: () -> Unit,
    onClick: (() -> Unit)? = null,
    /** Sits inside a [SettingsGroup] that already supplies the card, so draws none of its own. */
    grouped: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (grouped) {
                    Modifier
                } else {
                    Modifier
                        .padding(horizontal = GROUP_INSET)
                        .clip(GroupShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                },
            )
            .then(
                when {
                    signedIn && onClick != null -> Modifier.clickable(onClick = onClick)
                    !signedIn -> Modifier.clickable(onClick = onSignIn)
                    else -> Modifier
                },
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (account?.thumbnailUrl != null) {
            AsyncImage(
                model = account.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(52.dp).clip(CircleShape).thumbnailBorder(CircleShape),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outline),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    SfIcons.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = account?.name
                    ?: stringResource(if (signedIn) R.string.signed_in else R.string.not_signed_in),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = account?.email?.takeIf { it.isNotBlank() }
                    ?: stringResource(
                        if (signedIn) R.string.youtube_music_account else R.string.tap_to_sign_in_google,
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!signedIn) {
            Spacer(Modifier.width(8.dp))
            Chevron()
        }
    }
}

/**
 * A setting the bit-perfect output bypasses, faded and closed to touch while
 * that output is ready. With the mode on but its DAC unplugged the setting
 * works, and looks it.
 *
 * Only the touches that would change something are taken, so the page still
 * scrolls when a swipe starts on one of these rows: the press and the
 * release (no ripple, no click, no switch flip) and a sideways drag (no
 * slider). A vertical drag is left alone, and the list's scrolling still
 * starts from a press that was taken, so it scrolls as from any other row.
 */
@Composable
private fun BypassedByBitPerfect(bypassed: Boolean, content: @Composable () -> Unit) {
    val alpha by animateFloatAsState(if (bypassed) 0.38f else 1f, label = "bypassed")
    // A Column, not a Box: a row can be several stacked pieces (a title row
    // and its control), and a Box would draw them over one another.
    Column(
        Modifier
            .alpha(alpha)
            .then(
                if (bypassed) {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume()
                            var sideways: Boolean? = null
                            var travel = Offset.Zero
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                event.changes.forEach { change ->
                                    when {
                                        change.changedToUpIgnoreConsumed() -> change.consume()
                                        change.positionChanged() -> {
                                            travel += change.positionChange()
                                            if (sideways == null && travel.getDistance() > viewConfiguration.touchSlop / 2) {
                                                sideways = abs(travel.x) > abs(travel.y)
                                            }
                                            if (sideways == true) change.consume()
                                        }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        content()
    }
}

@Composable
private fun BitPerfectMode.localizedLabel(): String = stringResource(
    when (this) {
        BitPerfectMode.OFF -> R.string.off
        BitPerfectMode.USB_ANDROID -> R.string.bit_perfect_mode_usb_android
        BitPerfectMode.DAP_EXCLUSIVE -> R.string.bit_perfect_mode_dap_exclusive
        BitPerfectMode.USB_DIRECT -> R.string.bit_perfect_mode_usb_direct
    },
)

/** Whether this phone can use [this] at all, independent of what is plugged in. */
private val BitPerfectMode.isSupported: Boolean
    get() = when (this) {
        BitPerfectMode.OFF -> true
        BitPerfectMode.USB_ANDROID -> Build.VERSION.SDK_INT >= 34
        BitPerfectMode.DAP_EXCLUSIVE -> Build.VERSION.SDK_INT >= 27
        BitPerfectMode.USB_DIRECT -> true
    }

@Composable
private fun BitPerfectMode.description(): String = stringResource(
    when {
        this == BitPerfectMode.USB_ANDROID && !isSupported -> R.string.bit_perfect_requires_android_14
        this == BitPerfectMode.DAP_EXCLUSIVE && !isSupported -> R.string.bit_perfect_requires_android_8_1
        this == BitPerfectMode.OFF -> R.string.bit_perfect_mode_off_subtitle
        this == BitPerfectMode.USB_ANDROID -> R.string.bit_perfect_mode_usb_android_request
        this == BitPerfectMode.USB_DIRECT -> R.string.bit_perfect_mode_usb_direct_subtitle
        else -> R.string.bit_perfect_mode_dap_exclusive_subtitle
    },
)

/**
 * What the exclusive output is doing now, rather than what was asked of it:
 * a mode can be on while the playing track still goes through the mixer.
 */
@Composable
private fun bitPerfectSubtitle(mode: BitPerfectMode, status: BitPerfectOutput.Status): String = when {
    mode == BitPerfectMode.OFF || !mode.isSupported -> mode.description()
    status.active && status.dacLimited -> stringResource(
        R.string.bit_perfect_status_dac_limited,
        status.deviceName.orEmpty(),
        "%.1f".format(status.sampleRateHz / 1000.0),
        status.outputBits,
    )
    status.active && !status.exact -> stringResource(
        if (mode == BitPerfectMode.USB_ANDROID) R.string.bit_perfect_status_usb_pcm_changed
        else R.string.bit_perfect_status_inexact,
        status.deviceName.orEmpty(),
    )
    status.active -> stringResource(
        R.string.bit_perfect_status_active,
        status.deviceName.orEmpty(),
        "%.1f".format(status.sampleRateHz / 1000.0),
        status.outputBits,
    )
    mode == BitPerfectMode.USB_ANDROID && status.fallbackReason == BitPerfectOutput.NO_ANDROID_MIXER_PROFILE ->
        stringResource(R.string.bit_perfect_usb_no_profiles)
    mode == BitPerfectMode.USB_ANDROID && status.fallbackReason == BitPerfectOutput.ANDROID_MIXER_FORMAT_MISMATCH ->
        stringResource(R.string.bit_perfect_usb_format_mismatch)
    mode == BitPerfectMode.USB_ANDROID && status.fallbackReason == BitPerfectOutput.ANDROID_MIXER_REJECTED ->
        stringResource(R.string.bit_perfect_usb_request_failed)
    status.fallbackReason == "exclusive_unavailable" -> stringResource(R.string.bit_perfect_standard_output)
    status.fallbackReason != null -> stringResource(R.string.bit_perfect_status_unavailable, status.fallbackReason)
    mode == BitPerfectMode.USB_ANDROID -> stringResource(R.string.bit_perfect_status_usb_waiting)
    else -> stringResource(R.string.bit_perfect_status_waiting)
}

// ---- Building blocks --------------------------------------------------------

internal val GroupShape = RoundedCornerShape(14.dp)
internal val GROUP_INSET = 16.dp
internal val ROW_INSET = 16.dp
internal val ICON_SIZE = 22.dp
internal val ICON_GAP = 14.dp

/** Where a row's text starts — dividers are inset to match, as on iOS. */
internal val TEXT_INSET = ROW_INSET + ICON_SIZE + ICON_GAP

/**
 * What is typed into the field under the Settings title, and whether anything
 * on the screen has answered to it.
 *
 * A blank query matches everything, so the screen with the field untouched is
 * the screen as it was before there was a field. Rows ask [matches] as they
 * are composed; the empty state at the foot of the list reads [anyMatch] after
 * every group has had its turn, which is why this is made fresh on each pass
 * rather than remembered.
 */
private class SettingsSearch(
    query: String,
    /** Drawing one category's page rather than the main one: its top bar names it. */
    val inPage: Boolean = false,
) {
    // Trimmed, because a trailing space is a typo rather than a search for
    // something ending in one — and on a phone keyboard it is one keystroke
    // away from every word typed.
    private val needle = query.trim()

    var anyMatch = false
        private set

    fun matches(vararg keywords: String?): Boolean {
        val hit = needle.isEmpty() ||
            keywords.any { it?.contains(needle, ignoreCase = true) == true }
        if (hit) anyMatch = true
        return hit
    }
}

/** Collects the rows of one group that survived the search. */
private class SettingsGroupScope(
    private val search: SettingsSearch,
    private val header: String?,
) {
    class Entry(val divided: Boolean, val content: @Composable () -> Unit)

    val entries = mutableListOf<Entry>()

    /**
     * One searchable setting. [keywords] is everything somebody might type
     * looking for it: its title at least, plus whatever its subtitle or the
     * controls under it say that the title doesn't — "Spotify", say, for the
     * canvas link that lives under Animated cover art.
     *
     * [divided] is false for the rows drawn as part of the row above them
     * rather than as settings in their own right, so they keep hugging their
     * parent when both survive the filter.
     */
    fun row(
        vararg keywords: String?,
        divided: Boolean = true,
        content: @Composable () -> Unit,
    ) {
        // The header counts for every row beneath it: searching "playback"
        // should turn up the playback group entire, not nothing at all.
        if (search.matches(header, *keywords)) entries += Entry(divided, content)
    }
}

/**
 * A [SettingsGroup] whose rows are filtered by the search field, and which
 * takes itself off the screen when none of them are left. Dividers fall
 * between the rows that survived rather than around the gaps left by the ones
 * that didn't, so a filtered card is indistinguishable from a hand-written one.
 *
 * Inline so [content] is not a restartable lambda of its own. It only collects
 * rows into [SettingsGroupScope.entries], and drawing them happens here: as its
 * own recompose scope, a setting it reads — Automix hiding the crossfade
 * slider, say — re-ran it alone, filling a list nothing redrew, and the row
 * only came or went whenever something else recomposed the screen.
 */
@Composable
private inline fun SearchableSettingsGroup(
    search: SettingsSearch,
    header: String? = null,
    footer: String? = null,
    topSpacing: Dp = 26.dp,
    content: @Composable SettingsGroupScope.() -> Unit,
) {
    val scope = SettingsGroupScope(search, header)
    scope.content()
    if (scope.entries.isEmpty()) return
    // A category's page is titled by its large heading; the header over its
    // first card would only say the same word again. The card takes the
    // header's place, straight under the heading, as on Account's page.
    val inPageHeader = header != null && search.inPage
    SettingsGroup(
        header = header.takeUnless { inPageHeader },
        footer = footer,
        topSpacing = if (inPageHeader) 0.dp else topSpacing,
    ) {
        scope.entries.forEachIndexed { index, entry ->
            when {
                index > 0 && entry.divided -> RowDivider()
                // An undivided row is drawn tight to the top because something
                // it belongs to is usually above it. Filtered down to itself it
                // has nothing to sit under, so it is given that room back.
                index == 0 && !entry.divided -> Spacer(Modifier.height(10.dp))
            }
            CompositionLocalProvider(LocalSubRowStandalone provides entry.divided) {
                entry.content()
            }
        }
    }
}

/**
 * The large heading a Settings page leads with, under the bar's own small one —
 * the main page's "Settings", and every page opened from it.
 */
@Composable
internal fun SettingsPageTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.displayLarge,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 14.dp),
    )
}

/**
 * One inset card of rows, with an uppercase header above and an optional
 * plain-language [footer] below. Rows are separated by [RowDivider].
 */
@Composable
internal fun SettingsGroup(
    header: String? = null,
    footer: String? = null,
    /** Room above the card, where there is no [header] to provide it. */
    topSpacing: Dp = 26.dp,
    content: @Composable () -> Unit,
) {
    if (header != null) {
        Text(
            text = header.uppercase(Locale.ROOT),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                start = GROUP_INSET + 4.dp,
                end = GROUP_INSET,
                top = 26.dp,
                bottom = 8.dp,
            ),
        )
    } else {
        Spacer(Modifier.height(topSpacing))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GROUP_INSET)
            .clip(GroupShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        content()
    }
    if (footer != null) {
        Text(
            text = footer,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                start = GROUP_INSET + 4.dp,
                end = GROUP_INSET + 4.dp,
                top = 8.dp,
            ),
        )
    }
}

@Composable
internal fun RowDivider(startInset: Dp = TEXT_INSET) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startInset),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outline,
    )
}

/**
 * The standard row: glyph, title, optional subtitle, and on the right either
 * [trailing] (a switch, say) or the current [value] followed by a chevron.
 *
 * [iconPainter] is for the handful of rows whose glyph is a drawable rather
 * than a Material icon — the Dolby double-D, which is a mark and not something
 * to approximate with the nearest speaker outline. Exactly one of it and [icon]
 * is expected; the painter wins where both are given.
 *
 * [iconContent] takes the glyph's place outright — the account row's avatar —
 * and wins over both.
 */
@Composable
internal fun SettingsRow(
    icon: ImageVector? = null,
    title: String,
    subtitle: String? = null,
    subtitleContent: (@Composable () -> Unit)? = null,
    value: String? = null,
    badge: String? = null,
    enabled: Boolean = true,
    iconPainter: Painter? = null,
    iconContent: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    titleMaxLines: Int = 1,
    trailing: (@Composable () -> Unit)? = null,
) {
    val hasLeadingIcon = iconContent != null || iconPainter != null || icon != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .alpha(if (enabled) 1f else 0.45f)
            .heightIn(min = 52.dp)
            .padding(horizontal = ROW_INSET, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconContent != null) {
            iconContent()
        } else if (iconPainter != null) {
            Icon(
                painter = iconPainter,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(ICON_SIZE),
            )
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(ICON_SIZE),
            )
        }
        if (hasLeadingIcon) {
            Spacer(Modifier.width(ICON_GAP))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
                if (badge != null) {
                    Spacer(Modifier.width(8.dp))
                    Badge(badge)
                }
            }
            if (subtitleContent != null) {
                subtitleContent()
            } else if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        if (trailing != null) {
            trailing()
        } else if (value != null || onClick != null) {
            if (value != null) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Spacer(Modifier.width(4.dp))
            }
            Chevron()
        }
    }
}

/**
 * Whether the [SettingsSubRow] being drawn is a row of its own, under a
 * divider or at the top of its card, rather than hanging off the row above.
 * Set per row by [SearchableSettingsGroup], which knows which rows are divided.
 */
private val LocalSubRowStandalone = staticCompositionLocalOf { false }

/**
 * A toggle that reads as part of the option above it rather than a setting
 * of its own: no icon, no divider, and pulled up close against its parent
 * instead of getting the same breathing room a full [SettingsRow] gets.
 *
 * Also drawn as a plain toggle row of its own, under a divider. There it gets
 * the same gap above its title as below it, or the title sits on the line.
 */
@Composable
internal fun SettingsSubRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    badge: String? = null,
    subtitle: String? = null,
    enabled: Boolean = true,
    startInset: Dp = TEXT_INSET,
    indent: Dp = 0.dp,
    titleMaxLines: Int = 1,
    subtitleEndPadding: Dp = 0.dp,
    icon: ImageVector? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .alpha(if (enabled) 1f else 0.45f)
            .heightIn(min = 48.dp)
            .padding(
                start = (if (icon != null) ROW_INSET else startInset) + indent,
                end = ROW_INSET,
                top = if (LocalSubRowStandalone.current) 10.dp else 6.dp,
                bottom = 10.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(ICON_SIZE),
            )
            Spacer(Modifier.width(ICON_GAP))
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
                if (badge != null) {
                    Spacer(Modifier.width(8.dp))
                    Badge(badge)
                }
            }
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    modifier = Modifier.padding(end = subtitleEndPadding),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        IosSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

/** Marks the connection whose ceiling is actually in force right now. */
@Composable
internal fun Badge(text: String) {
    Text(
        text = text.uppercase(Locale.ROOT),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
internal fun Chevron() {
    Icon(
        SfIcons.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        modifier = Modifier.size(20.dp),
    )
}

/** A continuous setting: label and current value on one line, track beneath. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SliderRow(
    icon: ImageVector,
    title: String,
    value: String,
    sliderValue: Float,
    onSliderValue: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    subtitle: String? = null,
) {
    val colors = SliderDefaults.colors(
        thumbColor = MaterialTheme.colorScheme.primary,
        activeTrackColor = MaterialTheme.colorScheme.primary,
        inactiveTrackColor = MaterialTheme.colorScheme.outline,
    )
    Column(Modifier.padding(start = ROW_INSET, end = ROW_INSET, top = 12.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(ICON_SIZE),
            )
            Spacer(Modifier.width(ICON_GAP))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = sliderValue,
            onValueChange = onSliderValue,
            valueRange = valueRange,
            steps = steps,
            colors = colors,
            // Bare track: the step ticks and the end-stop dot are noise when the
            // value is already spelled out on the line above.
            track = { state ->
                SliderDefaults.Track(
                    sliderState = state,
                    colors = colors,
                    drawStopIndicator = null,
                    drawTick = { _, _ -> },
                )
            },
            modifier = Modifier.padding(start = ICON_SIZE + ICON_GAP),
        )
    }
}

/** Sign out: centered, accent-coloured, no glyph — the shape of a real one. */
@Composable
internal fun DestructiveRow(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * Sliding pill selector, for the handful of settings with two or three states —
 * and the Search tab's source switcher. See [PillSegmentedControl].
 */
@Composable
internal fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    disabled: Set<Int> = emptySet(),
    onReselect: ((Int) -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(),
    trackColor: Color? = null,
    pillColor: Color? = null,
    trackModifier: Modifier = Modifier,
) {
    PillSegmentedControl(
        options = options,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        modifier = modifier,
        enabled = enabled,
        disabled = disabled,
        onReselect = onReselect,
        scrollState = scrollState,
        trackColor = trackColor,
        pillColor = pillColor,
        trackModifier = trackModifier,
    )
}

// ---- Pages ------------------------------------------------------------------

/**
 * The groups of Settings that are pages of their own, in the order the main
 * page lists them. Account, Listen Together and Audio quality aren't here:
 * they stay on the main page, where they always were.
 */
enum class SettingsCategory(@param:StringRes val title: Int) {
    DOWNLOADS(R.string.downloads),
    PLAYBACK(R.string.playback),
    CONTENT_PREFERENCES(R.string.content_preferences),
    APPEARANCE(R.string.appearance),
    PERFORMANCE(R.string.performance),
    LOCAL_MUSIC(R.string.local_music),
    STORAGE(R.string.storage),
    YOUR_DATA(R.string.your_data),
    MISCELLANEOUS(R.string.miscellaneous),
    DIAGNOSTICS(R.string.diagnostics),
    LANGUAGE(R.string.language),
    CREDITS(R.string.credits),
    ;

    val icon: ImageVector
        get() = when (this) {
            DOWNLOADS -> SfIcons.Download
            PLAYBACK -> SfIcons.PlayCircle
            CONTENT_PREFERENCES -> SfIcons.Video
            APPEARANCE -> SfIcons.Appearance
            PERFORMANCE -> SfIcons.Performance
            LOCAL_MUSIC -> SfIcons.LibraryMusic
            STORAGE -> SfIcons.Storage
            YOUR_DATA -> SfIcons.YourData
            MISCELLANEOUS -> SfIcons.Miscellaneous
            DIAGNOSTICS -> SfIcons.Miscellaneous
            LANGUAGE -> SfIcons.Language
            CREDITS -> SfIcons.Groups
        }
}

/** The settings whose options are a page of their own — see [SettingsChoicePage]. */
enum class SettingsChoiceKind(@param:StringRes val title: Int) {
    AUDIO_QUALITY_WIFI(R.string.on_wifi),
    AUDIO_QUALITY_CELLULAR(R.string.on_mobile_data),
    DOWNLOAD_QUALITY(R.string.download_quality),
    DOWNLOAD_SAVE_TO(R.string.download_save_to),
    DOWNLOAD_TEMPLATE(R.string.download_template_title),
    DOWNLOAD_PLAYLIST_TEMPLATE(R.string.download_playlist_template_title),
    AUTOMIX_PERFORMANCE(R.string.automix_performance),
    BIT_PERFECT(R.string.bit_perfect_output),
    FONT(R.string.font),
    HOME(R.string.home),
    NOW_PLAYING_LAYOUT(R.string.now_playing_layout),
    DEFAULT_LAYOUT_SETTINGS(R.string.now_playing_layout),
    VINYL_LAYOUT_SETTINGS(R.string.now_playing_layout),
    POSTER_LAYOUT_SETTINGS(R.string.now_playing_layout),
    VINYL_APPEARANCE(R.string.vinyl_appearance),
    LYRICS_STYLE(R.string.lyrics_style),
}

@Composable
private fun HomeSectionSettings() {
    val overrides by AppSettings.homeSectionOverrides.collectAsStateWithLifecycle()
    val catalog by AppSettings.homeShelfCatalog.collectAsStateWithLifecycle()
    val featured = linkedMapOf(
        HomeSections.CAROUSEL to stringResource(R.string.home_show_carousel),
        HomeSections.CONTINUE to stringResource(R.string.home_continue_listening),
        HomeSections.RELEASE to stringResource(R.string.home_new_from_artists),
        HomeSections.SONG to stringResource(R.string.home_song_recommendations),
        HomeSections.ARTIST to stringResource(R.string.home_artist_recommendations),
    )
    val shelves = linkedMapOf(
        HomeSections.RECENTS to stringResource(R.string.home_recently_played),
        HomeSections.EXPLORE to stringResource(R.string.explore),
        HomeSections.RADIO to stringResource(R.string.radio),
        HomeSections.QUICK_PICKS to stringResource(R.string.shelf_quick_picks),
        HomeSections.MOODS to stringResource(R.string.find_your_mood),
        HomeSections.TOP_SONGS to stringResource(R.string.top_songs),
        HomeSections.TRENDING to stringResource(R.string.home_trending),
    )
    catalog.entries.sortedBy { it.value.lowercase(Locale.ROOT) }.forEach { (key, title) ->
        shelves.putIfAbsent(key, title)
    }
    HomeSectionSwitches(stringResource(R.string.home_featured_carousel), featured, overrides)
    HomeSectionSwitches(stringResource(R.string.home_shelves), shelves, overrides)
}

@Composable
private fun HomeSectionSwitches(title: String, sections: Map<String, String>, overrides: Map<String, Boolean>) {
    SettingsGroup(header = title) {
        sections.entries.forEachIndexed { index, (key, label) ->
            if (index > 0) RowDivider()
            val checked = HomeSections.visible(key, overrides)
            val sectionIcon = when (key) {
                HomeSections.CAROUSEL -> SfIcons.Appearance
                HomeSections.CONTINUE -> SfIcons.PlayCircle
                HomeSections.RELEASE -> SfIcons.AutoAwesome
                HomeSections.SONG -> SfIcons.MusicNote
                HomeSections.ARTIST -> SfIcons.Artist
                HomeSections.RECENTS -> SfIcons.History
                HomeSections.EXPLORE -> SfIcons.Apps
                HomeSections.RADIO -> SfIcons.Radio
                HomeSections.QUICK_PICKS -> SfIcons.PlaylistPlay
                HomeSections.MOODS -> SfIcons.Label
                HomeSections.TOP_SONGS -> SfIcons.BarChart
                HomeSections.TRENDING -> SfIcons.ShowChart
                else -> SfIcons.LibraryMusic
            }
            SettingsRow(
                icon = sectionIcon,
                title = label,
                titleMaxLines = Int.MAX_VALUE,
                trailing = { IosSwitch(checked = checked, onCheckedChange = { AppSettings.setHomeSectionVisible(key, it) }) },
                onClick = { AppSettings.setHomeSectionVisible(key, !checked) },
            )
        }
    }
}

/** The main page's list of categories: a glyph and a name each, and a chevron into it. */
@Composable
private fun SettingsCategoryList(localOnly: Boolean = false, onOpen: (SettingsCategory) -> Unit) {
    val visibleCategories = if (localOnly) {
        SettingsCategory.entries.filterNot {
            it == SettingsCategory.DOWNLOADS ||
                it == SettingsCategory.CONTENT_PREFERENCES
        }
    } else {
        SettingsCategory.entries
    }
    SettingsGroup {
        visibleCategories.forEachIndexed { index, category ->
            if (index > 0) RowDivider()
            SettingsRow(
                icon = category.icon,
                title = stringResource(category.title),
                onClick = { onOpen(category) },
            )
        }
    }
}

private const val SUPPORT_DEVELOPER_URL = "https://buymeacoffee.com/dabestakoh"
private const val REPO_URL = "https://github.com/dabestakoh/ReChord"
private const val LICENSE_URL = "$REPO_URL/blob/main/LICENSE"
private const val NOTICE_URL = "$REPO_URL/blob/main/NOTICE"

@Composable
private fun SettingsColophon(version: String, onOpenCredits: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val creditsLabel = stringResource(R.string.credits)
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = MaterialTheme.colorScheme.primary,
            textDecoration = TextDecoration.Underline,
        ),
    )
    val safeOpen: (LinkAnnotation) -> Unit = { link ->
        (link as? LinkAnnotation.Url)?.url?.let { url ->
            runCatching { uriHandler.openUri(url) }
        }
    }
    Text(
        text = buildAnnotatedString {
            val build = com.argon.luvionxt.BuildConfig.BUILD_NUMBER
            append("ReChord $version${if (build.isEmpty()) "" else " (b$build)"}  ·  ")
            withLink(LinkAnnotation.Url(REPO_URL, linkStyles, safeOpen)) { append("GitHub") }
            append("  ·  ")
            withLink(LinkAnnotation.Url(LICENSE_URL, linkStyles, safeOpen)) { append("GPL-3.0") }
            append("  ·  ")
            withLink(LinkAnnotation.Clickable("credits", linkStyles) { onOpenCredits() }) { append(creditsLabel) }
        },
        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 20.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = GROUP_INSET, end = GROUP_INSET, top = 24.dp, bottom = 8.dp),
    )
}

@Composable
private fun CreditsSearchGroup(search: SettingsSearch, onOpenSection: (SettingsCategory) -> Unit) {
    SearchableSettingsGroup(search) {
        val creditsTitle = stringResource(R.string.credits)
        row(creditsTitle, "license", "gpl", "open source", "notice", "attribution", "bitchord", "mochy", "auris") {
            SettingsRow(
                icon = SfIcons.Groups,
                title = creditsTitle,
                onClick = { onOpenSection(SettingsCategory.CREDITS) },
            )
        }
    }
}

@Composable
private fun SupportDeveloperGroup(search: SettingsSearch) {
    val uriHandler = LocalUriHandler.current
    SearchableSettingsGroup(search) {
        val title = stringResource(R.string.support_developer)
        row(title, "support", "developer", "coffee", "buy me a coffee", "donate", "tip") {
            SettingsRow(
                icon = SfIcons.Heart,
                title = title,
                subtitle = stringResource(R.string.support_developer_subtitle),
                onClick = { runCatching { uriHandler.openUri(SUPPORT_DEVELOPER_URL) } },
            )
        }
    }
}

@Composable
private fun StorageSettingsSection(
    search: SettingsSearch,
    localOnly: Boolean,
    cacheLimitBytes: Long,
    showCacheFolder: Boolean,
    onRequestClearSongCache: () -> Unit,
) {
    val context = LocalContext.current
    val cacheRevision by AudioCache.contentsChanged.collectAsStateWithLifecycle()
    val hasCachedSongs by produceState(initialValue = false, localOnly, cacheRevision) {
        value = if (localOnly) {
            withContext(Dispatchers.IO) { AudioCache.hasCachedData() }
        } else {
            true
        }
    }
    val cacheUnlimited = cacheLimitBytes == AppSettings.UNLIMITED_CACHE_LIMIT_BYTES
    val cacheLimitMb = if (cacheUnlimited) CACHE_UNLIMITED_STOP_MB else (cacheLimitBytes / (1024 * 1024)).toInt()
    val unlimitedLabel = stringResource(R.string.song_cache_unlimited)
    val cacheLimitLabel = if (cacheUnlimited) unlimitedLabel else formatCacheSize(cacheLimitMb)
    SearchableSettingsGroup(search, header = stringResource(R.string.storage)) {
        if (!localOnly) {
            val showCacheFolderTitle = stringResource(R.string.show_cache_folder)
            row(showCacheFolderTitle, "cache", "cached songs", "library", "folder") {
                SettingsRow(
                    icon = SfIcons.Cached,
                    title = showCacheFolderTitle,
                    subtitle = stringResource(R.string.show_cache_folder_subtitle),
                    trailing = {
                        IosSwitch(
                            checked = showCacheFolder,
                            onCheckedChange = AppSettings::setShowCacheFolder,
                        )
                    },
                    onClick = { AppSettings.setShowCacheFolder(!showCacheFolder) },
                )
            }
            val songCacheLimitTitle = stringResource(R.string.song_cache_limit)
            row(songCacheLimitTitle, "cache", "space", "unlimited") {
                SliderRow(
                    icon = SfIcons.Storage,
                    title = songCacheLimitTitle,
                    subtitle = when {
                        cacheUnlimited -> stringResource(R.string.song_cache_unlimited_subtitle)
                        cacheLimitMb > CACHE_WARNING_MB ->
                            stringResource(R.string.song_cache_large_subtitle, cacheLimitLabel)
                        else -> stringResource(R.string.song_cache_limit_subtitle)
                    },
                    value = cacheLimitLabel,
                    sliderValue = cacheLimitMb.toFloat(),
                    onSliderValue = {
                        AppSettings.setAudioCacheLimitBytes(it.roundToInt().toLong() * 1024 * 1024)
                    },
                    valueRange = (AppSettings.DEFAULT_CACHE_LIMIT_BYTES / (1024 * 1024)).toFloat()..
                        CACHE_UNLIMITED_STOP_MB.toFloat(),
                    steps = 19,
                )
            }
        }
        if (!localOnly || hasCachedSongs) {
            val clearSongCacheTitle = stringResource(R.string.clear_song_cache)
            row(clearSongCacheTitle, "cache", "free space") {
                SettingsRow(
                    icon = SfIcons.DeleteSweep,
                    title = clearSongCacheTitle,
                    subtitle = stringResource(R.string.clear_song_cache_subtitle),
                    onClick = onRequestClearSongCache,
                )
            }
        }
        val clearImageCacheTitle = stringResource(R.string.clear_image_cache)
        row(clearImageCacheTitle, "cache", "artwork", "free space") {
            SettingsRow(
                icon = SfIcons.DeleteSweep,
                title = clearImageCacheTitle,
                subtitle = stringResource(R.string.clear_image_cache_subtitle),
                onClick = {
                    val loader = SingletonImageLoader.get(context)
                    loader.memoryCache?.clear()
                    loader.diskCache?.clear()
                    Toast.makeText(context, context.getString(R.string.image_cache_cleared), Toast.LENGTH_SHORT).show()
                },
            )
        }
    }
}

/**
 * One of [SettingsChoiceKind]'s settings as a page: its options in a card,
 * the one in force ticked, and what the choice is about in the footer. A pick
 * is saved at once and [onChosen] then leaves the page, as the drawer this
 * replaces closed on one.
 */
@Composable
fun SettingsChoicePage(
    choice: SettingsChoiceKind,
    onChosen: () -> Unit,
    /** Asks before a bit-perfect mode is turned on — see [SettingsScreen]. */
    onConfirmBitPerfect: (BitPerfectMode) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    currentArtwork: String? = null,
    windowWidth: Dp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp,
    windowHeight: Dp = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp,
    onOpenChoice: (SettingsChoiceKind) -> Unit = {},
    onSpotifyCanvasAuth: () -> Unit = {},
) {
    // The vinyl editor, and the skin picker in landscape, keep their preview on
    // screen and scroll their own options, so the page around them must not.
    val appMode by AppSettings.appMode.collectAsStateWithLifecycle()
    val localOnly = appMode == com.argon.luvionxt.data.settings.AppMode.LOCAL_ONLY
    val landscapeWindow = windowWidth > windowHeight && windowWidth >= 560.dp
    val fixedPage = choice == SettingsChoiceKind.VINYL_APPEARANCE || (
        landscapeWindow && choice in listOf(
            SettingsChoiceKind.NOW_PLAYING_LAYOUT,
            SettingsChoiceKind.DEFAULT_LAYOUT_SETTINGS,
            SettingsChoiceKind.VINYL_LAYOUT_SETTINGS,
            SettingsChoiceKind.POSTER_LAYOUT_SETTINGS,
        )
        )
    val pageScroll = rememberScrollState()
    // In landscape the tabs and mini player share one row, so a fixed page
    // reserves only that much instead of the scrolling pages' deeper clearance.
    val pagePadding = if (choice == SettingsChoiceKind.VINYL_APPEARANCE && !landscapeWindow) {
        val direction = LocalLayoutDirection.current
        PaddingValues(
            start = contentPadding.calculateStartPadding(direction),
            top = contentPadding.calculateTopPadding(),
            end = contentPadding.calculateEndPadding(direction),
            bottom = 0.dp,
        )
    } else if (fixedPage && landscapeWindow) {
        val direction = LocalLayoutDirection.current
        val oneRow = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 96.dp
        PaddingValues(
            start = contentPadding.calculateStartPadding(direction),
            top = contentPadding.calculateTopPadding(),
            end = contentPadding.calculateEndPadding(direction),
            bottom = minOf(contentPadding.calculateBottomPadding(), oneRow),
        )
    } else contentPadding
    Column(
        modifier
            .fillMaxWidth()
            .then(if (fixedPage) Modifier.fillMaxHeight() else Modifier.verticalScroll(pageScroll))
            .padding(pagePadding),
    ) {
        // A short fixed page gives its title's room to the preview.
        if (!fixedPage || windowHeight >= 480.dp) SettingsPageTitle(stringResource(choice.title))
        when (choice) {
            SettingsChoiceKind.AUDIO_QUALITY_WIFI, SettingsChoiceKind.AUDIO_QUALITY_CELLULAR -> {
                val wifi = choice == SettingsChoiceKind.AUDIO_QUALITY_WIFI
                val wifiQuality by AppSettings.audioQualityWifi.collectAsStateWithLifecycle()
                val cellularQuality by AppSettings.audioQualityCellular.collectAsStateWithLifecycle()
                ChoiceGroup(
                    // Best first — the option most people want shouldn't be last.
                    options = AudioQuality.entries.reversed(),
                    selected = if (wifi) wifiQuality else cellularQuality,
                    label = { it.localizedLabel() },
                    detail = { stringResource(R.string.quality_hourly, it.detail, it.hourly) },
                    footer = stringResource(
                        R.string.audio_quality_connection,
                        stringResource(if (wifi) R.string.wifi else R.string.mobile_data).lowercase(Locale.getDefault()),
                    ),
                ) { quality ->
                    // Writes the one ceiling being edited and nothing else —
                    // which sources a rung consults is read per stream off the
                    // connection in force; see [AudioQuality.permits].
                    if (wifi) AppSettings.setAudioQualityWifi(quality) else AppSettings.setAudioQualityCellular(quality)
                    onChosen()
                }
            }

            // Priced per track rather than per hour, unlike the streaming
            // ceilings: a stream is paid for again on every replay, a download
            // once. Same list, different question.
            SettingsChoiceKind.DOWNLOAD_QUALITY -> {
                val selected by AppSettings.downloadQuality.collectAsStateWithLifecycle()
                ChoiceGroup(
                    options = DownloadQuality.entries.reversed(),
                    selected = selected,
                    label = { it.localizedLabel() },
                    detail = { stringResource(R.string.quality_per_track, it.detail, it.perTrack) },
                    footer = stringResource(R.string.download_quality_dialog_subtitle),
                ) { quality ->
                    AppSettings.setDownloadQuality(quality)
                    onChosen()
                }
            }

            SettingsChoiceKind.DOWNLOAD_SAVE_TO -> {
                DownloadSaveToChoicePage(onChosen = onChosen)
            }

            SettingsChoiceKind.DOWNLOAD_TEMPLATE -> {
                DownloadTemplateEditorPage(isPlaylist = false, onSaved = onChosen)
            }

            SettingsChoiceKind.DOWNLOAD_PLAYLIST_TEMPLATE -> {
                DownloadTemplateEditorPage(isPlaylist = true, onSaved = onChosen)
            }

            SettingsChoiceKind.AUTOMIX_PERFORMANCE -> {
                val selected by AppSettings.automixPerformanceMode.collectAsStateWithLifecycle()
                ChoiceGroup(
                    options = AutomixPerformanceMode.entries,
                    selected = selected,
                    label = { it.localizedLabel() },
                    detail = {
                        stringResource(
                            when (it) {
                                AutomixPerformanceMode.EFFICIENT -> R.string.automix_mode_efficient_subtitle
                                AutomixPerformanceMode.BALANCED -> R.string.automix_mode_balanced_subtitle
                                AutomixPerformanceMode.PERFORMANCE -> R.string.automix_mode_performance_subtitle
                            },
                        )
                    },
                    footer = stringResource(R.string.automix_performance_warning),
                ) { mode ->
                    AppSettings.setAutomixPerformanceMode(mode)
                    onChosen()
                }
            }

            SettingsChoiceKind.BIT_PERFECT -> {
                val selected by AppSettings.bitPerfectMode.collectAsStateWithLifecycle()
                ChoiceGroup(
                    options = listOf(BitPerfectMode.OFF, BitPerfectMode.USB_ANDROID, BitPerfectMode.USB_DIRECT),
                    selected = selected,
                    label = { it.localizedLabel() },
                    detail = { it.description() },
                    footer = stringResource(R.string.bit_perfect_sheet_warning),
                    enabled = { it.isSupported },
                ) { mode ->
                    onChosen()
                    // Leaving the mode needs no warning; entering it hands
                    // volume to the DAC, at full scale.
                    if (mode == BitPerfectMode.OFF) AppSettings.setBitPerfectMode(mode) else onConfirmBitPerfect(mode)
                }
            }

            SettingsChoiceKind.HOME -> HomeSectionSettings()
            SettingsChoiceKind.NOW_PLAYING_LAYOUT,
            SettingsChoiceKind.DEFAULT_LAYOUT_SETTINGS,
            SettingsChoiceKind.VINYL_LAYOUT_SETTINGS,
            SettingsChoiceKind.POSTER_LAYOUT_SETTINGS -> {
                val layout by AppSettings.nowPlayingLayout.collectAsStateWithLifecycle()
                var defaultHide by rememberSaveable { mutableStateOf(AppSettings.hideVolumeBar.value) }
                var vinylHide by rememberSaveable { mutableStateOf(AppSettings.hideVinylVolumeBar.value) }
                var posterHide by rememberSaveable { mutableStateOf(AppSettings.hidePosterVolumeBar.value) }
                var fullBleed by rememberSaveable { mutableStateOf(AppSettings.fullBleedArtwork.value) }
                var theme by rememberSaveable { mutableStateOf(AppSettings.playerTheme.value) }
                var cellular by rememberSaveable { mutableStateOf(AppSettings.canvasOverCellular.value) }
                var autoHide by rememberSaveable { mutableStateOf(AppSettings.spotifyCanvasAutoHide.value) }
                val coversEnabled by AppSettings.animatedCanvas.collectAsStateWithLifecycle()
                val syncedLyrics by AppSettings.syncedLyrics.collectAsStateWithLifecycle()
                val posterVisualizer by AppSettings.posterVisualizer.collectAsStateWithLifecycle()
                val posterInteractiveLyrics by AppSettings.posterInteractiveLyrics.collectAsStateWithLifecycle()
                val vinylLandscapeFullDisc by AppSettings.vinylLandscapeFullDisc.collectAsStateWithLifecycle()
                val hideVolume: (NowPlayingLayout) -> Boolean = { skin ->
                    when (skin) {
                        NowPlayingLayout.DEFAULT -> defaultHide
                        NowPlayingLayout.VINYL -> vinylHide
                        NowPlayingLayout.POSTER -> posterHide
                    }
                }
                NowPlayingLayoutPicker(
                    selected = layout,
                    initialPage = when (choice) {
                        SettingsChoiceKind.DEFAULT_LAYOUT_SETTINGS -> NowPlayingLayout.DEFAULT
                        SettingsChoiceKind.VINYL_LAYOUT_SETTINGS -> NowPlayingLayout.VINYL
                        SettingsChoiceKind.POSTER_LAYOUT_SETTINGS -> NowPlayingLayout.POSTER
                        else -> layout
                    },
                    onApply = {
                        AppSettings.applyNowPlayingLayoutSettings(
                            it, defaultHide, vinylHide, posterHide, fullBleed, theme, cellular, autoHide,
                        )
                        onChosen()
                    },
                    onDismiss = onChosen,
                    modifier = if (fixedPage) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth(),
                    showTitle = false,
                    artwork = currentArtwork,
                    hideVolumeFor = hideVolume,
                    defaultArtworkFullBleed = fullBleed,
                    defaultPlayerTheme = theme,
                    availableHeight = windowHeight,
                    options = { skin ->
                        Column(Modifier.fillMaxWidth()) {
                            if (skin == NowPlayingLayout.VINYL) {
                                SettingsRow(
                                    icon = SfIcons.Appearance,
                                    title = stringResource(R.string.vinyl_appearance),
                                    trailing = { Chevron() },
                                    onClick = { onOpenChoice(SettingsChoiceKind.VINYL_APPEARANCE) },
                                )
                            }
                            val volumeHidden = hideVolume(skin)
                            val setVolumeHidden: (Boolean) -> Unit = { hidden ->
                                when (skin) {
                                    NowPlayingLayout.DEFAULT -> defaultHide = hidden
                                    NowPlayingLayout.VINYL -> vinylHide = hidden
                                    NowPlayingLayout.POSTER -> posterHide = hidden
                                }
                            }
                            SettingsRow(
                                icon = SfIcons.VolumeOff,
                                title = stringResource(R.string.hide_volume_bar),
                                trailing = { IosSwitch(checked = volumeHidden, onCheckedChange = setVolumeHidden) },
                                onClick = { setVolumeHidden(!volumeHidden) },
                            )
                            if (skin == NowPlayingLayout.VINYL) {
                                SettingsRow(
                                    icon = SfIcons.Album,
                                    title = stringResource(R.string.vinyl_landscape_full_disc),
                                    subtitle = stringResource(R.string.vinyl_landscape_full_disc_subtitle),
                                    trailing = { IosSwitch(checked = vinylLandscapeFullDisc, onCheckedChange = AppSettings::setVinylLandscapeFullDisc) },
                                    onClick = { AppSettings.setVinylLandscapeFullDisc(!vinylLandscapeFullDisc) },
                                )
                            }
                            if (skin == NowPlayingLayout.POSTER) {
                                SettingsRow(
                                    icon = SfIcons.GraphicEq,
                                    title = stringResource(R.string.poster_visualizer),
                                    subtitle = stringResource(R.string.poster_visualizer_subtitle),
                                    trailing = { IosSwitch(checked = posterVisualizer, onCheckedChange = AppSettings::setPosterVisualizer) },
                                    onClick = { AppSettings.setPosterVisualizer(!posterVisualizer) },
                                )
                                SettingsRow(
                                    icon = SfIcons.Notes,
                                    title = stringResource(R.string.synced_lyrics),
                                    subtitle = stringResource(R.string.poster_live_lyrics_subtitle),
                                    trailing = { IosSwitch(checked = syncedLyrics, onCheckedChange = AppSettings::setSyncedLyrics) },
                                    onClick = { AppSettings.setSyncedLyrics(!syncedLyrics) },
                                )
                                SettingsRow(
                                    icon = SfIcons.AutoAwesome,
                                    title = stringResource(R.string.poster_interactive_lyrics),
                                    subtitle = stringResource(R.string.poster_interactive_lyrics_subtitle),
                                    titleMaxLines = 2,
                                    trailing = { IosSwitch(checked = posterInteractiveLyrics, onCheckedChange = AppSettings::setPosterInteractiveLyrics) },
                                    onClick = { AppSettings.setPosterInteractiveLyrics(!posterInteractiveLyrics) },
                                )
                            }
                            if (skin == NowPlayingLayout.DEFAULT) {
                                if (fullBleedArtworkAvailable(windowWidth)) {
                                    SettingsRow(
                                        icon = SfIcons.Fullscreen,
                                        title = stringResource(R.string.full_screen_cover_art),
                                        subtitle = stringResource(R.string.full_screen_cover_art_subtitle),
                                        trailing = { IosSwitch(checked = fullBleed, onCheckedChange = { fullBleed = it }) },
                                        onClick = { fullBleed = !fullBleed },
                                    )
                                }
                                SettingsRow(
                                    icon = SfIcons.Gradient,
                                    title = stringResource(R.string.player_theme),
                                    subtitle = theme.description(),
                                )
                                SegmentedControl(
                                    options = PlayerTheme.entries.map { it.localizedLabel() },
                                    selectedIndex = theme.ordinal,
                                    onSelect = { theme = PlayerTheme.entries[it] },
                                    modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, top = 4.dp, bottom = 8.dp),
                                )
                                if (!localOnly) {
                                    SettingsRow(
                                        icon = SfIcons.AutoAwesome,
                                        title = stringResource(R.string.animated_cover_art),
                                        subtitle = stringResource(R.string.animated_cover_art_subtitle),
                                        trailing = { IosSwitch(checked = coversEnabled, onCheckedChange = AppSettings::setAnimatedCanvas) },
                                        onClick = { AppSettings.setAnimatedCanvas(!coversEnabled) },
                                    )
                                    if (coversEnabled) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable(onClick = onSpotifyCanvasAuth)
                                                .padding(start = TEXT_INSET, end = ROW_INSET, top = 4.dp, bottom = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = stringResource(R.string.integrate_spotify_canvas),
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onBackground,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Spacer(Modifier.width(16.dp))
                                            Chevron()
                                        }
                                        SettingsSubRow(
                                            stringResource(R.string.animated_cover_cellular),
                                            checked = cellular,
                                            onCheckedChange = { cellular = it },
                                            icon = SfIcons.SignalCellularAlt,
                                        )
                                        SettingsSubRow(
                                            stringResource(R.string.spotify_canvas_auto_hide),
                                            checked = autoHide,
                                            onCheckedChange = { autoHide = it },
                                            subtitle = stringResource(R.string.spotify_canvas_auto_hide_subtitle),
                                            icon = SfIcons.VisibilityOff,
                                        )
                                    }
                                }
                            }
                        }
                    },
                )
            }
            SettingsChoiceKind.VINYL_APPEARANCE -> {
                val appearance by AppSettings.vinylAppearance.collectAsStateWithLifecycle()
                val bottomClearance = if (landscapeWindow) 0.dp else contentPadding.calculateBottomPadding()
                VinylAppearanceEditor(
                    appearance, AppSettings::setVinylAppearance, currentArtwork,
                    Modifier.fillMaxWidth().weight(1f).padding(horizontal = ROW_INSET),
                    availableHeight = windowHeight,
                    bottomContentPadding = bottomClearance,
                )
            }
            SettingsChoiceKind.LYRICS_STYLE -> {
                val style by AppSettings.lyricsStyle.collectAsStateWithLifecycle()
                LyricsStyleSample(style, Modifier.fillMaxWidth().padding(ROW_INSET))
                ChoiceGroup(
                    options = LyricsStyle.entries - LyricsStyle.DEFAULT,
                    selected = style,
                    label = { lyricsStyleLabel(it) },
                    footer = stringResource(R.string.lyrics_style_scope),
                    onSelect = AppSettings::setLyricsStyle,
                )
            }
            SettingsChoiceKind.FONT -> {
                val selected by AppSettings.appFont.collectAsStateWithLifecycle()
                ChoiceGroup(
                    options = AppFont.entries,
                    selected = selected,
                    label = { it.localizedLabel() },
                    detail = { it.description() },
                    footer = stringResource(R.string.font_footer),
                ) { font ->
                    AppSettings.setAppFont(font)
                    onChosen()
                }
            }
        }
        if (!fixedPage) Spacer(Modifier.height(32.dp))
    }
}

/**
 * A card of options, one of them ticked: the body of every choice page. A
 * label and a dimmer line under it per option; [enabled] greys out the ones
 * this device can't take.
 */
@Composable
internal fun <T> ChoiceGroup(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    footer: String?,
    detail: (@Composable (T) -> String)? = null,
    enabled: (T) -> Boolean = { true },
    /** Set where the card is one of several on its page rather than the whole of it. */
    header: String? = null,
    onSelect: (T) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    // Every page it is the body of leads with its large heading — see
    // [SettingsPageTitle], whose own bottom padding is all the room it needs.
    SettingsGroup(header = header, footer = footer, topSpacing = 0.dp) {
        options.forEachIndexed { index, option ->
            if (index > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = ROW_INSET),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
            val available = enabled(option)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = available) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(option)
                    }
                    .alpha(if (available) 1f else 0.45f)
                    .heightIn(min = 52.dp)
                    .padding(horizontal = ROW_INSET, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = label(option),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    detail?.let {
                        Text(
                            text = it(option),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (option == selected) {
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        SfIcons.Check,
                        contentDescription = stringResource(R.string.selected),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
