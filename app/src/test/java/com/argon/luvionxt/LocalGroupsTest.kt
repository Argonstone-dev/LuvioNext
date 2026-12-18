package com.argon.luvionxt

import com.argon.luvionxt.data.LocalGroups
import com.argon.luvionxt.data.LocalPlayHistory
import com.argon.luvionxt.data.sortedForLibrary
import com.argon.luvionxt.data.sortedLocalGroups
import com.argon.luvionxt.data.model.BrowseType
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.settings.LocalMusicSort
import com.argon.luvionxt.download.DownloadedCollection
import com.argon.luvionxt.download.Downloads
import com.argon.luvionxt.ui.components.shareDisplayName
import com.argon.luvionxt.ui.components.uniqueStagedShareName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalGroupsTest {

    private fun song(id: String, title: String, artist: String = "Artist", album: String? = "Album", track: Int? = null) =
        Song(videoId = id, title = title, artist = artist, thumbnailUrl = null, albumName = album, trackNumber = track)

    @Test
    fun pageIds_roundTripNamesWithColons() {
        val id = LocalGroups.albumPageId("local:downloads", "Live: At The Hall")
        assertEquals("local:downloads", LocalGroups.folderOf(id))
        assertEquals(BrowseType.ALBUM, LocalGroups.typeOf(id))
        assertFalse(LocalGroups.isArtist(id))

        val artist = LocalGroups.artistPageId("local:all", "AC/DC")
        assertEquals("local:all", LocalGroups.folderOf(artist))
        assertEquals(BrowseType.OTHER, LocalGroups.typeOf(artist))
        assertTrue(LocalGroups.isArtist(artist))
    }

    @Test
    fun folderOf_ignoresEverythingElse() {
        assertNull(LocalGroups.folderOf("local:downloads"))
        assertNull(LocalGroups.folderOf(Downloads.pageIdFor("MPREb_x")))
        assertNull(LocalGroups.folderOf("local:group:bogus:all:x"))
        assertNull(LocalGroups.folderOf(null))
    }

    @Test
    fun songsOf_rebuildsTheGroupInReleaseOrder() {
        val folder = listOf(
            song("b", "B", album = "Live: At The Hall", track = 2),
            song("x", "X", album = "Other"),
            song("a", "A", album = "Live: At The Hall", track = 1),
        )
        val id = LocalGroups.albumPageId("local:all", "Live: At The Hall")
        assertEquals(listOf("a", "b"), LocalGroups.songsOf(id, folder).map { it.videoId })
    }

    @Test
    fun albumsOf_namedReleaseWinsOverItsOwnTags() {
        val tracks = listOf(song("a", "A", album = "Record"), song("b", "B", album = "Tagged"))
        val downloaded = DownloadedCollection(
            id = "MPREb_1",
            title = "record",
            subtitle = "",
            thumbnailUrl = "art",
            playlist = false,
            songs = listOf(tracks[0]),
        )
        val albums = LocalGroups.albumsOf("local:downloads", tracks, listOf(downloaded))
        assertEquals(listOf("record", "Tagged"), albums.map { it.title })
        assertEquals(Downloads.pageIdFor("MPREb_1"), albums[0].browseId)
        assertEquals("MPREb_1", albums[0].downloadId)
        assertEquals("Artist", albums[0].subtitle)
        assertNull(albums[1].downloadId)
    }

    private fun file(id: String, title: String, path: String?) =
        Song(videoId = id, title = title, artist = "Artist", thumbnailUrl = null, localUri = "content://$id", localPath = path)

    @Test
    fun directoryPageIds_roundTripPaths() {
        val id = LocalGroups.directoryPageId("local:all", "/storage/emulated/0/Music/Live: 2019")
        assertEquals("local:all", LocalGroups.folderOf(id))
        assertEquals(BrowseType.PLAYLIST, LocalGroups.typeOf(id))
        assertTrue(LocalGroups.isDirectory(id))
        assertFalse(LocalGroups.isArtist(id))
        assertFalse(LocalGroups.isDirectory(LocalGroups.albumPageId("local:all", "Live: 2019")))
    }

    @Test
    fun foldersOf_groupsByDirectoryAndSkipsPathless() {
        val tracks = listOf(
            file("b", "B", "/storage/emulated/0/Music/Rock/b.mp3"),
            file("a", "A", "/storage/emulated/0/Music/Rock/a.mp3"),
            file("c", "C", "/storage/1A2B-3C4D/Music/c.flac"),
            file("d", "D", "/storage/emulated/0/Download/d.mp3"),
            file("x", "X", null),
        )
        val folders = LocalGroups.foldersOf("local:all", tracks)
        assertEquals(listOf("Download", "Music", "Rock"), folders.map { it.title })
        assertEquals(listOf("", "External Storage", "Music"), folders.map { it.subtitle })
        val rock = folders.last()
        assertEquals(listOf("a", "b"), rock.songs.map { it.videoId })
        // The page reads the same rows back off a fresh listing.
        assertEquals(listOf("a", "b"), LocalGroups.songsOf(rock.browseId, tracks).map { it.videoId })
    }

    @Test
    fun foldersOf_usesFriendlyExternalNameWithoutChangingPageIds() {
        val root = "/storage/1A2B-3C4D"
        val tracks = listOf(
            file("root", "Root", "$root/root.flac"),
            file("nested", "Nested", "$root/Music/Rock/nested.flac"),
        )
        val named = LocalGroups.foldersOf("local:all", tracks, mapOf(root to "My Card"))
        assertEquals(listOf("My Card", "Rock"), named.map { it.title })
        assertEquals(listOf("", "My Card / Music"), named.map { it.subtitle })
        assertEquals(LocalGroups.directoryPageId("local:all", root), named.first().browseId)
        assertEquals(listOf("nested", "root"), LocalGroups.songsOf(named.first().browseId, tracks).map { it.videoId })

        val unnamed = LocalGroups.foldersOf("local:all", tracks, mapOf(root to "1A2B-3C4D"))
        assertEquals(listOf("External Storage", "Rock"), unnamed.map { it.title })
        assertEquals(listOf("", "External Storage / Music"), unnamed.map { it.subtitle })
    }

    @Test
    fun genresAndYears_groupAndRoundTripSongsOf() {
        val tracks = listOf(
            Song(videoId = "1", title = "A", artist = "X", thumbnailUrl = null, localGenre = "Jazz", localYear = 1999),
            Song(videoId = "2", title = "B", artist = "Y", thumbnailUrl = null, localGenre = "jazz", localYear = 2024),
            Song(videoId = "3", title = "C", artist = "Z", thumbnailUrl = null, localGenre = null, localYear = null),
        )
        val genres = LocalGroups.genresOf("local:all", tracks, unknownLabel = "Unknown Genre")
        assertEquals(listOf("Jazz", "Unknown Genre"), genres.map { it.title })
        assertEquals(listOf("1", "2"), LocalGroups.songsOf(genres.first().browseId, tracks).map { it.videoId })

        val years = LocalGroups.yearsOf("local:all", tracks, unknownLabel = "Unknown Year")
        assertEquals(listOf("2024", "1999", "Unknown Year"), years.map { it.title })
        assertEquals(listOf("2"), LocalGroups.songsOf(years.first().browseId, tracks).map { it.videoId })
        assertEquals(listOf("3"), LocalGroups.songsOf(years.last().browseId, tracks).map { it.videoId })
    }

    @Test
    fun localPlayHistory_dedupesCapsAndRanksMostPlayed() {
        val localA = Song(videoId = "a", title = "Alpha", artist = "Art", thumbnailUrl = null, localUri = "content://a")
        val localB = Song(videoId = "b", title = "Beta", artist = "Art", thumbnailUrl = null, localUri = "content://b")
        val localC = Song(videoId = "c", title = "Gamma", artist = "Art", thumbnailUrl = null, localUri = "content://c")
        val online = Song(videoId = "yt1", title = "Online", artist = "Art", thumbnailUrl = null)
        val cueClip = Song(
            videoId = "cue_1",
            title = "Cue Track",
            artist = "Art",
            thumbnailUrl = null,
            localUri = "content://sheet",
            clipStartMs = 0L,
            clipEndMs = 60_000L,
        )

        assertNull(LocalPlayHistory.keyOf(online))
        assertEquals("cue_1", LocalPlayHistory.keyOf(cueClip))
        assertEquals("content://a", LocalPlayHistory.keyOf(localA))

        var recent = emptyList<String>()
        recent = LocalPlayHistory.addRecent(recent, "content://a", limit = 2)
        recent = LocalPlayHistory.addRecent(recent, "content://b", limit = 2)
        recent = LocalPlayHistory.addRecent(recent, "content://a", limit = 2)
        assertEquals(listOf("content://a", "content://b"), recent)
        recent = LocalPlayHistory.addRecent(recent, "content://c", limit = 2)
        assertEquals(listOf("content://c", "content://a"), recent)

        // Deleted files are pruned automatically when resolving against live songs.
        val resolvedRecent = LocalPlayHistory.resolveRecentlyPlayed(listOf(localA, localB), recent, limit = 10)
        assertEquals(listOf("a"), resolvedRecent.map { it.videoId })

        var counts = emptyMap<String, Int>()
        counts = LocalPlayHistory.incrementCount(counts, "content://b")
        counts = LocalPlayHistory.incrementCount(counts, "content://b")
        counts = LocalPlayHistory.incrementCount(counts, "content://a")
        counts = LocalPlayHistory.incrementCount(counts, "content://c")
        counts = LocalPlayHistory.incrementCount(counts, "content://c")
        // b and c both have 2 plays; c is more recent so c ranks before b, then a (1 play).
        val most = LocalPlayHistory.resolveMostPlayed(
            songs = listOf(localA, localB, localC),
            counts = counts,
            recentOrder = listOf("content://c", "content://b", "content://a"),
            limit = 10,
        )
        assertEquals(listOf("c", "b", "a"), most.map { it.videoId })
    }

    @Test
    fun shareDisplayName_usesRealFilenameAndDeduplicatesStagedCopies() {
        val withPath = Song(
            videoId = "1",
            title = "Track One",
            artist = "Artist",
            thumbnailUrl = null,
            localPath = "/storage/emulated/0/Music/01 - Track One.flac",
            localFormat = "FLAC",
        )
        val noPath = Song(
            videoId = "2",
            title = "Live: Track/2",
            artist = "Artist",
            thumbnailUrl = null,
            localFormat = "mp3",
        )
        assertEquals("01 - Track One.flac", shareDisplayName(withPath))
        assertEquals("Live_ Track_2.mp3", shareDisplayName(noPath))

        val used = mutableSetOf<String>()
        assertEquals("01.flac", uniqueStagedShareName("01.flac", used))
        assertEquals("01 (2).flac", uniqueStagedShareName("01.flac", used))
        assertEquals("01 (3).FLAC", uniqueStagedShareName("01.FLAC", used))
    }

    @Test
    fun localPlayHistory_capPreservesNewlyIncrementedSong() {
        var counts = mapOf("k1" to 10, "k2" to 5)
        counts = LocalPlayHistory.incrementCount(counts, "k3", maxEntries = 2)
        assertEquals(2, counts.size)
        assertEquals(1, counts["k3"])
        assertEquals(10, counts["k1"])
    }

    @Test
    fun localGroups_groupOfUsesReadableTitleForGenreAndYear() {
        val tracks = listOf(
            Song(videoId = "1", title = "A", artist = "X", thumbnailUrl = null, localGenre = "Synthwave", localYear = 2021),
            Song(videoId = "2", title = "B", artist = "Y", thumbnailUrl = null, localGenre = null, localYear = null),
        )
        val genreId = LocalGroups.genrePageId("local:all", "synthwave")
        assertEquals("Synthwave", LocalGroups.groupOf(genreId, listOf(tracks[0]))?.title)
        val unknownGenreId = LocalGroups.genrePageId("local:all", "__unknown_genre__")
        assertEquals("Unknown Genre", LocalGroups.groupOf(unknownGenreId, listOf(tracks[1]))?.title)
        val unknownYearId = LocalGroups.yearPageId("local:all", "__unknown_year__")
        assertEquals("Unknown Year", LocalGroups.groupOf(unknownYearId, listOf(tracks[1]))?.title)
    }

    @Test
    fun nestedFolderTree_separatesChildSubfoldersAndDirectSongsAndBreadcrumbs() {
        val tracks = listOf(
            file("top", "Top", "/storage/emulated/0/Music/top.flac"),
            file("rock1", "Rock1", "/storage/emulated/0/Music/Rock/a.flac"),
            file("rock2", "Rock2", "/storage/emulated/0/Music/Rock/Live/b.flac"),
            file("jazz1", "Jazz1", "/storage/emulated/0/Music/Jazz/c.flac"),
        )
        val roots = LocalGroups.folderRootsOf("local:all", tracks)
        assertEquals(listOf("Music"), roots.map { it.title })
        assertEquals(4, roots.first().songs.size)

        val musicNode = LocalGroups.folderTreeOf("local:all", "/storage/emulated/0/Music", tracks)
        assertEquals(listOf("Internal Storage", "Music"), musicNode.breadcrumbs.map { it.second })
        assertEquals(listOf("Jazz", "Rock"), musicNode.childFolders.map { it.title })
        assertEquals(listOf("top"), musicNode.directSongs.map { it.videoId })
        assertEquals(4, musicNode.allRecursiveSongs.size)

        val rockNode = LocalGroups.folderTreeOf("local:all", "/storage/emulated/0/Music/Rock", tracks)
        assertEquals(listOf("Internal Storage", "Music", "Rock"), rockNode.breadcrumbs.map { it.second })
        assertEquals(listOf("Live"), rockNode.childFolders.map { it.title })
        assertEquals(listOf("rock1"), rockNode.directSongs.map { it.videoId })
        assertEquals(2, rockNode.allRecursiveSongs.size)
    }

    @Test
    fun sortedForLibrary_supportsReverseDirectionsForArtistAlbumFilenameSampleRate() {
        val s1 = Song(
            videoId = "1",
            title = "Track A",
            artist = "Alpha",
            albumName = "First",
            thumbnailUrl = null,
            localPath = "/music/a_file.flac",
            localSampleRateHz = 44_100,
            localBitsPerSample = 16,
        )
        val s2 = Song(
            videoId = "2",
            title = "Track B",
            artist = "Zeta",
            albumName = "Last",
            thumbnailUrl = null,
            localPath = "/music/z_file.flac",
            localSampleRateHz = 192_000,
            localBitsPerSample = 24,
        )
        val s3 = Song(
            videoId = "3",
            title = "Track C",
            artist = "Mid",
            albumName = null,
            thumbnailUrl = null,
            localPath = "/music/m_file.flac",
            localSampleRateHz = null,
        )
        val all = listOf(s1, s2, s3)
        assertEquals(listOf("2", "3", "1"), all.sortedForLibrary(LocalMusicSort.ARTIST_DESC).map { it.videoId })
        // Blank albums stay last even in descending album order.
        assertEquals(listOf("2", "1", "3"), all.sortedForLibrary(LocalMusicSort.ALBUM_DESC).map { it.videoId })
        assertEquals(listOf("2", "3", "1"), all.sortedForLibrary(LocalMusicSort.FILENAME_DESC).map { it.videoId })
        // Missing sample rates stay last even in ascending sample rate order.
        assertEquals(listOf("1", "2", "3"), all.sortedForLibrary(LocalMusicSort.SAMPLE_RATE_ASC).map { it.videoId })
    }

    @Test
    fun extendedLocalMusicSort_sortsByArtistYearDurationFilenameAndSampleRate() {
        val s1 = Song(
            videoId = "1", title = "Zeta", artist = "Beta", albumName = "B-Alb", thumbnailUrl = null,
            durationText = "2:00", localYear = 2010, localSampleRateHz = 44_100, localPath = "/m/b.flac",
        )
        val s2 = Song(
            videoId = "2", title = "Alpha", artist = "Alpha", albumName = "A-Alb", thumbnailUrl = null,
            durationText = "5:30", localYear = 2024, localSampleRateHz = 192_000, localPath = "/m/a.flac",
        )
        val list = listOf(s1, s2)
        assertEquals(listOf("2", "1"), list.sortedForLibrary(com.argon.luvionxt.data.settings.LocalMusicSort.ARTIST_ASC).map { it.videoId })
        assertEquals(listOf("2", "1"), list.sortedForLibrary(com.argon.luvionxt.data.settings.LocalMusicSort.YEAR_DESC).map { it.videoId })
        assertEquals(listOf("1", "2"), list.sortedForLibrary(com.argon.luvionxt.data.settings.LocalMusicSort.YEAR_ASC).map { it.videoId })
        assertEquals(listOf("2", "1"), list.sortedForLibrary(com.argon.luvionxt.data.settings.LocalMusicSort.DURATION_DESC).map { it.videoId })
        assertEquals(listOf("1", "2"), list.sortedForLibrary(com.argon.luvionxt.data.settings.LocalMusicSort.DURATION_ASC).map { it.videoId })
        assertEquals(listOf("2", "1"), list.sortedForLibrary(com.argon.luvionxt.data.settings.LocalMusicSort.FILENAME_ASC).map { it.videoId })
        assertEquals(listOf("2", "1"), list.sortedForLibrary(com.argon.luvionxt.data.settings.LocalMusicSort.SAMPLE_RATE_DESC).map { it.videoId })
    }

    @Test
    fun latestUniqueCovers_picksLatestFourAndDedupesSameAlbumWithDifferentUris() {
        val tracks = listOf(
            Song(videoId = "1", title = "Oldest", artist = "A", thumbnailUrl = "art://old", albumName = "Alb0"),
            Song(videoId = "2", title = "T1", artist = "A", thumbnailUrl = "art://a1", albumName = "Alb1"),
            Song(videoId = "3", title = "T2", artist = "A", thumbnailUrl = "art://a2", albumName = "Alb2"),
            Song(videoId = "4", title = "T3a", artist = "A", thumbnailUrl = "localart://track4", albumName = "Alb3"),
            Song(videoId = "5", title = "T3b", artist = "A", thumbnailUrl = "localart://track5", albumName = "alb3"),
            Song(videoId = "6", title = "NoArt", artist = "A", thumbnailUrl = null, albumName = "AlbNoArt"),
            Song(videoId = "7", title = "Newest", artist = "A", thumbnailUrl = null, localAlbumArtwork = "localcover://a4", albumName = "Alb4"),
        )
        // Reverse order (newest last in regular playlist): Alb4, Alb3 (deduping track4 vs track5), Alb2, Alb1.
        assertEquals(
            listOf("localcover://a4", "localart://track5", "art://a2", "art://a1"),
            LocalGroups.latestUniqueCovers(tracks, newestFirst = false, limit = 4),
        )
        // Forward order (newest first in Liked Songs): Alb0, Alb1, Alb2, Alb3.
        assertEquals(
            listOf("art://old", "art://a1", "art://a2", "localart://track4"),
            LocalGroups.latestUniqueCovers(tracks, newestFirst = true, limit = 4),
        )
    }

    @Test
    fun foldersOf_resolvesEmbeddedLocalAlbumArtworkWhenThumbnailMissing() {
        val tracks = listOf(
            Song(
                videoId = "1", title = "NoArt", artist = "A", thumbnailUrl = null,
                localUri = "content://1", localPath = "/storage/emulated/0/Music/Rock/a.flac",
            ),
            Song(
                videoId = "2", title = "HasArt", artist = "A", thumbnailUrl = null,
                localAlbumArtwork = "localcover://rock", localUri = "content://2",
                localPath = "/storage/emulated/0/Music/Rock/b.flac",
            ),
        )
        val folders = LocalGroups.foldersOf("local:all", tracks)
        assertEquals("localcover://rock", folders.single().thumbnailUrl)
    }

    @Test
    fun latestUniqueCovers_byDateAdded_matchesSinglePassTopFourOrder() {
        val tracks = listOf(
            Song(videoId = "1", title = "A", artist = "X", thumbnailUrl = "art://1", albumName = "Alb1", localDateAddedSeconds = 100L),
            Song(videoId = "2", title = "B", artist = "X", thumbnailUrl = "art://2", albumName = "Alb2", localDateAddedSeconds = 500L),
            Song(videoId = "3", title = "C", artist = "X", thumbnailUrl = "art://3", albumName = "Alb3", localDateAddedSeconds = 300L),
            Song(videoId = "4", title = "D", artist = "X", thumbnailUrl = "art://4a", albumName = "Alb4", localDateAddedSeconds = 400L),
            Song(videoId = "5", title = "E", artist = "X", thumbnailUrl = "art://4b", albumName = "alb4", localDateAddedSeconds = 600L),
            Song(videoId = "6", title = "F", artist = "X", thumbnailUrl = "art://5", albumName = "Alb5", localDateAddedSeconds = 500L),
            Song(videoId = "7", title = "G", artist = "X", thumbnailUrl = "art://6", albumName = "Alb6", localDateAddedSeconds = 200L),
        )
        // Expected newest-first unique albums: Alb4 (600, art://4b), Alb2 (500, idx 1), Alb5 (500, idx 5), Alb3 (300).
        assertEquals(
            listOf("art://4b", "art://2", "art://5", "art://3"),
            LocalGroups.latestUniqueCovers(tracks, byDateAdded = true, limit = 4),
        )
    }

    @Test
    fun sortedLocalGroups_supportsTrackCountDescendingAndAscending() {
        val tracks = listOf(
            song("1", "T1", artist = "Small", album = "One"),
            song("2", "T2", artist = "Big", album = "Three"),
            song("3", "T3", artist = "Big", album = "Three"),
            song("4", "T4", artist = "Big", album = "Three"),
            song("5", "T5", artist = "Mid", album = "Two"),
            song("6", "T6", artist = "Mid", album = "Two"),
        )
        val groups = LocalGroups.albumsOf("local:all", tracks, emptyList())
        val alphabet = com.argon.luvionxt.data.LocalAlphabet(java.util.Locale.US, ignoreThe = false)
        assertEquals(
            listOf("Three", "Two", "One"),
            groups.sortedLocalGroups(LocalMusicSort.TRACK_COUNT_DESC, alphabet).map { it.title },
        )
        assertEquals(
            listOf("One", "Two", "Three"),
            groups.sortedLocalGroups(LocalMusicSort.TRACK_COUNT_ASC, alphabet).map { it.title },
        )
    }

    @Test
    fun isAlbumAndIsArtistIdentifyImmersiveLocalGroupBrowseIds() {
        val tracks = listOf(
            song("1", "Track 1", artist = "Artist A", album = "Album X"),
        )
        val albumId = LocalGroups.albumsOf("local:all", tracks, emptyList()).single().browseId
        val artistId = LocalGroups.artistsOf("local:all", tracks).single().browseId
        val albumArtistId = LocalGroups.artistsOf("local:all", tracks, albumArtists = true).single().browseId

        assertTrue(LocalGroups.isAlbum(albumId))
        assertFalse(LocalGroups.isArtist(albumId))
        assertTrue(LocalGroups.isArtist(artistId))
        assertTrue(LocalGroups.isArtist(albumArtistId))
        assertFalse(LocalGroups.isAlbumArtist(artistId))
        assertTrue(LocalGroups.isAlbumArtist(albumArtistId))
        assertFalse(LocalGroups.isAlbumArtist(albumId))
        assertFalse(LocalGroups.isAlbum(artistId))
        assertFalse(LocalGroups.isAlbum(albumArtistId))
        assertFalse(LocalGroups.isAlbum("local:all"))
        assertFalse(LocalGroups.isAlbum("local:all:albums"))
    }

    @Test
    fun localArtistAppleCatalogueDeduplicatesAlbumsAndSongs() {
        val tracks = listOf(
            song("1", "Song One", artist = "Artist", album = "Album One"),
            song("2", "song one", artist = "Artist", album = "album one"),
            song("3", "Song Two", artist = "Artist", album = null),
        )
        val albums = LocalGroups.albumsOf("local:all", tracks, emptyList())
        val catalogue = com.argon.luvionxt.ui.screens.localArtistAppleCatalogue(tracks, albums)
        assertEquals(listOf("Album One", "Song One", "Song Two"), catalogue)
    }

    @Test
    fun sortedForLibrary_ordersByGenreAndDateModifiedWithMissingLast() {
        val tracks = listOf(
            Song(videoId = "1", title = "Track C", artist = "A", thumbnailUrl = null, localGenre = "Rock", localDateModifiedSeconds = 200L),
            Song(videoId = "2", title = "Track A", artist = "A", thumbnailUrl = null, localGenre = "", localDateModifiedSeconds = null),
            Song(videoId = "3", title = "Track B", artist = "A", thumbnailUrl = null, localGenre = "Ambient", localDateModifiedSeconds = 500L),
        )
        assertEquals(listOf("3", "1", "2"), tracks.sortedForLibrary(LocalMusicSort.GENRE_ASC).map { it.videoId })
        assertEquals(listOf("1", "3", "2"), tracks.sortedForLibrary(LocalMusicSort.GENRE_DESC).map { it.videoId })
        assertEquals(listOf("3", "1", "2"), tracks.sortedForLibrary(LocalMusicSort.DATE_MODIFIED).map { it.videoId })
        assertEquals(listOf("1", "3", "2"), tracks.sortedForLibrary(LocalMusicSort.DATE_MODIFIED_OLDEST).map { it.videoId })
    }

    @Test
    fun primaryArtistForArtworkLookup_stripsFeaturedAndGenericCredits() {
        assertEquals(
            "Tyler, The Creator",
            com.argon.luvionxt.ui.screens.primaryArtistForArtworkLookup("Tyler, The Creator feat. Rex Orange County"),
        )
        assertEquals(
            "Daft Punk",
            com.argon.luvionxt.ui.screens.primaryArtistForArtworkLookup("Daft Punk; Pharrell Williams"),
        )
        assertEquals(
            "Kendrick Lamar",
            com.argon.luvionxt.ui.screens.primaryArtistForArtworkLookup("Kendrick Lamar / SZA"),
        )
        assertEquals("AC/DC", com.argon.luvionxt.ui.screens.primaryArtistForArtworkLookup("AC/DC"))
        assertEquals("Lil Nas X", com.argon.luvionxt.ui.screens.primaryArtistForArtworkLookup("Lil Nas X"))
        assertEquals("", com.argon.luvionxt.ui.screens.primaryArtistForArtworkLookup("Various Artists"))
        assertEquals("", com.argon.luvionxt.ui.screens.primaryArtistForArtworkLookup("Unknown Artist"))
    }

    @Test
    fun localArtistAppleCatalogue_includesTrackNumberStrippedTitles() {
        val tracks = listOf(
            song("1", "01 - IGOR'S THEME", artist = "Tyler, The Creator", album = "IGOR"),
            song("2", "02. EARFQUAKE", artist = "Tyler, The Creator", album = "IGOR"),
            song("3", "99.9%", artist = "KAYTRANADA", album = "99.9%"),
        )
        val catalogue = com.argon.luvionxt.ui.screens.localArtistAppleCatalogue(tracks, emptyList())
        assertTrue("IGOR'S THEME" in catalogue)
        assertTrue("EARFQUAKE" in catalogue)
        assertTrue("99.9%" in catalogue)
        assertTrue("9%" !in catalogue)
    }

    @Test
    fun isLocalOnlyQueueMediaId_matchesOnlyDeviceFileIds() {
        assertTrue(com.argon.luvionxt.playback.queue.isLocalOnlyQueueMediaId("content://media/external/audio/media/42"))
        assertTrue(com.argon.luvionxt.playback.queue.isLocalOnlyQueueMediaId("file:///sdcard/Music/song.flac"))
        assertTrue(!com.argon.luvionxt.playback.queue.isLocalOnlyQueueMediaId("dQw4w9WgXcQ"))
        assertTrue(!com.argon.luvionxt.playback.queue.isLocalOnlyQueueMediaId(""))
    }

    @Test
    fun canvasRepository_cleansLocalTrackNumbersAndFeaturedArtists() {
        assertEquals(
            "IGOR'S THEME",
            com.argon.luvionxt.data.canvas.CanvasRepository.cleanTitleForLookup("01 - IGOR'S THEME"),
        )
        assertEquals(
            "99.9%",
            com.argon.luvionxt.data.canvas.CanvasRepository.cleanTitleForLookup("99.9%"),
        )
        assertEquals(
            "Tyler, The Creator",
            com.argon.luvionxt.data.canvas.CanvasRepository.cleanArtistForLookup("Tyler, The Creator feat. Rex Orange County"),
        )
        assertEquals(
            "Daft Punk",
            com.argon.luvionxt.data.canvas.CanvasRepository.cleanArtistForLookup("Daft Punk; Pharrell Williams"),
        )
        assertEquals(
            "AC/DC",
            com.argon.luvionxt.data.canvas.CanvasRepository.cleanArtistForLookup("AC/DC"),
        )
    }

    @Test
    fun variousArtists_untaggedMultiDiscCompilationGroupsIntoSingleAlbum() {
        val tracks = listOf(
            Song(
                videoId = "ost1",
                title = "Opening",
                artist = "Artist One",
                thumbnailUrl = null,
                albumName = "Movie OST",
                trackNumber = 1,
                localPath = "/storage/emulated/0/Music/Movie OST/CD1/01.flac",
            ),
            Song(
                videoId = "ost2",
                title = "Chase",
                artist = "Artist Two",
                thumbnailUrl = null,
                albumName = "Movie OST",
                trackNumber = 2,
                localPath = "/storage/emulated/0/Music/Movie OST/CD1/02.flac",
            ),
            Song(
                videoId = "ost3",
                title = "Finale",
                artist = "Artist Three",
                thumbnailUrl = null,
                albumName = "Movie OST",
                trackNumber = 3,
                localPath = "/storage/emulated/0/Music/Movie OST/CD2/01.flac",
            ),
        )

        val albums = LocalGroups.albumsOf("local:all", tracks, emptyList())
        assertEquals(1, albums.size)
        assertEquals("Movie OST", albums.single().title)
        assertEquals(LocalGroups.VARIOUS_ARTISTS, albums.single().subtitle)
        assertEquals(
            listOf("ost1", "ost2", "ost3"),
            LocalGroups.songsOf(albums.single().browseId, tracks, useCachedGroup = false).map { it.videoId },
        )

        // Album Artists routes auto-detected compilation tracks under Various Artists;
        // Artists keeps every individual performing artist browsable.
        val albumArtists = LocalGroups.artistsOf("local:all", tracks, albumArtists = true)
        assertEquals(listOf(LocalGroups.VARIOUS_ARTISTS), albumArtists.map { it.title })
        assertEquals(
            setOf("ost1", "ost2", "ost3"),
            LocalGroups.songsOf(albumArtists.single().browseId, tracks, useCachedGroup = false).map { it.videoId }.toSet(),
        )

        val performers = LocalGroups.artistsOf("local:all", tracks, albumArtists = false)
        assertEquals(listOf("Artist One", "Artist Three", "Artist Two"), performers.map { it.title })
    }

    @Test
    fun variousArtists_mergesAliasesAndBlankTagsIntoOneAlbumAndAlbumArtist() {
        val tracks = listOf(
            Song(
                videoId = "va1",
                title = "Track 1",
                artist = "Singer A",
                thumbnailUrl = null,
                albumName = "Summer Hits",
                localAlbumArtist = "Various Artists",
                trackNumber = 1,
                localPath = "/storage/emulated/0/Music/Summer Hits/01.mp3",
            ),
            Song(
                videoId = "va2",
                title = "Track 2",
                artist = "Singer B",
                thumbnailUrl = null,
                albumName = "Summer Hits",
                localAlbumArtist = "various artists",
                trackNumber = 2,
                localPath = "/storage/emulated/0/Music/Summer Hits/02.mp3",
            ),
            Song(
                videoId = "va3",
                title = "Track 3",
                artist = "Singer C",
                thumbnailUrl = null,
                albumName = "Summer Hits",
                localAlbumArtist = "VA",
                trackNumber = 3,
                localPath = "/storage/emulated/0/Music/Summer Hits/03.mp3",
            ),
            Song(
                videoId = "va4",
                title = "Track 4",
                artist = "Singer D",
                thumbnailUrl = null,
                albumName = "Summer Hits",
                localAlbumArtist = "V.A.",
                trackNumber = 4,
                localPath = "/storage/emulated/0/Music/Summer Hits/04.mp3",
            ),
            Song(
                videoId = "va5",
                title = "Track 5",
                artist = "Singer E",
                thumbnailUrl = null,
                albumName = "Summer Hits",
                localAlbumArtist = null,
                trackNumber = 5,
                localPath = "/storage/emulated/0/Music/Summer Hits/05.mp3",
            ),
        )

        val albums = LocalGroups.albumsOf("local:all", tracks, emptyList())
        assertEquals(1, albums.size)
        assertEquals(LocalGroups.VARIOUS_ARTISTS, albums.single().subtitle)
        assertEquals(5, LocalGroups.songsOf(albums.single().browseId, tracks, useCachedGroup = false).size)

        val albumArtists = LocalGroups.artistsOf("local:all", tracks, albumArtists = true)
        assertEquals(listOf(LocalGroups.VARIOUS_ARTISTS), albumArtists.map { it.title })
        assertEquals(5, LocalGroups.songsOf(albumArtists.single().browseId, tracks, useCachedGroup = false).size)
    }

    @Test
    fun variousArtists_keepsSeparateSameTitledAlbumsDistinctAndPartiallyTaggedSoloTogether() {
        val separateFolders = listOf(
            Song(
                videoId = "q1",
                title = "Bohemian Rhapsody",
                artist = "Queen",
                thumbnailUrl = null,
                albumName = "Greatest Hits",
                localPath = "/storage/emulated/0/Music/Queen/Greatest Hits/01.flac",
            ),
            Song(
                videoId = "bj1",
                title = "Livin' on a Prayer",
                artist = "Bon Jovi",
                thumbnailUrl = null,
                albumName = "Greatest Hits",
                localPath = "/storage/emulated/0/Music/Bon Jovi/Greatest Hits/01.flac",
            ),
        )
        val folderAlbums = LocalGroups.albumsOf("local:all", separateFolders, emptyList())
        assertEquals(2, folderAlbums.size)
        assertEquals(setOf("Queen", "Bon Jovi"), folderAlbums.map { it.subtitle }.toSet())

        val flatFolderDistinctTags = listOf(
            Song(
                videoId = "fq1",
                title = "Killer Queen",
                artist = "Queen",
                thumbnailUrl = null,
                albumName = "Greatest Hits",
                localAlbumArtist = "Queen",
                localPath = "/storage/emulated/0/Music/Flat/01.flac",
            ),
            Song(
                videoId = "fbj1",
                title = "Always",
                artist = "Bon Jovi",
                thumbnailUrl = null,
                albumName = "Greatest Hits",
                localAlbumArtist = "Bon Jovi",
                localPath = "/storage/emulated/0/Music/Flat/02.flac",
            ),
        )
        val flatAlbums = LocalGroups.albumsOf("local:all", flatFolderDistinctTags, emptyList())
        assertEquals(2, flatAlbums.size)
        assertEquals(setOf("Queen", "Bon Jovi"), flatAlbums.map { it.subtitle }.toSet())

        val partiallyTaggedSolo = listOf(
            Song(
                videoId = "ig1",
                title = "IGOR'S THEME",
                artist = "Tyler, The Creator",
                thumbnailUrl = null,
                albumName = "IGOR",
                localAlbumArtist = "Tyler, The Creator",
                localPath = "/storage/emulated/0/Music/IGOR/01.flac",
            ),
            Song(
                videoId = "ig2",
                title = "EARFQUAKE",
                artist = "Tyler, The Creator feat. Playboi Carti",
                thumbnailUrl = null,
                albumName = "IGOR",
                localAlbumArtist = null,
                localPath = "/storage/emulated/0/Music/IGOR/02.flac",
            ),
        )
        val soloAlbums = LocalGroups.albumsOf("local:all", partiallyTaggedSolo, emptyList())
        assertEquals(1, soloAlbums.size)
        assertEquals("Tyler, The Creator", soloAlbums.single().subtitle)
        val soloAlbumArtists = LocalGroups.artistsOf("local:all", partiallyTaggedSolo, albumArtists = true)
        assertEquals(listOf("Tyler, The Creator"), soloAlbumArtists.map { it.title })

        // Untagged solo album with featured guests keeps the primary artist instead of becoming Various Artists.
        val untaggedWithFeatures = listOf(
            Song(
                videoId = "uf1",
                title = "IGOR'S THEME",
                artist = "Tyler, The Creator",
                thumbnailUrl = null,
                albumName = "IGOR",
                localPath = "/storage/emulated/0/Music/IGOR/01.flac",
            ),
            Song(
                videoId = "uf2",
                title = "EARFQUAKE",
                artist = "Tyler, The Creator feat. Playboi Carti",
                thumbnailUrl = null,
                albumName = "IGOR",
                localPath = "/storage/emulated/0/Music/IGOR/02.flac",
            ),
        )
        val featAlbums = LocalGroups.albumsOf("local:all", untaggedWithFeatures, emptyList())
        assertEquals(1, featAlbums.size)
        assertEquals("Tyler, The Creator", featAlbums.single().subtitle)
        val featAlbumArtists = LocalGroups.artistsOf("local:all", untaggedWithFeatures, albumArtists = true)
        assertEquals(listOf("Tyler, The Creator"), featAlbumArtists.map { it.title })
    }

    @Test
    fun hubAlbumCountsOf_matchesAlbumsAndAlbumArtistsTabs() {
        val library = listOf(
            // Untagged compilation (1 album, routes to Various Artists)
            Song(videoId = "c1", title = "C1", artist = "Singer A", thumbnailUrl = null, albumName = "OST", localPath = "/Music/OST/01.flac"),
            Song(videoId = "c2", title = "C2", artist = "Singer B", thumbnailUrl = null, albumName = "OST", localPath = "/Music/OST/02.flac"),
            // VA alias compilation (1 album, merges into same Various Artists entry)
            Song(videoId = "v1", title = "V1", artist = "Singer C", thumbnailUrl = null, albumName = "Club Mix", localAlbumArtist = "VA", localPath = "/Music/Club/01.mp3"),
            Song(videoId = "v2", title = "V2", artist = "Singer D", thumbnailUrl = null, albumName = "Club Mix", localAlbumArtist = "various artists", localPath = "/Music/Club/02.mp3"),
            // Two separate "Greatest Hits" albums in different folders (2 albums, 2 album artists)
            Song(videoId = "q1", title = "Q1", artist = "Queen", thumbnailUrl = null, albumName = "Greatest Hits", localPath = "/Music/Queen/GH/01.flac"),
            Song(videoId = "b1", title = "B1", artist = "Bon Jovi", thumbnailUrl = null, albumName = "Greatest Hits", localPath = "/Music/BonJovi/GH/01.flac"),
        )
        val expectedAlbums = LocalGroups.albumsOf("local:all", library, emptyList()).size
        val expectedAlbumArtists = LocalGroups.artistsOf("local:all", library, albumArtists = true).size
        val (hubAlbums, hubAlbumArtists) = LocalGroups.hubAlbumCountsOf(library)
        assertEquals(4, expectedAlbums)
        assertEquals(3, expectedAlbumArtists)
        assertEquals(expectedAlbums, hubAlbums)
        assertEquals(expectedAlbumArtists, hubAlbumArtists)
        assertEquals(expectedAlbums, LocalGroups.albumCountOf(library))
        assertEquals(expectedAlbumArtists, LocalGroups.albumArtistCountOf(library))
    }
}
