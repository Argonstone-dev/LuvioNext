/*
 * Copyright (C) 2026 BitChord Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */
package com.argon.luvionxt.ui.screens

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argon.luvionxt.R
import com.argon.luvionxt.data.LocalStorageVolumes
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.DownloadSaveMode
import com.argon.luvionxt.download.DownloadPathTemplate
import com.argon.luvionxt.download.DownloadStore

internal fun isTelevisionDevice(context: Context): Boolean {
    val uiMode = (context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType
    if (uiMode == Configuration.UI_MODE_TYPE_TELEVISION) return true
    return context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}

@Composable
internal fun downloadSaveModeValueLabel(
    mode: DownloadSaveMode,
    folderUri: String?,
): String = when (mode) {
    DownloadSaveMode.MUSIC -> stringResource(R.string.download_save_mode_music)
    DownloadSaveMode.CUSTOM -> DownloadStore.displayNameForTreeUri(folderUri)
        ?: stringResource(R.string.download_save_mode_custom)
    DownloadSaveMode.PRIVATE -> stringResource(R.string.download_save_mode_private)
}

@Composable
internal fun DownloadSaveToChoicePage(
    onChosen: () -> Unit,
) {
    val context = LocalContext.current
    val selectedMode by AppSettings.downloadSaveMode.collectAsStateWithLifecycle()
    val folderUri by AppSettings.downloadFolderUri.collectAsStateWithLifecycle()
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val showCustomFolder = remember(context) {
        !isTelevisionDevice(context)
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { picked: Uri? ->
        if (picked == null) return@rememberLauncherForActivityResult
        if (DownloadStore.isUnsuitableTreeUri(picked)) {
            errorMessage = context.getString(R.string.download_folder_unsuitable)
            return@rememberLauncherForActivityResult
        }
        val granted = runCatching {
            context.contentResolver.takePersistableUriPermission(
                picked,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            true
        }.getOrDefault(false)
        if (!granted) {
            errorMessage = context.getString(R.string.download_folder_unsuitable)
            return@rememberLauncherForActivityResult
        }
        val oldUri = AppSettings.downloadFolderUri.value
        val newUri = picked.toString()
        if (oldUri != null && oldUri != newUri) {
            DownloadStore.releaseDownloadFolderGrantIfUnused(context, oldUri)
        }
        errorMessage = null
        AppSettings.setDownloadFolderUri(newUri)
        AppSettings.setDownloadSaveMode(DownloadSaveMode.CUSTOM)
        onChosen()
    }

    val options = buildList {
        add(DownloadSaveMode.MUSIC)
        if (showCustomFolder) add(DownloadSaveMode.CUSTOM)
        add(DownloadSaveMode.PRIVATE)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                options.forEachIndexed { index, mode ->
                    val label = when (mode) {
                        DownloadSaveMode.MUSIC -> stringResource(R.string.download_save_mode_music)
                        DownloadSaveMode.CUSTOM -> stringResource(R.string.download_save_mode_custom)
                        DownloadSaveMode.PRIVATE -> stringResource(R.string.download_save_mode_private)
                    }
                    val detail = when (mode) {
                        DownloadSaveMode.MUSIC -> stringResource(R.string.download_save_mode_music_detail)
                        DownloadSaveMode.CUSTOM -> DownloadStore.displayNameForTreeUri(folderUri)
                            ?: stringResource(R.string.download_save_mode_custom_detail)
                        DownloadSaveMode.PRIVATE -> stringResource(R.string.download_save_mode_private_detail)
                    }
                    val isSelected = selectedMode == mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                errorMessage = null
                                if (mode == DownloadSaveMode.CUSTOM) {
                                    runCatching {
                                        folderPicker.launch(folderUri?.let(Uri::parse))
                                    }.onFailure {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.download_folder_picker_unavailable),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                } else {
                                    AppSettings.setDownloadSaveMode(mode)
                                    onChosen()
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    if (index < options.lastIndex) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
        }

        errorMessage?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        Text(
            text = stringResource(R.string.download_save_to_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadTemplateEditorPage(
    isPlaylist: Boolean,
    onSaved: () -> Unit,
) {
    val current by (if (isPlaylist) AppSettings.downloadPlaylistTemplate else AppSettings.downloadTemplate)
        .collectAsStateWithLifecycle()
    var draft by rememberSaveable(isPlaylist, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(text = current, selection = TextRange(current.length)))
    }

    val validation = remember(draft.text, isPlaylist) {
        DownloadPathTemplate.validate(draft.text, isPlaylist)
    }
    val previewPair = remember(draft.text, isPlaylist, validation.isValid) {
        if (validation.isValid) DownloadPathTemplate.preview(draft.text, isPlaylist) else null
    }
    val presets = if (isPlaylist) DownloadPathTemplate.PLAYLIST_PRESETS else DownloadPathTemplate.SONG_PRESETS
    val defaultTemplate = if (isPlaylist) {
        DownloadPathTemplate.DEFAULT_PLAYLIST_TEMPLATE
    } else {
        DownloadPathTemplate.DEFAULT_TEMPLATE
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.download_template_input_label)) },
            isError = !validation.isValid,
            singleLine = false,
            maxLines = 3,
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        )

        validation.error?.let { err ->
            Text(
                text = localizedValidationError(err),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (validation.warning == DownloadPathTemplate.ValidationWarning.PlaylistTagInSongTemplate) {
            Text(
                text = stringResource(R.string.download_template_warn_playlist),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }

        Text(
            text = stringResource(R.string.download_template_track_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Tap-to-insert literal tag chips
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DownloadPathTemplate.ALLOWED_TAGS.forEach { tag ->
                val token = "{$tag}"
                FilterChip(
                    selected = token in draft.text,
                    onClick = {
                        val (updated, cursor) = DownloadPathTemplate.insertTagAtCursor(
                            text = draft.text,
                            selectionStart = draft.selection.start,
                            selectionEnd = draft.selection.end,
                            token = token,
                        )
                        draft = TextFieldValue(text = updated, selection = TextRange(cursor))
                    },
                    label = {
                        Text(
                            text = token,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        )
                    },
                )
            }
        }

        // Live preview (both with album and without album)
        if (previewPair != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.download_template_preview_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = previewPair.first,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${stringResource(R.string.download_template_preview_no_album)}: ${previewPair.second}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Presets
        Text(
            text = stringResource(R.string.download_template_presets),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            presets.forEach { preset ->
                val active = draft.text.trim() == preset
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { draft = TextFieldValue(text = preset, selection = TextRange(preset.length)) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (active) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    border = BorderStroke(
                        width = if (active) 1.dp else 0.5.dp,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Text(
                        text = preset,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = {
                    draft = TextFieldValue(text = defaultTemplate, selection = TextRange(defaultTemplate.length))
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.download_template_reset))
            }
            Button(
                onClick = {
                    if (isPlaylist) {
                        AppSettings.setDownloadPlaylistTemplate(draft.text.trim())
                    } else {
                        AppSettings.setDownloadTemplate(draft.text.trim())
                    }
                    onSaved()
                },
                enabled = validation.isValid,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.download_template_save))
            }
        }
    }
}

@Composable
private fun localizedValidationError(error: DownloadPathTemplate.ValidationError): String = when (error) {
    DownloadPathTemplate.ValidationError.Empty ->
        stringResource(R.string.download_template_err_empty)
    DownloadPathTemplate.ValidationError.LeadingSlash ->
        stringResource(R.string.download_template_err_leading_slash)
    DownloadPathTemplate.ValidationError.TrailingSlash ->
        stringResource(R.string.download_template_err_trailing_slash)
    DownloadPathTemplate.ValidationError.EmptySegment ->
        stringResource(R.string.download_template_err_empty_segment)
    DownloadPathTemplate.ValidationError.ParentTraversal ->
        stringResource(R.string.download_template_err_parent_traversal)
    DownloadPathTemplate.ValidationError.DriveOrSchemePrefix ->
        stringResource(R.string.download_template_err_drive_prefix)
    DownloadPathTemplate.ValidationError.UnclosedBrace ->
        stringResource(R.string.download_template_err_unclosed_brace)
    DownloadPathTemplate.ValidationError.StrayClosingBrace ->
        stringResource(R.string.download_template_err_stray_brace)
    DownloadPathTemplate.ValidationError.NestedBrace ->
        stringResource(R.string.download_template_err_nested_brace)
    DownloadPathTemplate.ValidationError.EmptyTag ->
        stringResource(R.string.download_template_err_empty_tag)
    is DownloadPathTemplate.ValidationError.UnknownTag -> if (error.suggestion != null) {
        stringResource(R.string.download_template_err_unknown_tag_suggest, error.found, error.suggestion)
    } else {
        stringResource(R.string.download_template_err_unknown_tag, error.found)
    }
    is DownloadPathTemplate.ValidationError.IllegalCharacter ->
        stringResource(R.string.download_template_err_illegal_char, error.char.toString())
    DownloadPathTemplate.ValidationError.MissingUniqueTag ->
        stringResource(R.string.download_template_err_missing_unique)
}
