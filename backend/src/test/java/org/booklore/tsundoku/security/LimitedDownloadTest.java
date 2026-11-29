package org.booklore.tsundoku.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LimitedDownloadTest {

    @Test
    void aBodyUpToTheLimitIsReadWhole() throws IOException {
        byte[] body = new byte[100];
        body[99] = 7;

        assertThat(LimitedDownload.read(new ByteArrayInputStream(body), 100)).isEqualTo(body);
    }

    @Test
    void aBodyOverTheLimitIsRefusedWithoutReadingTheRest() {
        ByteArrayInputStream body = new ByteArrayInputStream(new byte[10_000]);

        assertThatThrownBy(() -> LimitedDownload.read(body, 100))
                .isInstanceOf(IOException.class).hasMessageContaining("limit");
        assertThat(body.available()).isEqualTo(10_000 - 101);
    }

    @Test
    void aResponseThatAnnouncesTooMuchIsRefusedBeforeReading() {
        MockClientHttpResponse response = new MockClientHttpResponse(new byte[10], HttpStatus.OK);
        response.getHeaders().setContentLength(LimitedDownload.MAX_IMAGE_BYTES + 1L);

        assertThatThrownBy(() -> LimitedDownload.read(response, LimitedDownload.MAX_IMAGE_BYTES))
                .isInstanceOf(IOException.class).hasMessageContaining("20 MB");
    }

    @Test
    void anErrorStatusIsAnErrorNotAnImage() {
        MockClientHttpResponse response = new MockClientHttpResponse(new byte[10], HttpStatus.NOT_FOUND);

        assertThatThrownBy(() -> LimitedDownload.read(response, 100))
                .isInstanceOf(IOException.class).hasMessageContaining("404");
    }

    @Test
    void anOrdinaryResponseIsReturned() throws IOException {
        MockClientHttpResponse response = new MockClientHttpResponse(new byte[]{1, 2, 3}, HttpStatus.OK);

        assertThat(LimitedDownload.read(response, 100)).containsExactly(1, 2, 3);
    }
}
