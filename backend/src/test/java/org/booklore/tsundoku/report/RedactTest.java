package org.booklore.tsundoku.report;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RedactTest {

    @Test
    void tokensKeysAndPasswordsAreHidden() {
        String jwt = "eyJhbGciOiJIUzI1NiJ9" + ".eyJzdWIiOiJjbGF1ZGUifQ" + ".c2lnbmF0dXJl";
        assertThat(Redact.text("GET /api/v1/media/book/2/cover?token=" + jwt)).doesNotContain("eyJ").contains("[query hidden]");
        assertThat(Redact.text("Authorization: Bearer abcdefgh12345678")).doesNotContain("abcdefgh12345678");
        assertThat(Redact.text("Hardcover failed: apikey=s3cr3tvalue123 at x")).doesNotContain("s3cr3tvalue123");
        assertThat(Redact.text("{\"password\": \"hunter22\"}")).doesNotContain("hunter22");
        assertThat(Redact.text("token " + jwt)).isEqualTo("token [token]");
    }

    @Test
    void emailsAddressesAndQueryStringsAreHidden() {
        assertThat(Redact.text("mail to reader@example.org failed")).isEqualTo("mail to [email] failed");
        assertThat(Redact.text("connect to 192.168.1.20:6060 refused")).isEqualTo("connect to 192.168.x.x:6060 refused");
        assertThat(Redact.text("fetch https://api.example.com/v1/search?q=dune&key=abc failed"))
                .isEqualTo("fetch https://api.example.com/v1/search?[query hidden] failed");
    }

    @Test
    void ordinaryTextIsLeftAlone() {
        String line = "Metadata fetch: ignoring GoodReads result 'Believe Me' for book 116: no author in common";
        assertThat(Redact.text(line)).isEqualTo(line);
        assertThat(Redact.text(null)).isNull();
    }
}
