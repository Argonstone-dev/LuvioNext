# Playback architecture

Phone playback in `app/src/main/java/com/argon/luvionxt/playback/`. `PlaybackService` owns the players, the session and the order things start and stop in; each job lives in its own unit.

## Path of a track

```
controllers -> session/SessionPlayer -> PlaybackService -> two ExoPlayers (active, spare)
queue item -> AudioCache -> resolve/PlaybackStreamResolver -> extractor and decoder
decoder -> BitPerfectRoutingSink -> normal sink (effects) or exclusive output -> device
```

## Who owns what

| Package | Owns |
|---|---|
| `output/` | Output routing, triggers, the coordinator, player rebuild order, output error ladder |
| `audio/` | Effects (`SessionDsp`), negotiation; `audio/bitperfect/` the exclusive outputs and DAC memory |
| `player/` | Building players (`PlayerFactory`), what a track change does (`TrackChangeDispatcher`) |
| `queue/` | `SessionQueue` state; one file each for saving, bounded context, AutoPlay and undo |
| `resolve/` | Turning a queue item into a stream, and measuring it |
| `recovery/` | Failed tracks: retry, another source, skip; load policies |
| `upgrade/`, `version/` | Quality upgrade and version swap on the spare player |
| `cache/` | Read-ahead, Direct Source window, music-only and length checks |
| `progress/` | Once-a-second sample and sleep timer |
| `library/` | Android Auto catalog and session command handling |
| `session/` | Session player, commands, notification buttons, audio effect session |
| `presence/`, `lyrics/`, `diagnostics/` | Scrobbles and Discord, lyric subtitle, stats for nerds |
| `render/` | Decoder and renderer selection |

Still in `PlaybackService`: the player and analytics listeners, crossfade wiring and AutoMix artwork, player handoff, widget publishing, settings observers, the rebuild steps and each unit's host object.

## How units connect

A unit takes what it needs through its constructor or a small `Host` interface the service implements. `queue/` shares one state object, with extension functions per concern. A unit never reaches into another unit's private state.

## Output changes

Every trigger goes `OutputTriggers` -> `requestOutputReconfiguration` -> `OutputCoordinator` -> reroute (`OutputRouter`) or rebuild (`PlayerRebuilder`). To add a trigger: report it from `OutputTriggers`, put the decision in `OutputTriggerPolicy` with a test, and never set a preferred device outside `OutputRouter`.

## Threads

- Players, queue and units: main thread.
- Stream resolver: Media3's loader thread; blocking is allowed there.
- Sinks, loudness gain and `SessionDsp.activeFilter` reads: playback and audio threads.

## Adding behaviour

Put it in the unit that owns the job, or a new one. `PlaybackArchitectureTest` fails if the service grows past its line budget or output calls spread.

> Part of the ReChord docs: see the [Documentation Map](../AGENTS.md#documentation-map).
