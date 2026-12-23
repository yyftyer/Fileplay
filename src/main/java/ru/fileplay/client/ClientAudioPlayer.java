package ru.fileplay.client;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import ru.fileplay.AudioFormats;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.UnsupportedAudioFileException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Local client audio output. Uses JavaSound providers and a dedicated daemon worker. */
public final class ClientAudioPlayer {
    private static final Object PAUSE_LOCK = new Object();
    private static volatile SourceDataLine output;
    private static volatile Thread playbackThread;
    private static volatile long generation;
    private static volatile boolean stopRequested;
    private static volatile boolean paused;
    private static volatile boolean muted;
    private static volatile float volume = 1.0f;
    private static volatile String currentRequesterId = "";
    private static final Map<String, Float> REQUESTER_VOLUMES = new ConcurrentHashMap<>();
    private static final Set<String> MUTED_REQUESTERS = ConcurrentHashMap.newKeySet();
    private static volatile String status = "Остановлено";

    private ClientAudioPlayer() {}

    public static synchronized void play(Path file) { play(file, 0L); }

    public static synchronized void play(Path file, long startOffsetMillis) {
        stop();
        long token = ++generation;
        stopRequested = false;
        paused = false;
        status = "Загрузка аудио...";
        Thread worker = new Thread(() -> playWorker(file, Math.max(0L, startOffsetMillis), token), "Fileplay-Audio-Output");
        worker.setDaemon(true);
        playbackThread = worker;
        worker.start();
    }

    private static void playWorker(Path file, long startOffsetMillis, long token) {
        SourceDataLine line = null;
        try (AudioInputStream encoded = AudioFormats.getAudioInputStream(file)) {
            AudioFormat source = encoded.getFormat();
            float sampleRate = source.getSampleRate() > 0 ? source.getSampleRate() : 44_100.0f;
            int channels = source.getChannels() >= 2 ? 2 : 1;
            AudioFormat pcmFormat = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED,
                    sampleRate, 16, channels, channels * 2, sampleRate, false);

            AudioInputStream decoded;
            if (source.matches(pcmFormat)) {
                decoded = encoded;
            } else {
                if (!AudioSystem.isConversionSupported(pcmFormat, source))
                    throw new UnsupportedAudioFileException("No PCM conversion for " + source);
                decoded = AudioSystem.getAudioInputStream(pcmFormat, encoded);
            }

            try (AudioInputStream pcm = decoded == encoded ? null : decoded) {
                AudioInputStream stream = decoded;
                if (startOffsetMillis > 0L) {
                    long framesToSkip = (long) (startOffsetMillis * sampleRate / 1000.0);
                    long bytesToSkip = framesToSkip * pcmFormat.getFrameSize();
                    byte[] skipBuffer = new byte[8192];
                    while (bytesToSkip > 0L && !shouldStop(token)) {
                        long skipped = stream.skip(bytesToSkip);
                        if (skipped <= 0L) {
                            int read = stream.read(skipBuffer, 0, (int) Math.min(skipBuffer.length, bytesToSkip));
                            if (read < 0) break;
                            skipped = read;
                        }
                        bytesToSkip -= skipped;
                    }
                }
                DataLine.Info info = new DataLine.Info(SourceDataLine.class, pcmFormat);
                line = (SourceDataLine) AudioSystem.getLine(info);
                line.open(pcmFormat, 64 * 1024);
                output = line;
                line.start();
                setStatusForCurrentWorker("Воспроизведение");

                byte[] buffer = new byte[16 * 1024];
                int read;
                while (!shouldStop(token) && (read = stream.read(buffer, 0, buffer.length)) != -1) {
                    waitWhilePaused(token);
                    if (shouldStop(token)) break;
                    applyVolume(buffer, read, pcmFormat.isBigEndian());
                    int offset = 0;
                    while (offset < read && !shouldStop(token)) {
                        offset += line.write(buffer, offset, read - offset);
                    }
                }
                if (!stopRequested) {
                    line.drain();
                    setStatusForCurrentWorker("Готово");
                } else {
                    setStatusForCurrentWorker("Остановлено");
                }
            }
        } catch (UnsupportedAudioFileException e) {
            setStatusForCurrentWorker("Формат не поддерживается: " + e.getMessage());
        } catch (LineUnavailableException e) {
            setStatusForCurrentWorker("Аудиовыход недоступен: " + e.getMessage());
        } catch (IOException | RuntimeException e) {
            setStatusForCurrentWorker("Ошибка аудио: " + e.getMessage());
        } finally {
            if (line != null) {
                line.stop();
                line.flush();
                line.close();
                if (output == line) output = null;
            }
            if (playbackThread == Thread.currentThread()) playbackThread = null;
        }
    }

    private static boolean shouldStop(long token) { return stopRequested || generation != token; }

    private static void waitWhilePaused(long token) {
        synchronized (PAUSE_LOCK) {
            while (paused && !shouldStop(token)) {
                try {
                    PAUSE_LOCK.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    if (generation == token) stopRequested = true;
                    break;
                }
            }
        }
    }

    private static void applyVolume(byte[] data, int length, boolean bigEndian) {
        float requesterGain = currentRequesterId.isBlank() ? 1.0f : REQUESTER_VOLUMES.getOrDefault(currentRequesterId, 1.0f);
        float gain = muted || (!currentRequesterId.isBlank() && MUTED_REQUESTERS.contains(currentRequesterId))
                ? 0.0f : volume * requesterGain;
        if (gain >= 0.999f) return;
        for (int i = 0; i + 1 < length; i += 2) {
            int raw = bigEndian
                    ? ((data[i] & 0xFF) << 8) | (data[i + 1] & 0xFF)
                    : ((data[i + 1] & 0xFF) << 8) | (data[i] & 0xFF);
            short sample = (short) raw;
            int scaled = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(sample * gain)));
            if (bigEndian) {
                data[i] = (byte) (scaled >>> 8);
                data[i + 1] = (byte) scaled;
            } else {
                data[i] = (byte) scaled;
                data[i + 1] = (byte) (scaled >>> 8);
            }
        }
    }

    private static void setStatusForCurrentWorker(String value) {
        if (playbackThread == Thread.currentThread()) status = value;
    }

    public static void pause() {
        if (playbackThread == null) return;
        paused = true;
        SourceDataLine line = output;
        if (line != null) line.stop();
        status = "Пауза";
    }

    public static void resume() {
        if (playbackThread == null) return;
        synchronized (PAUSE_LOCK) {
            paused = false;
            PAUSE_LOCK.notifyAll();
        }
        SourceDataLine line = output;
        if (line != null) line.start();
        status = "Воспроизведение";
    }

    public static void togglePause() {
        if (paused) resume(); else pause();
    }

    public static void stop() {
        stopRequested = true;
        generation++;
        paused = false;
        synchronized (PAUSE_LOCK) { PAUSE_LOCK.notifyAll(); }
        SourceDataLine line = output;
        if (line != null) {
            line.stop();
            line.flush();
        }
        Thread worker = playbackThread;
        if (worker != null) worker.interrupt();
        status = "Остановлено";
    }

    public static boolean isPaused() { return paused; }
    public static boolean isPlaying() { return playbackThread != null && playbackThread.isAlive() && !paused; }
    public static String status() { return status; }
    public static long positionMillis() {
        SourceDataLine line = output;
        return line == null ? 0L : line.getMicrosecondPosition() / 1_000L;
    }
    public static void setVolume(float value) { volume = Math.max(0.0f, Math.min(1.0f, value)); }
    public static float volume() { return volume; }
    public static void setMuted(boolean value) { muted = value; }
    public static boolean isMuted() { return muted; }
    public static void setCurrentRequester(String requesterId) { currentRequesterId = requesterId == null ? "" : requesterId; }
    public static String currentRequesterId() { return currentRequesterId; }
    public static float currentRequesterVolume() {
        return currentRequesterId.isBlank() ? 1.0f : REQUESTER_VOLUMES.getOrDefault(currentRequesterId, 1.0f);
    }
    public static float adjustCurrentRequesterVolume(float delta) {
        if (currentRequesterId.isBlank()) return 1.0f;
        float next = Math.max(0.0f, Math.min(1.0f, currentRequesterVolume() + delta));
        REQUESTER_VOLUMES.put(currentRequesterId, next);
        return next;
    }
    public static boolean toggleCurrentRequesterMute() {
        if (currentRequesterId.isBlank()) return false;
        if (MUTED_REQUESTERS.remove(currentRequesterId)) return false;
        MUTED_REQUESTERS.add(currentRequesterId);
        return true;
    }
    public static boolean isCurrentRequesterMuted() {
        return !currentRequesterId.isBlank() && MUTED_REQUESTERS.contains(currentRequesterId);
    }
}
