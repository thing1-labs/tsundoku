package org.booklore.tsundoku.catalog;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Replies shaped as ComicVine documents them (api/documentation), trimmed to the fields we ask for. */
class ComicVineMapperTest {

    static final String VOLUME = """
            {"status_code":1,"error":"OK","results":{"id":12345,"name":"Adventure Time","start_year":"2012",
             "count_of_issues":75,"publisher":{"id":1,"name":"BOOM! Studios"},
             "site_detail_url":"https://comicvine.gamespot.com/adventure-time/4050-12345/"}}""";
    static final String ISSUES = """
            {"status_code":1,"error":"OK","number_of_total_results":4,"results":[
             {"id":3,"issue_number":"10","name":null,"cover_date":"2012-12-01","image":{"medium_url":"https://img/10.jpg"}},
             {"id":4,"issue_number":"1.MU","name":"","cover_date":null},
             {"id":2,"issue_number":"2","name":"Second","cover_date":"2012-03-01"},
             {"id":1,"issue_number":"1","name":null,"cover_date":"2012-02-01",
              "site_detail_url":"https://comicvine.gamespot.com/adventure-time-1/4000-1/"}]}""";

    private static JsonNode json(String s) {
        return JsonMapper.builder().build().readTree(s);
    }

    @Test
    void aVolumeIsASeriesWithPublisherAndYearToTellItApart() {
        Catalog.Series s = ComicVineMapper.series(json(VOLUME).path("results"));
        assertThat(s.id()).isEqualTo("comicvine:4050-12345");
        assertThat(s.name()).isEqualTo("Adventure Time");
        assertThat(s.authorName()).isEqualTo("BOOM! Studios, 2012");
        assertThat(s.booksCount()).isEqualTo(75);
    }

    @Test
    void issuesBecomeBooksInIssueOrder() {
        List<JsonNode> issues = new ArrayList<>();
        json(ISSUES).path("results").forEach(issues::add);
        Catalog.SeriesDetail d = ComicVineMapper.detail(json(VOLUME).path("results"), issues);

        assertThat(d.entries()).extracting(Catalog.SeriesEntry::position).containsExactly(1f, 2f, 10f, null);
        Catalog.Book first = d.entries().getFirst().book();
        assertThat(first.id()).isEqualTo("comicvine:4000-1");
        assertThat(first.releaseYear()).isEqualTo(2012);
        assertThat(first.series()).singleElement().satisfies(r -> {
            assertThat(r.id()).isEqualTo("comicvine:4050-12345");
            assertThat(r.position()).isEqualTo(1f);
        });
        assertThat(d.entries().get(2).book().imageUrl()).isEqualTo("https://img/10.jpg");
    }

    @Test
    void volumeIdsAreRecognised() {
        assertThat(ComicVineMapper.volumeId("comicvine:4050-12345")).hasValue(12345);
        assertThat(ComicVineMapper.volumeId("comicvine:4000-12345")).isEmpty();
        assertThat(ComicVineMapper.volumeId("hardcover:12345")).isEmpty();
        assertThat(ComicVineMapper.isComicVine("comicvine:4000-1")).isTrue();
    }

    @Test
    void onlyOneVolumeThatFitsIsPicked() {
        var big = new Catalog.Series("comicvine:4050-1", "Adventure Time", "BOOM! Studios, 2012", 75, 75, null);
        var small = new Catalog.Series("comicvine:4050-2", "Adventure Time", "BOOM! Studios, 2020", 5, 5, null);
        var other = new Catalog.Series("comicvine:4050-3", "Adventure Time Comics", null, 25, 25, null);

        assertThat(ComicVineMapper.pick("Adventure Time", 42f, List.of(big, small, other))).contains(big);
        assertThat(ComicVineMapper.pick("Adventure Time", 3f, List.of(big, small, other))).isEmpty();
        assertThat(ComicVineMapper.pick("Lobster Johnson", null, List.of(big, small))).isEmpty();
    }
}
