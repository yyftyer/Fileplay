# Fileplay

Server-synchronized music player for Minecraft 1.21.1 / NeoForge 21.1.x / Java 21.

## Current development status

This is an early server-side development build, **not a playable music release**.

Implemented so far:
- Creates `fileplaymusik/` in the server root and indexes OGG, MP3, WAV, FLAC, M4A and AAC files.
- Watches the library directory for file additions, changes and deletions.
- Uses SHA-256 content IDs; unique short ID prefixes are accepted by commands.
- Server-owned queue with JSON persistence across restarts.
- Personal playlists stored in `fileplaymusik/playlists.json`, owned by player UUID.
- Admin-only `/fileplay skip`.
- 30-second vote skip with a fixed electorate snapshot, one vote per player, and a 60% threshold among electorate members still online.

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

Client/server audio transfer, local audio decoding and playback, synchronized playback state, GUI, seeking, per-player volume/mute controls, and automatic advance on track completion are still outstanding. Do not install this milestone expecting music playback.
