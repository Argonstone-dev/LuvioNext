# Bit-perfect output routing

Start here before changing which output a track uses. Code lives in `app/src/main/java/com/argon/luvionxt/playback/audio/bitperfect/`.

## Owners

| Piece | Job |
|---|---|
| `route/OutputRoutePlanner` | Pure function: device, settings and stream format become an ordered plan. The only place that decides eligibility. |
| `route/RouteMemory` | Failures learned while the app runs. |
| `route/OutputSupervisor` | One per sink: walks the plan, never retries a failed candidate within a stream. |
| `route/DeviceProfiles` | Per-device quirks as data (depth order, progress timeout). |
| `BitPerfectOutput` | Gathers device facts, opens the chosen candidate, publishes status and volume. |
| `BitPerfectAudioSink` | Holds decoded PCM until the device confirms it; replays it into the next candidate. |
| `BitPerfectRoutingSink` | Hands the retained PCM to normal output once no candidate is left. |

Transports open exactly the candidate they are given. Add no fallback inside one.

## Matrix

Normal output is always the last resort. **Exact** outputs keep the track's sample rate and depth (padding into a wider container is lossless). **Converting** outputs follow all exact ones, and only with "Convert for limited DAC" on.

| Active output | Setting | Exact, in order | Then converting |
|---|---|---|---|
| USB DAC, permission granted | Direct USB | Direct USB → Android mixer (Android 14+) → Direct PCM on the DAC | Direct USB |
| USB DAC, no permission or unapproved fixed volume | Direct USB | Android mixer (Android 14+) → Direct PCM on the DAC | none |
| USB DAC | Android USB (Android 14+) | Android mixer → Direct PCM on the DAC | Android mixer |
| Wired DAP output | Wired driver Auto | AAudio exclusive (Android 8.1+) → Direct PCM (Android 10+) | AAudio exclusive → Direct PCM |
| Wired DAP output | Wired driver Standard | none | none |
| Bluetooth, speaker, HDMI, other | any | none | none |
| any | Off | none | none |

- The output picker chooses the active device, else the newest connection (`OutputArrivals`, `AudioPathPlanner.resolveEffectiveBitPerfectMode`). With the order unknown at start, a USB DAC leads. A new connection drops an earlier pick. A DAC held by Direct USB counts as connected and stays in the picker. Android USB below Android 14 behaves as Direct USB.
- A converting step is offered only where that driver has no exact format to offer (AAudio, which cannot be asked, skips the exact format instead).
- A USB fallback from Direct USB, and Direct PCM on USB, never convert.
- Direct PCM needs Android to report direct support for the format; it needs no bit-perfect profile from the DAC.
- Software volume on Direct USB is reported as 100 / 100 Bit-Perfect at any level above silence.

## Direct PCM depth ladder

Exact: every supported depth that holds the source, at the track's rate, narrowest first (a 24-bit track tries 24, then 32). Converting (wired only): narrower depths at that rate, widest first, then up to three ranked sample rates in turn.

Steering (`DirectRouting`):

- **USB on its own:** no preferred device (a HiBy never plays a forced track); the route must be reported as USB.
- **USB with Bluetooth or a picked output:** pinned to the DAC.
- **Wired jack, no USB DAC attached:** no preferred device; the playback head proves progress even when Android reports no routed device.
- **Wired jack, USB DAC attached:** the jack is requested (a refusal is tolerated) and the output is accepted only once Android reports a wired route.

## Recovery

1. A candidate that refuses to open is recorded and the next one is tried in the same call.
2. Each transport's watchdog requires real playback progress (1.5 s for AudioTrack and AAudio). Written but unplayed audio does not count.
3. On a fault the sink closes the device at its last confirmed frame and replays the rest into the next candidate, waiting for Android to reclaim a released USB DAC (`UsbHandback`, at most 3 s).
   A Direct USB open that fails after claiming the DAC also waits, at least 500 ms, before the next candidate. A track that starts during a handback waits too.
   Direct USB that fails while playing, or whose parked DAC cannot retune, is claimed once more per stream after a 500 ms settle (250 ms steps while the previous release finishes), without waiting for Android. That claim tries the next wider container at the same rate first when it holds every bit. A rejected rate, or a DAC no longer attached, gets no retry.
4. With no candidate left, normal output takes the same retained audio. So does a track whose outputs have not confirmed audio within 2.5 s of playing time since the first fault.
5. A changed policy (mode, settings or permission changed under an open Direct USB stream) is not a fault: the stream is planned again from the confirmed frame (see "Policy changes" below); normal output follows only when the new plan has nothing to open.

### Direct USB format changes

- **Clock:** before the rate, every UAC2 clock selector on the way to the chosen clock is pointed at it (innermost first, read back; a one-pin selector may refuse), preferring internal clock sources over external ones. On UAC2 the DAC's own rate list (RANGE, including `dRES` step size) is read after the claim; a rate it plainly lacks is rejected as a format at once. Then SET_CUR (falling back to alternate-first if SET_CUR stalls on alt 0), a read-back within 200 ms, the alternate (re-setting the rate once if `SET_INTERFACE` reset it), and CLOCK_VALID polled every 20 ms for at most 500 ms. Each step ends as soon as the DAC answers; a DAC that cannot report readiness is streamed to anyway. The open stays within 2 s. Hardware mute on the Feature Unit is cleared after setting the safe starting volume.
- **Same setup kept:** a retune at the same rate keeps the open setup when it holds the new track's bits (a 16-bit track after a 24-bit one stays on 24-bit). Retuning resets per-stream native health counters.
- **While playing:** `TransferRingController` starts at a conservative 16-slot xHCI ring (64 ms), promotes gently up to 24 → 32 slots (128 ms) after 3 s of clean playback, and steps down with a locked per-attachment ceiling (`32 → 24 → 16 → 12 → 8 → 6`, kept in memory per USB attachment across opens/retries/retunes and cleared on detach or **Reset saved DAC settings**) on any transfer error, timeout, or capacity submit cap (`NO_MEM`/`BUSY`/`OTHER`). Isolated partial-packet iso glitches inside a `COMPLETED` URB are absorbed and counted (`glitches=N`) without tearing down alternate 0 while stepping the ring down, escalating to full recovery if 3 consecutive bad URBs or >6 soft-fault URBs occur within 5 s; whole-URB errors, 0-packet URBs, failed submits, or an empty hardware queue reprogram selector, rate and alternate (up to 3 attempts within 800 ms, pausing 20, 100 or 300 ms only when the DAC cannot report readiness). At most 3 such recoveries in 5 s (promotion-probe rollbacks from current-epoch URBs do not spend the 5 s window) and 6 per stream until it has played 30 s cleanly; then the stream ends and the ladder above takes over.
- **Feedback:** a value more than 2% off is never followed, and packets never exceed the endpoint. Feedback that fits only rescaled by a power of two (another fixed-point layout, or a clock still at twice or half the rate) and feedback at the other rate family (44.1 against 48 kHz) both send silence (counted so the speed check resets): a rescaled layout is followed once the clock's rate reads back right (UAC2 clock or UAC1 endpoint; fixed single-rate UAC1 clocks trust immediately); if streaming `GET_CUR` is unsupported on a rescaled layout, nominal pacing is kept while wrong-family checks stay strict. Silent feedback starts one rate read-back and plays on at the nominal rate. A wrong rate read back is reprogrammed once per stream.
- The native reason for a stopped stream is recorded in diagnostics; the screen keeps "USB worker failed".

## Memory

| Failure | Blocked until |
|---|---|
| Format rejected | a routing setting changes, the device is re-attached, or the app restarts |
| Stalled once | 5 minutes |
| Stalled again | as for a rejected format |
| Anything else | 30 seconds, never again within the same stream, and forgotten when a new stream starts |

A failure blocked "as for a rejected format" is also saved for that DAC (`DacMemory`), until an app or Android update or **Reset saved DAC settings**. One-off failures are never saved. A Direct USB failure after its retry counts as a stall; Direct USB stalls are never saved for the DAC (older saved ones are ignored), and changing **Sample rate switching** clears Direct USB entries. The probed capabilities of a built-in output are cached in `rechord_dac_capabilities`.

## DAC volume and saved settings

ReChord's volume applies to Direct USB and to the Android bit-perfect mixer, which ignores media volume. Every other Android output (USB Direct PCM, built-in jacks, AAudio, normal output) follows Android's media volume; the app scales samples there only for the USB reduction below.

`DacMemory` keeps, per DAC (USB: vendor, product, serial; Android outputs: type, product name, address): three volumes (Direct USB hardware, Direct USB software, and shared Android media/mixer volume), USB driver choice and lasting failures. Direct USB controls stay separate from Android media volume since Direct USB drives the DAC's hardware gain directly; Android 14+ bit-perfect mixer, USB Direct PCM, and normal output share the same Android media volume memory and match Android's `STREAM_MUSIC` decibel curve (`getStreamVolumeDb`, unity bit-perfect at 100%). A level saved before this goes to the first Direct USB control used.

- The listener's saved level comes first, however loud or quiet. With none saved, Direct USB starts at 40% (raising a quieter DAC), while Android 14+ bit-perfect mixer seeds from the DAC's current Android media volume or defaults to 60%. Only levels the listener sets are saved; silence is not.
- Hardware volume is set before audio. A saved level the DAC refuses is replaced once by 40%. If that fails too, or the volume cannot be read, the app's volume applies at 40%.
- On close Direct USB always opens the DAC's own hardware volume back to 0 dB (`snapshot.maxDb`), so Android's mixer and media paths are never double-attenuated afterwards. A DAC without hardware volume is not touched.
- **Android media volume on a USB DAC** (bit-perfect on or off) is set once per attachment, again after Direct USB or the bit-perfect mixer gives the DAC back, and on reset, once Android drives the DAC: the listener's saved level for that DAC, raising or lowering, else 60%. If the saved level does not take, 60% is tried once. Changes the listener makes while media or the Android 14+ mixer is on the DAC are saved to the same memory. Playback never waits, a DAC being unplugged is left alone, and speaker, Bluetooth and built-in jacks are left alone. Before Android 13, or with more than one USB DAC attached, which DAC is set is uncertain: the volume is only lowered to 60% and nothing is saved.
- If Android still shows more than the target level (the listener's saved level when certain, else 60%), ReChord plays quieter at that target loudness until the volume is brought down to that step or media leaves the DAC. It is not reported as Bit-Perfect meanwhile. Other apps are not affected.
- Not covered: an app killed during Direct USB cannot set the media volume afterwards, and a change another app makes while media is on the DAC is saved as the listener's.
- A USB output opening for a new DAC, driver, rate or wire depth (container and valid bits; a 16-bit track on a kept 24-bit setup is no change), or after the DAC was released while idle or given to normal output, first plays silence (**Lead-in silence**, saved per DAC: off, 0.5 s by default, 1 s or 2 s). Position and verification start with the music. Same-format track changes and seeks add none.
- Direct USB, Android 14+ bit-perfect mixer and AAudio exclusive release the device after 60 s of the listener's pause. When another app takes the audio they release after 0.5 s (so Android's bit-perfect mixer does not mute other apps), and claim again only once the audio has been ReChord's for 1 s (at once if the listener presses play). A sound that only asks ReChord to duck does not release it. On Android 14+ mixer teardown, `AudioTrack.release()` runs before clearing/restoring preferred mixer attributes, and mono tracks promote losslessly to stereo when a USB DAC exposes only stereo bit-perfect profiles.
- **Sample rate switching** (Direct USB, saved per DAC). **Keep DAC**, the default, parks a stopped stream at a seek, skip or format change: the interfaces stay claimed for up to 1.5 s and the next open only retunes them, confirming the volume first. Normal output, a policy change, detach, idle release, faults and the timeout close it fully. A failed retune claims the DAC afresh and is not saved as a failure. **Reconnect** always releases the DAC.
- A DAC without a saved driver uses the default driver.
- The driver, lead-in, rate switching, media volume and failures are read under the model's name, where the latest choice is, whether or not the serial number is readable. Identical DACs share them. Direct USB and mixer levels are read under the DAC's own name first.
- A declined USB permission is not saved.
- **Reset saved DAC settings** forgets everything and puts a connected DAC at 40% at once, without saving it. It is listed only while a USB DAC or wired output is attached.

## Ready indicator

Bit-perfect is reported not ready when the last stereo plan had no candidate. Other channel counts do not change it.

## Explaining a route

Why an output was passed over is written to the log, never to the screen. The Audio Pipeline's **Transport** row shows the path in use.

## Screen wording

Route and output texts stay positive; an ordinary fallback uses the existing labels. Say something negative only when it is really bad, such as nothing being able to play or muted output.

> Part of the ReChord docs: see the [Documentation Map](../AGENTS.md#documentation-map).

## Diagnostics

The exported log (`AppDiagnostics.report`) carries a separate USB ring of 64 lines ("Recent USB events", each prefixed `+<seconds since start>s`), the same ring saved by the previous run ("USB events from the previous run", `noBackupFilesDir/usb-events.txt`, 16 KB cap), and an "Output snapshot" built at export (opens per driver, open failures per code, last open, last passed-over note). Preview builds add ` build <CI run number>` to the header.

- Written only when something goes wrong, in release and Preview alike. A clean playback writes nothing, and the file is written only when a line is recorded.
- The first issue after an open carries that open's context (`path=retune|fresh|retry`, `usb=VVVV:PPPP`, setup) and, once per DAC per process, its layout (`UsbDescriptors.Device.summary()`). Vendor and product ids only: no names, no serials.
- Lines: open failure per driver with the native stage and per-candidate attempts (`<reason> | c<i>:<rate>/<bits>/alt<n>=<reason>@<stage>;...`), why Direct USB was passed over, stream faults with their kind, native self-heals (`UsbHealth`: recoveries, reason, took, clock ready, rate check, layout shift, reprogrammed, plus `detail=<urb|pkt|short_out|submit>`, `slots=<active>/<ceiling>`, and `glitches=<N>` when a fault or step-down occurred), underruns (20+), ring caps, feedback reads far from the rate set, a played-speed check against wall time, slow start (over 1.5 s), time limit hits, the handback limit, and why output fell back to normal.
- Labels are fixed codes and numbers. Exception messages are never copied; native text is passed through `OutputDiagnostics.sanitize`.
- Not visible in the log: what a DAC does after it accepts the clock, a DAC that reports the right rate but plays another, and events from before a build with this logging.

### Direct PCM depth order and the Android USB detail

- With no named device profile, Direct PCM tries the lossless depths with the output's own containers first (`AudioDeviceInfo.encodings`, API 31+), narrowest first. A DAC that reports only 32-bit gets 32-bit before 24-bit packed; an empty or full list leaves the ladder as it was (`OutputRoutePlanner.directDepthLadder`, `native`). `DeviceProfile.depthOrder` still wins.
- When the Android mixer is passed over, or Direct PCM plays on a USB output, the once-per-process "not using ..." line adds what Android offered: bit-perfect mixer profiles, encodings, audio profiles, Direct PCM depths at the track's rate, the depth opened and the media-volume guard (`OutputDiagnostics.androidUsbDetail`).
- The speed check (`SpeedWindow`) arms on the first confirmed audio, so priming silence never counts.
- AudioTrack outputs (Direct PCM, Android mixer) log `AudioTrack underruns: N ... ms after open` from `AudioTrack.getUnderrunCount()` on the first underrun and again after each growth of 5 (and at close); Direct USB reports from 3 underruns. The slow-start line (over 1.5 s) splits the wait into open to play, play to first audio and lead-in silence. The Android detail line carries the full rate lists, the mixer answer (`bitperfect N of M`, or `error <class>`), whether the track's rate is in the DAC's list (`rateListed`) and the media volume index.
- A stored crash is kept only while the app is the build that wrote it (the first line of the record is that build's header); the next build removes it, so an export never shows a crash from an older version.

### Policy changes, failure memory and the ladders (build 144)

- **Ladders.** Android USB mode: Android mixer, then Direct PCM, then (convert setting only) the converted mixer, then normal output. It never falls back to Direct USB. Direct USB mode: Direct USB, then the same Android paths, then (convert setting only) converted Direct USB, then normal output. A cancelled USB permission means libusb cannot open the DAC, so the Android paths play at once with no handback; a late grant moves the next re-plan to Direct USB.
- **A policy change is not a fault.** When the mode, USB settings (permission, fixed-volume approval, device), software volume or convert setting changes under an open Direct USB stream, the sink fences at the confirmed frame and plans again (`TransportFailure.policy`). Nothing is blocked, no retry or route-loss budget is used, and only the DAC's own settle applies. The same stream may be re-planned 3 times; after that normal output takes it. Only mode OFF, a vanished DAC, a ladder with nothing left or the 2.5 s silence cap ends on normal output. The fault line carries the cause (`Output policy changed: mode now ..., opened as USB_DIRECT`, `usb settings changed (permission false->true)`, ...).
- **Failure memory.** `RouteMemory.newStream()` drops entries that only failed in passing (`FAILED`); rejected formats stay per candidate (device + rate + depth) and clear on a DAC re-attach (Direct USB and the DAC's Android side). A candidate that opens is forgotten. When every candidate is held back by a transient block, the plan is made again ignoring those blocks, once per stream, and a line says so. "Pass over for Android's own choice" (`systemOutputOnly`, after repeated output errors) lapses by itself after 20 s (`SystemOutputHold`).
- **Plug handling.** A USB-only device add is folded as a Direct USB handoff only while an exclusive output plays or a handback is recent (`OutputTriggerPolicy.foldsUsbHandoff`); with nothing exclusive playing it is the DAC arriving and the players are rebuilt.
- **Direct PCM candidates.** Only depths the platform reports for the track's rate on the DAC's Android output are offered; an open that would only be mixed is never presented as Direct PCM. Android 10-11 (API 29-30) offers only 16-bit Direct PCM (24/32-bit encodings need API 31): a 24-bit track has no Direct PCM candidate there.
- **Diagnostics.** `normal output with a DAC attached: reason=..., configured=..., effective=..., picked=..., newest=..., sdk=..., androidUsbListed=..., directPermission=..., ladder=..., android=mixer <bitperfect N of M>|mixerFormat <yes|no|unknown>|probe <depth>=<yes|no> ...|route <kind>` (once per distinct cause per process; the `android=` part is what Android answered when its steps were skipped: the mixer profile count, whether one has the track's rate and depth, the Direct PCM probe per depth and the kind of route Android plays on now); `retrying outputs held back after an earlier fault`; `exclusive outputs passed over for Android's own choice ...`; the `USB speed off` line adds the frames confirmed, the feedback ratio and the underruns. The "Playback memory" event adds the artwork cache size and the native heap, so a Java heap near its limit can be told apart from artwork and native use.

### Waiting for Android's outputs after a release or a plug (build 147)

- A USB DAC is listed by Android before its outputs are all offered. Right after Direct USB lets go of it, or after a plug (Android's own USB audio waits up to 2.5 s for a newly attached device, AOSP source), the mixer profiles and the Direct PCM probe can answer "none" for an output that is about to work. A plan with no output at all in that window is not yet an answer: `AndroidWarmup.waits` holds the stream and plans again every 100 ms (`androidPollAtMs`, `reopenPending`), for at most `AndroidWarmup.WINDOW_MS` (2.5 s, also the silence cap) after the release (`UsbHandback.sinceReleaseMs`) or the attach (`usbSeenAtMs`, set when the attached DAC changes after the first look). Any candidate in the plan plays at once; outside the window an empty plan goes to normal output as before, with the `android=` detail on the "normal output with a DAC attached" line.
- The attach does not start the handback (`handback.recent` feeds `OutputTriggerPolicy.foldsUsbHandoff`, which would fold a genuine plug into a handoff).
- A wait that ends writes one line: `Android offered the DAC's outputs after waiting N ms` or `Android offered no output for the DAC after waiting N ms`.
- This is a hypothesis built from the build 146 log of one phone (the plan was made 100 ms after the release) and Android's documented attach wait; the delay after a libusb release is not documented. The two lines above show whether it helped.
- **Build 151 proof (SDK 37, DAC `2fc6:f0b9`):** Even after waiting 2.2–2.45 s post-release, Android still reported `mixer bitperfect 0 of 36 | probe 16=no 24=no 32=no`, proving that phone genuinely lacks both Android bit-perfect mixer and Direct PCM. To avoid repeating a 2.5 s silence stall on every `USB_DIRECT` → `USB_ANDROID` switch on such devices, `UsbArrival` caches `unsupportedDeviceId` for the current USB attachment (cleared on unplug or if Android later offers an exclusive output); subsequent switches still wait for `normalOutputPending` (~100–300 ms) so audio lands on the USB DAC rather than the phone speaker.

### Findings of the code audits (build 147)

- **Heap.** No holder proven. Largest transient: whole-track mono decode in the automix analysis (`TrackAnalyzer.kt` structure pass, `AudioDecoder.decodeRegion`), no duration cap, gated by `memoryUnderPressure()` only when a track is requested; the source comments record a process dying at a 256 MB limit. `usedHeapBytes()` is `totalMemory - freeMemory` and includes uncollected garbage. Unbounded by count: `TrackAnalyzer.results`, `PlaylistSnapshotCache.memory`, `LocalLibraryIndex.mutableSongs`. Player buffers and staging are direct (native) memory. To prove: `adb shell dumpsys meminfo <package>` idle and during automix analysis, `adb logcat -s art`, `adb shell am dumpheap`.
- **Speed check.** The counting is correct for the spec cases: a packet counts only when completed, the nominal size is `rate * interval / 1e6` and feedback decodes per (micro)frame (10.14 for 3 bytes, 16.16 for 4). Feedback is followed only within 2 % of nominal, so a 6.5 % shortfall is missing music frames, not a DAC at another speed (the comment at `UsbDirectTransport.kt:278` says otherwise). Candidate causes, none proven: silence on hold while the clock is suspect (`clockSuspect`, no counter, does not reset the window) and ring starvation. The log's `feedback ... of nominal`, `USB self-heal` and underrun lines would show it.
- **Android 17.** Playback started by the widget, the Wear bridge and the watch speaker binds a controller only; the service becomes foreground after it resolves a stream, so the focus request may fail under the background-audio hardening. Not changed: `targetSdk` stays 36. Test with `adb shell cmd audio set-enable-hardening enable|throw` before raising it.

### Platform facts behind the ladders (documentation research, build 147)

Source tags: DOC is official documentation; SRC is AOSP or Linux source only (not a documented guarantee); NOT DOCUMENTED means no source was found. None of this was tested on a device.

- **Direct PCM probe.** DOC: `getDirectPlaybackSupport` returns only offload, gapless-offload and bitstream flags. SRC: it asks the policy for the devices it would select now and keeps only profiles flagged DIRECT; it returns not-supported while a bit-perfect preferred mixer is active on the device; the reference USB configuration has no DIRECT flag on the USB output. So an empty answer can mean the DAC is not the selected route at that instant or the platform has no direct profile for USB; the log line above says which. The probe stays the gate: a track opened without it would be mixed by Android and must not be called Direct PCM. `routeVerified` proves only that Android reports a USB device as the route.
- **Android 14 bit-perfect mixer.** DOC: optional, AIDL audio HAL only, vendor must add the bit-perfect flag, USB devices and `USAGE_MEDIA` only. SRC: with it active other clients are muted and other apps' direct requests, or tracks of another format, get `BAD_VALUE`; the preferred attributes are erased when the device disconnects. `ANDROID_MIXER: UNSUPPORTED` is therefore a genuine answer on phones without the flag.
- **Float and 24-bit on USB.** DOC: 24-bit packed and 32-bit `AudioTrack` encodings need API 31; float needs API 21. SRC: the mixer converts to the HAL stream format (float to 24/32-bit rounds to nearest, to 16-bit truncates, no dither). A float container for 24-bit sources on Android 10-11 is not built: the pipeline assumes whole-number depths end to end, and bit-exact passthrough is NOT DOCUMENTED.
- **Permission and handback.** DOC: `requestPermission` lasts until the device is disconnected. NOT DOCUMENTED: asking again after a denial without a replug, and whether Android relists a DAC after libusb releases it or how long that takes (the 500 / 250 / 3000 ms handback timings come from device behaviour). SRC: Android's own USB audio is added on device attach with a 2.5 s wait.
- **Feedback.** DOC (USB 2.0 5.12.4.2): feedback is samples per (micro)frame; 10.14 in 3 bytes at full speed, 16.16 in 4 bytes at high speed. SRC (Linux): many high-speed devices use another interpretation, so the kernel detects the shift against the nominal rate and accepts -1/8 to +50 %. The native layout detection follows the same idea. A played-speed reading of about 0.93 is NOT DOCUMENTED.
- **Android 17.** DOC: background audio hardening applies to apps that target 37 (a visible activity or a non-short foreground service is needed, otherwise playback fails silently). `targetSdk` stays 36 until that is tested with `adb shell cmd audio set-enable-hardening`.
