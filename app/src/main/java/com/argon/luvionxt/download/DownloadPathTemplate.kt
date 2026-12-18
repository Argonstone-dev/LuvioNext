/*
 * Copyright (C) 2026 BitChord Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */
package com.argon.luvionxt.download

import com.argon.luvionxt.data.model.Song
import java.util.Locale

/**
 * Pure parser, validator, and renderer for download folder/file path templates.
 *
 * Folders are separated by `/`; the final segment is the file stem (extension
 * is appended by the caller). Empty tag values drop their adjacent separator,
 * empty folder segments are omitted (never "Unknown"), and every segment is
 * sanitised and capped in UTF-8 bytes to stay safely within Android/FAT32 limits.
 */
object DownloadPathTemplate {

    const val DEFAULT_TEMPLATE = "{albumartist}/{album}/{artist} - {title}"
    const val DEFAULT_PLAYLIST_TEMPLATE = "Playlists/{playlist}/{tracknumber} - {artist} - {title}"

    val SONG_PRESETS: List<String> = listOf(
        DEFAULT_TEMPLATE,
        "{artist} - {title}",
        "{albumartist}/{album}/{title}",
        "{albumartist}/{artist} - {album}/{artist} - {title}",
    )

    val PLAYLIST_PRESETS: List<String> = listOf(
        DEFAULT_PLAYLIST_TEMPLATE,
        "Playlists/{playlist}/{artist} - {title}",
    )

    val ALLOWED_TAGS: List<String> = listOf(
        "artist",
        "albumartist",
        "title",
        "album",
        "tracknumber",
        "playlist",
    )

    private val ALLOWED_TAG_SET = ALLOWED_TAGS.toSet()

    /** Maximum UTF-8 bytes per folder segment. */
    const val MAX_FOLDER_BYTES = 100

    /** Maximum UTF-8 bytes for the rendered file stem (leaves room for ` (n)` + `.ext`). */
    const val MAX_STEM_BYTES = 180

    /** Hard filesystem ceiling for a single path component in UTF-8 bytes. */
    const val MAX_FILE_NAME_BYTES = 255

    private val ILLEGAL_CHARS = Regex("""[\\/:*?"<>|\x00-\x1F]""")
    private val WHITESPACE = Regex("""\s+""")
    private val SEPARATOR_ONLY = Regex("""^[\s\-–—_.,]+$""")
    private val DRIVE_OR_SCHEME = Regex("""^[A-Za-z][A-Za-z0-9+.\-]*:""")
    private val RESERVED_DEVICE_NAMES = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
    )

    data class Metadata(
        val title: String,
        val artist: String,
        val albumArtist: String? = null,
        val album: String? = null,
        val trackNumber: Int? = null,
        val playlist: String? = null,
        val id: String = "",
    )

    data class RenderedPath(
        val folders: List<String>,
        val fileName: String,
    ) {
        val relativeFolder: String get() = folders.joinToString("/")
        val relativePath: String get() = if (folders.isEmpty()) fileName else "$relativeFolder/$fileName"
    }

    sealed interface ValidationError {
        data object Empty : ValidationError
        data object LeadingSlash : ValidationError
        data object TrailingSlash : ValidationError
        data object EmptySegment : ValidationError
        data object ParentTraversal : ValidationError
        data object DriveOrSchemePrefix : ValidationError
        data object UnclosedBrace : ValidationError
        data object StrayClosingBrace : ValidationError
        data object NestedBrace : ValidationError
        data object EmptyTag : ValidationError
        data class UnknownTag(val found: String, val suggestion: String?) : ValidationError
        data class IllegalCharacter(val char: Char) : ValidationError
        data object MissingUniqueTag : ValidationError

        fun defaultMessage(): String = when (this) {
            Empty -> "Template cannot be empty."
            LeadingSlash -> "Template cannot start with /."
            TrailingSlash -> "Template cannot end with / — it must end with a file name."
            EmptySegment -> "Template cannot contain empty folder segments (//)."
            ParentTraversal -> "Template cannot contain .. segments."
            DriveOrSchemePrefix -> "Template cannot start with a drive letter or URI prefix."
            UnclosedBrace -> "Unclosed { in template."
            StrayClosingBrace -> "Unexpected } without matching {."
            NestedBrace -> "Nested { inside a tag is not allowed."
            EmptyTag -> "Empty {} tag is not allowed."
            is UnknownTag -> if (suggestion != null) {
                "Unknown tag {$found}. Did you mean {$suggestion}?"
            } else {
                "Unknown tag {$found}."
            }
            is IllegalCharacter -> "Character '$char' is not allowed in file or folder names."
            MissingUniqueTag -> "The file name part must include {title}."
        }
    }

    sealed interface ValidationWarning {
        data object PlaylistTagInSongTemplate : ValidationWarning
    }

    data class ValidationResult(
        val error: ValidationError? = null,
        val warning: ValidationWarning? = null,
    ) {
        val isValid: Boolean get() = error == null
    }

    private sealed interface Token {
        data class Literal(val text: String) : Token
        data class Tag(val name: String) : Token
    }

    fun validate(rawTemplate: String, isPlaylist: Boolean = false): ValidationResult {
        val template = rawTemplate.trim()
        if (template.isEmpty()) return ValidationResult(error = ValidationError.Empty)
        if (template.startsWith("/")) return ValidationResult(error = ValidationError.LeadingSlash)
        if (template.endsWith("/")) return ValidationResult(error = ValidationError.TrailingSlash)
        if (DRIVE_OR_SCHEME.containsMatchIn(template)) {
            return ValidationResult(error = ValidationError.DriveOrSchemePrefix)
        }

        val segments = template.split("/")
        var usesPlaylistTag = false
        var lastSegmentHasUniqueTag = false

        for ((index, segment) in segments.withIndex()) {
            val trimmed = segment.trim()
            if (trimmed.isEmpty()) return ValidationResult(error = ValidationError.EmptySegment)
            if (trimmed == ".." || trimmed == ".") {
                return ValidationResult(error = ValidationError.ParentTraversal)
            }

            val parsed = parseSegment(segment)
            if (parsed.error != null) return ValidationResult(error = parsed.error)

            for (token in parsed.tokens) {
                when (token) {
                    is Token.Literal -> {
                        val bad = token.text.firstOrNull { isIllegalTemplateChar(it) }
                        if (bad != null) {
                            return ValidationResult(error = ValidationError.IllegalCharacter(bad))
                        }
                    }
                    is Token.Tag -> {
                        if (token.name !in ALLOWED_TAG_SET) {
                            return ValidationResult(
                                error = ValidationError.UnknownTag(
                                    found = token.name,
                                    suggestion = suggestTag(token.name),
                                ),
                            )
                        }
                        if (token.name == "playlist") usesPlaylistTag = true
                        if (index == segments.lastIndex && token.name == "title") {
                            lastSegmentHasUniqueTag = true
                        }
                    }
                }
            }
        }

        if (!lastSegmentHasUniqueTag) {
            return ValidationResult(error = ValidationError.MissingUniqueTag)
        }

        val warning = if (!isPlaylist && usesPlaylistTag) {
            ValidationWarning.PlaylistTagInSongTemplate
        } else {
            null
        }
        return ValidationResult(error = null, warning = warning)
    }

    /** Returns [rawTemplate] when valid, otherwise the default for [isPlaylist]. */
    fun effective(rawTemplate: String?, isPlaylist: Boolean = false): String {
        val candidate = rawTemplate?.trim()?.replace("{track}", "{tracknumber}").orEmpty()
        return if (candidate.isNotEmpty() && validate(candidate, isPlaylist).isValid) {
            candidate
        } else if (isPlaylist) {
            DEFAULT_PLAYLIST_TEMPLATE
        } else {
            DEFAULT_TEMPLATE
        }
    }

    /**
     * Insert [token] at the active cursor/selection range in [text], returning
     * the updated string and the new cursor offset right after [token].
     */
    fun insertTagAtCursor(
        text: String,
        selectionStart: Int,
        selectionEnd: Int,
        token: String,
    ): Pair<String, Int> {
        val start = minOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        val end = maxOf(selectionStart, selectionEnd).coerceIn(start, text.length)
        val updated = text.substring(0, start) + token + text.substring(end)
        return updated to (start + token.length)
    }

    /**
     * Resolve `{albumartist}` for a track: explicit album page artist first,
     * then local album artist, then lead credited artist, then display artist.
     */
    fun albumArtistFor(song: Song, explicitAlbumArtist: String? = null): String? =
        explicitAlbumArtist?.trim()?.takeIf { it.isNotEmpty() }
            ?: song.localAlbumArtist?.trim()?.takeIf { it.isNotEmpty() }
            ?: song.artists.firstOrNull()?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: song.artist.trim().takeIf { it.isNotEmpty() }

    /**
     * Extract an album artist name from a page header subtitle such as
     * `"The Weeknd"` or `"Album • The Weeknd • 2020"`, ignoring type/year tokens.
     */
    fun extractAlbumArtistFromSubtitle(subtitle: String?): String? {
        if (subtitle.isNullOrBlank()) return null
        val parts = subtitle.split('•', '·').map { it.trim() }.filter { it.isNotEmpty() }
        return parts.firstOrNull { part ->
            val lower = part.lowercase(Locale.ROOT)
            lower !in RELEASE_TYPE_TOKENS &&
                !YEAR_TOKEN.matches(part) &&
                !TRACK_COUNT_TOKEN.matches(lower)
        }
    }

    /**
     * Prepare a tapped list of songs for download: filter tracks that already
     * have a copy in the target folder, and stamp collection cover art, album
     * name, album artist, and track index.
     */
    fun prepareForDownload(
        requested: List<Song>,
        savedCopies: Map<String, List<SavedCopy>>,
        from: DownloadTarget?,
    ): List<Song> {
        val cover = from?.thumbnailUrl?.takeIf { it.isNotBlank() }
        val albumTitle = from?.takeIf { !it.playlist }?.title?.takeIf { it.isNotBlank() }
        val albumArtist = from?.takeIf { !it.playlist }?.let { extractAlbumArtistFromSubtitle(it.subtitle) }
        val origin = from?.toOrigin()
        val metadata = Downloads.savedMetadataSnapshot()
        val recordingIndex = Downloads.buildRecordingIndex(metadata)
        return requested.mapIndexedNotNull { index, song ->
            val enriched = song.copy(
                thumbnailUrl = if (song.thumbnailUrl.isNullOrBlank() && cover != null) cover else song.thumbnailUrl,
                albumName = if (song.albumName.isNullOrBlank() && albumTitle != null) albumTitle else song.albumName,
                localAlbumArtist = song.localAlbumArtist ?: albumArtist,
                trackNumber = song.trackNumber ?: (index + 1).takeIf { from != null },
            )
            val targetFolder = Downloads.targetFolderFor(enriched, origin)
            val existing = Downloads.existingCopy(
                song = enriched,
                preferredFolder = targetFolder,
                copies = savedCopies,
                metadata = metadata,
                recordingIndex = recordingIndex,
            ) { !Downloads.isMissingLocalFile(it) }
            if (existing != null && existing.sameVideoId) {
                return@mapIndexedNotNull null
            }
            enriched
        }
    }

    private val RELEASE_TYPE_TOKENS = setOf("album", "single", "ep", "compilation", "live", "playlist")
    private val YEAR_TOKEN = Regex("""^\d{4}$""")
    private val TRACK_COUNT_TOKEN = Regex("""^\d+\s+(song|songs|track|tracks)$""")

    fun metadataFor(
        song: Song,
        explicitAlbumArtist: String? = null,
        playlistTitle: String? = null,
        trackNumberOverride: Int? = null,
    ): Metadata = Metadata(
        title = song.title,
        artist = song.artist,
        albumArtist = albumArtistFor(song, explicitAlbumArtist),
        album = song.albumName,
        trackNumber = trackNumberOverride ?: song.trackNumber,
        playlist = playlistTitle,
        id = song.videoId,
    )

    fun render(
        template: String?,
        meta: Metadata,
        extension: String,
        isPlaylist: Boolean = false,
    ): RenderedPath {
        val active = effective(template, isPlaylist)
        val segments = active.split("/")
        val folders = mutableListOf<String>()
        for (i in 0 until segments.lastIndex) {
            val rendered = renderSegment(segments[i], meta, MAX_FOLDER_BYTES)
            if (rendered.isNotEmpty()) {
                folders += rendered
            }
        }
        val stem = renderSegment(segments.last(), meta, MAX_STEM_BYTES)
            .ifEmpty { truncateUtf8(sanitiseSegment(meta.id), MAX_STEM_BYTES).ifEmpty { "track" } }
        val cleanExt = extension.trim().trimStart('.')
        val fileName = if (cleanExt.isEmpty()) stem else "$stem.$cleanExt"
        return RenderedPath(folders = folders, fileName = fileName)
    }

    /** Live preview pair: (with album metadata, without album metadata). */
    fun preview(template: String, isPlaylist: Boolean): Pair<String, String> {
        val withAlbum = Metadata(
            title = "Blinding Lights",
            artist = "The Weeknd",
            albumArtist = "The Weeknd",
            album = "After Hours",
            trackNumber = if (isPlaylist) 1 else 9,
            playlist = if (isPlaylist) "Gym Mix" else null,
            id = "fHI8X4OXluQ",
        )
        val withoutAlbum = Metadata(
            title = "Blinding Lights",
            artist = "The Weeknd",
            albumArtist = "The Weeknd",
            album = null,
            trackNumber = if (isPlaylist) 1 else null,
            playlist = if (isPlaylist) "Gym Mix" else null,
            id = "fHI8X4OXluQ",
        )
        return render(template, withAlbum, "m4a", isPlaylist).relativePath to
            render(template, withoutAlbum, "m4a", isPlaylist).relativePath
    }

    internal fun sanitiseSegment(raw: String): String {
        val cleaned = raw
            .replace(ILLEGAL_CHARS, " ")
            .replace(WHITESPACE, " ")
            .trim()
            .trim('.')
            .trim()
        if (cleaned.isEmpty()) return ""
        val upper = cleaned.uppercase(Locale.ROOT)
        val base = upper.substringBefore('.')
        return if (base in RESERVED_DEVICE_NAMES) "${cleaned}_" else cleaned
    }

    /** Truncate [input] to at most [maxBytes] UTF-8 bytes without splitting code points. */
    internal fun truncateUtf8(input: String, maxBytes: Int): String {
        if (maxBytes <= 0 || input.isEmpty()) return ""
        if (input.toByteArray(Charsets.UTF_8).size <= maxBytes) return input
        val sb = StringBuilder(input.length)
        var bytes = 0
        var i = 0
        while (i < input.length) {
            val cp = Character.codePointAt(input, i)
            val charCount = Character.charCount(cp)
            val cpBytes = when {
                cp <= 0x7F -> 1
                cp <= 0x7FF -> 2
                cp <= 0xFFFF -> 3
                else -> 4
            }
            if (bytes + cpBytes > maxBytes) break
            sb.appendCodePoint(cp)
            bytes += cpBytes
            i += charCount
        }
        return sb.toString().trimEnd().trimEnd('.').trimEnd()
    }

    /**
     * Allocate `stem (n).ext` guaranteed to stay within [maxBytes] UTF-8 bytes.
     */
    internal fun nextAvailableName(
        name: String,
        maxBytes: Int = MAX_FILE_NAME_BYTES,
        taken: (String) -> Boolean,
    ): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        val extBytes = extension.toByteArray(Charsets.UTF_8).size
        var suffix = 2
        while (true) {
            val tag = " ($suffix)"
            val allowedStemBytes = (maxBytes - extBytes - tag.toByteArray(Charsets.UTF_8).size).coerceAtLeast(1)
            val fittedStem = truncateUtf8(stem, allowedStemBytes).ifEmpty { "track" }
            val candidate = "$fittedStem$tag$extension"
            if (!taken(candidate)) return candidate
            suffix++
        }
    }

    private fun renderSegment(segment: String, meta: Metadata, maxBytes: Int): String {
        val tokens = parseSegment(segment).tokens
        if (tokens.isEmpty()) return ""

        // Evaluate tags first so we know which ones are empty and can drop
        // their adjacent separator literals cleanly.
        val resolved = tokens.map { token ->
            when (token) {
                is Token.Literal -> ResolvedPart(text = token.text, isTag = false, isEmptyTag = false)
                is Token.Tag -> {
                    val value = sanitiseSegment(valueForTag(token.name, meta))
                    ResolvedPart(text = value, isTag = true, isEmptyTag = value.isEmpty())
                }
            }
        }

        val kept = mutableListOf<ResolvedPart>()
        var i = 0
        while (i < resolved.size) {
            val part = resolved[i]
            if (part.isEmptyTag) {
                val next = resolved.getOrNull(i + 1)
                val prev = kept.lastOrNull()
                if (next != null && !next.isTag && isSeparatorLiteral(next.text)) {
                    // Drop the separator after an empty tag when nothing precedes it
                    // or when a separator already precedes it.
                    if (kept.isEmpty() || (prev != null && !prev.isTag && isSeparatorLiteral(prev.text))) {
                        i += 2
                        continue
                    }
                    // Otherwise drop the separator before the empty tag if there is one,
                    // or drop the separator after it if it's the only one.
                    i += 2
                    continue
                } else if (prev != null && !prev.isTag && isSeparatorLiteral(prev.text)) {
                    kept.removeAt(kept.lastIndex)
                }
                i++
                continue
            }
            kept += part
            i++
        }

        // Trim any stray separator-only literals left at the edges because of empty tags.
        while (kept.isNotEmpty() && !kept.first().isTag && isSeparatorLiteral(kept.first().text)) {
            kept.removeAt(0)
        }
        while (kept.isNotEmpty() && !kept.last().isTag && isSeparatorLiteral(kept.last().text)) {
            kept.removeAt(kept.lastIndex)
        }

        val joined = kept.joinToString("") { it.text }
        val sanitised = sanitiseSegment(joined)
        return truncateUtf8(sanitised, maxBytes)
    }

    private data class ResolvedPart(
        val text: String,
        val isTag: Boolean,
        val isEmptyTag: Boolean,
    )

    private fun isSeparatorLiteral(text: String): Boolean =
        text.isNotEmpty() && SEPARATOR_ONLY.matches(text)

    private fun valueForTag(name: String, meta: Metadata): String = when (name) {
        "artist" -> meta.artist
        "albumartist" -> meta.albumArtist.orEmpty()
        "title" -> meta.title
        "album" -> meta.album.orEmpty()
        "tracknumber" -> meta.trackNumber?.takeIf { it > 0 }?.let { String.format(Locale.ROOT, "%02d", it) }.orEmpty()
        "playlist" -> meta.playlist.orEmpty()
        else -> ""
    }

    private data class ParsedSegment(
        val tokens: List<Token>,
        val error: ValidationError? = null,
    )

    private fun parseSegment(segment: String): ParsedSegment {
        val tokens = mutableListOf<Token>()
        val literal = StringBuilder()
        var i = 0
        while (i < segment.length) {
            when (val ch = segment[i]) {
                '{' -> {
                    if (literal.isNotEmpty()) {
                        tokens += Token.Literal(literal.toString())
                        literal.clear()
                    }
                    val close = segment.indexOf('}', i + 1)
                    if (close == -1) return ParsedSegment(emptyList(), ValidationError.UnclosedBrace)
                    val inner = segment.substring(i + 1, close)
                    if ('{' in inner) return ParsedSegment(emptyList(), ValidationError.NestedBrace)
                    if (inner.isEmpty()) return ParsedSegment(emptyList(), ValidationError.EmptyTag)
                    tokens += Token.Tag(inner)
                    i = close + 1
                }
                '}' -> return ParsedSegment(emptyList(), ValidationError.StrayClosingBrace)
                else -> {
                    literal.append(ch)
                    i++
                }
            }
        }
        if (literal.isNotEmpty()) {
            tokens += Token.Literal(literal.toString())
        }
        return ParsedSegment(tokens)
    }

    private fun isIllegalTemplateChar(ch: Char): Boolean =
        ch.code < 0x20 || ch in "\\:*?\"<>|"

    private fun suggestTag(found: String): String? {
        val lower = found.lowercase(Locale.ROOT)
        if (lower == "track" || lower == "trackno" || lower == "tracknum") return "tracknumber"
        ALLOWED_TAGS.firstOrNull { it == lower }?.let { return it }
        var best: String? = null
        var bestDist = Int.MAX_VALUE
        for (candidate in ALLOWED_TAGS) {
            val d = levenshtein(lower, candidate)
            if (d < bestDist) {
                bestDist = d
                best = candidate
            }
        }
        return best?.takeIf { bestDist <= 2 }
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost,
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
