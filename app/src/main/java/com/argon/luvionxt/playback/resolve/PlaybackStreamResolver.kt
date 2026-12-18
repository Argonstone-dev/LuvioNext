package com.argon.luvionxt.playback.resolve

import android.net.Uri
import androidx.media3.datasource.ResolvingDataSource
import com.argon.luvionxt.data.NerdStats
import com.argon.luvionxt.data.TrackLog
import com.argon.luvionxt.data.innertube.StreamResolver
import com.argon.luvionxt.data.model.Song
import com.argon.luvionxt.data.sources.SourceRegistry
import com.argon.luvionxt.data.sources.SourceResolver
import com.argon.luvionxt.data.sources.SourceStream
import com.argon.luvionxt.data.sources.StreamFormat
import com.argon.luvionxt.data.sources.TrackMatcher
import com.argon.luvionxt.playback.AudioCache
import com.argon.luvionxt.playback.DIRECT_YOUTUBE_PARAMETER
import com.argon.luvionxt.playback.DirectSourceGate
import com.argon.luvionxt.playback.QualityUpgrade
import com.argon.luvionxt.playback.StreamChoice
import com.argon.luvionxt.playback.StreamContainer
import com.argon.luvionxt.playback.mediaIdIn
import com.argon.luvionxt.playback.smart.AutomixAnalysisSource
import com.argon.luvionxt.playback.toMediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Turns a queue item's `bitchord://` address into the stream to read, at the
 * moment it is opened: stream addresses expire, so none is kept in the queue.
 * Runs on the loader thread, where blocking is safe.
 */
internal class PlaybackStreamResolver(
    /** Where lookups that outlive one request run. */
    private val scope: CoroutineScope,
) {
    val resolver = ResolvingDataSource.Resolver { dataSpec ->
        // Which track everything below is for, said once, because none of
        // it would otherwise know: this runs on ExoPlayer's loader thread
        // with a DataSpec and nothing else, and the work it starts — the
        // source ladder, the module sandbox, a client walk — logs from
        // places several layers deep that have no idea whose bytes they
        // are fetching. Read-ahead means the track being resolved here is
        // usually *not* the one playing, which is exactly why the lines
        // have to say. See [TrackLog.about].
        val about = TrackLog.about(mediaIdIn(dataSpec.uri))
        // A source-backed track is resolved by whichever source can serve
        // it, which is not necessarily the one it was queued from — see
        // [SourceResolver.resolve]. Handled ahead of the YouTube path
        // because these carry no `v` parameter and would otherwise fall
        // straight through unresolved.
        if (dataSpec.uri.authority == "source") {
            // Direct Source Stream: an addon row is held until it is about
            // to play, the same as a YouTube one — see [DirectSourceGate].
            mediaIdIn(dataSpec.uri)?.let { id -> runBlocking(about) { DirectSourceGate.awaitOpen(id) } }
            val directYouTube =
                dataSpec.uri.getQueryParameter(DIRECT_YOUTUBE_PARAMETER) == "1"
            val stream = runBlocking(about) {
                withTimeout(RESOLVE_TIMEOUT_MS) {
                    if (directYouTube) {
                        SourceResolver.youtubeFallback(SourceResolver.targetIn(dataSpec.uri))
                    } else {
                        SourceResolver.resolve(dataSpec.uri)
                    }
                }
            } ?: throw java.io.IOException(
                if (directYouTube) {
                    "No YouTube audio fallback matched ${dataSpec.uri.getQueryParameter("n")}"
                } else {
                    "No enabled source could serve ${dataSpec.uri.getQueryParameter("n")}"
                },
            )
            val configId = dataSpec.uri.getQueryParameter("s")
            val sourceName = if (directYouTube) {
                "YouTube"
            } else {
                stream.sourceConfigId?.let { SourceRegistry.config(it)?.displayName }
                    ?: configId?.let { SourceRegistry.config(it)?.displayName }
                    ?: "Source"
            }
            val trackParam = dataSpec.uri.getQueryParameter("t")
            val fullMediaId = mediaIdIn(dataSpec.uri)
            NerdStats.onSourceStream(fullMediaId ?: trackParam, stream.format, sourceName)
            if (fullMediaId != null) {
                NerdStats.recordSource(fullMediaId, sourceName)
            }
            NerdStats.recordSource(trackParam, sourceName)
            return@Resolver dataSpec.buildUpon()
                .setUri(Uri.parse(stream.url))
                .setHttpRequestHeaders(
                    if (directYouTube) StreamResolver.mediaHeadersFor(stream.url)
                    else stream.headers,
                )
                .build()
        }
        val videoId = dataSpec.uri.getQueryParameter("v")
            ?: return@Resolver dataSpec
        // Direct Source Stream holds every playback open of a track that
        // is neither playing nor next inside the window: read-ahead and
        // ExoPlayer's own early preparation of the next item alike. Not
        // Automix's Opus reads, which measure the next track ahead of time
        // on purpose and never touch an addon.
        val analysisRead = AutomixAnalysisSource.requestsYouTubeOpus(
            dataSpec.uri.getQueryParameter(AutomixAnalysisSource.OPUS_QUERY_PARAMETER),
        )
        if (!analysisRead) runBlocking(about) { DirectSourceGate.awaitOpen(videoId) }
        // An explicit rollback is not a preference for a different
        // candidate: it means this exact YouTube rendition, immediately.
        // Answer it before StreamChoice, the module race and a pending
        // upgrade can put another source back under the listener.
        if (dataSpec.uri.getQueryParameter(DIRECT_YOUTUBE_PARAMETER) == "1") {
            QualityUpgrade.forget(videoId)
            StreamChoice.forget(videoId)
            NerdStats.clearDeclared(videoId)
            NerdStats.recordSource(videoId, "YouTube")
            val streamUrl = try {
                runBlocking(about) {
                    withTimeout(RESOLVE_TIMEOUT_MS) { StreamResolver.resolve(videoId) }
                }
            } catch (e: TimeoutCancellationException) {
                throw java.io.IOException("Direct YouTube resolution timed out for $videoId", e)
            }
            val headers = StreamResolver.mediaHeadersFor(streamUrl)
            TrackLog.d("BitChord", "serving original YouTube version for $videoId", about = videoId)
            return@Resolver dataSpec.buildUpon()
                .setUri(Uri.parse(streamUrl))
                .setHttpRequestHeaders(headers)
                .build()
        }
        // Automix owns a base-cache Opus rendition. It must bypass the
        // playback race winner (JioSaavn, a module, or a lossless upgrade)
        // and resolve directly to YouTube for this analysis-only request.
        if (analysisRead) {
            NerdStats.recordSource(videoId, "YouTube")
            val streamUrl = try {
                runBlocking(about) {
                    withTimeout(RESOLVE_TIMEOUT_MS) { StreamResolver.resolve(videoId) }
                }
            } catch (e: TimeoutCancellationException) {
                throw java.io.IOException("Automix Opus resolution timed out for $videoId", e)
            }
            val headers = StreamResolver.mediaHeadersFor(streamUrl)
            return@Resolver dataSpec.buildUpon()
                .setUri(Uri.parse(streamUrl))
                .setHttpRequestHeaders(headers)
                .build()
        }
        // An upgraded item carries a marker and its stream has already
        // been found — see [QualityUpgrade]. Answered before anything
        // else, and without re-resolving: this exact URL is what the
        // player was told it was getting when it agreed to the swap.
        QualityUpgrade.forcedStream(dataSpec.uri)?.let { upgraded ->
            // An audition opens this same stream before a note of the one
            // playing has been touched — see [auditionUpgrade] — so what it
            // is about to be handed describes a swap that has not happened
            // and may never. Recording it here would light "Lossless" over
            // the lossy stream still coming out of the speaker. The real
            // open, moments later, records it.
            val proving = QualityUpgrade.isAuditioning(videoId)
            val sourceName = upgraded.sourceConfigId?.let { SourceRegistry.config(it)?.displayName }
                ?: "Upgrade"
            if (!proving) {
                NerdStats.onSourceStream(videoId, upgraded.format, sourceName)
                NerdStats.recordSource(videoId, sourceName)
            }
            // Logged because the alternative — a swap that silently never
            // reached its stream — is indistinguishable in the logs from
            // one that reached it and got nothing back, and the two have
            // opposite fixes.
            TrackLog.d(
                "BitChord",
                "${if (proving) "auditioning" else "serving"} upgraded $videoId " +
                    "from ${Uri.parse(upgraded.url).host} " +
                    "at ${dataSpec.position} (${upgraded.format.summary})",
                about = videoId,
            )
            return@Resolver dataSpec.buildUpon()
                .setUri(Uri.parse(upgraded.url))
                .setHttpRequestHeaders(upgraded.headers)
                .build()
        }
        // A downloaded copy is *not* substituted here, deliberately. This
        // point is inside the HTTP-only half of the chain — below
        // DefaultDataSource, which has already given up on dispatching by
        // scheme, and below the cache bypass that keeps local files from
        // being written to disk a second time. A content:// URI returned
        // from here reaches OkHttp, which refuses it as a malformed URL.
        // Which copy of a track to play is settled where the item is built
        // instead: see [Song.toMediaItem].
        // Whoever is already filling this track's cache entry keeps it.
        // Everything below decides between servers holding *different
        // files*, and this method is called again for every re-open of a
        // track — including the continuation fetch when playback runs off
        // the end of the cached bytes. Deciding afresh each time is how
        // the middle of an MP4 ended up appended to a WebM. See
        // [StreamChoice].
        StreamChoice.of(videoId)?.let { serving ->
            // What the stream claims to be, restated on every open rather
            // than only on the one that chose it.
            //
            // The race below is what used to report this, and it was enough
            // while the race was the only way a substitution could be made.
            // Read-ahead now pins one before the track is reached, so a
            // warmed track arrives *here* on its very first open and never
            // reaches the race at all — leaving the player with a 320kbps
            // stream and nothing on record saying so, and the quality badge
            // reading blank until the decoder got far enough to measure it
            // for itself.
            //
            // Only when the format states something. A plain YouTube choice
            // is remembered with an empty one, and writing that over a
            // claim some other path made would be worse than saying nothing.
            val sourceName = serving.sourceConfigId?.let { SourceRegistry.config(it)?.displayName }
                ?: if (StreamChoice.isSubstitute(videoId)) "Module" else "YouTube"
            if (serving.format != StreamFormat()) {
                NerdStats.onSourceStream(videoId, serving.format, sourceName)
            }
            NerdStats.recordSource(videoId, sourceName)
            // Read-ahead can pin JioSaavn's quick 320kbps answer before
            // this track becomes current.  It is the right answer for an
            // immediate start, but it is not the final quality verdict:
            // returning here used to bypass [resolveWithModulePriority],
            // the only path which calls [QualityUpgrade.settledForLess].
            // Consequently a warmed track displayed its high-quality
            // source but never kept the upgrading state or asked the
            // module for its lossless copy.
            //
            // Only substituted, non-lossless choices need this. A pinned
            // YouTube URL has no source result to promote, and a lossless
            // module result already satisfies the request.
            // Direct Source Stream plays the addon's answer as final: no
            // second look, no mid-song swap.
            if (!DirectSourceGate.isActive() &&
                StreamChoice.isSubstitute(videoId) &&
                serving.format.isLossless != true &&
                QualityUpgrade.couldStillUpgrade(videoId, dataSpec.uri)
            ) {
                val pending = QualityUpgrade.settledForLess(
                    mediaId = videoId,
                    target = SourceResolver.targetIn(dataSpec.uri),
                    playing = serving.format,
                    servedBy = serving.sourceConfigId,
                )
                if (!pending) NerdStats.onLosslessRaceEnd(videoId)
            }
            return@Resolver dataSpec.buildUpon()
                .setUri(Uri.parse(serving.url))
                .setHttpRequestHeaders(serving.headers)
                .build()
        }
        // A track queued from YouTube may be held by a source the user
        // ranked above it — see [SourceResolver.substituteForYouTube] and
        // [raceYouTubeOrModule]. Only worth the extra lookup when
        // something actually outranks YouTube; otherwise this is the
        // plain resolve every build before this one made.
        if (!SourceResolver.canSubstituteForYouTube()) {
            val streamUrl = try {
                runBlocking(about) {
                    withTimeout(RESOLVE_TIMEOUT_MS) { StreamResolver.resolve(videoId) }
                }
            } catch (e: TimeoutCancellationException) {
                throw java.io.IOException("Stream resolution timed out for $videoId", e)
            }
            // googlevideo names the client that minted the URL inside the
            // URL itself, and compares it against the request that comes
            // back for the bytes. A mismatch is answered with a throttled
            // trickle or a 403 rather than an error worth the name, so the
            // fetch is dressed as whatever the URL says it should be.
            val headers = StreamResolver.mediaHeadersFor(streamUrl)
            // Recorded even though only one server can answer here: a
            // source enabled from Settings mid-track flips the branch
            // above under a half-filled cache entry, and the entry would
            // then be finished by a different file.
            NerdStats.recordSource(videoId, "YouTube")
            StreamChoice.remember(videoId, SourceStream(streamUrl, headers = headers), substituted = false)
            return@Resolver dataSpec.buildUpon()
                .setUri(Uri.parse(streamUrl))
                .setHttpRequestHeaders(headers)
                .build()
        }
        // The entry already holds YouTube's own bytes, from a play nothing in
        // this process remembers — a restart, or a [StreamChoice] that has
        // expired. This open is where those bytes run out, so it is
        // YouTube's to finish: the race below can hand the rest of the file
        // to a module, streamed into the middle of a WebM. See
        // [AudioCache.heldByYouTube].
        //
        // The better copy still gets its hearing, the way every other
        // YouTube start does: marked for the second look, which swaps it in
        // under the music. Direct Source Stream has settled this before the
        // cache was read — see [AudioCache.playbackFactory].
        if (AudioCache.heldByYouTube(dataSpec.key ?: AudioCache.cacheKeyOf(dataSpec.uri))) {
            val streamUrl = try {
                runBlocking(about) {
                    withTimeout(RESOLVE_TIMEOUT_MS) { StreamResolver.resolve(videoId) }
                }
            } catch (e: TimeoutCancellationException) {
                throw java.io.IOException("Stream resolution timed out for $videoId", e)
            }
            val headers = StreamResolver.mediaHeadersFor(streamUrl)
            NerdStats.recordSource(videoId, "YouTube")
            StreamChoice.remember(videoId, SourceStream(streamUrl, headers = headers), substituted = false)
            if (QualityUpgrade.couldStillUpgrade(videoId, dataSpec.uri)) {
                val pending = QualityUpgrade.settledForLess(
                    mediaId = videoId,
                    target = SourceResolver.targetIn(dataSpec.uri),
                    playing = NerdStats.pickedBitrateKbps(videoId)?.let { StreamFormat(kbps = it) },
                )
                if (!pending) NerdStats.onLosslessRaceEnd(videoId)
            }
            return@Resolver dataSpec.buildUpon()
                .setUri(Uri.parse(streamUrl))
                .setHttpRequestHeaders(headers)
                .build()
        }
        val won = runBlocking(about) {
            resolveWithModulePriority(
                videoId = videoId,
                target = SourceResolver.targetIn(dataSpec.uri),
            )
        }
        when (won) {
            is Resolved.Module -> {
                val sourceName = won.stream.sourceConfigId?.let { SourceRegistry.config(it)?.displayName }
                    ?: "Module"
                NerdStats.onSourceStream(videoId, won.stream.format, sourceName)
                NerdStats.recordSource(videoId, sourceName)
                StreamChoice.remember(videoId, won.stream, substituted = true)
                dataSpec.buildUpon()
                    .setUri(Uri.parse(won.stream.url))
                    .setHttpRequestHeaders(won.stream.headers)
                    .build()
            }
            // A module could have served this and didn't — it missed, its
            // server was slow, or the lookup ran out of budget. The last
            // of those is worth chasing rather than accepting: measured
            // here, a module's stream URL arrived 66ms after the live path
            // gave up on it, and the difference between a FLAC and a
            // YouTube Opus stream came down to that. The second look has
            // no such deadline, so what was nearly in hand is asked for
            // again while the fallback plays.
            is Resolved.YouTube -> {
                NerdStats.recordSource(videoId, "YouTube")
                val headers = StreamResolver.mediaHeadersFor(won.url)
                StreamChoice.remember(videoId, SourceStream(won.url, headers = headers), substituted = false)
                dataSpec.buildUpon()
                    .setUri(Uri.parse(won.url))
                    .setHttpRequestHeaders(headers)
                    .build()
            }
        }
    }

    /** What [resolveWithModulePriority] settled on. */
    private sealed interface Resolved {
        data class Module(val stream: SourceStream) : Resolved
        data class YouTube(val url: String) : Resolved
    }

    /**
     * Resolves a YouTube-queued track by racing the higher-ranked modules
     * against YouTube itself, and handing whatever the modules are still doing
     * to [QualityUpgrade] if YouTube gets there first.
     *
     * Nobody gets a head start. An earlier version gave the modules six
     * seconds of silence to answer in before the fallback was even *asked*
     * for, on the reasoning that a module answering inside that window plays
     * with no seam in it. What that actually bought, on every track the
     * modules were slow on, was six seconds of nothing followed by a YouTube
     * client walk starting from cold — the wait and the seam, rather than one
     * or the other. Starting both at once removes the first of those: the
     * track begins as soon as *anything* can serve it.
     *
     * The speculative resolve this reinstates was dropped once before, for a
     * real reason — it is several round trips to `youtubei.googleapis.com`
     * competing for the same radio and connection pool as the lookup beside
     * it, and on a track the modules do have, that work is thrown away. What
     * changed is that it is no longer speculative: YouTube is now the expected
     * outcome for anything the modules don't answer quickly, so its walk is on
     * the critical path rather than hedging one. It is also coalesced and
     * cached — see [StreamResolver.resolve] — so even a discarded walk warms
     * the URL this track will want if the upgrade later falls through.
     *
     * A module that wins the race outright still wins the track, which is the
     * one thing worth keeping from the old head start: the lossless copy plays
     * from the first note and there is no swap at all. That is a narrower
     * window than it sounds, and deliberately so — read-ahead warms the
     * YouTube URL for the queue (see [AudioCache.prefetchQueue]), so on a
     * track that was read ahead the fallback answers in milliseconds and
     * almost always wins. The swap is the ordinary path now; playing from the
     * first note is the prize for a module quick enough to beat a cached URL.
     *
     * A lookup that loses is not cancelled. It is handed over still running,
     * because it is not wrong, only late, and the thing it is about to return
     * is exactly the stream that would have played seamlessly had it been
     * quicker. It finishes on its own time and the track swaps up to it
     * mid-song, which is the trade this whole path exists to make: a short
     * break in the audio, in exchange for the listener hearing something now
     * rather than waiting in silence for the good copy.
     */
    private suspend fun resolveWithModulePriority(
        videoId: String,
        target: TrackMatcher.Target,
    ): Resolved {
        // A substitute already broke this track once — see
        // [StreamChoice.refuseSubstitutes]. Racing the modules again would find
        // the same catalogue holding the same unplayable URL, so there is
        // nothing to race: YouTube is the one answer here that hasn't failed.
        // Skipped entirely rather than merely deprioritised, because a lookup
        // that loses is handed to [QualityUpgrade] rather than dropped, and
        // handing over the search that just cost three attempts would only
        // schedule a fourth.
        if (StreamChoice.substitutesRefused(videoId)) {
            return Resolved.YouTube(StreamResolver.resolve(videoId))
        }
        if (DirectSourceGate.isActive()) return resolveDirect(videoId, target)
        NerdStats.onLosslessRaceStart(videoId)
        // Both legs are parented to the service's scope rather than to the
        // caller, so neither inherits whose track this is — see
        // [TrackLog.about]. Without it the module walk and the client walk both
        // log from a scope that knows nothing, which is most of what a resolve
        // has to say about itself.
        val lookup = scope.async(Dispatchers.IO + TrackLog.about(videoId)) {
            withTimeoutOrNull(SUBSTITUTE_TIMEOUT_MS) { SourceResolver.substituteForYouTube(target) }
        }
        // Started now rather than after the modules have had their say, and
        // wrapped rather than thrown from: it is awaited only on the paths
        // that need it, and an async that fails without ever being awaited is
        // an unhandled exception in this service's scope.
        val fallback = scope.async(Dispatchers.IO + TrackLog.about(videoId)) {
            runCatching { StreamResolver.resolve(videoId) }
        }

        // First past the post. A null because [lookup] won is a module miss; a
        // null because [fallback] won means YouTube has a URL and the modules
        // are still looking — [lookup.isActive] below is what tells those
        // apart, which is the question the old head start answered by timing
        // out rather than by asking.
        val quick: SourceStream? = select {
            lookup.onAwait { it }
            // A fallback that finished without a URL has not won anything.
            //
            // This clause used to yield null unconditionally, which treats "the
            // YouTube walk is over" as "YouTube has a URL" — true only while
            // failing was the slow outcome. It no longer is: [StreamResolver]
            // now answers a known-unplayable track immediately, so the losing
            // leg crosses the line first and, before this, took the track down
            // with it while a module lookup that was about to succeed was still
            // running. Exactly the case in the report — an age-gated track that
            // YouTube would never serve and a catalogue that had it all along.
            fallback.onAwait { resolved -> if (resolved.isSuccess) null else lookup.await() }
        }

        // A manifest cannot be substituted here, however good it is. This
        // function runs on the loader thread, *inside* the open of a media
        // source that was built minutes ago from an extensionless
        // `bitchord://` URI — so the source is already progressive and cannot
        // be told otherwise, and handing it a manifest is a track that fails
        // at 0ms rather than a track that plays lossless. See [StreamContainer]
        // for the log of exactly that.
        //
        // Nothing is thrown away for it. What the modules found is passed to
        // the second look already answered, which is the same handover a lookup
        // that merely lost the race gets — and [QualityUpgrade]'s swap does
        // declare the type, so the manifest plays there. The cost is a seam a
        // few seconds in instead of a clean start, which is the trade this
        // whole path is built to make.
        if (quick != null && StreamContainer.isManifest(quick.url)) {
            val url = runCatching { fallback.await().getOrThrow() }.getOrNull()
            if (url != null) {
                TrackLog.d(
                    "BitChord",
                    "'${target.title}' was offered ${quick.format.summary} as a manifest; " +
                        "starting on YouTube and swapping to it under the music",
                    about = videoId,
                )
                val handed = QualityUpgrade.settledForLess(
                    mediaId = videoId,
                    target = target,
                    inFlight = CompletableDeferred(quick),
                    playing = NerdStats.pickedBitrateKbps(videoId)?.let { StreamFormat(kbps = it) },
                )
                if (!handed) NerdStats.onLosslessRaceEnd(videoId)
                return Resolved.YouTube(url)
            }
            // YouTube cannot serve it either, so there is nothing to start on
            // and nothing to swap from. The manifest goes out as it is: it will
            // fail its first read, and [replayAsManifest] rebuilds the item
            // with the type declared and prepares it again. A cut before the
            // first note beats a track that does not play at all.
            TrackLog.w(
                "BitChord",
                "'${target.title}' has only a manifest and YouTube cannot serve it; " +
                    "letting it fail once to declare its type",
                about = videoId,
            )
            NerdStats.onLosslessRaceEnd(videoId)
            return Resolved.Module(quick)
        }

        if (quick != null) {
            // The modules got there first, so the YouTube walk is genuinely
            // spare work now. Cancelling drops only this service's wait on it;
            // [StreamResolver] parents the walk itself elsewhere and lets it
            // finish into its own cache.
            fallback.cancel()
            // Everything that was asked for, ahead of the fallback: the
            // ordinary good case, and the one with no seam in it.
            if (!quick.belowRequest) {
                NerdStats.onLosslessRaceEnd(videoId)
                return Resolved.Module(quick)
            }
            // Less than was asked for — but a lossy copy from a module still
            // beats going back to YouTube for one. Worth a second look, and
            // with this lookup already finished that look starts from scratch.
            val settled = QualityUpgrade.settledForLess(
                mediaId = videoId,
                target = target,
                playing = quick.format,
                servedBy = quick.sourceConfigId,
            )
            if (!settled) NerdStats.onLosslessRaceEnd(videoId)
            return Resolved.Module(quick)
        }

        val url = fallback.await().getOrThrow()
        // Marked pending only here, with the fallback's own bitrate in hand:
        // that figure is the answer to "better than what?" the second look
        // measures candidates against, and it isn't known until the client
        // walk has picked a format. A lookup still running is handed over to
        // be waited on rather than repeated; one that already finished with
        // nothing leaves the second look to find its own candidates.
        val pending = QualityUpgrade.settledForLess(
            mediaId = videoId,
            target = target,
            inFlight = lookup.takeIf { lookup.isActive },
            playing = NerdStats.pickedBitrateKbps(videoId)?.let { StreamFormat(kbps = it) },
        )
        if (!pending) NerdStats.onLosslessRaceEnd(videoId)
        return Resolved.YouTube(url)
    }

    /**
     * Direct Source Stream's resolve: the addons first and alone, YouTube only
     * when none of them answers in time — see [DirectSourceGate].
     *
     * Nothing races. An addon's answer plays to the end, which is the point:
     * one search and one stream per track, not a YouTube start followed by a
     * swap. A YouTube start is the one case handed to [QualityUpgrade], because
     * that is the swap the addons' slowness has already made necessary.
     *
     * A manifest answer goes out as it is. It fails its first read and
     * [replayAsManifest] re-prepares it with the type declared, which is a
     * short cut before the first note rather than a YouTube start and a seam.
     */
    private suspend fun resolveDirect(videoId: String, target: TrackMatcher.Target): Resolved {
        val direct = runCatching { DirectSourceGate.lookup(videoId, target) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        if (direct != null) return Resolved.Module(direct)
        val running = DirectSourceGate.stillLooking(videoId)
        TrackLog.d(
            "BitChord",
            if (running != null) {
                "no addon answered for '${target.title}' within " +
                    "${DirectSourceGate.LOOKUP_TIMEOUT_MS / 1000}s; starting it on YouTube and still looking"
            } else {
                "no addon served '${target.title}' directly; playing it from YouTube"
            },
            about = videoId,
        )
        val url = try {
            StreamResolver.resolve(videoId)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // YouTube cannot serve it, so a lookup still running is all that
            // is left, and there is nothing playing for it to swap into.
            return Resolved.Module(running?.await() ?: throw e)
        }
        DirectSourceGate.startedOnYouTube(videoId, target)
        return Resolved.YouTube(url)
    }

    private companion object {
        /**
         * Outer cap on stream resolution. Individual client calls and probes
         * have their own timeouts, but iterating all seven plus the NewPipe
         * fallback can accumulate far beyond what a listener should wait.
         *
         * The NewPipe fallback alone — a scrape of the watch page, shaped
         * harder than anything else this app asks Google for — routinely
         * takes 45-90s on its own when every player client is bot-checked, a
         * state that has become the common case rather than the rare one. A
         * cap shorter than that doesn't bound the wait; it cancels the
         * resolve just as it was about to succeed, and the retry that
         * follows restarts the same slow walk from zero, so the listener
         * waits *longer* under a tighter cap than a looser one.
         */
        const val RESOLVE_TIMEOUT_MS = 120_000L

        /**
         * Cap on offering a YouTube track to a higher-ranked source.
         *
         * Nothing like [RESOLVE_TIMEOUT_MS], because the two are not the same
         * kind of wait: that one bounds the only way to hear the track, this
         * one bounds an optional upgrade over a stream YouTube will serve
         * anyway. Generous enough for a cold module — index fetch, JS
         * download, engine init, search, then the stream URL — and short
         * enough that a dead server costs a pause rather than a stall.
         */
        const val SUBSTITUTE_TIMEOUT_MS = 20_000L
    }
}
