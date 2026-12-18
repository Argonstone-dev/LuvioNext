package com.argon.luvionxt.data.smb

import com.argon.luvionxt.data.model.Song
import java.util.Locale

/**
 * SMB file-share music library configuration and mapping — the same shape as
 * [WebDavConfig][com.argon.luvionxt.data.webdav.WebDavConfig], for a
 * protocol that has no URLs of its own.
 *
 * Tracks are addressed as `smb://host/share/path/to/file`. Credentials never
 * ride in the URI (it is logged, cached and keyed on); readers authenticate
 * from [SmbAuth] at open time instead.
 */
object SmbConfig {

    const val BROWSE_ID = "local:smb"
    const val SCHEME = "smb"
    const val DEFAULT_PORT = 445

    val audioExtensions = setOf(
        "mp3", "m4a", "flac", "ogg", "oga", "opus", "aac", "wav", "wma",
        "aif", "aiff", "webm", "dsf", "dff", "wv", "ape", "alac",
    )

    val imageExtensions = setOf("jpg", "jpeg", "png", "webp")

    fun normalizeHost(raw: String): String = splitHostPort(raw).first

    /**
     * `host`, `host:port` or `smb://host:port/…` — the port defaults to 445.
     * Bracketed IPv6 (`[::1]:445`) keeps its colons.
     */
    fun splitHostPort(raw: String): Pair<String, Int> {
        val authority = raw.trim().removePrefix("smb://").removePrefix("\\\\")
            .substringBefore('/').substringBefore('\\')
        if (authority.startsWith("[")) {
            val host = authority.substringAfter('[').substringBefore(']').lowercase(Locale.ROOT)
            val port = authority.substringAfter("]:", "").toIntOrNull()
            return host to validPort(port)
        }
        val port = authority.substringAfterLast(':', "").takeIf { ':' in authority }?.toIntOrNull()
        val host = authority.substringBeforeLast(':').lowercase(Locale.ROOT).trim()
        return host to validPort(port)
    }

    private fun validPort(port: Int?): Int =
        if (port != null && port in 1..65535) port else DEFAULT_PORT

    fun isConfigured(host: String, share: String): Boolean =
        normalizeHost(host).isNotBlank() && share.trim().isNotBlank()

    fun isAudioFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in audioExtensions
    }

    fun isImageFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in imageExtensions
    }

    /**
     * Stable track id. Prefixed so it never collides with a YouTube id, a
     * MediaStore URI, a module key or a WebDAV id.
     */
    fun idFor(host: String, share: String, path: String): String =
        "smb:${normalizeHost(host)}/${share.trim().trim('/')}/${path.trim('/')}".trimEnd('/')

    fun isSmbId(videoId: String): Boolean = videoId.startsWith("smb:")

    fun isSmbUrl(url: String): Boolean = url.startsWith("smb://")

    /**
     * `smb://host/share/a/b.mp3` back to the share-relative path `a/b.mp3`.
     * Pure string work so it stays unit-testable off the framework stub. The
     * share segment must name [share]: a URL baked under a previous share
     * fails loudly rather than opening a same-named stranger.
     */
    fun relativePath(streamUrl: String, share: String): String? {
        // [host, share, ...path]. These URIs never carry userinfo — see the
        // note on SmbAuth — so there is nothing to strip.
        val segments = streamUrl.removePrefix("smb://").split('/').filter { it.isNotBlank() }
        if (segments.size < 3) return null
        if (!segments[1].equals(share.trim().trim('/'), ignoreCase = true)) return null
        val path = segments.drop(2).joinToString("/").substringBefore('?').substringBefore('#')
        return path.takeIf { it.isNotBlank() }
    }

    data class PathMetadata(
        val title: String,
        val artist: String?,
        val albumArtist: String?,
        val albumName: String?,
        val trackNumber: Int?,
        val discNumber: Int?,
    )

    private val DISC_FOLDER_REGEX = Regex("^(?:disc|cd|disk)\\s*0*(\\d{1,2})$", RegexOption.IGNORE_CASE)
    private val DISC_TRACK_PREFIX_REGEX = Regex("^(\\d{1,2})-(\\d{2})\\s*[-._\\s]+(.+)$")
    // Require either an explicit separator (`.`, `-`, `_`) or a zero-padded 2-digit prefix (`01 Title`)
    // so song titles starting with a number (`21 Guns`, `7 Rings`) are never stripped as track numbers.
    private val TRACK_PREFIX_REGEX = Regex("^(?:(\\d{1,2})\\s*[.\\-_]\\s*|0(\\d)\\s+)(.+)$")

    /**
     * Infers fallback metadata from a share-relative [path] (e.g.
     * `Artist/Album/01 - Track.flac` or `Artist/Album/Disc 1/02 Track.flac`)
     * when embedded audio tags are missing. Strips leading track numbers so
     * `"01 - Song.flac"` yields `trackNumber = 1, title = "Song"` instead of
     * misidentifying `"01"` as the artist.
     */
    fun inferPathMetadata(path: String, basePath: String = ""): PathMetadata {
        val normalizedPath = path.replace('\\', '/').trim('/')
        val normalizedBase = basePath.replace('\\', '/').trim('/')
        val relative = if (
            normalizedBase.isNotEmpty() &&
            normalizedPath.startsWith("$normalizedBase/", ignoreCase = true)
        ) {
            normalizedPath.substring(normalizedBase.length + 1)
        } else {
            normalizedPath
        }
        val segments = relative.split('/').filter { it.isNotBlank() }
        val fileName = segments.lastOrNull().orEmpty()
        val stem = fileName.substringBeforeLast('.', fileName).trim()

        var discFromFile: Int? = null
        var trackNumber: Int? = null
        var remainder = stem
        val discTrackMatch = DISC_TRACK_PREFIX_REGEX.matchEntire(stem)
        if (discTrackMatch != null) {
            discFromFile = discTrackMatch.groupValues[1].toIntOrNull()?.takeIf { it > 0 }
            trackNumber = discTrackMatch.groupValues[2].toIntOrNull()?.takeIf { it > 0 }
            remainder = discTrackMatch.groupValues[3].trim()
        } else {
            val trackMatch = TRACK_PREFIX_REGEX.matchEntire(stem)
            if (trackMatch != null) {
                val rawNum = trackMatch.groupValues[1].ifEmpty { trackMatch.groupValues[2] }
                trackNumber = rawNum.toIntOrNull()?.takeIf { it > 0 }
                remainder = trackMatch.groupValues[3].trim()
            }
        }

        val dashIndex = remainder.indexOf(" - ")
        val fileArtist: String?
        val title: String
        if (dashIndex > 0) {
            val left = remainder.substring(0, dashIndex).trim()
            val right = remainder.substring(dashIndex + 3).trim()
            if (left.isNotEmpty() && right.isNotEmpty() && left.toIntOrNull() == null) {
                fileArtist = left
                title = right
            } else {
                fileArtist = null
                title = remainder.ifBlank { stem }
            }
        } else {
            fileArtist = null
            title = remainder.ifBlank { stem }
        }

        val dirs = if (segments.size > 1) segments.dropLast(1) else emptyList()
        var discFromFolder: Int? = null
        var albumName: String? = null
        var folderArtist: String? = null
        if (dirs.isNotEmpty()) {
            val lastDir = dirs.last()
            val discMatch = DISC_FOLDER_REGEX.matchEntire(lastDir)
            if (discMatch != null) {
                discFromFolder = discMatch.groupValues[1].toIntOrNull()?.takeIf { it > 0 }
                albumName = dirs.getOrNull(dirs.size - 2)?.trim()?.takeIf { it.isNotBlank() }
                folderArtist = dirs.getOrNull(dirs.size - 3)?.trim()?.takeIf { it.isNotBlank() }
            } else {
                albumName = lastDir.trim().takeIf { it.isNotBlank() }
                folderArtist = dirs.getOrNull(dirs.size - 2)?.trim()?.takeIf { it.isNotBlank() }
            }
        }

        val artist = fileArtist ?: folderArtist
        val albumArtist = folderArtist ?: fileArtist
        return PathMetadata(
            title = title,
            artist = artist,
            albumArtist = albumArtist,
            albumName = albumName,
            trackNumber = trackNumber,
            discNumber = discFromFile ?: discFromFolder,
        )
    }

    fun songFor(host: String, share: String, path: String, albumName: String? = null): Song {
        val fileName = path.substringAfterLast('/').substringAfterLast('\\')
        val streamUrl = "smb://${normalizeHost(host)}/${share.trim().trim('/')}/${path.trim('/')}"
        return com.argon.luvionxt.data.remote.RemoteSong.build(
            videoId = idFor(host, share, path),
            streamUrl = streamUrl,
            fileName = fileName,
            albumName = albumName,
            source = "SMB",
            browseId = BROWSE_ID,
        )
    }
}

/**
 * Live connection parameters for [SmbConnection] and company.
 *
 * Held outside SharedPreferences so the network layer never touches storage:
 * [AppSettings][com.argon.luvionxt.data.settings.AppSettings] publishes here
 * on init and on every edit, which also drops the pooled connection — a
 * server or credential change must never keep reading on the old session.
 */
object SmbAuth {
    @Volatile var host: String = ""
    @Volatile var port: Int = SmbConfig.DEFAULT_PORT
    @Volatile var share: String = ""
    @Volatile var basePath: String = ""
    @Volatile var username: String = ""
    @Volatile var password: String = ""

    fun update(host: String, share: String, basePath: String, username: String, password: String) {
        val (parsedHost, parsedPort) = SmbConfig.splitHostPort(host)
        this.host = parsedHost
        this.port = parsedPort
        this.share = share.trim().trim('/')
        this.basePath = basePath.trim().trim('/').replace('\\', '/')
        this.username = username.trim()
        this.password = password
        SmbConnection.invalidate()
    }

    fun isConfigured(): Boolean = SmbConfig.isConfigured(host, share)
}
