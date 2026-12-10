package org.booklore.tsundoku.gallery;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** hl-67n.105: settings merging, update diffs, versions, the network guard and secret sealing. */
class GalleryLogicTest {

    private static GalleryManifest manifest(String settings, String sources) {
        return ManifestValidator.parse(("""
                {"schema":1,"id":"demo","name":"Demo","version":"1.0.0","kind":"source","contacts":["a.example.org"],
                 "library":{"defaultName":"D","formats":["EBOOK"]},"settings":[%s],"sources":[%s]}
                """.formatted(settings, sources)).getBytes(StandardCharsets.UTF_8));
    }

    private static final String ONE = "{\"id\":\"one\",\"name\":\"One\",\"protocol\":\"LIBRIVOX\",\"url\":\"https://a.example.org/x\"}";
    private static final String HELD = "{\"id\":\"held\",\"name\":\"Held\",\"protocol\":\"WIKISOURCE\",\"url\":\"https://a.example.org/y\",\"placeholder\":true}";

    @Test
    void aSourceWithoutCodeInThisTsundokuIsComingSoon() { // hl-67n.105.11
        assertThat(GalleryService.comingSoon("source", "public-domain-ebooks")).isFalse();
        assertThat(GalleryService.comingSoon("source", "public-domain-audiobooks")).as("built in hl-67n.105.5").isFalse();
        assertThat(GalleryService.comingSoon("source", "someone-elses-source")).isTrue();
        assertThat(GalleryService.comingSoon("service", "tsumu")).as("a service runs on its own").isFalse();
    }

    @Test
    void defaultsSwitchSourcesOnExceptPlaceholders() {
        GalleryManifest m = manifest("{\"key\":\"limit\",\"type\":\"int\",\"label\":\"L\",\"default\":3}", ONE + "," + HELD);
        Map<String, Object> d = GalleryService.defaults(m);
        assertThat(d).containsEntry("limit", 3);
        assertThat(GalleryService.sourceSwitches(m, d)).containsEntry("one", true).containsEntry("held", false);
    }

    @Test
    void anUpdateKeepsValuesThatStillFit() {
        GalleryManifest m = manifest("{\"key\":\"limit\",\"type\":\"int\",\"label\":\"L\",\"min\":1,\"max\":5}", ONE);
        Map<String, Object> kept = GalleryService.keepFitting(m, Map.of("limit", 9, "gone", "x"));
        assertThat(kept).doesNotContainKeys("limit", "gone");
        assertThat(GalleryService.keepFitting(m, Map.of("limit", 4))).containsEntry("limit", 4);
    }

    @Test
    void changesListWhatAnAdminShouldSee() {
        GalleryManifest a = manifest("", ONE);
        GalleryManifest b = ManifestValidator.parse(("""
                {"schema":1,"id":"demo","name":"Demo","version":"1.1.0","kind":"source","contacts":["a.example.org","b.example.org"],
                 "scopes":["library:add"],"library":{"defaultName":"D","formats":["EBOOK"]},"sources":[%s]}
                """.formatted(ONE)).getBytes(StandardCharsets.UTF_8));
        assertThat(GalleryService.changes(a, b)).containsExactly("Contacts added: b.example.org", "Permissions added: library:add");
    }

    @Test
    void versionsCompareByNumber() {
        assertThat(GalleryService.newer("1.10.0", "1.9.9")).isTrue();
        assertThat(GalleryService.newer("1.0.0", "1.0.0")).isFalse();
    }

    @Test
    void privateAddressesAreRefused() throws UnknownHostException {
        for (String ip : new String[]{"10.0.0.1", "192.168.1.20", "172.16.0.1", "100.100.100.100", "127.0.0.1", "169.254.1.1", "0.0.0.0", "::1", "fd00::1"}) {
            assertThat(SafeFetcher.isPublic(InetAddress.getByName(ip))).as(ip).isFalse();
        }
        assertThat(SafeFetcher.isPublic(InetAddress.getByName("140.82.112.3"))).isTrue();
    }

    @Test
    void secretsRoundTripAndNeedTheSameKey() throws Exception {
        Path dir = Files.createTempDirectory("secretbox");
        SecretBox box = new SecretBox(dir.resolve("k/integration-secrets.key"));
        String sealed = box.seal("hunter2");
        assertThat(sealed).startsWith("v1:").doesNotContain("hunter2");
        assertThat(box.seal("hunter2")).isNotEqualTo(sealed);
        assertThat(box.open(sealed)).isEqualTo("hunter2");
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve("k/integration-secrets.key")))).isEqualTo("rw-------");

        SecretBox other = new SecretBox(Files.createTempDirectory("secretbox2").resolve("key"));
        assertThatThrownBy(() -> other.open(sealed)).isInstanceOf(java.security.GeneralSecurityException.class);
    }
}
