package org.booklore.tsundoku.matching;

import lombok.extern.slf4j.Slf4j;
import org.booklore.model.dto.AudiobookMetadata;
import org.booklore.model.dto.BookMetadata;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * What ffprobe knows about an audio file, for files jaudiotagger cannot read: it fails on an m4b whose
 * channel count it does not find, although the file plays (hl-67n.69).
 */
@Slf4j
public final class AudioProbe {

    private static final ObjectMapper JSON = new ObjectMapper();

    private AudioProbe() {
    }

    /** Empty when ffprobe is missing, fails, takes over 15 s, or finds no audio. */
    public static Optional<BookMetadata> read(Path ffprobe, File file, List<AudiobookMetadata.ChapterInfo> chapters) {
        if (ffprobe == null || file == null) {
            return Optional.empty();
        }
        Process process = null;
        try {
            process = new ProcessBuilder(ffprobe.toAbsolutePath().toString(), "-v", "quiet", "-print_format", "json",
                    "-show_entries", "format=duration,bit_rate:format_tags:stream=codec_type,codec_name,sample_rate,channels",
                    file.getAbsolutePath())
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            byte[] raw;
            try (InputStream in = process.getInputStream()) {
                raw = in.readNBytes(1 << 20);
            }
            if (!process.waitFor(15, TimeUnit.SECONDS) || process.exitValue() != 0) {
                return Optional.empty();
            }
            return parse(JSON.readTree(raw), baseName(file), chapters);
        } catch (IOException | RuntimeException e) {
            log.warn("ffprobe could not read {}: {}", file.getName(), e.getMessage());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    static Optional<BookMetadata> parse(JsonNode root, String fileTitle, List<AudiobookMetadata.ChapterInfo> chapters) {
        JsonNode audio = null;
        for (JsonNode s : root.path("streams")) {
            if (audio == null && "audio".equals(s.path("codec_type").asString(""))) {
                audio = s;
            }
        }
        double seconds = number(root.path("format").path("duration"));
        if (audio == null || seconds <= 0) {
            return Optional.empty();
        }
        Map<String, String> tags = new HashMap<>();
        for (Map.Entry<String, JsonNode> e : root.path("format").path("tags").properties()) {
            String value = e.getValue().asString("").trim();
            if (!value.isEmpty()) {
                tags.put(e.getKey().toLowerCase(Locale.ROOT), value);
            }
        }
        int bitrate = (int) (number(root.path("format").path("bit_rate")) / 1000);
        int sampleRate = (int) number(audio.path("sample_rate"));
        int channels = (int) number(audio.path("channels"));
        String codec = audio.path("codec_name").asString("");
        AudiobookMetadata.AudiobookMetadataBuilder info = AudiobookMetadata.builder()
                .durationSeconds(Math.round(seconds))
                .bitrate(bitrate > 0 ? bitrate : null)
                .sampleRate(sampleRate > 0 ? sampleRate : null)
                .channels(channels > 0 ? channels : null)
                .codec(codec.isEmpty() ? null : codec.toUpperCase(Locale.ROOT));
        if (chapters != null && !chapters.isEmpty()) {
            info.chapters(chapters).chapterCount(chapters.size());
        }
        BookMetadata.BookMetadataBuilder book = BookMetadata.builder().audiobookMetadata(info.build())
                .title(first(tags, fileTitle, "album", "title"))
                .narrator(tags.get("composer"))
                .description(tags.get("comment"));
        String author = first(tags, null, "album_artist", "artist");
        if (author != null) {
            book.authors(List.of(author));
        }
        if (tags.containsKey("genre")) {
            book.categories(Set.of(tags.get("genre")));
        }
        String date = tags.getOrDefault("date", "");
        if (date.matches("[1-9]\\d{3}.*")) {
            book.publishedDate(LocalDate.of(Integer.parseInt(date.substring(0, 4)), 1, 1));
        }
        return Optional.of(book.build());
    }

    private static String first(Map<String, String> tags, String otherwise, String... keys) {
        for (String k : keys) {
            if (tags.containsKey(k)) {
                return tags.get(k);
            }
        }
        return otherwise;
    }

    /** ffprobe writes most numbers as strings, and "N/A" for the ones it doesn't know. */
    private static double number(JsonNode n) {
        try {
            return n.isNumber() ? n.asDouble() : Double.parseDouble(n.asString("0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String baseName(File file) {
        int dot = file.getName().lastIndexOf('.');
        return dot > 0 ? file.getName().substring(0, dot) : file.getName();
    }
}
