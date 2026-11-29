package org.booklore.tsundoku.security;

import org.booklore.model.dto.KoreaderUser;
import org.booklore.util.Md5Util;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** hl-67n.14: the KOReader settings page never receives the password or its MD5 (which is enough to sync as the user). */
class KoreaderUserJsonTest {

    @Test
    void neitherThePasswordNorItsMd5GoToTheBrowser() {
        String md5 = Md5Util.md5Hex("secret123");
        String json = JsonMapper.builder().build()
                .writeValueAsString(new KoreaderUser(1L, "reader", "secret123", md5, true));

        assertThat(json).contains("\"username\":\"reader\"").doesNotContain("secret123").doesNotContain(md5)
                .doesNotContain("password");
    }
}
