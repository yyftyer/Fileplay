package ru.fileplay;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Small, bounded packets for transferring a single server-approved audio file. */
public final class NetworkPayloads {
    public static final int CHUNK_BYTES = 24 * 1024;
    private static final long MAX_TRACK_BYTES = 256L * 1024L * 1024L;
    private static final long REQUEST_COOLDOWN_MS = 2_000L;
    private static final Pattern SHA256 = Pattern.compile("[a-f0-9]{64}");
    private static final Set<UUID> ACTIVE_TRANSFERS = ConcurrentHashMap.newKeySet();
    private static final ConcurrentHashMap<UUID, RequestStamp> LAST_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<UUID, Long> LAST_CATALOG_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<UUID, Long> LAST_ENQUEUE_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<UUID, Long> LAST_QUEUE_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<UUID, Long> LAST_PLAYLIST_REQUEST = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<UUID, Long> LAST_PLAYLIST_ACTION = new ConcurrentHashMap<>();

    private NetworkPayloads() {}

    private record RequestStamp(String hash, long timestamp) { }

    private static final int MAX_CATALOG_TRACKS = 512;

    public record RequestPlaylists() implements CustomPacketPayload {
        public static final Type<RequestPlaylists> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Fileplay.MOD_ID, "request_playlists"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestPlaylists> CODEC = StreamCodec.unit(new RequestPlaylists());
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PlaylistInfo(String name, List<String> trackIds) {
        static void encode(RegistryFriendlyByteBuf buf, PlaylistInfo value) {
            buf.writeUtf(value.name(), 32);
            if (value.trackIds().size() > 100) throw new DecoderException("Playlist too large");
            buf.writeVarInt(value.trackIds().size());
            value.trackIds().forEach(id -> buf.writeUtf(id, 64));
        }
        static PlaylistInfo decode(RegistryFriendlyByteBuf buf) {
            String name = buf.readUtf(32);
            int count = buf.readVarInt();
            if (name.isBlank() || count < 0 || count > 100) throw new DecoderException("Invalid playlist info");
            List<String> ids = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                String id = buf.readUtf(64);
                if (!SHA256.matcher(id).matches()) throw new DecoderException("Invalid playlist track id");
                ids.add(id);
            }
            return new PlaylistInfo(name, List.copyOf(ids));
        }
    }

    public record PlaylistResponse(List<PlaylistInfo> playlists) implements CustomPacketPayload {
        public static final Type<PlaylistResponse> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Fileplay.MOD_ID, "playlists"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlaylistResponse> CODEC = StreamCodec.of(
                (buf, value) -> {
                    if (value.playlists().size() > 50) throw new DecoderException("Too many playlists");
                    buf.writeVarInt(value.playlists().size());
                    value.playlists().forEach(item -> PlaylistInfo.encode(buf, item));
                },
                buf -> {
                    int count = buf.readVarInt();
                    if (count < 0 || count > 50) throw new DecoderException("Invalid playlist count");
                    List<PlaylistInfo> values = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) values.add(PlaylistInfo.decode(buf));
                    return new PlaylistResponse(List.copyOf(values));
                });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public enum PlaylistActionType { CREATE, DELETE, ADD, REMOVE, PLAY }

    public record PlaylistAction(PlaylistActionType action, String name, String trackHash) implements CustomPacketPayload {
        public static final Type<PlaylistAction> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Fileplay.MOD_ID, "playlist_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlaylistAction> CODEC = StreamCodec.of(
                (buf, value) -> {
                    buf.writeVarInt(value.action().ordinal());
                    buf.writeUtf(value.name(), 32);
                    buf.writeUtf(value.trackHash(), 64);
                },
                buf -> {
                    int action = buf.readVarInt();
                    if (action < 0 || action >= PlaylistActionType.values().length) throw new DecoderException("Invalid playlist action");
                    return new PlaylistAction(PlaylistActionType.values()[action], buf.readUtf(32), buf.readUtf(64));
                });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestQueue() implements CustomPacketPayload {
        public static final Type<RequestQueue> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Fileplay.MOD_ID, "request_queue"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestQueue> CODEC = StreamCodec.unit(new RequestQueue());
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record QueueEntry(String title, String requesterName, boolean current) {
        static void encode(RegistryFriendlyByteBuf buf, QueueEntry entry) {
            buf.writeUtf(entry.title(), 256);
            buf.writeUtf(entry.requesterName(), 64);
            buf.writeBoolean(entry.current());
        }
        static QueueEntry decode(RegistryFriendlyByteBuf buf) {
            return new QueueEntry(buf.readUtf(256), buf.readUtf(64), buf.readBoolean());
        }
    }

    public record QueueResponse(List<QueueEntry> entries) implements CustomPacketPayload {
        public static final Type<QueueResponse> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Fileplay.MOD_ID, "queue"));
        public static final StreamCodec<RegistryFriendlyByteBuf, QueueResponse> CODEC = StreamCodec.of(
                (buf, value) -> {
                    if (value.entries().size() > 501) throw new DecoderException("Fileplay queue response too large");
                    buf.writeVarInt(value.entries().size());
                    value.entries().forEach(entry -> QueueEntry.encode(buf, entry));
                },
                buf -> {
                    int count = buf.readVarInt();
                    if (count < 0 || count > 501) throw new DecoderException("Invalid Fileplay queue response size");
                    List<QueueEntry> entries = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) entries.add(QueueEntry.decode(buf));
                    return new QueueResponse(List.copyOf(entries));
                });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestCatalog() implements CustomPacketPayload {
        public static final Type<RequestCatalog> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Fileplay.MOD_ID, "request_catalog"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestCatalog> CODEC = StreamCodec.unit(new RequestCatalog());
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record TrackInfo(String hash, String title, String fileName, long size, long durationMillis) {
        static void encode(RegistryFriendlyByteBuf buf, TrackInfo value) {
            buf.writeUtf(value.hash(), 64);
            buf.writeUtf(value.title(), 256);
            buf.writeUtf(value.fileName(), 256);
            buf.writeVarLong(value.size());
            buf.writeVarLong(value.durationMillis());
        }
        static TrackInfo decode(RegistryFriendlyByteBuf buf) {
            String hash = buf.readUtf(64);
            String title = buf.readUtf(256);
            String fileName = buf.readUtf(256);
            long size = buf.readVarLong();
            long durationMillis = buf.readVarLong();
            if (!SHA256.matcher(hash).matches() || size < 0 || size > MAX_TRACK_BYTES ||
                    durationMillis < 0 || durationMillis > 604_800_000L)
                throw new DecoderException("Invalid Fileplay catalog entry");
            return new TrackInfo(hash, title, fileName, size, durationMillis);
        }
    }

    public record CatalogResponse(List<TrackInfo> tracks) implements CustomPacketPayload {
        public static final Type<CatalogResponse> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Fileplay.MOD_ID, "catalog"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CatalogResponse> CODEC = StreamCodec.of(
                (buf, value) -> {
                    if (value.tracks().size() > MAX_CATALOG_TRACKS) throw new DecoderException("Fileplay catalog too large");
                    buf.writeVarInt(value.tracks().size());
                    value.tracks().forEach(track -> TrackInfo.encode(buf, track));
                },
                buf -> {
                    int count = buf.readVarInt();
                    if (count < 0 || count > MAX_CATALOG_TRACKS) throw new DecoderException("Invalid Fileplay catalog size");
                    List<TrackInfo> tracks = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) tracks.add(TrackInfo.decode(buf));
                    return new CatalogResponse(List.copyOf(tracks));
                });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PlaybackState(String hash, String title, String requesterId, String requesterName,
                                long playbackId, long positionTicks, boolean paused) implements CustomPacketPayload {
        public static final Type<PlaybackState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Fileplay.MOD_ID, "playback_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlaybackState> CODEC = StreamCodec.of(
                (buf, value) -> {
                    buf.writeUtf(value.hash(), 64);
                    buf.writeUtf(value.title(), 256);
                    buf.writeUtf(value.requesterId(), 36);
                    buf.writeUtf(value.requesterName(), 64);
                    buf.writeVarLong(value.playbackId());
                    buf.writeVarLong(value.positionTicks());
                    buf.writeBoolean(value.paused());
                },
                buf -> {
                    String hash = buf.readUtf(64);
                    String title = buf.readUtf(256);
                    String requesterId = buf.readUtf(36);
                    String requesterName = buf.readUtf(64);
                    long playbackId = buf.readVarLong();
                    long positionTicks = buf.readVarLong();
                    boolean paused = buf.readBoolean();
                    if ((!hash.isEmpty() && !SHA256.matcher(hash).matches()) || playbackId < 0 || positionTicks < 0)
                        throw new DecoderException("Invalid Fileplay playback state");
                    return new PlaybackState(hash, title, requesterId, requesterName, playbackId, positionTicks, paused);
                });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestEnqueue(String hash) implements CustomPacketPayload {
        public static final Type<RequestEnqueue> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Fileplay.MOD_ID, "request_enqueue"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestEnqueue> CODEC = StreamCodec.of(
                (buf, value) -> buf.writeUtf(value.hash(), 64),
                buf -> new RequestEnqueue(buf.readUtf(64)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestSeek(long playbackId, long positionTicks) implements CustomPacketPayload {
        public static final Type<RequestSeek> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Fileplay.MOD_ID, "request_seek"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestSeek> CODEC = StreamCodec.of(
                (buf, value) -> { buf.writeVarLong(value.playbackId()); buf.writeVarLong(value.positionTicks()); },
                buf -> {
                    long playbackId = buf.readVarLong();
                    long positionTicks = buf.readVarLong();
                    if (playbackId < 0 || positionTicks < 0) throw new DecoderException("Invalid Fileplay seek request");
                    return new RequestSeek(playbackId, positionTicks);
                });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestTrack(String hash) implements CustomPacketPayload {
        public static final Type<RequestTrack> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Fileplay.MOD_ID, "request_track"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestTrack> CODEC = StreamCodec.of(
                (buf, value) -> buf.writeUtf(value.hash(), 64),
                buf -> new RequestTrack(buf.readUtf(64))
        );
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record TrackChunk(String hash, int index, int totalChunks, long totalBytes, byte[] data)
            implements CustomPacketPayload {
        public static final Type<TrackChunk> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Fileplay.MOD_ID, "track_chunk"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TrackChunk> CODEC = StreamCodec.of(
                (buf, value) -> {
                    buf.writeUtf(value.hash(), 64);
                    buf.writeVarInt(value.index());
                    buf.writeVarInt(value.totalChunks());
                    buf.writeVarLong(value.totalBytes());
                    buf.writeVarInt(value.data().length);
                    buf.writeBytes(value.data());
                },
                buf -> {
                    String hash = buf.readUtf(64);
                    int index = buf.readVarInt();
                    int total = buf.readVarInt();
                    long totalBytes = buf.readVarLong();
                    int length = buf.readVarInt();
                    if (!SHA256.matcher(hash).matches() || length < 0 || length > CHUNK_BYTES || index < 0 || total < 1 ||
                            index >= total || totalBytes < 1 || totalBytes > MAX_TRACK_BYTES)
                        throw new DecoderException("Invalid Fileplay audio chunk metadata");
                    long expectedChunks = (totalBytes + CHUNK_BYTES - 1L) / CHUNK_BYTES;
                    int expectedLength = (int) Math.min(CHUNK_BYTES, totalBytes - (long) index * CHUNK_BYTES);
                    if (total != expectedChunks || length != expectedLength)
                        throw new DecoderException("Inconsistent Fileplay audio chunk");
                    byte[] data = new byte[length];
                    buf.readBytes(data);
                    return new TrackChunk(hash, index, total, totalBytes, data);
                }
        );
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(RequestCatalog.TYPE, RequestCatalog.CODEC, NetworkPayloads::handleCatalogRequest);
        registrar.playToServer(RequestQueue.TYPE, RequestQueue.CODEC, NetworkPayloads::handleQueueRequest);
        registrar.playToServer(RequestPlaylists.TYPE, RequestPlaylists.CODEC, NetworkPayloads::handlePlaylistsRequest);
        registrar.playToServer(PlaylistAction.TYPE, PlaylistAction.CODEC, NetworkPayloads::handlePlaylistAction);
        registrar.playToServer(RequestEnqueue.TYPE, RequestEnqueue.CODEC, NetworkPayloads::handleEnqueueRequest);
        registrar.playToServer(RequestSeek.TYPE, RequestSeek.CODEC, NetworkPayloads::handleSeekRequest);
        registrar.playToServer(RequestTrack.TYPE, RequestTrack.CODEC, NetworkPayloads::handleRequest);
        registrar.playToClient(PlaylistResponse.TYPE, PlaylistResponse.CODEC, (payload, context) -> {
            if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
                context.enqueueWork(() -> ClientAudioCache.acceptPlaylists(payload.playlists()));
        });
        registrar.playToClient(QueueResponse.TYPE, QueueResponse.CODEC, (payload, context) -> {
            if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
                context.enqueueWork(() -> ClientAudioCache.acceptQueue(payload.entries()));
        });
        registrar.playToClient(CatalogResponse.TYPE, CatalogResponse.CODEC, (payload, context) -> {
            if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
                context.enqueueWork(() -> ClientAudioCache.acceptCatalog(payload.tracks()));
        });
        registrar.playToClient(PlaybackState.TYPE, PlaybackState.CODEC, (payload, context) -> {
            if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
                context.enqueueWork(() -> ClientAudioCache.acceptPlaybackState(payload));
        });
        registrar.playToClient(TrackChunk.TYPE, TrackChunk.CODEC, (payload, context) -> {
            if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT)
                java.util.concurrent.CompletableFuture.runAsync(() -> ClientAudioCache.accept(payload));
        });
    }

    public static void playerLoggedOut(UUID playerId) {
        LAST_REQUEST.remove(playerId);
        LAST_CATALOG_REQUEST.remove(playerId);
        LAST_ENQUEUE_REQUEST.remove(playerId);
        LAST_QUEUE_REQUEST.remove(playerId);
        LAST_PLAYLIST_REQUEST.remove(playerId);
        LAST_PLAYLIST_ACTION.remove(playerId);
    }

    public static void broadcastPlaybackState(MinecraftServer server) {
        PlaybackState state = createPlaybackState(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers())
            PacketDistributor.sendToPlayer(player, state);
    }

    public static void sendPlaybackState(ServerPlayer player, MinecraftServer server) {
        PacketDistributor.sendToPlayer(player, createPlaybackState(server));
    }

    private static PlaybackState createPlaybackState(MinecraftServer server) {
        PlaybackQueue queue = Fileplay.getQueue();
        MusicLibrary library = Fileplay.getLibrary();
        if (queue == null || library == null) return new PlaybackState("", "", "", "", 0L, 0L, true);
        var current = queue.current();
        if (current.isEmpty()) return new PlaybackState("", "", "", "", queue.playbackId(), 0L, true);
        var track = library.find(current.get().trackId());
        if (track.isEmpty()) return new PlaybackState("", "", "", "", queue.playbackId(), 0L, true);
        long gameTime = server.overworld().getGameTime();
        return new PlaybackState(track.get().sha256(), current.get().title(), current.get().requesterId().toString(),
                current.get().requesterName(), queue.playbackId(), queue.positionTicks(gameTime), queue.paused());
    }

    private static void handleEnqueueRequest(RequestEnqueue request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || !SHA256.matcher(request.hash()).matches()) return;
        context.enqueueWork(() -> {
            long now = System.currentTimeMillis();
            Long previous = LAST_ENQUEUE_REQUEST.put(player.getUUID(), now);
            if (previous != null && now - previous < 1_500L) return;
            MusicLibrary library = Fileplay.getLibrary();
            PlaybackQueue queue = Fileplay.getQueue();
            if (library == null || queue == null || !queue.canEnqueue()) return;
            var track = library.find(request.hash());
            if (track.isEmpty()) return;
            boolean wasIdle = queue.current().isEmpty();
            queue.enqueue(track.get(), player.getUUID(), player.getGameProfile().getName());
            if (wasIdle) {
                queue.startPlayback(player.getServer().overworld().getGameTime());
                broadcastPlaybackState(player.getServer());
            }
            Fileplay.broadcast(player.getServer(),
                    net.minecraft.network.chat.Component.literal("[Fileplay] " + track.get().title() +
                            " added to queue by " + player.getGameProfile().getName() + "."));
        });
    }

    private static void handlePlaylistsRequest(RequestPlaylists request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        context.enqueueWork(() -> {
            if (!allowRate(LAST_PLAYLIST_REQUEST, player.getUUID(), 500L)) return;
            sendPlaylists(player);
        });
    }

    private static void sendPlaylists(ServerPlayer player) {
        PlayerPlaylists store = Fileplay.getPlaylists();
        List<PlaylistInfo> values = new ArrayList<>();
        if (store != null) {
            store.list(player.getUUID()).forEach((name, ids) -> {
                if (values.size() < 50) values.add(new PlaylistInfo(name, ids.stream().limit(100).toList()));
            });
        }
        PacketDistributor.sendToPlayer(player, new PlaylistResponse(List.copyOf(values)));
    }

    private static void handlePlaylistAction(PlaylistAction request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        if (request.name().isBlank() || request.name().length() > 32) return;
        if ((request.action() == PlaylistActionType.ADD || request.action() == PlaylistActionType.REMOVE) &&
                !SHA256.matcher(request.trackHash()).matches()) return;
        context.enqueueWork(() -> {
            if (!allowRate(LAST_PLAYLIST_ACTION, player.getUUID(), 300L)) return;
            PlayerPlaylists store = Fileplay.getPlaylists();
            MusicLibrary library = Fileplay.getLibrary();
            PlaybackQueue queue = Fileplay.getQueue();
            if (store == null || library == null || queue == null) return;
            boolean success = false;
            switch (request.action()) {
                case CREATE -> success = store.create(player.getUUID(), request.name());
                case DELETE -> success = store.delete(player.getUUID(), request.name());
                case ADD -> success = library.find(request.trackHash()).isPresent() &&
                        store.add(player.getUUID(), request.name(), request.trackHash());
                case REMOVE -> success = store.remove(player.getUUID(), request.name(), request.trackHash());
                case PLAY -> {
                    var ids = store.get(player.getUUID(), request.name());
                    if (ids.isPresent()) {
                        boolean wasIdle = queue.current().isEmpty();
                        int added = 0;
                        for (String id : ids.get()) {
                            if (!queue.canEnqueue()) break;
                            var track = library.find(id);
                            if (track.isPresent()) {
                                queue.enqueue(track.get(), player.getUUID(), player.getGameProfile().getName());
                                added++;
                            }
                        }
                        if (wasIdle && added > 0) {
                            queue.startPlayback(player.getServer().overworld().getGameTime());
                            broadcastPlaybackState(player.getServer());
                        }
                        success = added > 0;
                    }
                }
            }
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    success ? "[Fileplay] Playlist action completed." : "[Fileplay] Playlist action could not be completed."));
            if (request.action() == PlaylistActionType.PLAY && success)
                Fileplay.broadcast(player.getServer(), net.minecraft.network.chat.Component.literal(
                        "[Fileplay] " + request.name() + " queued by " + player.getGameProfile().getName() + "."));
            sendPlaylists(player);
        });
    }

    private static void handleQueueRequest(RequestQueue request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        context.enqueueWork(() -> {
            if (!allowRate(LAST_QUEUE_REQUEST, player.getUUID(), 500L)) return;
            PlaybackQueue queue = Fileplay.getQueue();
            List<QueueEntry> entries = new ArrayList<>();
            if (queue != null) {
                queue.current().ifPresent(item -> entries.add(new QueueEntry(item.title(), item.requesterName(), true)));
                for (PlaybackQueue.QueuedTrack item : queue.queued()) {
                    if (entries.size() >= 501) break;
                    entries.add(new QueueEntry(item.title(), item.requesterName(), false));
                }
            }
            PacketDistributor.sendToPlayer(player, new QueueResponse(List.copyOf(entries)));
        });
    }

    private static boolean allowRate(ConcurrentHashMap<UUID, Long> map, UUID playerId, long cooldownMs) {
        long now = System.currentTimeMillis();
        Long previous = map.get(playerId);
        if (previous != null && now - previous < cooldownMs) return false;
        map.put(playerId, now);
        return true;
    }

    private static void handleCatalogRequest(RequestCatalog request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        context.enqueueWork(() -> {
            long now = System.currentTimeMillis();
            Long previous = LAST_CATALOG_REQUEST.put(player.getUUID(), now);
            if (previous != null && now - previous < REQUEST_COOLDOWN_MS) return;
            MusicLibrary library = Fileplay.getLibrary();
            if (library == null) return;
            List<TrackInfo> tracks = library.getTracks().stream().limit(MAX_CATALOG_TRACKS)
                    .map(track -> new TrackInfo(track.sha256(), track.title(), track.fileName(), track.size(), track.durationMillis()))
                    .toList();
            PacketDistributor.sendToPlayer(player, new CatalogResponse(tracks));
        });
    }

    private static void handleSeekRequest(RequestSeek request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || !player.hasPermissions(2)) return;
        context.enqueueWork(() -> {
            PlaybackQueue queue = Fileplay.getQueue();
            MusicLibrary library = Fileplay.getLibrary();
            if (queue == null || library == null || queue.playbackId() != request.playbackId() || queue.current().isEmpty()) return;
            var current = queue.current().orElseThrow();
            long maxTicks = library.find(current.trackId()).map(track -> track.durationMillis() > 0L
                    ? Math.max(0L, track.durationMillis() / 50L) : request.positionTicks()).orElse(request.positionTicks());
            long target = Math.min(request.positionTicks(), maxTicks);
            queue.seekTo(target, player.getServer().overworld().getGameTime());
            broadcastPlaybackState(player.getServer());
        });
    }

    private static void handleRequest(RequestTrack request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || !SHA256.matcher(request.hash()).matches()) return;
        context.enqueueWork(() -> beginTransfer(player, request.hash()));
    }

    private static void beginTransfer(ServerPlayer player, String hash) {
        UUID playerId = player.getUUID();
        if (ACTIVE_TRANSFERS.contains(playerId)) return;
        long now = System.currentTimeMillis();
        RequestStamp previous = LAST_REQUEST.get(playerId);
        if (previous != null && previous.hash().equals(hash) &&
                now - previous.timestamp() < REQUEST_COOLDOWN_MS) return;
        if (!ACTIVE_TRANSFERS.add(playerId)) return;
        LAST_REQUEST.put(playerId, new RequestStamp(hash, now));

        MusicLibrary library = Fileplay.getLibrary();
        if (library == null) {
            ACTIVE_TRANSFERS.remove(playerId);
            return;
        }
        var track = library.find(hash);
        if (track.isEmpty()) {
            ACTIVE_TRANSFERS.remove(playerId);
            return;
        }

        var selected = track.get();
        CompletableFuture.runAsync(() -> {
            try {
                long size = Files.size(selected.path());
                if (size < 1 || size > MAX_TRACK_BYTES) {
                    Fileplay.LOGGER.warn("Rejected Fileplay transfer for {} ({} bytes)", selected.fileName(), size);
                    return;
                }
                int total = (int) ((size + CHUNK_BYTES - 1) / CHUNK_BYTES);
                try (InputStream input = Files.newInputStream(selected.path())) {
                    byte[] buffer = new byte[CHUNK_BYTES];
                    for (int index = 0; index < total; index++) {
                        int wanted = (int) Math.min(CHUNK_BYTES, size - (long) index * CHUNK_BYTES);
                        int offset = 0;
                        while (offset < wanted) {
                            int read = input.read(buffer, offset, wanted - offset);
                            if (read < 0) throw new IOException("Audio file changed during transfer");
                            offset += read;
                        }
                        byte[] data = java.util.Arrays.copyOf(buffer, wanted);
                        PacketDistributor.sendToPlayer(player, new TrackChunk(selected.sha256(), index, total, size, data));
                        if (index + 1 < total) TimeUnit.MILLISECONDS.sleep(1);
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException e) {
                Fileplay.LOGGER.warn("Fileplay audio transfer failed for {}", selected.fileName(), e);
            } finally {
                ACTIVE_TRANSFERS.remove(playerId);
            }
        });
    }
}
