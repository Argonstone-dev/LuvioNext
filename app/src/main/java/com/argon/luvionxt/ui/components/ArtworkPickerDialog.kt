package com.argon.luvionxt.ui.components

import android.app.Activity
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.argon.luvionxt.R
import com.argon.luvionxt.data.ArtworkCandidate
import com.argon.luvionxt.data.ArtworkSearchRepository
import com.argon.luvionxt.data.ArtworkSource
import com.argon.luvionxt.data.LocalFileOps
import com.argon.luvionxt.data.LocalTagWriter
import com.argon.luvionxt.data.NormalizedJpeg
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.AppSettings
import kotlinx.coroutines.launch

/** Target payload for [ArtworkPickerDialog] — either a single local song or a whole local album. */
data class ArtworkEditRequest(
    val songs: List<Song>,
    val title: String,
    val subtitle: String,
    val initialQuery: String,
    val currentCoverUrl: String?,
    val albumMode: Boolean,
)

private sealed class SelectedCoverPreview {
    data class Remote(val candidate: ArtworkCandidate) : SelectedCoverPreview()
    data class LocalUri(val uri: Uri) : SelectedCoverPreview()
}

/**
 * Multi-source online album art picker (iTunes, Deezer, YouTube Music) + manual Photo Picker
 * upload for a single local song or a whole local album.
 */
@Composable
internal fun ArtworkPickerDialog(
    request: ArtworkEditRequest,
    onApplied: (List<Song>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val useGlass = LocalLiquidGlassEnabled.current && isGlassSupported() && !reduceDynamicBlur

    var query by remember(request) { mutableStateOf(request.initialQuery) }
    var selectedSource by remember(request) { mutableStateOf<ArtworkSource?>(null) }
    var results by remember(request) { mutableStateOf<List<ArtworkCandidate>>(emptyList()) }
    var searching by remember(request) { mutableStateOf(false) }
    var hasSearched by remember(request) { mutableStateOf(false) }

    var preview by remember(request) { mutableStateOf<SelectedCoverPreview?>(null) }
    var saving by remember { mutableStateOf(false) }
    var progressDone by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(request.songs.size) }
    var pendingJpeg by remember { mutableStateOf<NormalizedJpeg?>(null) }
    var searchJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    val hasCustomOverride = remember(request.songs) {
        request.songs.any { LocalTagWriter.hasCustomArtworkOverride(it) }
    }

    fun runSearch(term: String) {
        val trimmed = term.trim()
        if (trimmed.isEmpty()) return
        keyboard?.hide()
        searchJob?.cancel()
        searching = true
        searchJob = scope.launch {
            results = ArtworkSearchRepository.search(trimmed, albumMode = request.albumMode)
            searching = false
            hasSearched = true
        }
    }

    LaunchedEffect(request) {
        if (request.initialQuery.isNotBlank()) {
            runSearch(request.initialQuery)
        }
    }

    fun executeBatchSave(
        jpeg: NormalizedJpeg,
        afterGrant: Boolean,
        launchPermission: (IntentSenderRequest) -> Unit,
    ) {
        saving = true
        progressDone = 0
        progressTotal = request.songs.size
        scope.launch {
            val res = LocalTagWriter.saveArtworkBatch(
                context = context,
                songs = request.songs,
                jpeg = jpeg,
                afterSystemGrant = afterGrant,
                onProgress = { done, total ->
                    progressDone = done
                    progressTotal = total
                },
            )
            when (res) {
                is LocalTagWriter.BatchArtworkResult.Saved -> {
                    saving = false
                    val msg = if (res.embeddedCount > 0) {
                        context.getString(R.string.artwork_updated)
                    } else {
                        context.getString(R.string.artwork_updated_app_only)
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    onApplied(res.updatedSongs)
                    onDismiss()
                }
                is LocalTagWriter.BatchArtworkResult.NeedsWritePermission -> {
                    saving = false
                    val pi = LocalFileOps.createWriteRequestIntent(context, res.mediaUris)
                    if (pi != null) {
                        pendingJpeg = jpeg
                        launchPermission(IntentSenderRequest.Builder(pi.intentSender).build())
                    } else {
                        // Fall back cleanly to app-only if system write dialog is unavailable.
                        executeBatchSave(jpeg, afterGrant = true, launchPermission = launchPermission)
                    }
                }
                is LocalTagWriter.BatchArtworkResult.Error -> {
                    saving = false
                    Toast.makeText(context, R.string.artwork_update_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun executeResetAppOnly() {
        saving = true
        scope.launch {
            when (val res = LocalTagWriter.clearCustomArtworkOverrides(context, request.songs)) {
                is LocalTagWriter.BatchArtworkResult.Saved -> {
                    saving = false
                    Toast.makeText(context, R.string.artwork_reset_done, Toast.LENGTH_SHORT).show()
                    onApplied(res.updatedSongs)
                    onDismiss()
                }
                else -> {
                    saving = false
                    Toast.makeText(context, R.string.artwork_update_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val writePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val jpeg = pendingJpeg
        pendingJpeg = null
        if (jpeg == null) return@rememberLauncherForActivityResult
        if (result.resultCode == Activity.RESULT_OK) {
            executeBatchSave(jpeg, afterGrant = true) {}
        } else {
            // User declined system file-write dialog: fall back safely to app-only so their choice isn't lost.
            executeBatchSave(jpeg, afterGrant = true) {}
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            preview = SelectedCoverPreview.LocalUri(uri)
        }
    }

    val fallbackContentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            preview = SelectedCoverPreview.LocalUri(uri)
        }
    }

    fun launchPhotoPicker() {
        runCatching {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }.onFailure {
            runCatching { fallbackContentLauncher.launch("image/*") }
        }
    }

    val filteredResults = remember(results, selectedSource) {
        if (selectedSource == null) results else results.filter { it.source == selectedSource }
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val isLandscape = maxWidth >= 560.dp && maxHeight < maxWidth
            val dialogWidth = if (isLandscape) (maxWidth * 0.90f).coerceAtMost(680.dp) else maxWidth.coerceAtMost(500.dp)
            val dialogMaxHeight = (maxHeight * 0.92f).coerceAtMost(if (isLandscape) 520.dp else 720.dp)

            val dialogShape = RoundedCornerShape(24.dp)
            Surface(
                modifier = Modifier
                    .width(dialogWidth)
                    .heightIn(max = dialogMaxHeight)
                    .then(if (useGlass) Modifier.liquidGlassRim(dialogShape) else Modifier),
                shape = dialogShape,
                color = if (useGlass) scheme.surface.copy(alpha = 0.86f) else scheme.surface,
                contentColor = scheme.onSurface,
                border = BorderStroke(
                    if (useGlass) GLASS_EDGE_WIDTH else 1.dp,
                    if (useGlass) GLASS_EDGE_COLOR else scheme.outline,
                ),
                tonalElevation = 0.dp,
            ) {
                Column(Modifier.padding(16.dp)) {
                    // Header: current cover thumbnail + title + close
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(scheme.surfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!request.currentCoverUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = request.currentCoverUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.Album,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    if (request.albumMode) R.string.change_album_art else R.string.change_artwork,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = if (request.albumMode && request.songs.size > 1) {
                                "${request.title} · ${stringResource(R.string.artwork_tracks_count, request.songs.size)}"
                            } else {
                                request.title
                            }
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { if (!saving) onDismiss() }, enabled = !saving) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close))
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    val activePreview = preview
                    if (activePreview != null) {
                        // Confirmation & Apply preview screen (scrollable on short screens)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val model: Any = when (activePreview) {
                                is SelectedCoverPreview.Remote -> activePreview.candidate.fullUrl
                                is SelectedCoverPreview.LocalUri -> activePreview.uri
                            }
                            Box(
                                modifier = Modifier
                                    .size(if (isLandscape) 156.dp else 220.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(scheme.surfaceVariant)
                                    .border(1.dp, scheme.outline, RoundedCornerShape(16.dp)),
                            ) {
                                AsyncImage(
                                    model = model,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            if (activePreview is SelectedCoverPreview.Remote) {
                                Text(
                                    text = activePreview.candidate.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (activePreview.candidate.subtitle.isNotBlank()) {
                                    Text(
                                        text = "${activePreview.candidate.subtitle} · ${sourceLabel(activePreview.candidate.source)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (saving) {
                                Spacer(Modifier.height(14.dp))
                                if (progressTotal > 1) {
                                    LinearProgressIndicator(
                                        progress = { (progressDone.toFloat() / progressTotal.coerceAtLeast(1)).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = scheme.primary,
                                        trackColor = scheme.onSurface.copy(alpha = 0.14f),
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = stringResource(R.string.artwork_updating_progress, progressDone, progressTotal),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = scheme.onSurfaceVariant,
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = scheme.primary,
                                        trackColor = scheme.onSurface.copy(alpha = 0.14f),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        ) {
                            TextButton(
                                onClick = { preview = null },
                                enabled = !saving,
                                colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurface),
                            ) {
                                Text(stringResource(R.string.back), maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = {
                                    saving = true
                                    scope.launch {
                                        val normalized = when (activePreview) {
                                            is SelectedCoverPreview.Remote ->
                                                ArtworkSearchRepository.fetchAndNormalizeJpeg(activePreview.candidate.fullUrl)
                                            is SelectedCoverPreview.LocalUri ->
                                                ArtworkSearchRepository.decodeAndNormalizeJpeg(context, activePreview.uri)
                                        }
                                        if (normalized == null) {
                                            saving = false
                                            Toast.makeText(context, R.string.artwork_update_failed, Toast.LENGTH_SHORT).show()
                                            return@launch
                                        }
                                        executeBatchSave(
                                            jpeg = normalized,
                                            afterGrant = false,
                                            launchPermission = { writePermissionLauncher.launch(it) },
                                        )
                                    }
                                },
                                enabled = !saving,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = scheme.primary,
                                    contentColor = scheme.onPrimary,
                                ),
                            ) {
                                Text(stringResource(R.string.artwork_apply), maxLines = 1, softWrap = false)
                            }
                        }
                    } else {
                        // Search bar
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = {
                                Text(
                                    stringResource(R.string.search_artwork_hint),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            singleLine = true,
                            enabled = !saving,
                            trailingIcon = {
                                IconButton(onClick = { runSearch(query) }, enabled = !searching && query.isNotBlank()) {
                                    Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.search))
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { runSearch(query) }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = scheme.primary,
                                unfocusedBorderColor = if (useGlass) GLASS_EDGE_COLOR else scheme.outline,
                                focusedTextColor = scheme.onSurface,
                                unfocusedTextColor = scheme.onSurface,
                                cursorColor = scheme.primary,
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Spacer(Modifier.height(10.dp))

                        // Source filter pills (ReChord monochrome / Liquid Glass style)
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(end = 4.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            item("all") {
                                ArtworkSourcePill(
                                    label = stringResource(R.string.artwork_source_all),
                                    selected = selectedSource == null,
                                    useGlass = useGlass,
                                    onClick = { selectedSource = null },
                                )
                            }
                            item("itunes") {
                                ArtworkSourcePill(
                                    label = stringResource(R.string.artwork_source_itunes),
                                    selected = selectedSource == ArtworkSource.ITUNES,
                                    useGlass = useGlass,
                                    onClick = { selectedSource = ArtworkSource.ITUNES },
                                )
                            }
                            item("deezer") {
                                ArtworkSourcePill(
                                    label = stringResource(R.string.artwork_source_deezer),
                                    selected = selectedSource == ArtworkSource.DEEZER,
                                    useGlass = useGlass,
                                    onClick = { selectedSource = ArtworkSource.DEEZER },
                                )
                            }
                            item("ytm") {
                                ArtworkSourcePill(
                                    label = stringResource(R.string.artwork_source_ytm),
                                    selected = selectedSource == ArtworkSource.YOUTUBE_MUSIC,
                                    useGlass = useGlass,
                                    onClick = { selectedSource = ArtworkSource.YOUTUBE_MUSIC },
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Manual device upload + optional Reset cover row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val pillBg = if (useGlass) glassIndicatorColor() else scheme.onSurface.copy(alpha = 0.09f)
                            val pillBorder = if (useGlass) GLASS_EDGE_COLOR else scheme.outline
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .clip(CircleShape)
                                    .background(pillBg)
                                    .then(if (useGlass) Modifier.liquidGlassRim(CircleShape) else Modifier)
                                    .border(if (useGlass) GLASS_EDGE_WIDTH else 1.dp, pillBorder, CircleShape)
                                    .clickable(enabled = !saving, onClick = ::launchPhotoPicker)
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.Image,
                                    contentDescription = null,
                                    tint = scheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.choose_from_device),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (hasCustomOverride) {
                                TextButton(
                                    onClick = ::executeResetAppOnly,
                                    enabled = !saving,
                                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurface),
                                ) {
                                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.reset_cover), maxLines = 1, softWrap = false)
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        if (saving) {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = scheme.primary,
                                trackColor = scheme.onSurface.copy(alpha = 0.14f),
                            )
                            Spacer(Modifier.height(8.dp))
                        }

                        // Online results grid
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .heightIn(min = 120.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                searching -> {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(28.dp),
                                        strokeWidth = 2.5.dp,
                                        color = scheme.primary,
                                    )
                                }
                                filteredResults.isEmpty() -> {
                                    Text(
                                        text = if (hasSearched) stringResource(R.string.artwork_no_results) else "",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                                else -> {
                                    LazyVerticalGrid(
                                        columns = GridCells.Adaptive(minSize = 104.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        items(filteredResults, key = { it.id }) { candidate ->
                                            ArtworkCandidateTile(
                                                candidate = candidate,
                                                onClick = { preview = SelectedCoverPreview.Remote(candidate) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtworkSourcePill(
    label: String,
    selected: Boolean,
    useGlass: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val bg = when {
        selected -> scheme.primary
        useGlass -> glassIndicatorColor()
        else -> scheme.onSurface.copy(alpha = 0.08f)
    }
    val fg = if (selected) scheme.onPrimary else scheme.onSurfaceVariant
    val borderColor = when {
        selected -> scheme.primary
        useGlass -> GLASS_EDGE_COLOR
        else -> scheme.outline
    }
    Box(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(CircleShape)
            .background(bg)
            .then(if (!selected && useGlass) Modifier.liquidGlassRim(CircleShape) else Modifier)
            .border(if (useGlass && !selected) GLASS_EDGE_WIDTH else 1.dp, borderColor, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun ArtworkCandidateTile(
    candidate: ArtworkCandidate,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceVariant),
        ) {
            AsyncImage(
                model = candidate.previewUrl,
                contentDescription = candidate.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            val badge = buildString {
                append(sourceBadge(candidate.source))
                if (candidate.width != null && candidate.width > 0) {
                    append(" · ")
                    append(candidate.width)
                }
            }
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = candidate.title,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (candidate.subtitle.isNotBlank()) {
            Text(
                text = candidate.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun sourceLabel(source: ArtworkSource): String = when (source) {
    ArtworkSource.ITUNES -> stringResource(R.string.artwork_source_itunes)
    ArtworkSource.DEEZER -> stringResource(R.string.artwork_source_deezer)
    ArtworkSource.YOUTUBE_MUSIC -> stringResource(R.string.artwork_source_ytm)
}

private fun sourceBadge(source: ArtworkSource): String = when (source) {
    ArtworkSource.ITUNES -> "iTunes"
    ArtworkSource.DEEZER -> "Deezer"
    ArtworkSource.YOUTUBE_MUSIC -> "YTM"
}
