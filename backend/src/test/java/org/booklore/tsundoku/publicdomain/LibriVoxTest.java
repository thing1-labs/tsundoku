package org.booklore.tsundoku.publicdomain;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** hl-67n.105.5: LibriVox's catalogue and its Internet Archive files, in the shapes the live APIs gave on 12-09. */
class LibriVoxTest {

    private final ObjectMapper json = JsonMapper.builder().build();

    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static final String METADATA = """
            {"server":"dn601303.us.archive.org","dir":"/0/items/pride_and_prejudice_librivox","files":[
              {"name":"prideandprejudice_04-05_austen.mp3","format":"VBR MP3","size":"13848984"},
              {"name":"prideandprejudice_01-03_austen.mp3","format":"VBR MP3","size":"18129230"},
              {"name":"prideandprejudice_01-03_austen_64kb.mp3","format":"64Kbps MP3","size":"9064064"},
              {"name":"prideandprejudice_04-05_austen_64kb.mp3","format":"64Kbps MP3","size":"6923840"},
              {"name":"../../escape_64kb.mp3","format":"64Kbps MP3","size":"1"},
              {"name":"prideandprejudice_01-03_austen.ogg","format":"Ogg Vorbis","size":"1"},
              {"name":"cover.jpg","format":"JPEG","size":"1"}]}""";

    @Test
    void aCataloguePageBecomesBooksWithLanguageCodes() {
        byte[] body = b("""
                {"books":[
                  {"id":"253","title":"Pride  and Prejudice","language":"English","totaltimesecs":47204,
                   "authors":[{"first_name":"Jane","last_name":"Austen"}]},
                  {"id":"86","title":"Emma","language":"Ancient Greek","totaltimesecs":0,
                   "authors":[{"first_name":"Jane","last_name":"Austen"},{"first_name":"","last_name":"Anonymous"}]},
                  {"id":"x","title":"Not a LibriVox id"},
                  {"id":"7","title":"  "}]}""");
        assertThat(LibriVox.books(json, body)).containsExactly(
                new LibriVox.Book("253", "Pride and Prejudice", "Jane Austen", "en", 47204),
                new LibriVox.Book("86", "Emma", "Jane Austen, Anonymous", "grc", 0));
        assertThat(LibriVox.language("Klingon")).isEqualTo("klingon");
    }

    @Test
    void aBookNamesItsInternetArchiveItem() {
        assertThat(LibriVox.identifier(json, b("""
                {"books":[{"id":"253","url_iarchive":"https://www.archive.org/details/pride_and_prejudice_librivox","totaltimesecs":47204}]}""")))
                .contains("pride_and_prejudice_librivox");
        assertThat(LibriVox.seconds(json, b("{\"books\":[{\"totaltimesecs\":47204}]}"))).isEqualTo(47204);
        assertThat(LibriVox.identifier(json, b("{\"books\":[{\"url_iarchive\":\"https://www.archive.org/details/../x y\"}]}"))).isEmpty();
        // 12 Creepy Tales (6547): no url_iarchive at all, only the zip link with its spaces
        assertThat(LibriVox.identifier(json, b("""
                {"books":[{"id":"6547","url_zip_file":"https://archive.org/compress/12_creepytales_1206_librivox/formats=64KBPS MP3&file=/12_creepytales_1206_librivox.zip"}]}""")))
                .contains("12_creepytales_1206_librivox");
        assertThat(LibriVox.identifier(json, b("{\"books\":[{\"url_zip_file\":\"https://evil.example/compress/x/\"}]}"))).isEmpty();
        assertThat(LibriVox.identifier(json, b("{\"books\":[{\"url_iarchive\":\"\"}]}"))).isEmpty();
    }

    @Test
    void theFileServerMustBeAnArchiveOrgHost() {
        assertThat(LibriVox.server(json, b(METADATA))).contains("dn601303.us.archive.org");
        assertThat(LibriVox.dir(json, b(METADATA))).isEqualTo("/0/items/pride_and_prejudice_librivox");
        assertThat(LibriVox.server(json, b("{\"server\":\"evil.example.org\"}"))).isEmpty();
        assertThat(LibriVox.server(json, b("{\"server\":\"ia1.us.archive.org.evil.example\"}"))).isEmpty();
        assertThat(LibriVox.dir(json, b("{\"dir\":\"/0/items/../../etc\"}"))).isEmpty();
    }

    @Test
    void tracksComeInTheChosenQualityInOrderAndNeverAsPaths() {
        assertThat(LibriVox.tracks(json, b(METADATA), "64kb")).extracting(LibriVox.Track::name)
                .containsExactly("prideandprejudice_01-03_austen_64kb.mp3", "prideandprejudice_04-05_austen_64kb.mp3");
        assertThat(LibriVox.tracks(json, b(METADATA), "128kb")).extracting(LibriVox.Track::name)
                .containsExactly("prideandprejudice_01-03_austen.mp3", "prideandprejudice_04-05_austen.mp3");
        assertThat(LibriVox.tracks(json, b(METADATA), "64kb").getFirst().size()).isEqualTo(9064064);
    }

    @Test
    void with128KbpsCopiesTheVbrOnesAreNotFetchedToo() {
        byte[] both = b("""
                {"files":[{"name":"a.mp3","format":"VBR MP3","size":"1"},{"name":"a_128kb.mp3","format":"128Kbps MP3","size":"1"}]}""");
        assertThat(LibriVox.tracks(json, both, "128kb")).extracting(LibriVox.Track::name).containsExactly("a_128kb.mp3");
    }

    @Test
    void mp3sAreRecognisedByTagOrFrameSync() {
        assertThat(PublicDomainService.isMp3(b("ID3"))).isTrue();
        assertThat(PublicDomainService.isMp3(new byte[]{(byte) 0xFF, (byte) 0xFB, 0})).isTrue();
        assertThat(PublicDomainService.isMp3(b("<ht"))).isFalse();
        assertThat(PublicDomainService.isMp3(new byte[0])).isFalse();
    }

    @Test
    void anAudiobookFolderIsNamedLikeTheEbooks() {
        assertThat(PublicDomainService.fileStem("Jane Austen", "Pride and Prejudice", "lv253"))
                .isEqualTo("Jane Austen - Pride and Prejudice (lv253)");
        assertThat(LibriVox.pageUrl(500)).startsWith("https://librivox.org/api/feed/audiobooks?format=json&limit=500&offset=500&fields=");
    }
}
