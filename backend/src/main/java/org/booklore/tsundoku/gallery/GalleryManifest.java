package org.booklore.tsundoku.gallery;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * An integration's manifest ({@code tsundoku-integration.json}), hl-67n.105. It describes; it never
 * carries code. A source integration names catalogues that Tsundoku reads with its own built-in code
 * per {@link SourceProtocol}; a service integration is a separate program that fetches its settings
 * from Tsundoku with its own token. {@link ManifestValidator} checks every manifest, official or not.
 */
public record GalleryManifest(
        int schema,
        String id,
        String name,
        String version,
        String kind,
        String publisher,
        String description,
        String homepage,
        List<String> contacts,
        List<String> scopes,
        LibrarySpec library,
        List<SettingSpec> settings,
        List<SourceSpec> sources,
        ServiceSpec service) {

    public static final String SOURCE = "source";
    public static final String SERVICE = "service";

    public boolean isService() {
        return SERVICE.equals(kind);
    }

    /** The library a source integration adds books to. */
    public record LibrarySpec(String defaultName, List<String> formats) {
    }

    /**
     * One field of the integration's panel. Types: bool, int (min/max), string, enum (options),
     * secret (stored encrypted, never sent back to the browser), path, library.
     */
    public record SettingSpec(
            String key,
            String type,
            String label,
            String help,
            @JsonProperty("default") Object defaultValue,
            Boolean optional,
            Integer min,
            Integer max,
            List<String> options) {
    }

    /**
     * A catalogue a source integration reads. A placeholder is listed but cannot be switched on.
     * {@code beta}: built but not seen working end to end; shown as such and best left off by default
     * (Standard Ebooks: nobody here has a Patrons Circle login to try its downloads, Jarod 12-08).
     */
    public record SourceSpec(
            String id,
            String name,
            String protocol,
            String url,
            Boolean enabledByDefault,
            Boolean placeholder,
            String note,
            Boolean beta) {
    }

    /**
     * How a service integration runs. {@code compose} is a snippet the panel shows with
     * {@code ${TSUNDOKU_URL}} and {@code ${TSUNDOKU_TOKEN}} filled in.
     */
    public record ServiceSpec(String image, Integer memoryMb, Integer imageMb, String compose) {
    }
}
