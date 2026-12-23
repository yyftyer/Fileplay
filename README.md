# Fileplay

Server-synchronized music player for Minecraft 1.21.1 / NeoForge 21.1.x / Java 21.

## Current development status

This is an early development build, **not yet a playable music release**.

Implemented:
- Creates `fileplaymusik/` in the server root and indexes OGG, MP3, WAV, FLAC, M4A and AAC files.
- Watches the library directory for file additions, changes and deletions.
- Uses SHA-256 content IDs; unique short ID prefixes are accepted by commands.
- Server-owned queue with JSON persistence across restarts.
- Personal playlists stored in `fileplaymusik/playlists.json`, owned by player UUID.
- Admin-only `/fileplay skip`.
- 30-second vote skip with a fixed electorate snapshot, one vote per player, and a 60% threshold among electorate members still online.
- Registered NeoForge 1.21.1 custom payloads for requesting an audio file and receiving bounded 24 KiB chunks.
- Server-side request cooldown and one active transfer per player; client-side cache assembles chunks and verifies SHA-256 before finalizing the file.

## Commands currently available

- `/fileplay list` — list indexed audio files and short IDs.
- `/fileplay add <trackId>` — add a track to the shared queue.
- `/fileplay queue` — show current and queued tracks.
- `/fileplay skip` — skip (permission level 2 / operator).
- `/fileplay voteskip` — start a vote to skip the current track.
- `/fileplay vote yes|no` — cast your vote once.
- `/fileplay playlist create "name"`
- `/fileplay playlist delete "name"`
- `/fileplay playlist list`
- `/fileplay playlist add "name" <trackId>`
- `/fileplay playlist remove "name" <trackId>`
- `/fileplay playlist play "name"` — enqueue available tracks from your playlist.

## Not implemented yet

A user-facing GUI/catalog request flow, actual audio decoding and local playback, synchronized playback state, seeking, per-player volume/mute controls, and automatic advance on track completion are still outstanding. The transfer/cache protocol is implemented but not yet connected to a complete in-game playback workflow. Do not install this milestone expecting music playback.
