package org.booklore.tsundoku.matching;

import org.booklore.model.dto.BookMetadata;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.File;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class AudioProbeTest {

    private static Optional<BookMetadata> parse(String json) {
        return AudioProbe.parse(new ObjectMapper().readTree(json), "The Time Machine", List.of());
    }

    @Test
    void readsLengthAndTags() {
        BookMetadata m = parse("""
                {"streams": [{"codec_type": "video", "codec_name": "mjpeg"},
                             {"codec_type": "audio", "codec_name": "aac", "sample_rate": "44100", "channels": 1}],
                 "format": {"duration": "13186.471678", "bit_rate": "64966",
                            "tags": {"title": "Chapter 1", "ALBUM": "The Time Machine", "artist": "H. G. Wells", "date": "2010-05"}}}
                """).orElseThrow();

        assertThat(m.getTitle()).isEqualTo("The Time Machine");
        assertThat(m.getAuthors()).containsExactly("H. G. Wells");
        assertThat(m.getPublishedDate().getYear()).isEqualTo(2010);
        assertThat(m.getAudiobookMetadata().getDurationSeconds()).isEqualTo(13186);
        assertThat(m.getAudiobookMetadata().getBitrate()).isEqualTo(64);
        assertThat(m.getAudiobookMetadata().getChannels()).isEqualTo(1);
        assertThat(m.getAudiobookMetadata().getCodec()).isEqualTo("AAC");
    }

    @Test
    void withoutTagsTheFileNameIsTheTitle() {
        BookMetadata m = parse("""
                {"streams": [{"codec_type": "audio"}], "format": {"duration": "10", "bit_rate": "N/A"}}""").orElseThrow();
        assertThat(m.getTitle()).isEqualTo("The Time Machine");
        assertThat(m.getAuthors()).isNullOrEmpty();
        assertThat(m.getAudiobookMetadata().getBitrate()).isNull();
    }

    @Test
    void noAudioOrNoLengthIsNothing() {
        assertThat(parse("{\"streams\": [], \"format\": {\"duration\": \"10\"}}")).isEmpty();
        assertThat(parse("{\"streams\": [{\"codec_type\": \"audio\"}], \"format\": {}}")).isEmpty();
        assertThat(AudioProbe.read(null, new File("x.m4b"), null)).isEmpty();
    }
}
