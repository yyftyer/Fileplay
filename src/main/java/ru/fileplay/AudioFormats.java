package ru.fileplay;

import io.github.jseproject.AACAudioFileReader;
import io.github.jseproject.FlacAudioFileReader;
import io.github.jseproject.Mp3AudioFileReader;
import io.github.jseproject.VorbisAudioFileReader;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.UnsupportedAudioFileException;
import javax.sound.sampled.spi.AudioFileReader;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.io.InputStream;
import java.util.ServiceLoader;

/** Selects a codec by the indexed file extension instead of relying on SPI provider ordering. */
public final class AudioFormats {
    private AudioFormats() { }

    public static AudioFileReader readerFor(Path path) throws IOException, UnsupportedAudioFileException {
        byte[] header;
        try (InputStream input = Files.newInputStream(path)) {
            header = input.readNBytes(12);
        }
        if (startsWith(header, "fLaC")) return new FlacAudioFileReader();
        if (startsWith(header, "OggS")) return new VorbisAudioFileReader();
        if (startsWith(header, "RIFF") && header.length >= 12 &&
                header[8] == 'W' && header[9] == 'A' && header[10] == 'V' && header[11] == 'E')
            return findWaveReader();
        if (startsWith(header, "ID3")) return new Mp3AudioFileReader();
        if (header.length >= 2) {
            int first = header[0] & 0xFF;
            int second = header[1] & 0xFF;
            if (first == 0xFF && (second & 0xF6) == 0xF0) return new AACAudioFileReader();
            if (first == 0xFF && (second & 0xE0) == 0xE0) return new Mp3AudioFileReader();
        }
        throw new UnsupportedAudioFileException("Unknown or unsupported audio signature: " + path.getFileName());
    }

    private static boolean startsWith(byte[] bytes, String signature) {
        if (bytes.length < signature.length()) return false;
        for (int i = 0; i < signature.length(); i++) {
            if (bytes[i] != (byte) signature.charAt(i)) return false;
        }
        return true;
    }

    private static AudioFileReader findWaveReader() throws UnsupportedAudioFileException {
        return ServiceLoader.load(AudioFileReader.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(reader -> reader.getClass().getName().equals("com.sun.media.sound.WaveFileReader"))
                .findFirst()
                .orElseThrow(() -> new UnsupportedAudioFileException("The Java runtime does not provide a WAVE reader"));
    }

    public static AudioFileFormat getAudioFileFormat(Path path) throws IOException, UnsupportedAudioFileException {
        return readerFor(path).getAudioFileFormat(path.toFile());
    }

    public static AudioInputStream getAudioInputStream(Path path) throws IOException, UnsupportedAudioFileException {
        return readerFor(path).getAudioInputStream(path.toFile());
    }
}
