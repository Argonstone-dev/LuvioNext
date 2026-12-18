package com.argon.luvionxt.data

import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.LocalMusicSort
import com.argon.luvionxt.data.settings.SongSort
import java.util.Locale

/**
 * Pure, single-source-of-truth sorting engine for local libraries, detail pages,
 * and grouped tabs (`Albums`, `Artists`, `Genres`, `Years`, `Folders`).
 *
 * Every sort comparator normalizes missing/invalid metadata (`0` year, `<= 0` sample rate,
 * blank genre/album) identically so missing values always sort last in both directions.
 */

internal fun Song.normalizedGenre(): String? =
    localGenre?.trim()?.takeIf { it.isNotEmpty() }

internal fun Song.normalizedYear(): Int? =
    localYear?.takeIf { it > 0 }

internal fun Song.normalizedSampleRateHz(): Int? =
    localSampleRateHz?.takeIf { it > 0 }

internal fun Song.normalizedBitsPerSample(): Int? =
    localBitsPerSample?.takeIf { it > 0 }

internal fun Song.normalizedFilename(): String =
    localPath?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: localUri?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: title

internal fun parseDurationSeconds(text: String?): Int? {
    if (text.isNullOrBlank()) return null
    val parts = text.trim().split(':').mapNotNull { it.toIntOrNull() }
    return when (parts.size) {
        2 -> parts[0] * 60 + parts[1]
        3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
        else -> null
    }
}

private fun titleComparator(alphabet: LocalAlphabet): Comparator<Song> =
    Comparator { a, b -> alphabet.compare(a.title, b.title) }

private fun albumTrackComparator(
    alphabet: LocalAlphabet,
    byTitle: Comparator<Song>,
    descendingAlbum: Boolean = false,
): Comparator<Song> = compareBy<Song> { it.albumName.isNullOrBlank() }
    .thenComparator { a, b ->
        if (descendingAlbum) alphabet.compare(b.albumName.orEmpty(), a.albumName.orEmpty())
        else alphabet.compare(a.albumName.orEmpty(), b.albumName.orEmpty())
    }
    .thenBy { it.localDiscNumber ?: 1 }
    .thenBy { it.trackNumber ?: Int.MAX_VALUE }
    .then(byTitle)
    .thenBy { it.videoId }

private fun genreComparator(
    alphabet: LocalAlphabet,
    descending: Boolean,
    secondary: Comparator<Song>,
): Comparator<Song> = compareBy<Song> { it.normalizedGenre() == null }
    .thenComparator { a, b ->
        val ga = a.normalizedGenre().orEmpty()
        val gb = b.normalizedGenre().orEmpty()
        if (descending) alphabet.compare(gb, ga) else alphabet.compare(ga, gb)
    }
    .then(secondary)

private fun yearComparator(
    descending: Boolean,
    secondary: Comparator<Song>,
): Comparator<Song> = if (descending) {
    compareByDescending<Song> { it.normalizedYear() ?: Int.MIN_VALUE }.then(secondary)
} else {
    compareBy<Song> { it.normalizedYear() ?: Int.MAX_VALUE }.then(secondary)
}

private fun sampleRateComparator(
    descending: Boolean,
    byTitle: Comparator<Song>,
): Comparator<Song> = if (descending) {
    compareByDescending<Song> { it.normalizedSampleRateHz() ?: 0 }
        .thenByDescending { it.normalizedBitsPerSample() ?: 0 }
        .then(byTitle)
        .thenBy { it.videoId }
} else {
    compareBy<Song> { it.normalizedSampleRateHz() == null }
        .thenBy { it.normalizedSampleRateHz() ?: Int.MAX_VALUE }
        .thenBy { it.normalizedBitsPerSample() ?: Int.MAX_VALUE }
        .then(byTitle)
        .thenBy { it.videoId }
}

private fun durationComparator(
    descending: Boolean,
    byTitle: Comparator<Song>,
): Comparator<Song> = if (descending) {
    compareByDescending<Song> { parseDurationSeconds(it.durationText) ?: -1 }
        .then(byTitle)
        .thenBy { it.videoId }
} else {
    compareBy<Song> { parseDurationSeconds(it.durationText) ?: Int.MAX_VALUE }
        .then(byTitle)
        .thenBy { it.videoId }
}

private fun filenameComparator(
    descending: Boolean,
    byTitle: Comparator<Song>,
): Comparator<Song> = if (descending) {
    compareByDescending<Song, String>(String.CASE_INSENSITIVE_ORDER) { it.normalizedFilename() }
        .then(byTitle)
        .thenBy { it.videoId }
} else {
    compareBy<Song, String>(String.CASE_INSENSITIVE_ORDER) { it.normalizedFilename() }
        .then(byTitle)
        .thenBy { it.videoId }
}

private fun dateModifiedComparator(
    descending: Boolean,
    byTitle: Comparator<Song>,
): Comparator<Song> = if (descending) {
    compareByDescending<Song> { it.localDateModifiedSeconds ?: Long.MIN_VALUE }
        .then(byTitle)
        .thenBy { it.videoId }
} else {
    compareBy<Song> { it.localDateModifiedSeconds ?: Long.MAX_VALUE }
        .then(byTitle)
        .thenBy { it.videoId }
}

/** Group dates/years/sample rates reflect the strongest tagged track in the group. Missing values sort last. */
internal fun List<LocalGroup>.sortedLocalGroups(
    order: LocalMusicSort,
    alphabet: LocalAlphabet,
): List<LocalGroup> {
    val byTitle = Comparator<LocalGroup> { first, second -> alphabet.compare(first.title, second.title) }
        .thenBy { it.browseId }
    return when (order) {
        LocalMusicSort.TITLE_ASC, LocalMusicSort.FILENAME_ASC, LocalMusicSort.ALBUM_ASC,
        LocalMusicSort.TRACK_NUMBER_ASC -> sortedWith(byTitle)
        LocalMusicSort.TITLE_DESC, LocalMusicSort.FILENAME_DESC, LocalMusicSort.ALBUM_DESC,
        LocalMusicSort.TRACK_NUMBER_DESC -> sortedWith(byTitle.reversed())
        LocalMusicSort.ARTIST_ASC -> sortedWith(
            compareBy<LocalGroup> { it.subtitle.lowercase(Locale.ROOT) }.then(byTitle),
        )
        LocalMusicSort.ARTIST_DESC -> sortedWith(
            compareByDescending<LocalGroup> { it.subtitle.lowercase(Locale.ROOT) }.then(byTitle),
        )
        LocalMusicSort.YEAR_DESC -> map { g -> g to (g.songs.mapNotNull { it.normalizedYear() }.maxOrNull() ?: Int.MIN_VALUE) }
            .sortedWith(compareByDescending<Pair<LocalGroup, Int>> { it.second }.thenComparator { a, b -> byTitle.compare(a.first, b.first) })
            .map { it.first }
        LocalMusicSort.YEAR_ASC -> map { g -> g to (g.songs.mapNotNull { it.normalizedYear() }.minOrNull() ?: Int.MAX_VALUE) }
            .sortedWith(compareBy<Pair<LocalGroup, Int>> { it.second }.thenComparator { a, b -> byTitle.compare(a.first, b.first) })
            .map { it.first }
        LocalMusicSort.DURATION_DESC -> map { g -> g to g.songs.sumOf { parseDurationSeconds(it.durationText) ?: 0 } }
            .sortedWith(compareByDescending<Pair<LocalGroup, Int>> { it.second }.thenComparator { a, b -> byTitle.compare(a.first, b.first) })
            .map { it.first }
        LocalMusicSort.DURATION_ASC -> map { g -> g to g.songs.sumOf { parseDurationSeconds(it.durationText) ?: 0 } }
            .sortedWith(compareBy<Pair<LocalGroup, Int>> { it.second }.thenComparator { a, b -> byTitle.compare(a.first, b.first) })
            .map { it.first }
        LocalMusicSort.SAMPLE_RATE_DESC -> map { g -> g to (g.songs.mapNotNull { it.normalizedSampleRateHz() }.maxOrNull() ?: 0) }
            .sortedWith(compareByDescending<Pair<LocalGroup, Int>> { it.second }.thenComparator { a, b -> byTitle.compare(a.first, b.first) })
            .map { it.first }
        LocalMusicSort.SAMPLE_RATE_ASC -> map { g -> g to (g.songs.mapNotNull { it.normalizedSampleRateHz() }.minOrNull() ?: Int.MAX_VALUE) }
            .sortedWith(compareBy<Pair<LocalGroup, Int>> { it.second }.thenComparator { a, b -> byTitle.compare(a.first, b.first) })
            .map { it.first }
        LocalMusicSort.TRACK_COUNT_DESC -> sortedWith(
            compareByDescending<LocalGroup> { it.songs.size }.then(byTitle),
        )
        LocalMusicSort.TRACK_COUNT_ASC -> sortedWith(
            compareBy<LocalGroup> { it.songs.size }.then(byTitle),
        )
        LocalMusicSort.GENRE_ASC, LocalMusicSort.GENRE_DESC -> {
            val byGenre = map { group ->
                group to group.songs.firstNotNullOfOrNull { it.normalizedGenre() }
            }
            val cmp = compareBy<Pair<LocalGroup, String?>> { it.second == null }
                .thenComparator { a, b ->
                    val ga = a.second.orEmpty()
                    val gb = b.second.orEmpty()
                    if (order == LocalMusicSort.GENRE_ASC) alphabet.compare(ga, gb) else alphabet.compare(gb, ga)
                }
                .thenComparator { a, b -> byTitle.compare(a.first, b.first) }
            byGenre.sortedWith(cmp).map { it.first }
        }
        LocalMusicSort.DATE_MODIFIED, LocalMusicSort.DATE_MODIFIED_OLDEST -> {
            val dated = map { group ->
                group to group.songs.mapNotNull { it.localDateModifiedSeconds }.maxOrNull()
            }
            val datedFirst = if (order == LocalMusicSort.DATE_MODIFIED) {
                compareByDescending<Pair<LocalGroup, Long?>> { it.second ?: Long.MIN_VALUE }
            } else {
                compareBy<Pair<LocalGroup, Long?>> { it.second ?: Long.MAX_VALUE }
            }
            dated.sortedWith(datedFirst.thenComparator { a, b -> byTitle.compare(a.first, b.first) })
                .map { it.first }
        }
        LocalMusicSort.DATE_ADDED, LocalMusicSort.DATE_ADDED_OLDEST -> {
            val dated = map { group ->
                group to group.songs.mapNotNull { it.localDateAddedSeconds }.maxOrNull()
            }
            val datedFirst = if (order == LocalMusicSort.DATE_ADDED) {
                compareByDescending<Pair<LocalGroup, Long?>> { it.second ?: Long.MIN_VALUE }
            } else {
                compareBy<Pair<LocalGroup, Long?>> { it.second ?: Long.MAX_VALUE }
            }
            dated.sortedWith(datedFirst.thenComparator { a, b -> byTitle.compare(a.first, b.first) })
                .map { it.first }
        }
    }
}

/** A device folder's running order, per the sort its top bar menu picked. */
fun List<Song>.sortedForLibrary(order: LocalMusicSort): List<Song> {
    val alphabet = LocalAlphabet(Locale.getDefault(), ignoreThe = false)
    val byTitle = titleComparator(alphabet)
    val byAlbumTrack = albumTrackComparator(alphabet, byTitle)
    return when (order) {
        LocalMusicSort.TITLE_ASC -> sortedWith(byTitle.thenBy { it.videoId })
        LocalMusicSort.TITLE_DESC -> sortedWith(byTitle.reversed().thenBy { it.videoId })
        LocalMusicSort.DATE_ADDED -> sortedWith(
            compareByDescending<Song> { it.localDateAddedSeconds ?: Long.MIN_VALUE }
                .then(byTitle).thenBy { it.videoId },
        )
        LocalMusicSort.DATE_ADDED_OLDEST -> sortedWith(
            compareBy<Song> { it.localDateAddedSeconds ?: Long.MAX_VALUE }
                .then(byTitle).thenBy { it.videoId },
        )
        LocalMusicSort.DATE_MODIFIED -> sortedWith(dateModifiedComparator(descending = true, byTitle))
        LocalMusicSort.DATE_MODIFIED_OLDEST -> sortedWith(dateModifiedComparator(descending = false, byTitle))
        LocalMusicSort.GENRE_ASC -> sortedWith(genreComparator(alphabet, descending = false, byAlbumTrack))
        LocalMusicSort.GENRE_DESC -> sortedWith(genreComparator(alphabet, descending = true, byAlbumTrack))
        LocalMusicSort.ARTIST_ASC -> sortedWith(
            Comparator<Song> { a, b -> alphabet.compare(a.artist, b.artist) }.then(byAlbumTrack),
        )
        LocalMusicSort.ARTIST_DESC -> sortedWith(
            Comparator<Song> { a, b -> alphabet.compare(b.artist, a.artist) }.then(byAlbumTrack),
        )
        LocalMusicSort.ALBUM_ASC -> sortedWith(byAlbumTrack)
        LocalMusicSort.ALBUM_DESC -> sortedWith(albumTrackComparator(alphabet, byTitle, descendingAlbum = true))
        LocalMusicSort.YEAR_DESC -> sortedWith(yearComparator(descending = true, byAlbumTrack))
        LocalMusicSort.YEAR_ASC -> sortedWith(yearComparator(descending = false, byAlbumTrack))
        LocalMusicSort.DURATION_DESC -> sortedWith(durationComparator(descending = true, byTitle))
        LocalMusicSort.DURATION_ASC -> sortedWith(durationComparator(descending = false, byTitle))
        LocalMusicSort.FILENAME_ASC -> sortedWith(filenameComparator(descending = false, byTitle))
        LocalMusicSort.FILENAME_DESC -> sortedWith(filenameComparator(descending = true, byTitle))
        LocalMusicSort.SAMPLE_RATE_DESC -> sortedWith(sampleRateComparator(descending = true, byTitle))
        LocalMusicSort.SAMPLE_RATE_ASC -> sortedWith(sampleRateComparator(descending = false, byTitle))
        LocalMusicSort.TRACK_NUMBER_ASC -> sortedWith(
            compareBy<Song> { it.trackNumber == null }
                .thenBy { it.localDiscNumber ?: 1 }
                .thenBy { it.trackNumber ?: Int.MAX_VALUE }
                .then(byTitle).thenBy { it.videoId },
        )
        LocalMusicSort.TRACK_NUMBER_DESC -> sortedWith(
            compareBy<Song> { it.trackNumber == null }
                .thenByDescending { it.localDiscNumber ?: 1 }
                .thenByDescending { it.trackNumber ?: Int.MIN_VALUE }
                .then(byTitle).thenBy { it.videoId },
        )
        LocalMusicSort.TRACK_COUNT_DESC, LocalMusicSort.TRACK_COUNT_ASC -> sortedWith(byTitle.thenBy { it.videoId })
    }
}

/** A release, artist, album-artist, or playlist page's running order, per its [SongSort]. */
internal fun List<Song>.sortedForDetailPage(
    sort: SongSort,
    alphabet: LocalAlphabet = LocalAlphabet(Locale.getDefault(), ignoreThe = false),
): List<Song> {
    val byTitle = titleComparator(alphabet)
    val byAlbumTrack = albumTrackComparator(alphabet, byTitle)
    // Keep album -> disc -> track order for local/tagged libraries; preserve pure
    // alphabetical tie-breaking on online playlists whose tracks carry no track numbers.
    val secondaryOrder = if (any { it.trackNumber != null || it.localDiscNumber != null }) {
        byAlbumTrack
    } else {
        byTitle.thenBy { it.videoId }
    }
    return when (sort) {
        SongSort.DEFAULT -> this
        // Group by album (no-op on a single album, prevents interleaving Track 1s on
        // Album Artist / Artist pages), then disc number, then track number.
        // Untagged rows go after tagged ones in their original order.
        SongSort.TRACK_NUMBER -> if (none { it.trackNumber != null }) {
            this
        } else {
            withIndex()
                .sortedWith(
                    compareBy<IndexedValue<Song>> { (_, song) -> song.trackNumber == null }
                        .thenBy { (_, song) -> song.albumName.isNullOrBlank() }
                        .thenComparator { (_, a), (_, b) -> alphabet.compare(a.albumName.orEmpty(), b.albumName.orEmpty()) }
                        .thenBy { (_, song) -> song.localDiscNumber ?: 1 }
                        .thenBy { (_, song) -> song.trackNumber ?: Int.MAX_VALUE }
                        .thenBy { (position, _) -> position },
                )
                .map { it.value }
        }
        SongSort.TITLE_ASC -> sortedWith(byTitle.thenBy { it.videoId })
        SongSort.TITLE_DESC -> sortedWith(byTitle.reversed().thenBy { it.videoId })
        SongSort.ARTIST_ASC -> sortedWith(
            Comparator<Song> { a, b -> alphabet.compare(a.artist, b.artist) }.then(secondaryOrder),
        )
        SongSort.ARTIST_DESC -> sortedWith(
            Comparator<Song> { a, b -> alphabet.compare(b.artist, a.artist) }.then(secondaryOrder),
        )
        SongSort.ALBUM_ASC -> sortedWith(byAlbumTrack)
        SongSort.ALBUM_DESC -> sortedWith(albumTrackComparator(alphabet, byTitle, descendingAlbum = true))
        SongSort.GENRE_ASC -> sortedWith(genreComparator(alphabet, descending = false, secondaryOrder))
        SongSort.GENRE_DESC -> sortedWith(genreComparator(alphabet, descending = true, secondaryOrder))
        SongSort.YEAR_DESC -> sortedWith(yearComparator(descending = true, secondaryOrder))
        SongSort.YEAR_ASC -> sortedWith(yearComparator(descending = false, secondaryOrder))
        SongSort.DATE_ADDED_ASC -> withIndex()
            .sortedWith(compareBy<IndexedValue<Song>> { (position, song) ->
                song.playlistAddedOrdinal ?: song.localDateAddedSeconds ?: (size - position).toLong()
            }.thenByDescending { it.index })
            .map { it.value }
        SongSort.DATE_ADDED_DESC -> withIndex()
            .sortedWith(compareByDescending<IndexedValue<Song>> { (position, song) ->
                song.playlistAddedOrdinal ?: song.localDateAddedSeconds ?: (size - position).toLong()
            }.thenBy { it.index })
            .map { it.value }
        SongSort.DATE_MODIFIED_ASC -> sortedWith(dateModifiedComparator(descending = false, byTitle))
        SongSort.DATE_MODIFIED_DESC -> sortedWith(dateModifiedComparator(descending = true, byTitle))
        SongSort.DURATION_DESC -> sortedWith(durationComparator(descending = true, byTitle))
        SongSort.DURATION_ASC -> sortedWith(durationComparator(descending = false, byTitle))
        SongSort.FILENAME_ASC -> sortedWith(filenameComparator(descending = false, byTitle))
        SongSort.FILENAME_DESC -> sortedWith(filenameComparator(descending = true, byTitle))
        SongSort.SAMPLE_RATE_DESC -> sortedWith(sampleRateComparator(descending = true, byTitle))
        SongSort.SAMPLE_RATE_ASC -> sortedWith(sampleRateComparator(descending = false, byTitle))
    }
}
