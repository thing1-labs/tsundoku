package org.booklore.tsundoku.security;

import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.io.InputStream;

/**
 * Reads an HTTP response body into memory, but only up to a limit. Which hosts may be reached at all
 * is upstream's job (app.outbound.restricted-ranges blocks private and loopback addresses).
 */
public final class LimitedDownload {

    /** Covers and author photos; far above any real one. */
    public static final int MAX_IMAGE_BYTES = 20 * 1024 * 1024;

    private LimitedDownload() {
    }

    public static byte[] read(ClientHttpResponse response, int maxBytes) throws IOException {
        if (response.getStatusCode().isError()) {
            throw new IOException("HTTP " + response.getStatusCode().value());
        }
        if (response.getHeaders().getContentLength() > maxBytes) {
            throw new IOException(tooLarge(maxBytes));
        }
        return read(response.getBody(), maxBytes);
    }

    static byte[] read(InputStream body, int maxBytes) throws IOException {
        byte[] data = body.readNBytes(maxBytes + 1);
        if (data.length > maxBytes) {
            throw new IOException(tooLarge(maxBytes));
        }
        return data;
    }

    private static String tooLarge(int maxBytes) {
        return "Response is larger than the " + (maxBytes / (1024 * 1024)) + " MB limit";
    }
}
