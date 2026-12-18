package com.argon.luvionxt.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.argon.luvionxt.R
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.model.durationMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.net.URLDecoder
import java.util.Locale

/**
 * Pure parser and local-library matcher for standard audio playlist files:
 * `.m3u`, `.m3u8`, `.pls`, `.xspf`, `.wpl`, `.zpl`, and `.cue` (both multi-file
 * and single-file album `.cue` sheets with `INDEX 01 MM:SS:FF` timestamps).
 */
internal object PlaylistFileParser {

    data class Entry(
        val location: String,
        val title: String? = null,
        val artist: String? = null,
        val trackNumber: Int? = null,
        val clipStartMs: Long? = null,
        val clipEndMs: Long? = null,
    )

    data class ParsedPlaylist(
        val title: String?,
        val entries: List<Entry>,
        val albumArtist: String? = null,
        val year: Int? = null,
        val genre: String? = null,
    )

    data class CueSheetSource(
        val displayName: String,
        val parentPath: String?,
        val content: String,
    )

    data class MatchResult(
        val title: String,
        val matched: List<Song>,
        val totalEntries: Int,
    )

    /** Parses [content] using [fileName] extension hint or content sniffing. */
    fun parse(content: String, fileName: String? = null): ParsedPlaylist {
        val cleaned = content.removePrefix("\uFEFF")
        val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        val trimmed = cleaned.trimStart()
        return when {
            ext == "cue" || looksLikeCue(trimmed) -> parseCue(cleaned)
            ext == "pls" || trimmed.startsWith("[playlist]", ignoreCase = true) -> parsePls(cleaned)
            ext == "xspf" || trimmed.contains("<playlist", ignoreCase = true) -> parseXspf(cleaned)
            ext == "wpl" || ext == "zpl" || trimmed.contains("<smil", ignoreCase = true) -> parseWpl(cleaned)
            else -> parseM3u(cleaned)
        }
    }

    private fun looksLikeCue(trimmed: String): Boolean {
        val head = trimmed.take(512)
        return Regex("""(?mi)^\s*FILE\s+.+\s+(WAVE|MP3|AIFF|FLAC|BINARY|MOTOROLA)\s*$""").containsMatchIn(head) &&
            Regex("""(?mi)^\s*TRACK\s+\d+\s+AUDIO\b""").containsMatchIn(trimmed)
    }

    internal fun parseM3u(content: String): ParsedPlaylist {
        var playlistTitle: String? = null
        var pendingTitle: String? = null
        var pendingArtist: String? = null
        val entries = mutableListOf<Entry>()

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                when {
                    line.startsWith("#PLAYLIST:", ignoreCase = true) -> {
                        playlistTitle = line.substringAfter(':').trim().takeIf { it.isNotEmpty() }
                    }
                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        val meta = line.substringAfter(',', "").trim()
                        if (meta.isNotEmpty()) {
                            val sep = meta.indexOf(" - ")
                            if (sep > 0) {
                                pendingArtist = meta.substring(0, sep).trim().takeIf { it.isNotEmpty() }
                                pendingTitle = meta.substring(sep + 3).trim().takeIf { it.isNotEmpty() }
                            } else {
                                pendingArtist = null
                                pendingTitle = meta
                            }
                        }
                    }
                }
                continue
            }
            entries += Entry(
                location = line,
                title = pendingTitle,
                artist = pendingArtist,
            )
            pendingTitle = null
            pendingArtist = null
        }
        return ParsedPlaylist(playlistTitle, entries)
    }

    internal fun parsePls(content: String): ParsedPlaylist {
        var playlistTitle: String? = null
        val files = HashMap<Int, String>()
        val titles = HashMap<Int, String>()

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";") || line.startsWith("[")) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim()
            val value = line.substring(eq + 1).trim()
            if (value.isEmpty()) continue
            when {
                key.equals("PlaylistName", ignoreCase = true) ||
                    key.equals("X-GNOME-Title", ignoreCase = true) -> playlistTitle = value
                key.startsWith("File", ignoreCase = true) -> {
                    key.substring(4).toIntOrNull()?.let { files[it] = value }
                }
                key.startsWith("Title", ignoreCase = true) -> {
                    key.substring(5).toIntOrNull()?.let { titles[it] = value }
                }
            }
        }
        val entries = files.entries.sortedBy { it.key }.map { (idx, loc) ->
            val rawTitle = titles[idx]
            val sep = rawTitle?.indexOf(" - ") ?: -1
            val artist = if (sep > 0) rawTitle?.substring(0, sep)?.trim()?.takeIf { it.isNotEmpty() } else null
            val title = if (sep > 0) rawTitle?.substring(sep + 3)?.trim()?.takeIf { it.isNotEmpty() } else rawTitle
            Entry(location = loc, title = title, artist = artist)
        }
        return ParsedPlaylist(playlistTitle, entries)
    }

    internal fun parseXspf(content: String): ParsedPlaylist {
        val beforeTrackList = content.substringBefore("<trackList", content)
        val playlistTitle = extractXmlTag(beforeTrackList, "title")
        val entries = mutableListOf<Entry>()
        val trackRegex = Regex("""(?is)<track\b[^>]*>(.*?)</track>""")
        for (match in trackRegex.findAll(content)) {
            val body = match.groupValues[1]
            val location = extractXmlTag(body, "location") ?: continue
            entries += Entry(
                location = location,
                title = extractXmlTag(body, "title"),
                artist = extractXmlTag(body, "creator"),
            )
        }
        return ParsedPlaylist(playlistTitle, entries)
    }

    internal fun parseWpl(content: String): ParsedPlaylist {
        val head = content.substringBefore("</head>", "")
        val playlistTitle = extractXmlTag(head, "title")
        val entries = mutableListOf<Entry>()
        val mediaRegex = Regex("""(?is)<media\b[^>]*\bsrc\s*=\s*(?:"([^"]+)"|'([^']+)')""")
        for (match in mediaRegex.findAll(content)) {
            val rawSrc = match.groupValues[1].ifEmpty { match.groupValues[2] }
            val src = decodeXmlEntities(rawSrc).trim()
            if (src.isNotEmpty()) entries += Entry(location = src)
        }
        return ParsedPlaylist(playlistTitle, entries)
    }

    private data class RawCueTrack(
        var file: String,
        val trackNumber: Int,
        var title: String? = null,
        var performer: String? = null,
        var index01Ms: Long? = null,
        var hasIndex01: Boolean = false,
    )

    internal fun parseCue(content: String): ParsedPlaylist {
        var albumTitle: String? = null
        var albumPerformer: String? = null
        var albumYear: Int? = null
        var albumGenre: String? = null
        var currentFile: String? = null
        var currentTrack: RawCueTrack? = null
        val tracks = mutableListOf<RawCueTrack>()

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("REM ", ignoreCase = true)) {
                val rem = line.substring(4).trim()
                when {
                    rem.startsWith("DATE ", ignoreCase = true) && albumYear == null -> {
                        val rawDate = unquoteCue(rem.substring(5))
                        albumYear = rawDate?.let {
                            Regex("""\b(1\d{3}|2\d{3})\b""").find(it)?.groupValues?.get(1)?.toIntOrNull()
                        }
                    }
                    rem.startsWith("GENRE ", ignoreCase = true) && albumGenre == null -> {
                        albumGenre = unquoteCue(rem.substring(6))?.takeIf { it.isNotBlank() }
                    }
                }
                continue
            }
            when {
                line.startsWith("FILE ", ignoreCase = true) -> {
                    val newFile = parseCueFileTarget(line)
                    val active = currentTrack
                    if (active != null && !active.hasIndex01 && newFile != null) {
                        // EAC "gaps appended" sheets place FILE between a track's INDEX 00 and INDEX 01.
                        active.file = newFile
                    } else if (active != null) {
                        tracks += active
                        currentTrack = null
                    }
                    currentFile = newFile
                }
                line.startsWith("TRACK ", ignoreCase = true) -> {
                    currentTrack?.let { tracks += it; currentTrack = null }
                    val parts = line.split(Regex("""\s+"""))
                    val num = parts.getOrNull(1)?.toIntOrNull()
                    val kind = parts.getOrNull(2)
                    if (num != null && kind.equals("AUDIO", ignoreCase = true) && currentFile != null) {
                        currentTrack = RawCueTrack(file = currentFile, trackNumber = num)
                    }
                }
                line.startsWith("TITLE ", ignoreCase = true) -> {
                    val value = unquoteCue(line.substring(6))
                    if (currentTrack != null) currentTrack.title = value
                    else if (albumTitle == null) albumTitle = value
                }
                line.startsWith("PERFORMER ", ignoreCase = true) -> {
                    val value = unquoteCue(line.substring(10))
                    if (currentTrack != null) currentTrack.performer = value
                    else if (albumPerformer == null) albumPerformer = value
                }
                line.startsWith("INDEX ", ignoreCase = true) -> {
                    val t = currentTrack ?: continue
                    val parts = line.split(Regex("""\s+"""))
                    val idxNum = parts.getOrNull(1)?.toIntOrNull()
                    val ts = parts.getOrNull(2)?.let(::parseCueTimestampMs)
                    if (ts != null) {
                        if (idxNum == 1) {
                            t.index01Ms = ts
                            t.hasIndex01 = true
                        } else if (idxNum == 0 && !t.hasIndex01 && t.index01Ms == null) {
                            t.index01Ms = ts
                        }
                    }
                }
            }
        }
        currentTrack?.let { tracks += it }

        // Count tracks per FILE to distinguish single-file/multi-side album sheets from 1-file-per-track sheets.
        val countByFile = tracks.groupingBy { it.file.lowercase(Locale.ROOT) }.eachCount()
        val entries = tracks.mapIndexed { i, track ->
            val sharedFile = (countByFile[track.file.lowercase(Locale.ROOT)] ?: 0) > 1
            val nextSameFile = tracks.getOrNull(i + 1)
                ?.takeIf { it.file.equals(track.file, ignoreCase = true) }
            val startMs = if (sharedFile) (track.index01Ms ?: 0L) else null
            val endMs = if (sharedFile) nextSameFile?.index01Ms?.takeIf { it > (startMs ?: 0L) } else null
            Entry(
                location = track.file,
                title = track.title,
                artist = track.performer ?: albumPerformer,
                trackNumber = track.trackNumber,
                clipStartMs = startMs,
                clipEndMs = endMs,
            )
        }
        return ParsedPlaylist(
            title = albumTitle,
            entries = entries,
            albumArtist = albumPerformer,
            year = albumYear,
            genre = albumGenre,
        )
    }

    internal fun parseCueTimestampMs(mmssff: String): Long? {
        val parts = mmssff.trim().split(':')
        if (parts.size != 3) return null
        val mm = parts[0].toLongOrNull() ?: return null
        val ss = parts[1].toLongOrNull() ?: return null
        val ff = parts[2].toLongOrNull() ?: return null
        if (mm < 0 || ss !in 0..59 || ff !in 0..74) return null
        return (mm * 60L + ss) * 1000L + (ff * 1000L) / 75L
    }

    private fun parseCueFileTarget(line: String): String? {
        val rest = line.substring(5).trim()
        if (rest.startsWith('"')) {
            val end = rest.indexOf('"', 1)
            if (end > 1) return rest.substring(1, end).trim()
        }
        return rest.substringBeforeLast(' ').trim().takeIf { it.isNotEmpty() }
    }

    private fun unquoteCue(raw: String): String? =
        raw.trim().removeSurrounding("\"").trim().takeIf { it.isNotEmpty() }

    private fun extractXmlTag(xml: String, tag: String): String? {
        val match = Regex("""(?is)<$tag\b[^>]*>(.*?)</$tag>""").find(xml) ?: return null
        return decodeXmlEntities(match.groupValues[1]).trim().takeIf { it.isNotEmpty() }
    }

    private fun decodeXmlEntities(raw: String): String = raw
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace(Regex("""&#x([0-9a-fA-F]+);""")) { m ->
            val cp = m.groupValues[1].toIntOrNull(16)
            if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
        }
        .replace(Regex("""&#(\d+);""")) { m ->
            val cp = m.groupValues[1].toIntOrNull()
            if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
        }
        .replace("&amp;", "&")

    /**
     * Resolves parsed playlist entries against [library] by exact/relative normalized path,
     * unique path suffix (3-segment, then 2-segment), unique filename, and title/artist fallback.
     * Single-file `.cue` tracks receive unique `videoId`s (`"<baseId>#cue:<track>"`) and
     * `clipStartMs`/`clipEndMs` bounds.
     */
    fun matchAgainstLibrary(
        parsed: ParsedPlaylist,
        library: List<Song>,
        fallbackTitle: String,
        playlistParentPath: String? = null,
    ): MatchResult {
        val byFullPath = HashMap<String, Song>(library.size)
        val bySuffix3 = HashMap<String, Song?>(library.size)
        val bySuffix2 = HashMap<String, Song?>(library.size)
        val byFileName = HashMap<String, Song?>(library.size)
        val byTitleArtist = HashMap<String, Song>(library.size)
        val byTitle = HashMap<String, Song?>(library.size)

        fun putUnique(map: HashMap<String, Song?>, key: String, song: Song) {
            if (!map.containsKey(key)) {
                map[key] = song
                return
            }
            val existing = map[key] ?: return
            val existingPath = normalizeLocation(existing.localPath ?: existing.localUri.orEmpty())
            val songPath = normalizeLocation(song.localPath ?: song.localUri.orEmpty())
            if (existing.videoId != song.videoId && existingPath != songPath) {
                map[key] = null
            }
        }

        for (song in library) {
            // Only index unsplit physical files in path/filename maps so .m3u and manual .cue
            // imports never bind to a split track clip instead of the full audio file.
            if (song.clipStartMs == null) {
                val normalizedPath = normalizeLocation(song.localPath ?: song.localUri.orEmpty())
                if (normalizedPath.isNotEmpty()) {
                    val canonical = canonicalizeSegments(normalizedPath)
                    if (canonical.isNotEmpty()) {
                        byFullPath.putIfAbsent(canonical, song)
                    }
                    val segs = normalizedPath.split('/').filter { it.isNotEmpty() }
                    if (segs.size >= 3) {
                        putUnique(bySuffix3, "${segs[segs.size - 3]}/${segs[segs.size - 2]}/${segs.last()}", song)
                    }
                    if (segs.size >= 2) {
                        putUnique(bySuffix2, "${segs[segs.size - 2]}/${segs.last()}", song)
                    }
                    if (segs.isNotEmpty()) {
                        putUnique(byFileName, segs.last(), song)
                    }
                }
            }
            val normTitle = song.title.trim().lowercase(Locale.ROOT)
            val normArtist = song.artist.trim().lowercase(Locale.ROOT)
            if (normTitle.isNotEmpty()) {
                if (normArtist.isNotEmpty()) {
                    byTitleArtist.putIfAbsent("$normTitle|$normArtist", song)
                }
                putUnique(byTitle, normTitle, song)
            }
        }

        val normParent = playlistParentPath?.takeIf { it.isNotBlank() }?.let(::normalizeLocation)
        val matched = mutableListOf<Song>()
        val usedCueIds = HashSet<String>()
        parsed.entries.forEachIndexed { idx, entry ->
            val normLoc = normalizeLocation(entry.location)
            val directCanonical = canonicalizeSegments(normLoc)
            val resolvedRelative = if (normParent != null && !isAbsoluteNormalized(normLoc)) {
                canonicalizeSegments("$normParent/$normLoc")
            } else {
                null
            }
            val segs = (resolvedRelative ?: directCanonical).split('/').filter { it.isNotEmpty() }
            val hit = byFullPath[directCanonical]
                ?: resolvedRelative?.let { byFullPath[it] }
                ?: (if (segs.size >= 3) bySuffix3["${segs[segs.size - 3]}/${segs[segs.size - 2]}/${segs.last()}"] else null)
                ?: (if (segs.size >= 2) bySuffix2["${segs[segs.size - 2]}/${segs.last()}"] else null)
                ?: segs.lastOrNull()?.let { byFileName[it] }
                ?: run {
                    if (entry.clipStartMs != null) return@run null
                    val t = entry.title?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    val a = entry.artist?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    when {
                        t.isNotEmpty() && a.isNotEmpty() -> byTitleArtist["$t|$a"]
                        t.isNotEmpty() -> byTitle[t]
                        else -> null
                    }
                }
                ?: return@forEachIndexed

            if (entry.clipStartMs != null) {
                if (hit.clipStartMs == null) {
                    matched += buildCueTrackSong(hit, parsed, entry, idx, usedCueIds)
                }
            } else {
                matched += hit
            }
        }

        val title = parsed.title?.takeIf { it.isNotBlank() }
            ?: fallbackTitle.substringBeforeLast('.').takeIf { it.isNotBlank() }
            ?: "Imported Playlist"
        return MatchResult(title = title, matched = matched, totalEntries = parsed.entries.size)
    }

    private fun normalizeLocation(raw: String): String {
        var path = raw.trim()
        if (path.startsWith("file://", ignoreCase = true)) {
            path = path.removePrefix("file://").removePrefix("FILE://")
            path = runCatching { URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") }.getOrDefault(path)
        }
        return path.replace('\\', '/').lowercase(Locale.ROOT)
    }

    private fun isAbsoluteNormalized(path: String): Boolean =
        path.startsWith("/") || (path.length >= 3 && path[1] == ':' && path[2] == '/')

    private fun canonicalizeSegments(normalized: String): String {
        val leadingSlash = normalized.startsWith("/")
        val out = ArrayList<String>()
        for (seg in normalized.split('/')) {
            when {
                seg.isEmpty() || seg == "." -> Unit
                seg == ".." -> when {
                    out.isNotEmpty() && out.last() != ".." -> out.removeAt(out.lastIndex)
                    !leadingSlash -> out.add("..")
                }
                else -> out.add(seg)
            }
        }
        val joined = out.joinToString("/")
        return if (leadingSlash) "/$joined" else joined
    }

    private fun buildCueTrackSong(
        hit: Song,
        parsed: ParsedPlaylist,
        entry: Entry,
        idx: Int,
        usedCueIds: MutableSet<String>,
    ): Song {
        val trackNum = entry.trackNumber ?: (idx + 1)
        var uniqueId = "${hit.videoId}#cue:$trackNum"
        if (!usedCueIds.add(uniqueId)) {
            uniqueId = "${hit.videoId}#cue:${trackNum}_$idx"
            usedCueIds.add(uniqueId)
        }
        val startMs = entry.clipStartMs
        val clipDurationText = when {
            startMs != null && entry.clipEndMs != null ->
                formatDurationMs((entry.clipEndMs - startMs).coerceAtLeast(0L))
            startMs != null -> {
                val parentMs = hit.durationText.durationMillis()
                if (parentMs > startMs) formatDurationMs(parentMs - startMs) else hit.durationText
            }
            else -> hit.durationText
        }
        val cueAlbum = parsed.title?.takeIf { it.isNotBlank() }
        val cueAlbumArtist = parsed.albumArtist?.takeIf { it.isNotBlank() }
        val cueTitle = entry.title?.takeIf { it.isNotBlank() }
        val cueArtist = entry.artist?.takeIf { it.isNotBlank() } ?: cueAlbumArtist
        return hit.copy(
            videoId = uniqueId,
            title = cueTitle ?: hit.title,
            artist = cueArtist ?: hit.artist,
            albumName = cueAlbum ?: hit.albumName,
            localAlbumArtist = cueAlbumArtist ?: hit.localAlbumArtist,
            trackNumber = trackNum,
            localYear = parsed.year ?: hit.localYear,
            localGenre = parsed.genre ?: hit.localGenre,
            durationText = clipDurationText,
            clipStartMs = startMs,
            clipEndMs = entry.clipEndMs,
        )
    }

    /**
     * Compact delta describing how `.cue` albums expand container files in a library.
     * Persisted alongside raw physical entries so the saved index never duplicates untouched songs.
     */
    @Serializable
    internal data class CueExpansionPlan(
        val consumedContainerKeys: Set<String> = emptySet(),
        val replacementsByAnchor: Map<String, List<Song>> = emptyMap(),
    ) {
        fun isEmpty(): Boolean = consumedContainerKeys.isEmpty()

        fun applyTo(library: List<Song>): List<Song> {
            if (consumedContainerKeys.isEmpty()) return library
            val expanded = ArrayList<Song>(library.size + replacementsByAnchor.values.sumOf { it.size })
            val emittedAnchors = HashSet<String>(replacementsByAnchor.size)
            for (song in library) {
                val key = song.localUri ?: song.videoId
                val replacement = replacementsByAnchor[key]
                if (replacement != null && emittedAnchors.add(key)) {
                    expanded.addAll(replacement)
                } else if (key !in consumedContainerKeys) {
                    expanded.add(song)
                }
            }
            for ((anchor, songs) in replacementsByAnchor) {
                if (anchor !in emittedAnchors) expanded.addAll(songs)
            }
            return expanded
        }
    }

    /**
     * Builds a compact [CueExpansionPlan] for single-file and multi-side `.cue` albums without
     * re-reading or re-decoding the underlying audio files. Returns `null` when no `.cue` splits
     * any container audio file into multiple tracks.
     */
    internal fun planCueExpansions(
        library: List<Song>,
        cueSheets: List<CueSheetSource>,
    ): CueExpansionPlan? {
        if (library.isEmpty() || cueSheets.isEmpty()) return null

        fun parentDirOf(song: Song): String? {
            val raw = song.localPath?.takeIf { it.isNotBlank() } ?: return null
            val norm = normalizeLocation(raw)
            val slash = norm.lastIndexOf('/')
            return if (slash > 0) canonicalizeSegments(norm.substring(0, slash)) else null
        }

        fun fileNameOf(song: Song): String? {
            val raw = song.localPath?.takeIf { it.isNotBlank() } ?: song.localUri ?: return null
            val norm = normalizeLocation(raw)
            return norm.substringAfterLast('/').takeIf { it.isNotEmpty() }
        }

        val songsByDir = HashMap<String, MutableList<Song>>()
        for (song in library) {
            if (song.clipStartMs != null) continue
            val dir = parentDirOf(song) ?: continue
            songsByDir.getOrPut(dir) { ArrayList() }.add(song)
        }

        data class PreparedCuePlan(
            val sheet: CueSheetSource,
            val folderKey: String,
            val parsed: ParsedPlaylist,
            val matchedByEntry: List<Pair<Entry, Song>>,
            val targetContainerKeys: Set<String>,
            val hasMultiTrackSide: Boolean,
        )

        fun containerKey(song: Song): String = song.localUri ?: song.videoId

        fun resolveCueTarget(
            entryLocation: String,
            folderKey: String,
            folderSongs: List<Song>,
            byFileName: Map<String, Song>,
            byUniqueStem: Map<String, Song?>,
        ): Song? {
            val normLoc = normalizeLocation(entryLocation)
            val wantedName = normLoc.substringAfterLast('/').takeIf { it.isNotEmpty() } ?: return null
            byFileName[wantedName]?.let { return it }
            // Common ripper quirk: .cue header says `FILE "SideA.wav" WAVE` for a `.flac`/`.ape`/`.wv` file.
            val wantedStem = wantedName.substringBeforeLast('.')
            if (wantedStem.isNotEmpty()) {
                byUniqueStem[wantedStem]?.let { return it }
            }
            // Subfolder-relative path inside the same tree (e.g. `CD1/SideA.flac`).
            if (!isAbsoluteNormalized(normLoc) && '/' in normLoc) {
                val resolved = canonicalizeSegments("$folderKey/$normLoc")
                return folderSongs.firstOrNull { song ->
                    song.localPath?.let { canonicalizeSegments(normalizeLocation(it)) == resolved } == true
                }
            }
            return null
        }

        val plans = ArrayList<PreparedCuePlan>()
        for (sheet in cueSheets) {
            val folderKey = sheet.parentPath?.takeIf { it.isNotBlank() }
                ?.let { canonicalizeSegments(normalizeLocation(it)) }
                ?: continue
            val folderSongs = songsByDir[folderKey] ?: continue
            val parsed = parseCue(sheet.content.removePrefix("\uFEFF"))
            if (parsed.entries.isEmpty()) continue

            val byFileName = HashMap<String, Song>(folderSongs.size)
            val byUniqueStem = HashMap<String, Song?>(folderSongs.size)
            for (s in folderSongs) {
                val name = fileNameOf(s) ?: continue
                byFileName.putIfAbsent(name, s)
                val stem = name.substringBeforeLast('.')
                if (stem.isNotEmpty()) {
                    if (!byUniqueStem.containsKey(stem)) byUniqueStem[stem] = s else byUniqueStem[stem] = null
                }
            }

            val pairs = ArrayList<Pair<Entry, Song>>(parsed.entries.size)
            val targets = LinkedHashSet<String>()
            var hasClip = false
            for (entry in parsed.entries) {
                val hit = resolveCueTarget(entry.location, folderKey, folderSongs, byFileName, byUniqueStem) ?: continue
                if (entry.clipStartMs != null) hasClip = true
                pairs += entry to hit
                targets += containerKey(hit)
            }
            // Only expand .cue sheets that actually split at least one container audio file into
            // multiple tracks (pairs.size > targets.size); leave standard 1-track-per-file EAC rips alone.
            if (pairs.size > targets.size && hasClip && targets.isNotEmpty()) {
                plans += PreparedCuePlan(
                    sheet = sheet,
                    folderKey = folderKey,
                    parsed = parsed,
                    matchedByEntry = pairs,
                    targetContainerKeys = targets,
                    hasMultiTrackSide = hasClip,
                )
            }
        }
        if (plans.isEmpty()) return null

        // Prefer the richest .cue sheet in each folder when duplicate .cue files exist.
        plans.sortWith(
            compareByDescending<PreparedCuePlan> { it.matchedByEntry.size }
                .thenBy { it.sheet.displayName.lowercase(Locale.ROOT) },
        )

        val consumedContainers = LinkedHashSet<String>()
        val replacementAtFirstContainer = LinkedHashMap<String, List<Song>>()
        val usedCueIds = HashSet<String>()

        for (plan in plans) {
            // Skip any overlapping .cue sheet whose container files were already expanded.
            if (plan.targetContainerKeys.any { it in consumedContainers }) continue
            val splitSongs = plan.matchedByEntry.mapIndexed { idx, (entry, hit) ->
                buildCueTrackSong(hit, plan.parsed, entry, idx, usedCueIds)
            }
            if (splitSongs.isEmpty()) continue
            val anchor = plan.targetContainerKeys.first()
            consumedContainers.addAll(plan.targetContainerKeys)
            replacementAtFirstContainer[anchor] = splitSongs
        }
        if (consumedContainers.isEmpty()) return null
        return CueExpansionPlan(
            consumedContainerKeys = consumedContainers,
            replacementsByAnchor = replacementAtFirstContainer,
        )
    }

    /** Convenience helper returning the expanded song list directly. */
    internal fun expandLibraryWithCueSheets(
        library: List<Song>,
        cueSheets: List<CueSheetSource>,
    ): List<Song> = planCueExpansions(library, cueSheets)?.applyTo(library) ?: library

    /** Reads discovered `.cue` files on [Dispatchers.IO] and builds a compact [CueExpansionPlan]. */
    internal suspend fun planCueExpansionsForLibrary(
        context: Context,
        cueFiles: List<LocalMediaRepository.DiscoveredPlaylistFile>,
        library: List<Song>,
    ): CueExpansionPlan? = withContext(Dispatchers.IO) {
        if (cueFiles.isEmpty() || library.isEmpty()) return@withContext null
        val sheets = ArrayList<CueSheetSource>(cueFiles.size)
        for (item in cueFiles) {
            val bytes = readBoundedPlaylistBytes(context, item.path, item.uri) ?: continue
            val content = decodePlaylistBytes(bytes)
            val parentDir = item.path?.replace('\\', '/')?.substringBeforeLast('/', "")?.takeIf { it.isNotEmpty() }
            sheets += CueSheetSource(
                displayName = item.displayName,
                parentPath = parentDir,
                content = content,
            )
        }
        if (sheets.isEmpty()) null else planCueExpansions(library, sheets)
    }

    private fun formatDurationMs(ms: Long): String {
        val totalSec = ms / 1000L
        val m = totalSec / 60L
        val s = totalSec % 60L
        return "%d:%02d".format(Locale.ROOT, m, s)
    }

    private const val MAX_PLAYLIST_BYTES = 4 * 1024 * 1024

    /** Extensions eligible for automatic scan-time playlist import (`.cue` is intentionally excluded). */
    val AUTO_IMPORT_PLAYLIST_EXTENSIONS: Set<String> = setOf("m3u", "m3u8", "pls", "xspf", "wpl")

    /**
     * Auto-imports discovered `.m3u/.m3u8/.pls/.xspf/.wpl` files into [OfflinePlaylists]
     * after a local scan completes. Skips `.cue` files, dismissed sources, and unchanged files.
     */
    suspend fun autoImportDiscovered(
        context: Context,
        playlistFiles: List<LocalMediaRepository.DiscoveredPlaylistFile>,
        library: List<Song>,
    ): Int = withContext(Dispatchers.IO) {
        if (playlistFiles.isEmpty() || library.isEmpty()) return@withContext 0
        var imported = 0
        for (item in playlistFiles) {
            val ext = item.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (ext !in AUTO_IMPORT_PLAYLIST_EXTENSIONS) continue
            val sourceKey = item.path ?: item.uri
            if (OfflinePlaylists.isSourceDismissed(sourceKey)) continue
            val existing = OfflinePlaylists.findBySource(sourceKey)
            if (existing != null && (existing.userModified || item.lastModifiedMs <= 0L || existing.sourceModifiedMs == item.lastModifiedMs)) {
                continue
            }
            val bytes = readBoundedPlaylistBytes(context, item.path, item.uri) ?: continue
            val content = decodePlaylistBytes(bytes)
            val parsed = parse(content, item.displayName)
            val parentDir = item.path?.replace('\\', '/')?.substringBeforeLast('/', "")?.takeIf { it.isNotEmpty() }
            val result = matchAgainstLibrary(parsed, library, item.displayName, playlistParentPath = parentDir)
            if (result.matched.isEmpty()) continue
            if (OfflinePlaylists.upsertAutoImported(
                    sourceKey = sourceKey,
                    sourceModifiedMs = item.lastModifiedMs,
                    title = result.title,
                    songs = result.matched,
                ) != null
            ) {
                imported++
            }
        }
        imported
    }

    private fun readBoundedPlaylistBytes(context: Context, path: String?, uri: String): ByteArray? {
        val stream = runCatching {
            val f = path?.let(::File)?.takeIf { it.exists() && it.isFile && it.canRead() }
            if (f != null) {
                if (f.length() > MAX_PLAYLIST_BYTES) return null
                f.inputStream()
            } else {
                context.contentResolver.openInputStream(Uri.parse(uri))
            }
        }.getOrNull() ?: return null
        return runCatching {
            stream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > MAX_PLAYLIST_BYTES) return@use null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        }.getOrNull()
    }

    /** Serializes [songs] as standard UTF-8 `#EXTM3U` lines with `#EXTINF` metadata. */
    fun formatM3u8(songs: List<Song>): String = buildString {
        append("#EXTM3U\n")
        for (song in songs) {
            val location = song.localPath?.takeIf { it.isNotBlank() }
                ?: song.localUri?.takeIf { it.isNotBlank() }
                ?: continue
            val durationSec = parseDurationSeconds(song.durationText) ?: -1
            val artist = song.artist.replace('\n', ' ').replace('\r', ' ').trim()
            val title = song.title.replace('\n', ' ').replace('\r', ' ').trim()
            append("#EXTINF:").append(durationSec).append(',').append(artist).append(" - ").append(title).append('\n')
            append(location.replace('\n', ' ').replace('\r', ' ')).append('\n')
        }
    }

    /** Writes [songs] as UTF-8 `.m3u8` to a user-picked SAF document [uri]. */
    suspend fun exportToUri(context: Context, uri: Uri, songs: List<Song>): Boolean = withContext(Dispatchers.IO) {
        val payload = formatM3u8(songs)
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
                out.flush()
                true
            } ?: false
        }.getOrDefault(false)
    }

    private fun parseDurationSeconds(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        val parts = text.trim().split(':').mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> null
        }
    }

    internal fun decodePlaylistBytes(bytes: ByteArray): String {
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            if (b0 == 0xFE && b1 == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        decodeStrict(bytes, Charsets.UTF_8)?.let { return it }

        // Only probe Cyrillic/CJK legacy charsets when consecutive high-bit bytes exist,
        // so single-byte Western European Latin (Café, Über, Björk) stays cleanly on windows-1252.
        if (hasHighBitBytePairs(bytes)) {
            val localeLang = Locale.getDefault().language.lowercase(Locale.ROOT)
            if (looksLikeWindows1251(bytes, localeLang) && java.nio.charset.Charset.isSupported("windows-1251")) {
                return String(bytes, java.nio.charset.Charset.forName("windows-1251"))
            }

            val rawQuoteCount = bytes.count { it == 0x22.toByte() }
            fun decodePreservingQuotes(charsetName: String): String? {
                if (!java.nio.charset.Charset.isSupported(charsetName)) return null
                val decoded = decodeStrict(bytes, java.nio.charset.Charset.forName(charsetName)) ?: return null
                if (decoded.count { it == '"' } != rawQuoteCount) return null
                return decoded
            }

            // Japanese Shift_JIS: require Hiragana/Fullwidth Katakana (or ja locale + Kanji)
            // and reject half-width katakana so GB18030/EUC-KR payloads are never misclassified.
            decodePreservingQuotes("Shift_JIS")?.let { sjis ->
                val stats = analyzeCjkText(sjis)
                if (stats.halfWidthKatakana == 0 && (stats.kana > 0 || (localeLang == "ja" && stats.cjk >= 2))) {
                    return sjis
                }
            }

            // Compare EUC-KR vs GB18030 explicitly instead of blindly picking whichever succeeds first.
            val eucKr = decodePreservingQuotes("EUC-KR")
            val gb18030 = decodePreservingQuotes("GB18030")
            val krStats = eucKr?.let(::analyzeCjkText)
            val gbStats = gb18030?.let(::analyzeCjkText)
            val krValid = krStats != null && krStats.hangul > 0 && krStats.nonAscii > 0 &&
                (krStats.hangul.toDouble() / krStats.nonAscii) >= 0.5
            val gbValid = gbStats != null && gbStats.cjk >= 2 && gbStats.nonAscii > 0 &&
                (gbStats.cjk.toDouble() / gbStats.nonAscii) >= 0.5

            when {
                krValid && !gbValid -> return eucKr!!
                gbValid && !krValid -> return gb18030!!
                krValid && gbValid -> {
                    val krHangulRatio = krStats!!.hangul.toDouble() / krStats.nonAscii
                    val krCommonRatio = krStats.commonHangul.toDouble() / krStats.hangul.coerceAtLeast(1)
                    if (krHangulRatio >= 0.75 && (krCommonRatio >= 0.5 || localeLang == "ko")) {
                        return eucKr!!
                    }
                    return gb18030!!
                }
            }
        }
        return String(bytes, java.nio.charset.Charset.forName("windows-1252"))
    }

    private val CYRILLIC_LOCALES = setOf("ru", "uk", "be", "bg", "sr", "mk")
    private const val COMMON_HANGUL =
        "가나다라마바사아자차카타파하이니리미비시지히고노도로모보소오조호구누두루무부수우주후" +
            "그느드르므브스으즈흐개게네데레메베세에제해의와워요유여야은는을를인한만안간난단란" +
            "반산잔감남담삼암잠밤편지랑람맘날말달살알잘정성영명경평생행빛꿈꽃별물불눈손" +
            "사랑노래시간세상우리너마음기억하늘바다바람"

    private data class CjkStats(
        val nonAscii: Int,
        val cjk: Int,
        val kana: Int,
        val halfWidthKatakana: Int,
        val hangul: Int,
        val commonHangul: Int,
    )

    private fun analyzeCjkText(text: String): CjkStats {
        var nonAscii = 0
        var cjk = 0
        var kana = 0
        var halfWidth = 0
        var hangul = 0
        var commonHangul = 0
        for (ch in text) {
            val code = ch.code
            if (code >= 0x80) nonAscii++
            when (code) {
                in 0x3040..0x30FF -> kana++
                in 0xFF61..0xFF9F -> halfWidth++
                in 0xAC00..0xD7A3 -> {
                    hangul++
                    if (ch in COMMON_HANGUL) commonHangul++
                }
                in 0x4E00..0x9FFF -> cjk++
            }
        }
        return CjkStats(nonAscii, cjk, kana, halfWidth, hangul, commonHangul)
    }

    private fun looksLikeWindows1251(bytes: ByteArray, localeLang: String): Boolean {
        var highCount = 0
        var cyrillicByteCount = 0
        var lowerCyrillicCount = 0
        var hasOddRun = false
        var runLen = 0
        for (raw in bytes) {
            val b = raw.toInt() and 0xFF
            if (b >= 0x80) {
                highCount++
                runLen++
                if (b in 0xC0..0xFF || b == 0xA8 || b == 0xB8) {
                    cyrillicByteCount++
                    if (b in 0xE0..0xFF || b == 0xB8) lowerCyrillicCount++
                }
            } else {
                if (runLen >= 3 && runLen % 2 == 1) hasOddRun = true
                runLen = 0
            }
        }
        if (runLen >= 3 && runLen % 2 == 1) hasOddRun = true
        if (highCount < 3) return false
        val cyrillicRatio = cyrillicByteCount.toDouble() / highCount
        if (cyrillicRatio < 0.85) return false
        val lowerRatio = lowerCyrillicCount.toDouble() / highCount
        return hasOddRun || lowerRatio >= 0.55 || localeLang in CYRILLIC_LOCALES
    }

    private fun decodeStrict(bytes: ByteArray, charset: java.nio.charset.Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: java.nio.charset.CharacterCodingException) {
        null
    }

    private fun hasHighBitBytePairs(bytes: ByteArray): Boolean {
        for (i in 0 until bytes.size - 1) {
            val a = bytes[i].toInt() and 0xFF
            val b = bytes[i + 1].toInt() and 0xFF
            if (a >= 0x80 && b >= 0x80) return true
        }
        return false
    }

    /** Reads [uri] on [Dispatchers.IO], matches against unsplit physical library songs, and saves to [OfflinePlaylists]. */
    suspend fun importFromUri(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val fileName = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "Playlist"
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = stream.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > MAX_PLAYLIST_BYTES) return@use null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        }.getOrNull() ?: return@withContext context.getString(R.string.import_playlist_failed)

        val content = decodePlaylistBytes(bytes)
        val parsed = parse(content, fileName)
        val result = matchAgainstLibrary(parsed, LocalLibraryIndex.rawPhysicalSongs(context), fileName)
        if (result.matched.isEmpty()) {
            return@withContext context.getString(R.string.import_playlist_empty, result.title)
        }
        val created = OfflinePlaylists.create(result.title, result.matched)
        context.getString(R.string.import_playlist_success, result.title, created.songs.size, result.totalEntries)
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
