package com.argon.luvionxt.download

import com.argon.luvionxt.data.lyrics.WORD_LYRICS_FIELD

/**
 * Writes iTunes-style metadata atoms — title, artist, album, lyrics, cover —
 * into an already-downloaded M4A/MP4 file, in place.
 *
 * There is no public Android API for this: [android.media.MediaMuxer] can
 * copy tracks into a fresh MP4 but has no way to declare a title or embed
 * artwork, and every general-purpose Java tagging library drags in either
 * native code or `javax.imageio` (absent on Android, and the exact crash
 * several other music apps hit shipping the unmodified desktop jaudiotagger).
 * So this reads and rewrites the handful of boxes involved directly.
 *
 * The whole thing is a single insertion: a fresh `udta/meta/ilst` atom is
 * appended as the last child of `moov`. Growing `moov` shifts every byte
 * after it, which is only a problem because `stco`/`co64` (the sample tables
 * under `moov/trak/mdia/minf/stbl`) record *absolute* file offsets into
 * `mdat` — so every entry at or past the insertion point is bumped by the
 * inserted length. Nothing else in the file addresses itself by absolute
 * offset, so that one adjustment is sufficient regardless of whether `mdat`
 * sits before or after `moov`.
 *
 * Any layout this doesn't recognise — no `moov`, a box that doesn't fit its
 * parent — falls through to returning the input unchanged rather than
 * guessing: a download that plays untagged is a smaller loss than one a
 * bad rewrite has corrupted.
 */
object Mp4Tagger {

    private data class BoxRef(
        val offset: Int,
        val headerLen: Int,
        val size: Int,
        /** The raw 32-bit size field, before size==0/1 are resolved — 0 means "to end of parent", which must be left alone rather than replaced with a real number. */
        val rawSize32: Long,
        val type: String,
    ) {
        val contentOffset get() = offset + headerLen
        val end get() = offset + size
    }

    /** Box types whose payload is itself a run of child boxes, on the path down to `stco`/`co64`. */
    private val CONTAINERS = setOf("moov", "trak", "mdia", "minf", "stbl")

    fun tag(
        bytes: ByteArray,
        title: String,
        artist: String,
        album: String?,
        lyrics: String?,
        cover: ByteArray?,
        coverIsPng: Boolean,
        /** The A2 form, kept beside [lyrics] rather than instead of it — see [freeformItem]. */
        wordLyrics: String? = null,
        albumArtist: String? = null,
    ): ByteArray {
        val items = mutableListOf<ByteArray>()
        // © is iTunes's own "copyright" prefix for the four text atoms
        // below — not a copyright mark here, just the byte their readers key on.
        if (title.isNotBlank()) items += textItem("©nam", title)
        if (artist.isNotBlank()) items += textItem("©ART", artist)
        if (!albumArtist.isNullOrBlank()) items += textItem("aART", albumArtist)
        if (!album.isNullOrBlank()) items += textItem("©alb", album)
        // `©lyr` is a UTF-8 text atom like the three above, with no length limit
        // and no objection to newlines, so LRC goes in as-is. There is a
        // separate `Sync Lyrics`/`sylt`-style representation in some tools;
        // nothing writes it, because `©lyr` holding LRC is what the players
        // that show synced lyrics for an M4A actually read.
        if (!lyrics.isNullOrBlank()) items += textItem("©lyr", lyrics)
        if (!wordLyrics.isNullOrBlank()) items += freeformItem(WORD_LYRICS_FIELD, wordLyrics)
        if (cover != null && cover.isNotEmpty()) items += coverItem(cover, coverIsPng)
        if (items.isEmpty()) return bytes

        val moov = runCatching {
            parseBoxes(bytes, 0, bytes.size).firstOrNull { it.type == "moov" }
        }.getOrNull() ?: return bytes

        return runCatching {
            insert(bytes, moov, udtaAtom(metaAtom(ilstAtom(items))))
        }.getOrDefault(bytes)
    }

    /**
     * Replaces or removes only the `covr` artwork atom inside an existing `moov/udta/meta/ilst`
     * while preserving every other tag atom (`©nam`, `©ART`, `trkn`, `disk`, `©lyr`, etc.) verbatim
     * and patching `stco`/`co64` offsets by the exact signed byte delta.
     *
     * When no `udta/meta/ilst` exists yet and [cover] is non-empty, inserts a fresh `udta/meta/ilst`
     * carrying only `covr`. Returns [bytes] unchanged on any unrecognized box layout.
     */
    fun replaceCover(
        bytes: ByteArray,
        cover: ByteArray?,
        coverIsPng: Boolean = false,
    ): ByteArray {
        val newItems = if (cover != null && cover.isNotEmpty()) {
            listOf(coverItem(cover, coverIsPng))
        } else {
            emptyList()
        }
        return replaceIlstAtoms(bytes, removeTypes = setOf("covr"), newItems = newItems)
    }

    /**
     * Replaces editable text/numeric metadata atoms (`©nam`, `©ART`, `©alb`, `aART`, `trkn`,
     * `disk`, `©gen`, `gnre`, `©day`) inside every existing `moov/udta/meta/ilst` while
     * preserving untouched atoms (`covr`, `©lyr`, word lyrics, ReplayGain `----`, etc.)
     * verbatim and patching `stco`/`co64` offsets by the exact signed byte delta.
     *
     * When no `udta/meta/ilst` exists yet and at least one tag is non-empty, inserts a fresh
     * `udta/meta/ilst`. Returns [bytes] unchanged on any unrecognized box layout.
     */
    fun replaceTags(
        bytes: ByteArray,
        title: String,
        artist: String,
        album: String?,
        albumArtist: String? = null,
        trackNumber: Int? = null,
        discNumber: Int? = null,
        genre: String? = null,
        year: String? = null,
    ): ByteArray = replaceTagsOrNull(
        bytes = bytes,
        title = title,
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        trackNumber = trackNumber,
        discNumber = discNumber,
        genre = genre,
        year = year,
    ) ?: bytes

    /**
     * Same as [replaceTags], but returns `null` when [bytes] lacks a valid `moov` box or
     * rewriting fails so callers (e.g. [com.argon.luvionxt.data.LocalTagWriter]) can fall back
     * instead of treating an unmodified buffer as a successful write.
     */
    fun replaceTagsOrNull(
        bytes: ByteArray,
        title: String,
        artist: String,
        album: String?,
        albumArtist: String? = null,
        trackNumber: Int? = null,
        discNumber: Int? = null,
        genre: String? = null,
        year: String? = null,
    ): ByteArray? {
        val existingTrackTotal = readExistingPairTotal(bytes, "trkn")
        val existingDiscTotal = readExistingPairTotal(bytes, "disk")
        val newItems = mutableListOf<ByteArray>()
        if (title.isNotBlank()) newItems += textItem("©nam", title.trim())
        if (artist.isNotBlank()) newItems += textItem("©ART", artist.trim())
        if (!album.isNullOrBlank()) newItems += textItem("©alb", album.trim())
        if (!albumArtist.isNullOrBlank()) newItems += textItem("aART", albumArtist.trim())
        if (trackNumber != null && trackNumber in 1..65535) {
            newItems += pairItem("trkn", trackNumber, total = existingTrackTotal, payloadBytes = 8)
        }
        if (discNumber != null && discNumber in 1..65535) {
            newItems += pairItem("disk", discNumber, total = existingDiscTotal, payloadBytes = 6)
        }
        if (!genre.isNullOrBlank()) newItems += textItem("©gen", genre.trim())
        if (!year.isNullOrBlank()) newItems += textItem("©day", year.trim())
        return replaceIlstAtomsOrNull(bytes, removeTypes = EDITABLE_TAG_ATOMS, newItems = newItems)
    }

    private val EDITABLE_TAG_ATOMS = setOf("©nam", "©ART", "©alb", "aART", "trkn", "disk", "©gen", "gnre", "©day")

    /** Reads the 16-bit total count (bytes 4..5 of a `trkn`/`disk` `data` payload) if present, else 0. */
    private fun readExistingPairTotal(bytes: ByteArray, atomType: String): Int = runCatching {
        val moov = parseBoxes(bytes, 0, bytes.size).firstOrNull { it.type == "moov" } ?: return 0
        for (u in parseBoxes(bytes, moov.contentOffset, moov.end)) {
            if (u.type != "udta") continue
            val m = parseBoxes(bytes, u.contentOffset, u.end).firstOrNull { it.type == "meta" } ?: continue
            val off = metaChildrenOffset(bytes, m) ?: continue
            val ilst = parseBoxes(bytes, off, m.end).firstOrNull { it.type == "ilst" } ?: continue
            val atom = parseBoxes(bytes, ilst.contentOffset, ilst.end).firstOrNull { it.type == atomType } ?: continue
            val data = parseBoxes(bytes, atom.contentOffset, atom.end).firstOrNull { it.type == "data" } ?: continue
            val payloadStart = data.contentOffset + 8
            if (payloadStart + 6 <= data.end) {
                val total = ((bytes[payloadStart + 4].toInt() and 0xFF) shl 8) or
                    (bytes[payloadStart + 5].toInt() and 0xFF)
                if (total in 1..65535) return total
            }
        }
        0
    }.getOrDefault(0)

    private fun metaChildrenOffset(bytes: ByteArray, meta: BoxRef): Int? {
        if (meta.contentOffset + 8 <= meta.end) {
            val quickTimeChild = String(bytes, meta.contentOffset + 4, 4, Charsets.ISO_8859_1)
            if (quickTimeChild == "hdlr" || quickTimeChild == "ilst") return meta.contentOffset
        }
        return if (meta.contentOffset + 4 <= meta.end) meta.contentOffset + 4 else null
    }

    private fun replaceIlstAtoms(
        bytes: ByteArray,
        removeTypes: Set<String>,
        newItems: List<ByteArray>,
    ): ByteArray = replaceIlstAtomsOrNull(bytes, removeTypes, newItems) ?: bytes

    private fun replaceIlstAtomsOrNull(
        bytes: ByteArray,
        removeTypes: Set<String>,
        newItems: List<ByteArray>,
    ): ByteArray? {
        val initialMoov = runCatching {
            parseBoxes(bytes, 0, bytes.size).firstOrNull { it.type == "moov" }
        }.getOrNull() ?: return null

        return runCatching {
            val udtaCount = parseBoxes(bytes, initialMoov.contentOffset, initialMoov.end)
                .count { u ->
                    u.type == "udta" && parseBoxes(bytes, u.contentOffset, u.end).any { m ->
                        m.type == "meta" && metaChildrenOffset(bytes, m)?.let { off ->
                            parseBoxes(bytes, off, m.end).any { it.type == "ilst" }
                        } == true
                    }
                }

            if (udtaCount == 0) {
                return@runCatching if (newItems.isNotEmpty()) {
                    insert(bytes, initialMoov, udtaAtom(metaAtom(ilstAtom(newItems))))
                } else {
                    bytes
                }
            }

            // Update every `udta/meta/ilst` in reverse offset order so even files previously
            // given a duplicate `udta` never leave stale `trkn`/`©nam` atoms behind.
            var current = bytes
            for (targetIndex in (udtaCount - 1) downTo 0) {
                val moov = parseBoxes(current, 0, current.size).firstOrNull { it.type == "moov" }
                    ?: return@runCatching null
                var seen = 0
                var targetUdta: BoxRef? = null
                var targetMeta: BoxRef? = null
                var targetIlst: BoxRef? = null
                for (u in parseBoxes(current, moov.contentOffset, moov.end)) {
                    if (u.type != "udta") continue
                    val m = parseBoxes(current, u.contentOffset, u.end).firstOrNull { it.type == "meta" } ?: continue
                    val off = metaChildrenOffset(current, m) ?: continue
                    val ilst = parseBoxes(current, off, m.end).firstOrNull { it.type == "ilst" } ?: continue
                    if (seen == targetIndex) {
                        targetUdta = u
                        targetMeta = m
                        targetIlst = ilst
                        break
                    }
                    seen++
                }
                val udta = targetUdta ?: continue
                val meta = targetMeta ?: continue
                val ilst = targetIlst ?: continue

                val children = parseBoxes(current, ilst.contentOffset, ilst.end)
                val kept = ArrayList<ByteArray>(children.size + if (targetIndex == 0) newItems.size else 0)
                for (child in children) {
                    if (child.type !in removeTypes) {
                        kept.add(current.copyOfRange(child.offset, child.end))
                    }
                }
                // Write the new atoms only into the primary `ilst`; strip stale copies from any
                // duplicate `udta` boxes without duplicating artwork (`covr`) or tags.
                if (targetIndex == 0) {
                    kept.addAll(newItems)
                }

                val newIlst = ilstAtom(kept)
                val delta = newIlst.size - ilst.size
                val result = ByteArray(current.size + delta)
                current.copyInto(result, 0, 0, ilst.offset)
                newIlst.copyInto(result, ilst.offset)
                current.copyInto(result, ilst.offset + newIlst.size, ilst.end, current.size)

                fun updateBoxSize(box: BoxRef) {
                    if (box.rawSize32 == 0L) return
                    val newSize = box.size.toLong() + delta
                    if (newSize < box.headerLen) throw IllegalStateException("Invalid box size")
                    if (box.headerLen == 16) {
                        writeU64(result, box.offset + 8, newSize)
                    } else {
                        writeU32(result, box.offset, newSize)
                    }
                }
                updateBoxSize(meta)
                updateBoxSize(udta)
                updateBoxSize(moov)

                if (delta != 0) {
                    val updatedMoov = parseBoxes(result, 0, result.size).firstOrNull { it.type == "moov" }
                        ?: return@runCatching null
                    val offsetBoxes = mutableListOf<BoxRef>()
                    collectOffsetBoxes(result, updatedMoov, offsetBoxes)
                    offsetBoxes.forEach { box ->
                        when (box.type) {
                            "stco" -> patchStco(result, box, ilst.end, delta)
                            "co64" -> patchCo64(result, box, ilst.end, delta)
                        }
                    }
                }
                current = result
            }
            current
        }.getOrNull()
    }

    private fun insert(bytes: ByteArray, moov: BoxRef, udta: ByteArray): ByteArray {
        val insertAt = moov.end
        val delta = udta.size

        val prefix = bytes.copyOf(insertAt)
        // rawSize32 == 0 means "this box runs to the end of its parent" — still
        // true after the insertion, since nothing follows moov but this new
        // atom, so the field is left as-is rather than given a concrete value.
        if (moov.rawSize32 != 0L) {
            if (moov.headerLen == 16) {
                writeU64(prefix, moov.offset + 8, moov.size.toLong() + delta)
            } else {
                writeU32(prefix, moov.offset, moov.size.toLong() + delta)
            }
        }

        val offsetBoxes = mutableListOf<BoxRef>()
        collectOffsetBoxes(bytes, moov, offsetBoxes)
        offsetBoxes.forEach { box ->
            when (box.type) {
                "stco" -> patchStco(prefix, box, insertAt, delta)
                "co64" -> patchCo64(prefix, box, insertAt, delta)
            }
        }

        val suffix = bytes.copyOfRange(insertAt, bytes.size)
        return prefix + udta + suffix
    }

    private fun collectOffsetBoxes(bytes: ByteArray, box: BoxRef, out: MutableList<BoxRef>) {
        if (box.type == "stco" || box.type == "co64") {
            out += box
            return
        }
        if (box.type in CONTAINERS) {
            parseBoxes(bytes, box.contentOffset, box.end).forEach { collectOffsetBoxes(bytes, it, out) }
        }
    }

    /** `stco`: FullBox header, an entry count, then that many 32-bit offsets. */
    private fun patchStco(bytes: ByteArray, box: BoxRef, insertAt: Int, delta: Int) {
        val base = box.contentOffset + 4
        val count = readU32(bytes, base).toInt()
        var p = base + 4
        repeat(count) {
            val off = readU32(bytes, p)
            if (off >= insertAt) writeU32(bytes, p, off + delta)
            p += 4
        }
    }

    /** `co64`: the same shape as [patchStco], with 64-bit offsets. */
    private fun patchCo64(bytes: ByteArray, box: BoxRef, insertAt: Int, delta: Int) {
        val base = box.contentOffset + 4
        val count = readU32(bytes, base).toInt()
        var p = base + 4
        repeat(count) {
            val off = readU64(bytes, p)
            if (off >= insertAt) writeU64(bytes, p, off + delta)
            p += 8
        }
    }

    private fun parseBoxes(bytes: ByteArray, start: Int, end: Int): List<BoxRef> {
        val out = mutableListOf<BoxRef>()
        var pos = start
        while (pos + 8 <= end) {
            val size32 = readU32(bytes, pos)
            val type = String(bytes, pos + 4, 4, Charsets.ISO_8859_1)
            var headerLen = 8
            var size = size32
            if (size32 == 1L) {
                if (pos + 16 > end) break
                size = readU64(bytes, pos + 8)
                headerLen = 16
            } else if (size32 == 0L) {
                size = (end - pos).toLong()
            }
            if (size < headerLen || pos + size > end || size > Int.MAX_VALUE) break
            out += BoxRef(pos, headerLen, size.toInt(), size32, type)
            pos += size.toInt()
        }
        return out
    }

    private fun readU32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or (b[off + 3].toLong() and 0xFF)

    private fun readU64(b: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return v
    }

    private fun writeU32(b: ByteArray, off: Int, value: Long) {
        b[off] = ((value shr 24) and 0xFF).toByte()
        b[off + 1] = ((value shr 16) and 0xFF).toByte()
        b[off + 2] = ((value shr 8) and 0xFF).toByte()
        b[off + 3] = (value and 0xFF).toByte()
    }

    private fun writeU64(b: ByteArray, off: Int, value: Long) {
        for (i in 0 until 8) b[off + i] = ((value shr (8 * (7 - i))) and 0xFF).toByte()
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        writeU32(out, 0, (8 + payload.size).toLong())
        // ISO-8859-1, not ASCII: the iTunes item names below carry the 0xA9
        // "copyright" byte, which plain ASCII can't encode and would replace
        // with '?' — corrupting the very atom type a player looks up by.
        type.toByteArray(Charsets.ISO_8859_1).copyInto(out, 4)
        payload.copyInto(out, 8)
        return out
    }

    /** iTunes's `data` atom: version(0) + a type indicator packed into 3 flag bytes, then the value. */
    private fun dataAtom(typeIndicator: Int, payload: ByteArray): ByteArray {
        val body = ByteArray(8 + payload.size)
        writeU32(body, 0, typeIndicator.toLong())
        payload.copyInto(body, 8)
        return box("data", body)
    }

    /** Type indicator 1 = UTF-8 text. */
    private fun textItem(fourCc: String, text: String): ByteArray =
        box(fourCc, dataAtom(1, text.toByteArray(Charsets.UTF_8)))

    /** Type indicator 13 = JPEG, 14 = PNG. */
    private fun coverItem(image: ByteArray, isPng: Boolean): ByteArray =
        box("covr", dataAtom(if (isPng) 14 else 13, image))

    /**
     * Binary iTunes integer pair atom (`trkn` = 8-byte payload, `disk` = 6-byte payload):
     * 2 bytes padding + big-endian uint16 [number] + big-endian uint16 [total] (+ 2 bytes padding for `trkn`).
     */
    private fun pairItem(fourCc: String, number: Int, total: Int = 0, payloadBytes: Int): ByteArray {
        val payload = ByteArray(payloadBytes)
        payload[2] = ((number ushr 8) and 0xFF).toByte()
        payload[3] = (number and 0xFF).toByte()
        payload[4] = ((total ushr 8) and 0xFF).toByte()
        payload[5] = (total and 0xFF).toByte()
        return box(fourCc, dataAtom(0, payload))
    }

    /**
     * A `----` item: iTunes' escape hatch for a field it has no four-byte code
     * for, named by a `mean`/`name` pair in front of the value.
     *
     * This is where the word timings go, and the reason they go somewhere of
     * their own is the one [LrcWriter] documents: `©lyr` is read by every other
     * player, and a reader without the A2 extension shows `<00:01.00>` rather
     * than skipping it. A player that doesn't know this item ignores it whole,
     * so the standard field stays clean and the timings still survive in the
     * file — see [EmbeddedLyrics][com.argon.luvionxt.data.lyrics.EmbeddedLyrics],
     * which reads them back.
     */
    private fun freeformItem(name: String, text: String): ByteArray {
        // Both are FullBoxes: four bytes of version/flags, then the string.
        val mean = box("mean", ByteArray(4) + MEAN.toByteArray(Charsets.UTF_8))
        val label = box("name", ByteArray(4) + name.toByteArray(Charsets.UTF_8))
        return box("----", mean + label + dataAtom(1, text.toByteArray(Charsets.UTF_8)))
    }

    /** The reverse-DNS owner of [freeformItem], which is what keeps the name ours. */
    private const val MEAN = "com.argon.luvionxt"


    /** A minimal handler box declaring this `meta` as iTunes-style metadata. */
    private fun hdlrAtom(): ByteArray {
        // version/flags(4) + pre_defined(4) + handler_type(4) + reserved(12) + name(1, empty cstring)
        val body = ByteArray(25)
        "mdir".toByteArray(Charsets.ISO_8859_1).copyInto(body, 8)
        return box("hdlr", body)
    }

    private fun ilstAtom(items: List<ByteArray>): ByteArray {
        val payload = ByteArray(items.sumOf { it.size })
        var p = 0
        items.forEach { it.copyInto(payload, p); p += it.size }
        return box("ilst", payload)
    }

    private fun metaAtom(ilst: ByteArray): ByteArray {
        val hdlr = hdlrAtom()
        val payload = ByteArray(4 + hdlr.size + ilst.size)
        hdlr.copyInto(payload, 4)
        ilst.copyInto(payload, 4 + hdlr.size)
        return box("meta", payload)
    }

    private fun udtaAtom(meta: ByteArray): ByteArray = box("udta", meta)
}
