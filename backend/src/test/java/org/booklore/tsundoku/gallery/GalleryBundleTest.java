package org.booklore.tsundoku.gallery;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The shipped list must match the shipped files: a manifest edited without updating index.json
 * would be refused at Add with a checksum error (hl-67n.105). Fix: recompute the sha256 in index.json.
 */
class GalleryBundleTest {

    private final ObjectMapper json = JsonMapper.builder().build();

    @Test
    void everyEntryMatchesItsFile() throws IOException {
        GalleryIndex index = json.readValue(new ClassPathResource("tsundoku/integrations/index.json").getContentAsByteArray(), GalleryIndex.class);
        assertThat(index.integrations()).hasSize(3);
        for (GalleryIndex.Entry e : index.integrations()) {
            byte[] b = new ClassPathResource("tsundoku/integrations/" + e.manifest()).getContentAsByteArray();
            assertThat(GalleryService.sha256(b)).as(e.id()).isEqualTo(e.sha256());
            GalleryManifest m = ManifestValidator.parse(b);
            assertThat(m.id()).isEqualTo(e.id());
            assertThat(m.version()).isEqualTo(e.version());
            assertThat(m.kind()).isEqualTo(e.kind());
        }
    }
}
