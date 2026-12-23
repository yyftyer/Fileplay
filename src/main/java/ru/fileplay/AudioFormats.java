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
import java.util.Locale;
import java.util.ServiceLoader;

/** Selects a codec by the indexed file extension instead of relying on SPI provider ordering. */
public final class AudioFormats {
    private AudioFormats() { }

    public static AudioFileReader readerFor(Path path) throws UnsupportedAudioFileException {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return switch (extension) {
            case "mp3" -> new Mp3AudioFileReader();
            case "flac" -> new FlacAudioFileReader();
            case "ogg" -> new VorbisAudioFileReader();
            case "aac" -> new AACAudioFileReader();
            case "wav" -> findWaveReader();
            default -> throw new UnsupportedAudioFileException("Unsupported Fileplay audio extension: " + extension);
        };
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
