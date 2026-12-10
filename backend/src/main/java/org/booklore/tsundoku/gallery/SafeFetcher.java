package org.booklore.tsundoku.gallery;

import lombok.extern.slf4j.Slf4j;
import org.booklore.exception.ApiError;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Fetches gallery files (the official index, manifests) over https, at most a set size, never from
 * an address on the admin's own network (hl-67n.105). One fetch at a time with a timeout: the
 * gallery is only ever refreshed by an admin's click, so there is nothing to queue. No redirects:
 * a redirect could lead to a host the manifest never declared. The address check runs before the
 * connection (a name that changes its answer in between could slip past); acceptable for a fetch an
 * admin starts by hand from known hosts.
 */
@Slf4j
@Component
public class SafeFetcher {

    static final String USER_AGENT = "Tsundoku-gallery/1 (+https://github.com/thing1-labs/tsundoku)";
    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final Semaphore oneAtATime = new Semaphore(1);

    public byte[] get(String url, int maxBytes) {
        return get(url, maxBytes, java.util.Map.of());
    }

    /** {@link #get(String, int)} with extra request headers (Accept, Authorization); they are never logged. */
    public byte[] get(String url, int maxBytes, java.util.Map<String, String> headers) {
        URI uri = URI.create(url);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Only plain https URLs are fetched: " + url);
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (!ManifestValidator.isPublicHostName(host)) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Not a public host: " + host);
        }
        requirePublicAddresses(host);
        try {
            if (!oneAtATime.tryAcquire(30, TimeUnit.SECONDS)) {
                throw ApiError.GENERIC_BAD_REQUEST.createException("Another gallery download is still running; try again");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ApiError.GENERIC_BAD_REQUEST.createException("Interrupted");
        }
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(uri).timeout(TIMEOUT).header("User-Agent", USER_AGENT)
                    .header("Accept", headers.getOrDefault("Accept", "application/json"));
            headers.forEach((k, v) -> {
                if (!"Accept".equals(k)) {
                    b.header(k, v);
                }
            });
            HttpRequest req = b.GET().build();
            HttpResponse<InputStream> res = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = res.body()) {
                if (res.statusCode() != 200) {
                    throw ApiError.GENERIC_BAD_REQUEST.createException(host + " answered " + res.statusCode());
                }
                byte[] bytes = body.readNBytes(maxBytes + 1);
                if (bytes.length > maxBytes) {
                    throw ApiError.GENERIC_BAD_REQUEST.createException("The file at " + url + " is larger than " + maxBytes / 1024 + " KB");
                }
                return bytes;
            }
        } catch (IOException e) {
            log.warn("Gallery fetch from {} failed: {}", host, e.toString());
            throw ApiError.GENERIC_BAD_REQUEST.createException("Could not reach " + host);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ApiError.GENERIC_BAD_REQUEST.createException("Interrupted");
        } finally {
            oneAtATime.release();
        }
    }

    /**
     * For source integrations (hl-67n.105.4): fetches {@code url} into {@code target}, which must not exist yet.
     * Only https, only a host the integration declared ({@code hosts}), only public addresses, no redirects.
     * Returns the HTTP status; on anything but 200 nothing is written. Larger than {@code maxBytes}: refused,
     * nothing left behind. Does not take the gallery's one-at-a-time lock: each source keeps its own pace.
     */
    public int download(String url, java.util.Set<String> hosts, long maxBytes, Duration timeout, java.nio.file.Path target)
            throws IOException {
        return download(url, hosts, maxBytes, timeout, target, java.util.Map.of());
    }

    /** {@link #download(String, java.util.Set, long, Duration, java.nio.file.Path)} with extra request headers. */
    public int download(String url, java.util.Set<String> hosts, long maxBytes, Duration timeout, java.nio.file.Path target,
                        java.util.Map<String, String> headers) throws IOException {
        URI uri = URI.create(url);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null || !hosts.contains(host)
                || (uri.getPort() != -1 && uri.getPort() != 443)) {
            throw new IOException("Refused: not https on a host this integration declared");
        }
        requirePublicAddresses(host);
        HttpRequest.Builder b = HttpRequest.newBuilder(uri).timeout(timeout).header("User-Agent", USER_AGENT);
        headers.forEach(b::header);
        HttpRequest req = b.GET().build();
        HttpResponse<InputStream> res;
        try {
            res = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted");
        }
        try (InputStream body = res.body()) {
            if (res.statusCode() != 200) {
                return res.statusCode();
            }
            java.nio.file.Path part = target.resolveSibling(target.getFileName() + ".part");
            boolean ok = false;
            try (java.io.OutputStream out = java.nio.file.Files.newOutputStream(part,
                    java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE)) {
                byte[] buf = new byte[64 * 1024];
                long total = 0;
                int n;
                while ((n = body.read(buf)) != -1) {
                    total += n;
                    if (total > maxBytes) {
                        throw new IOException("Larger than " + maxBytes / (1024 * 1024) + " MB; refused");
                    }
                    out.write(buf, 0, n);
                }
                ok = true;
            } finally {
                if (!ok) {
                    java.nio.file.Files.deleteIfExists(part);
                }
            }
            java.nio.file.Files.move(part, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            return 200;
        }
    }

    /** Every address the name resolves to must be public; one private answer refuses the host. */
    static void requirePublicAddresses(String host) {
        InetAddress[] all;
        try {
            all = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Unknown host: " + host);
        }
        for (InetAddress a : all) {
            if (!isPublic(a)) {
                throw ApiError.GENERIC_BAD_REQUEST.createException(host + " points into a private network; refused");
            }
        }
    }

    static boolean isPublic(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) {
            return false;
        }
        byte[] b = a.getAddress();
        if (b.length == 4) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            return !(first == 0 || (first == 100 && second >= 64 && second <= 127) // CGNAT, Tailscale
                    || (first == 198 && (second == 18 || second == 19)) || first >= 240);
        }
        int first = b[0] & 0xff;
        return (first & 0xfe) != 0xfc; // fc00::/7 unique local
    }
}
