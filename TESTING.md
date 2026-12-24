# Fileplay manual test plan

The CI pipeline compiles the mod and starts a dedicated NeoForge server. The audio decoder is separately smoke-tested against MP3, FLAC, OGG Vorbis, AAC ADTS and WAV fixtures. These checks do not replace an in-game client test.

## Setup

1. Use Minecraft 1.21.1, NeoForge 21.1.x and Java 21.
2. Install the same Fileplay JAR on the dedicated server and every client.
3. Start the server once. Confirm that `fileplaymusik/` appears beside `mods/`, `config/` and `world/`.
4. Copy a short OGG, MP3, WAV, FLAC or AAC-ADTS file directly into `fileplaymusik/`. Wait for the directory watcher to index it; no restart should be needed.
5. Check that `config/fileplay-server.properties` is created and that the server starts without Fileplay errors.

## Client and playback

1. Join with two modded clients and run `/fileplayclient open`.
2. Confirm that both clients receive the catalog and that pagination works.
3. Select a track and use **Preview**. On the first attempt the client should download it; after the verified cache completes, preview it again.
4. Add a track with **В очередь**. Confirm that both clients begin playback and that the queue screen shows the current track and requester.
5. Join a third client after playback has started. It should download/cache the current track and join at the current playback position.
6. Test pause/resume, operator skip, 10-second operator seek and automatic advance.
7. Test local requester volume and mute. Changing them on one client must not affect another client.
8. Disconnect and reconnect a client. Local playback must stop on disconnect; requester volume/mute preferences should persist.

## Playlists and voting

1. Open **Плейл.**, create a playlist, add the selected catalog track, and confirm the track appears in the playlist.
2. Remove a selected playlist track, delete the playlist, and create it again.
3. Play a playlist while the queue is empty, then while it already contains tracks.
4. Start a vote skip with at least two eligible players. Test yes/no votes, one vote per player, timeout and a player disconnecting during the vote.
5. Change `vote-skip-threshold`, `chat-notifications` and `max-queued-tracks` in the server config, restart and verify the settings.

## Formats and platforms

Repeat playback with OGG Vorbis, MP3, WAV, FLAC and AAC ADTS. M4A/MP4 is not supported in this build. Test client playback on Windows and Linux; CI currently verifies dedicated-server startup on Linux.
