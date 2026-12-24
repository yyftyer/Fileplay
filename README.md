# Fileplay

Server-synchronized music player for Minecraft 1.21.1 / NeoForge 21.1.x / Java 21.

## Current development status

Fileplay now has a client catalog screen, a JavaSound playback engine, bounded audio transfer/cache, and a server-authoritative playback-state protocol. The CI build succeeds and the packaged JAR contains the MP3, FLAC, Vorbis and AAC decoder libraries and their runtime dependencies.

**This is still a development build, not a fully validated release.** CI has successfully started a dedicated NeoForge server, and the packaged decoder has been smoke-tested against MP3, FLAC, OGG Vorbis, AAC and WAV samples stored under the same `.audio` cache name used by the mod. Multi-client synchronization, GUI behavior and real audio-device output still need in-game testing.

## Server library

- On first server startup, Fileplay creates `fileplaymusik/` beside `mods`, `config` and `world`.
- Supported library extensions are OGG Vorbis, MP3, WAV, FLAC and AAC (ADTS). M4A/MP4 containers are not supported yet.
- The directory watcher indexes additions and changes without a server restart.
- Tracks use SHA-256 content IDs; unique short prefixes work in server commands.
- The server sends only catalog metadata in the catalog response. Audio is sent separately in bounded 24 KiB chunks, capped at 256 MiB per track.
- Clients assemble downloads in a cache and verify SHA-256 before making a file playable.

## Shared playback and queue

- The server owns the current track and queue (default maximum 500 waiting tracks, configurable).
- Adding the first track starts it for connected clients; later players joining receive the current track and elapsed position.
- Pause/resume, operator skip and operator seek broadcast updated playback state.
- The GUI displays track progress and offers 10-second seek steps to operators.
- Per-requester volume and mute preferences are stored locally in `fileplay/audio-settings.properties` on each client. Audio playback and pending sync state are cleared when the client disconnects.
- When a decoder exposes track duration metadata, the server advances to the next queued track automatically.
- The queue is persisted in `fileplaymusik/queue.json`.
- Each queue entry keeps the requester UUID and display name; requester disconnects do not delete queued entries.

## Commands

Server commands:

- `/fileplay list` — list indexed files and short IDs.
- `/fileplay add <trackId>` — add a track to the shared queue.
- `/fileplay queue` — show current and queued tracks.
- `/fileplay pause` — pause shared playback (operator).
- `/fileplay resume` — resume shared playback (operator).
- `/fileplay skip` — skip (operator).
- `/fileplay voteskip` — start a 30-second vote.
- `/fileplay vote yes|no` — cast one vote per player.
- `/fileplay playlist create "name"`
- `/fileplay playlist delete "name"`
- `/fileplay playlist list`
- `/fileplay playlist add "name" <trackId>`
- `/fileplay playlist remove "name" <trackId>`
- `/fileplay playlist play "name"` — enqueue available tracks from your playlist.

Client commands:

- `/fileplayclient open` — open the catalog browser.
- `/fileplayclient catalog` — request the catalog.
- `/fileplayclient list` — print the received catalog.
- `/fileplayclient fetch <sha256>` — request a specific track file.

The catalog screen also has a **В очередь** action; the server validates each request and rate-limits it per player.

## Server configuration

On first startup Fileplay creates `config/fileplay-server.properties`:

- `vote-skip-threshold=0.60` — required share of the snapshotted online electorate (allowed range 0.50–1.00).
- `chat-notifications=true` — enable or disable global Fileplay chat announcements.
- `max-queued-tracks=500` — maximum waiting tracks (allowed range 1–5000).

Changes apply after restarting the server.

## Playlists and voting

- Playlists are stored server-side in `fileplaymusik/playlists.json` and owned by player UUID.
- The vote electorate is snapshotted when a vote starts. Only those players who remain online count toward the configured threshold; each can vote once.
- A vote is tied to the current playback ID and expires after 30 seconds.

## Remaining work before release

- Verify seek/progress behavior with a real client; the current GUI uses 10-second operator seek steps.
- Acknowledgement/windowing for large transfers; the current protocol uses paced chunks and retries a changed current-track request after the active transfer finishes.
- Playlist GUI supports creating/deleting/playing personal playlists and adding/removing tracks; the server enforces UUID ownership.
- Confirm automatic next-track timing on OGG/MP3/WAV/FLAC/AAC samples; some containers do not expose duration metadata, in which case auto-advance is unavailable for that file.
- Full real-world runtime testing with a dedicated server and at least two clients, including queue changes, late join, pause/resume, seek, voting and automatic advance.
- Verify client startup and actual audio-device output on Windows and Linux.

The catalog screen supports pagination, shared-queue viewing and a playlist editor. M4A/MP4 containers are not supported yet; AAC support currently means ADTS `.aac` files.
