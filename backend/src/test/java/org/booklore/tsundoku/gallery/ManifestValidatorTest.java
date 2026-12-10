package org.booklore.tsundoku.gallery;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** hl-67n.105: the rules every manifest meets, official or not. */
class ManifestValidatorTest {

    private static final String SOURCE = """
            {"schema":1,"id":"demo-source","name":"Demo","version":"1.0.0","kind":"source",
             "contacts":["books.example.org"],"scopes":["library:add"],
             "library":{"defaultName":"Demo","formats":["EBOOK"]},
             "settings":[{"key":"limit","type":"int","label":"Limit","min":1,"max":5,"default":3}],
             "sources":[{"id":"one","name":"One","protocol":"GUTENBERG_CATALOG","url":"https://books.example.org/catalog.csv"}]}
            """;

    private static GalleryManifest parse(String s) {
        return ManifestValidator.parse(s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void aSensibleManifestPasses() {
        assertThat(parse(SOURCE).id()).isEqualTo("demo-source");
    }

    @Test
    void theBundledManifestsPass() throws IOException {
        for (String id : new String[]{"tsumu", "public-domain-ebooks", "public-domain-audiobooks"}) {
            byte[] b = new ClassPathResource("tsundoku/integrations/" + id + "/tsundoku-integration.json").getContentAsByteArray();
            assertThat(ManifestValidator.parse(b).id()).isEqualTo(id);
        }
    }

    @Test
    void unknownFieldsAreRefused() {
        assertThatThrownBy(() -> parse(SOURCE.replace("\"schema\":1,", "\"schema\":1,\"script\":\"rm -rf /\",")))
                .hasMessageContaining("Not a valid manifest");
    }

    @Test
    void urlsMustBeHttpsAndOnADeclaredHost() {
        assertThatThrownBy(() -> parse(SOURCE.replace("https://books.example.org/catalog.csv", "http://books.example.org/c.csv")))
                .hasMessageContaining("only https");
        assertThatThrownBy(() -> parse(SOURCE.replace("https://books.example.org/catalog.csv", "https://other.example.org/c.csv")))
                .hasMessageContaining("not listed in contacts");
    }

    @Test
    void nothingOnTheAdminsOwnNetwork() {
        for (String host : new String[]{"192.168.1.20", "localhost", "nas.local", "router.lan", "files.home.arpa", "10.0.0.1"}) {
            assertThatThrownBy(() -> parse(SOURCE.replace("books.example.org\"]", host + "\"]")))
                    .as(host).hasMessageContaining("not a public host name");
        }
    }

    @Test
    void onlyBuiltInProtocols() {
        assertThatThrownBy(() -> parse(SOURCE.replace("GUTENBERG_CATALOG", "SHELL")))
                .hasMessageContaining("unknown protocol SHELL");
    }

    @Test
    void settingsAreChecked() {
        assertThatThrownBy(() -> parse(SOURCE.replace("\"default\":3", "\"default\":9")))
                .hasMessageContaining("the default does not fit");
        assertThatThrownBy(() -> parse(SOURCE.replace("\"type\":\"int\"", "\"type\":\"code\"")))
                .hasMessageContaining("unknown type code");
    }

    @Test
    void sizeIsLimited() {
        byte[] big = new byte[ManifestValidator.MAX_BYTES + 1];
        assertThatThrownBy(() -> ManifestValidator.parse(big)).hasMessageContaining("larger than 64 KB");
    }
}
