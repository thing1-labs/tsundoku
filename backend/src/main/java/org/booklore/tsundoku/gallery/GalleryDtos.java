package org.booklore.tsundoku.gallery;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class GalleryDtos {

    private GalleryDtos() {
    }

    /**
     * An integration that can be added. {@code origin}: BUNDLED (shipped inside Tsundoku) or OFFICIAL_LIST (fetched by
     * Refresh). {@code comingSoon}: a source integration this Tsundoku has no code for yet, so it cannot be added.
     */
    public record Available(String id, String name, String version, String kind, String publisher, String summary,
                            String origin, String installedVersion, boolean updateAvailable, boolean comingSoon) {
    }

    /** {@code comingSoon}: added before this Tsundoku had code for it (hl-67n.105.11); it does nothing yet. */
    public record Installed(long id, String manifestId, String name, String version, String kind, boolean official,
                            boolean enabled, String tokenHint, Instant lastCheckIn, Instant installedAt, boolean comingSoon) {
    }

    public record Gallery(boolean allowUnofficial, Instant refreshedAt, String refreshedFrom,
                          List<Available> available, List<Installed> installed) {
    }

    /** What the admin sees before pressing Add or Update. {@code changes} is empty for a new integration. */
    public record Preview(GalleryManifest manifest, String sha256, boolean official, String installedVersion,
                          List<String> changes) {
    }

    /** One integration's panel. Secrets are never sent back: only whether each one is set. */
    public record Detail(Installed integration, GalleryManifest manifest, Map<String, Object> values,
                         Map<String, Boolean> secretsSet, Map<String, Boolean> sources, String compose) {
    }

    /** The answer to Add: the panel, plus a service's token, shown this once, with the compose snippet filled in. */
    public record Added(Detail detail, String token, String composeWithToken) {
    }

    /**
     * A save from the panel. {@code values}: only the keys sent change. {@code secrets}: null or absent
     * keeps the stored value, "" clears it. {@code sources}: source switches.
     */
    public record SettingsUpdate(Map<String, Object> values, Map<String, String> secrets, Map<String, Boolean> sources) {
    }

    public record Enabled(boolean enabled) {
    }

    public record AllowUnofficial(boolean allow) {
    }

    /** For a service integration, fetched with its own token. */
    public record ServiceSettings(String integration, String version, Map<String, Object> values,
                                  Map<String, String> secrets) {
    }
}
