package org.booklore.tsundoku.discovery;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LanguageFilterTest {

    @Test
    void languageCodesAreCutToTheLanguageAndLowerCased() {
        assertThat(LanguageFilter.normalize("en-US")).isEqualTo("en");
        assertThat(LanguageFilter.normalize(" EN ")).isEqualTo("en");
        assertThat(LanguageFilter.normalize("pt_BR")).isEqualTo("pt");
        assertThat(LanguageFilter.normalize("haw")).isEqualTo("haw");
    }

    @Test
    void anythingThatIsNotALanguageCodeIsIgnored() {
        assertThat(LanguageFilter.normalize(null)).isNull();
        assertThat(LanguageFilter.normalize("")).isNull();
        assertThat(LanguageFilter.normalize("English")).isNull();
        assertThat(LanguageFilter.normalize("e1")).isNull();
    }

    @Test
    void withoutAUserOrARequestChoiceItIsEnglishWithTheFilterOn() {
        LanguageFilter f = LanguageFilter.of(null, null, null);
        assertThat(f.language()).isEqualTo("en");
        assertThat(f.international()).isFalse();
    }
}
