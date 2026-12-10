package org.booklore.tsundoku.gallery;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.ApiError;
import org.booklore.model.enums.AuditAction;
import org.booklore.service.audit.AuditService;
import org.booklore.tsundoku.gallery.GalleryDtos.Added;
import org.booklore.tsundoku.gallery.GalleryDtos.Available;
import org.booklore.tsundoku.gallery.GalleryDtos.Detail;
import org.booklore.tsundoku.gallery.GalleryDtos.Gallery;
import org.booklore.tsundoku.gallery.GalleryDtos.Installed;
import org.booklore.tsundoku.gallery.GalleryDtos.Preview;
import org.booklore.tsundoku.gallery.GalleryDtos.ServiceSettings;
import org.booklore.tsundoku.gallery.GalleryDtos.SettingsUpdate;
import org.booklore.tsundoku.gallery.GalleryManifest.SettingSpec;
import org.booklore.tsundoku.gallery.GalleryManifest.SourceSpec;
import org.booklore.tsundoku.integration.IntegrationDtos.CreatedIntegration;
import org.booklore.tsundoku.integration.IntegrationEntity;
import org.booklore.tsundoku.integration.IntegrationRepository;
import org.booklore.tsundoku.integration.IntegrationService;
import org.booklore.tsundoku.state.TsundokuState;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * The integrations gallery (hl-67n.105, design in docs/integrations-gallery.md). Outbound fetches run
 * outside any transaction (the pool has 5 connections); writes go through {@link TransactionTemplate}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GalleryService {

    static final String ALLOW_UNOFFICIAL = "gallery.allow_unofficial";
    static final String BUNDLED_DIR = "tsundoku/integrations/";
    static final int MAX_INDEX_BYTES = 256 * 1024;
    static final String SOURCES_KEY = "__sources";

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() {
    };

    private final InstalledIntegrationRepository installed;
    private final IntegrationService integrations;
    private final IntegrationRepository tokens;
    private final AuthenticationService auth;
    private final AuditService audit;
    private final TsundokuState state;
    private final SecretBox secrets;
    private final SafeFetcher fetcher;
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock = Clock.systemUTC();

    @Value("${tsundoku.gallery.index-url:https://raw.githubusercontent.com/thing1-labs/tsundoku/main/backend/src/main/resources/tsundoku/integrations/index.json}")
    private String officialIndexUrl;

    /**
     * Source integrations run inside Tsundoku, so each needs code here; a service runs on its own. The official list
     * named the audiobook one before its code existed, and adding it changed nothing (hl-67n.105.11). Add an id
     * here when its code lands.
     */
    static final Set<String> SOURCES_BUILT = Set.of("public-domain-ebooks", "public-domain-audiobooks");

    static boolean comingSoon(String kind, String manifestId) {
        return "source".equals(kind) && !SOURCES_BUILT.contains(manifestId);
    }

    // ---- the list ------------------------------------------------------------------------------

    public Gallery gallery() {
        Map<String, Candidate> candidates = candidates();
        Map<String, InstalledIntegrationEntity> byManifest = new TreeMap<>();
        installed.findAll().forEach(e -> byManifest.put(e.getManifestId(), e));
        List<Available> available = candidates.values().stream()
                .sorted(Comparator.comparing(c -> c.entry().name().toLowerCase()))
                .map(c -> {
                    InstalledIntegrationEntity i = byManifest.get(c.entry().id());
                    String have = i == null ? null : i.getVersion();
                    return new Available(c.entry().id(), c.entry().name(), c.entry().version(), c.entry().kind(),
                            c.entry().publisher(), c.entry().summary(), c.origin(), have,
                            have != null && i.isOfficial() && newer(c.entry().version(), have),
                            comingSoon(c.entry().kind(), c.entry().id()));
                }).toList();
        Optional<StoredIndex> stored = storedIndex();
        return new Gallery(allowUnofficial(), stored.map(StoredIndex::fetchedAt).orElse(null),
                stored.map(StoredIndex::sourceUrl).orElse(null), available,
                byManifest.values().stream().map(this::view).toList());
    }

    /** Fetches the official list. Not in a transaction: the fetch can take seconds. */
    public Gallery refresh() {
        byte[] bytes = fetcher.get(officialIndexUrl, MAX_INDEX_BYTES);
        GalleryIndex index = parseIndex(bytes);
        tx.executeWithoutResult(s -> {
            jdbc.update("DELETE FROM tsundoku_gallery_index");
            jdbc.update("INSERT INTO tsundoku_gallery_index (id, index_json, source_url, fetched_at) VALUES (1, ?, ?, ?)",
                    new String(bytes, StandardCharsets.UTF_8), officialIndexUrl, Timestamp.from(clock.instant()));
        });
        log.info("Gallery: official list refreshed from {} ({} integrations)", officialIndexUrl, index.integrations().size());
        return gallery();
    }

    public boolean allowUnofficial() {
        return state.get(ALLOW_UNOFFICIAL).map(Boolean::parseBoolean).orElse(false);
    }

    public Gallery setAllowUnofficial(boolean allow) {
        state.set(ALLOW_UNOFFICIAL, Boolean.toString(allow));
        audit.log(AuditAction.SETTINGS_UPDATED, "Gallery", null, "Unofficial integrations " + (allow ? "allowed" : "not allowed"));
        return gallery();
    }

    // ---- preview and add ------------------------------------------------------------------------

    public Preview preview(String manifestId) {
        Loaded l = loadOfficial(manifestId);
        Optional<InstalledIntegrationEntity> have = installed.findByManifestId(manifestId);
        return new Preview(l.manifest(), l.sha256(), true, have.map(InstalledIntegrationEntity::getVersion).orElse(null),
                have.map(i -> changes(manifestOf(i), l.manifest())).orElse(List.of()));
    }

    public Preview previewFile(byte[] bytes) {
        GalleryManifest m = ManifestValidator.parse(bytes);
        Optional<InstalledIntegrationEntity> have = installed.findByManifestId(m.id());
        return new Preview(m, sha256(bytes), false, have.map(InstalledIntegrationEntity::getVersion).orElse(null),
                have.map(i -> changes(manifestOf(i), m)).orElse(List.of()));
    }

    public Added add(String manifestId) {
        Loaded l = loadOfficial(manifestId);
        return addLoaded(l.manifest(), l.bytes(), true);
    }

    public Added addFile(byte[] bytes) {
        if (!allowUnofficial()) {
            throw ApiError.FORBIDDEN.createException("Unofficial integrations are switched off (Settings -> Integrations -> Gallery)");
        }
        return addLoaded(ManifestValidator.parse(bytes), bytes, false);
    }

    private Added addLoaded(GalleryManifest m, byte[] bytes, boolean official) {
        if (installed.findByManifestId(m.id()).isPresent()) {
            throw ApiError.GENERIC_BAD_REQUEST.createException(m.name() + " is already added; use Update");
        }
        if (comingSoon(m.kind(), m.id())) {
            throw ApiError.GENERIC_BAD_REQUEST.createException(m.name() + " is not built into this Tsundoku yet");
        }
        Long userId = auth.getAuthenticatedUser().getId();
        // the token first: if the insert then fails, the unused token is revoked below
        CreatedIntegration token = m.isService() ? integrations.create(m.name()) : null;
        InstalledIntegrationEntity e;
        try {
            e = tx.execute(s -> {
                Instant now = clock.instant();
                return installed.save(InstalledIntegrationEntity.builder()
                        .manifestId(m.id()).name(m.name()).version(m.version()).kind(m.kind()).official(official)
                        .manifestJson(new String(bytes, StandardCharsets.UTF_8)).manifestSha256(sha256(bytes))
                        .settingsJson(write(defaults(m))).secretsBlob(null).enabled(true)
                        .integrationId(token == null ? null : token.integration().id())
                        .installedBy(userId).installedAt(now).updatedAt(now).build());
            });
        } catch (RuntimeException ex) {
            if (token != null) integrations.revoke(token.integration().id());
            throw ex;
        }
        audit.log(AuditAction.INTEGRATION_ADDED, "Integration", e.getId(),
                "Integration added: " + m.name() + " " + m.version() + (official ? "" : " (unofficial)"));
        Detail d = detail(e);
        String filled = token == null || d.compose() == null ? null : d.compose().replace("${TSUNDOKU_TOKEN}", token.token());
        return new Added(d, token == null ? null : token.token(), filled);
    }

    /** Replaces an added integration's manifest with the official list's newer one, keeping its settings. */
    public Detail update(long id) {
        InstalledIntegrationEntity e = find(id);
        if (!e.isOfficial()) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("An unofficial integration is updated by removing it and adding the new file");
        }
        Loaded l = loadOfficial(e.getManifestId());
        if (!newer(l.manifest().version(), e.getVersion())) {
            throw ApiError.GENERIC_BAD_REQUEST.createException(e.getName() + " is already at " + e.getVersion());
        }
        GalleryManifest m = l.manifest();
        Map<String, Object> kept = keepFitting(m, read(e.getSettingsJson()));
        Map<String, String> oldSecrets = openSecrets(e);
        Set<String> secretKeys = secretKeys(m);
        oldSecrets.keySet().retainAll(secretKeys);
        String from = e.getVersion();
        tx.executeWithoutResult(s -> {
            InstalledIntegrationEntity row = find(id);
            row.setVersion(m.version());
            row.setName(m.name());
            row.setManifestJson(new String(l.bytes(), StandardCharsets.UTF_8));
            row.setManifestSha256(l.sha256());
            row.setSettingsJson(write(kept));
            row.setSecretsBlob(oldSecrets.isEmpty() ? null : secrets.seal(write(oldSecrets)));
            row.setUpdatedAt(clock.instant());
            installed.save(row);
        });
        audit.log(AuditAction.INTEGRATION_SETTINGS_UPDATED, "Integration", id, "Integration updated: " + m.name() + " " + from + " -> " + m.version());
        return detail(find(id));
    }

    public void remove(long id) {
        InstalledIntegrationEntity e = find(id);
        tx.executeWithoutResult(s -> installed.deleteById(id));
        if (e.getIntegrationId() != null) {
            integrations.revoke(e.getIntegrationId());
        }
        audit.log(AuditAction.INTEGRATION_REMOVED, "Integration", id, "Integration removed: " + e.getName());
    }

    // ---- one integration's panel ----------------------------------------------------------------

    public Detail detail(long id) {
        return detail(find(id));
    }

    public Detail saveSettings(long id, SettingsUpdate update) {
        InstalledIntegrationEntity e = find(id);
        GalleryManifest m = manifestOf(e);
        Map<String, SettingSpec> specs = new LinkedHashMap<>();
        for (SettingSpec s : nz(m.settings())) specs.put(s.key(), s);
        Map<String, Object> values = read(e.getSettingsJson());
        List<String> problems = new ArrayList<>();

        if (update.values() != null) {
            update.values().forEach((k, v) -> {
                SettingSpec s = specs.get(k);
                if (s == null || "secret".equals(s.type())) problems.add("unknown setting " + k);
                else if (!SettingValues.fits(s, v)) problems.add(s.label() + ": not a valid value");
                else if (v == null) values.remove(k);
                else values.put(k, v);
            });
        }
        if (update.sources() != null) {
            @SuppressWarnings("unchecked")
            Map<String, Object> switches = (Map<String, Object>) values.computeIfAbsent(SOURCES_KEY, x -> new LinkedHashMap<String, Object>());
            update.sources().forEach((sourceId, on) -> {
                Optional<SourceSpec> src = nz(m.sources()).stream().filter(s -> s.id().equals(sourceId)).findFirst();
                if (src.isEmpty()) problems.add("unknown source " + sourceId);
                else if (Boolean.TRUE.equals(src.get().placeholder()) && Boolean.TRUE.equals(on)) problems.add(src.get().name() + " cannot be switched on yet");
                else switches.put(sourceId, Boolean.TRUE.equals(on));
            });
        }
        Map<String, String> secretValues = openSecrets(e);
        boolean secretsChanged = false;
        if (update.secrets() != null) {
            for (var entry : update.secrets().entrySet()) {
                SettingSpec s = specs.get(entry.getKey());
                if (s == null || !"secret".equals(s.type())) {
                    problems.add("unknown secret " + entry.getKey());
                } else if (entry.getValue() == null) {
                    continue;
                } else if (entry.getValue().isEmpty()) {
                    secretsChanged |= secretValues.remove(entry.getKey()) != null;
                } else if (!SettingValues.fits(s, entry.getValue())) {
                    problems.add(s.label() + ": too long");
                } else {
                    secretValues.put(entry.getKey(), entry.getValue());
                    secretsChanged = true;
                }
            }
        }
        if (!problems.isEmpty()) {
            throw ApiError.GENERIC_BAD_REQUEST.createException(String.join("; ", problems));
        }
        String sealed = secretValues.isEmpty() ? null : secrets.seal(write(secretValues));
        boolean storeSecrets = secretsChanged;
        tx.executeWithoutResult(s -> {
            InstalledIntegrationEntity row = find(id);
            row.setSettingsJson(write(values));
            if (storeSecrets) row.setSecretsBlob(sealed);
            row.setUpdatedAt(clock.instant());
            installed.save(row);
        });
        // names only: never a value, secret or not
        Set<String> changed = new LinkedHashSet<>();
        if (update.values() != null) changed.addAll(update.values().keySet());
        if (storeSecrets) changed.addAll(update.secrets().keySet());
        if (update.sources() != null) update.sources().keySet().forEach(k -> changed.add("source " + k));
        audit.log(AuditAction.INTEGRATION_SETTINGS_UPDATED, "Integration", id, "Integration settings saved: " + e.getName() + " (" + String.join(", ", changed) + ")");
        return detail(find(id));
    }

    public Detail setEnabled(long id, boolean enabled) {
        tx.executeWithoutResult(s -> {
            InstalledIntegrationEntity row = find(id);
            row.setEnabled(enabled);
            row.setUpdatedAt(clock.instant());
            installed.save(row);
        });
        InstalledIntegrationEntity e = find(id);
        audit.log(AuditAction.INTEGRATION_SETTINGS_UPDATED, "Integration", id, "Integration " + (enabled ? "switched on: " : "switched off: ") + e.getName());
        return detail(e);
    }

    /** A new token for a service integration (the old one stops working at once). */
    public Added newToken(long id) {
        InstalledIntegrationEntity e = find(id);
        if (!GalleryManifest.SERVICE.equals(e.getKind())) {
            throw ApiError.GENERIC_BAD_REQUEST.createException(e.getName() + " has no token");
        }
        CreatedIntegration token = integrations.create(e.getName());
        Long old = e.getIntegrationId();
        tx.executeWithoutResult(s -> {
            InstalledIntegrationEntity row = find(id);
            row.setIntegrationId(token.integration().id());
            row.setUpdatedAt(clock.instant());
            installed.save(row);
        });
        if (old != null) integrations.revoke(old);
        Detail d = detail(find(id));
        String filled = d.compose() == null ? null : d.compose().replace("${TSUNDOKU_TOKEN}", token.token());
        return new Added(d, token.token(), filled);
    }

    // ---- for service integrations (their own token) --------------------------------------------

    public ServiceSettings serviceSettings(long integrationTokenId) {
        InstalledIntegrationEntity e = installed.findByIntegrationId(integrationTokenId)
                .orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("This token belongs to no integration added from the gallery"));
        if (!e.isEnabled()) {
            throw ApiError.FORBIDDEN.createException(e.getName() + " is switched off in Tsundoku");
        }
        GalleryManifest m = manifestOf(e);
        Map<String, Object> values = withDefaults(m, read(e.getSettingsJson()));
        values.remove(SOURCES_KEY);
        return new ServiceSettings(e.getName(), e.getVersion(), values, openSecrets(e));
    }

    /** For source integrations' own code (hl-67n.105.4/.5): the switched-on sources, values and secrets. */
    public Optional<RunSettings> runSettings(String manifestId) {
        return installed.findByManifestId(manifestId).filter(InstalledIntegrationEntity::isEnabled).map(e -> {
            GalleryManifest m = manifestOf(e);
            Map<String, Object> values = withDefaults(m, read(e.getSettingsJson()));
            Map<String, Boolean> sources = sourceSwitches(m, values);
            values.remove(SOURCES_KEY);
            return new RunSettings(e.getId(), m, values, openSecrets(e), sources);
        });
    }

    public record RunSettings(long id, GalleryManifest manifest, Map<String, Object> values,
                              Map<String, String> secrets, Map<String, Boolean> sources) {
    }

    // ---- internals -----------------------------------------------------------------------------

    private Detail detail(InstalledIntegrationEntity e) {
        GalleryManifest m = manifestOf(e);
        Map<String, Object> values = withDefaults(m, read(e.getSettingsJson()));
        Map<String, Boolean> sources = sourceSwitches(m, values);
        values.remove(SOURCES_KEY);
        Map<String, String> open = openSecrets(e);
        Map<String, Boolean> set = new LinkedHashMap<>();
        for (String k : secretKeys(m)) set.put(k, open.containsKey(k));
        String compose = m.service() == null ? null : m.service().compose();
        return new Detail(view(e), m, values, set, sources, compose);
    }

    private Installed view(InstalledIntegrationEntity e) {
        Optional<IntegrationEntity> token = e.getIntegrationId() == null ? Optional.empty() : tokens.findById(e.getIntegrationId());
        return new Installed(e.getId(), e.getManifestId(), e.getName(), e.getVersion(), e.getKind(), e.isOfficial(), e.isEnabled(),
                token.map(IntegrationEntity::getTokenHint).orElse(null), token.map(IntegrationEntity::getLastUsedAt).orElse(null),
                e.getInstalledAt(), comingSoon(e.getKind(), e.getManifestId()));
    }

    private InstalledIntegrationEntity find(long id) {
        return installed.findById(id).orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("No such integration"));
    }

    /** Stored manifests are parsed again on every read: a rule added later applies to old rows too. */
    GalleryManifest manifestOf(InstalledIntegrationEntity e) {
        return ManifestValidator.parse(e.getManifestJson().getBytes(StandardCharsets.UTF_8));
    }

    private Map<String, String> openSecrets(InstalledIntegrationEntity e) {
        if (e.getSecretsBlob() == null) return new LinkedHashMap<>();
        try {
            return new LinkedHashMap<>(json.readValue(secrets.open(e.getSecretsBlob()), STRING_MAP));
        } catch (GeneralSecurityException | JacksonException ex) {
            // the key changed (a new data folder): the admin enters them again
            log.warn("Integration {}: stored secrets cannot be opened with the current key; treating them as not set", e.getName());
            return new LinkedHashMap<>();
        }
    }

    static Map<String, Object> defaults(GalleryManifest m) {
        Map<String, Object> v = new LinkedHashMap<>();
        for (SettingSpec s : nz(m.settings())) {
            if (s.defaultValue() != null && !"secret".equals(s.type())) v.put(s.key(), s.defaultValue());
        }
        Map<String, Object> switches = new LinkedHashMap<>();
        for (SourceSpec s : nz(m.sources())) {
            switches.put(s.id(), !Boolean.TRUE.equals(s.placeholder()) && !Boolean.FALSE.equals(s.enabledByDefault()));
        }
        if (!switches.isEmpty()) v.put(SOURCES_KEY, switches);
        return v;
    }

    static Map<String, Object> withDefaults(GalleryManifest m, Map<String, Object> stored) {
        Map<String, Object> v = defaults(m);
        Object storedSwitches = stored.get(SOURCES_KEY);
        v.putAll(stored);
        if (storedSwitches instanceof Map<?, ?> sw && v.get(SOURCES_KEY) instanceof Map<?, ?>) {
            @SuppressWarnings("unchecked")
            Map<String, Object> merged = new LinkedHashMap<>((Map<String, Object>) defaults(m).getOrDefault(SOURCES_KEY, Map.of()));
            sw.forEach((k, val) -> merged.put(String.valueOf(k), val));
            v.put(SOURCES_KEY, merged);
        }
        return v;
    }

    static Map<String, Boolean> sourceSwitches(GalleryManifest m, Map<String, Object> values) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        Object sw = values.get(SOURCES_KEY);
        for (SourceSpec s : nz(m.sources())) {
            boolean on = sw instanceof Map<?, ?> map && Boolean.TRUE.equals(map.get(s.id()));
            out.put(s.id(), on && !Boolean.TRUE.equals(s.placeholder()));
        }
        return out;
    }

    /** Settings that still exist and still fit after an update; source switches for sources that remain. */
    static Map<String, Object> keepFitting(GalleryManifest m, Map<String, Object> old) {
        Map<String, Object> kept = new LinkedHashMap<>();
        for (SettingSpec s : nz(m.settings())) {
            Object v = old.get(s.key());
            if (v != null && !"secret".equals(s.type()) && SettingValues.fits(s, v)) kept.put(s.key(), v);
        }
        if (old.get(SOURCES_KEY) instanceof Map<?, ?> sw) {
            Map<String, Object> switches = new LinkedHashMap<>();
            for (SourceSpec s : nz(m.sources())) {
                if (sw.containsKey(s.id())) switches.put(s.id(), Boolean.TRUE.equals(sw.get(s.id())));
            }
            kept.put(SOURCES_KEY, switches);
        }
        return kept;
    }

    static Set<String> secretKeys(GalleryManifest m) {
        Set<String> keys = new LinkedHashSet<>();
        for (SettingSpec s : nz(m.settings())) if ("secret".equals(s.type())) keys.add(s.key());
        return keys;
    }

    /** What an update changes that an admin should look at before accepting it. */
    static List<String> changes(GalleryManifest from, GalleryManifest to) {
        List<String> out = new ArrayList<>();
        diff(out, "Contacts", nz(from.contacts()), nz(to.contacts()));
        diff(out, "Permissions", nz(from.scopes()), nz(to.scopes()));
        diff(out, "Settings", nz(from.settings()).stream().map(SettingSpec::key).toList(), nz(to.settings()).stream().map(SettingSpec::key).toList());
        diff(out, "Sources", nz(from.sources()).stream().map(SourceSpec::id).toList(), nz(to.sources()).stream().map(SourceSpec::id).toList());
        if (from.service() != null && to.service() != null && !Objects.equals(from.service().image(), to.service().image())) {
            out.add("Image: " + from.service().image() + " -> " + to.service().image());
        }
        return out;
    }

    private static void diff(List<String> out, String what, List<String> from, List<String> to) {
        List<String> added = to.stream().filter(x -> !from.contains(x)).toList();
        List<String> removed = from.stream().filter(x -> !to.contains(x)).toList();
        if (!added.isEmpty()) out.add(what + " added: " + String.join(", ", added));
        if (!removed.isEmpty()) out.add(what + " removed: " + String.join(", ", removed));
    }

    static boolean newer(String candidate, String current) {
        int[] a = parts(candidate);
        int[] b = parts(current);
        for (int i = 0; i < 3; i++) {
            if (a[i] != b[i]) return a[i] > b[i];
        }
        return false;
    }

    private static int[] parts(String v) {
        String[] p = v.split("\\.");
        return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])};
    }

    // the official list: what ships inside Tsundoku, overridden by a fetched list's newer versions
    private record Candidate(GalleryIndex.Entry entry, String origin, String baseUrl) {
    }

    private record Loaded(GalleryManifest manifest, byte[] bytes, String sha256) {
    }

    private record StoredIndex(String json, String sourceUrl, Instant fetchedAt) {
    }

    private Map<String, Candidate> candidates() {
        Map<String, Candidate> out = new LinkedHashMap<>();
        for (GalleryIndex.Entry e : bundledIndex().integrations()) out.put(e.id(), new Candidate(e, "BUNDLED", null));
        storedIndex().ifPresent(s -> {
            try {
                for (GalleryIndex.Entry e : parseIndex(s.json().getBytes(StandardCharsets.UTF_8)).integrations()) {
                    Candidate have = out.get(e.id());
                    if (have == null || newer(e.version(), have.entry().version())) {
                        out.put(e.id(), new Candidate(e, "OFFICIAL_LIST", s.sourceUrl()));
                    }
                }
            } catch (RuntimeException ex) {
                log.warn("Gallery: the stored official list is unreadable ({}); using the bundled one", ex.getMessage());
            }
        });
        return out;
    }

    private Loaded loadOfficial(String manifestId) {
        Candidate c = candidates().get(manifestId);
        if (c == null) {
            throw ApiError.GENERIC_NOT_FOUND.createException("No integration " + manifestId + " in the official list");
        }
        byte[] bytes = c.baseUrl() == null ? bundled(c.entry().manifest()) : fetchBeside(c.baseUrl(), c.entry().manifest());
        String sha = sha256(bytes);
        if (!sha.equalsIgnoreCase(c.entry().sha256())) {
            log.warn("Gallery: checksum mismatch for {} (list {}, file {})", manifestId, c.entry().sha256(), sha);
            throw ApiError.GENERIC_BAD_REQUEST.createException("The downloaded manifest for " + c.entry().name()
                    + " does not match the official list's checksum; nothing was added");
        }
        GalleryManifest m = ManifestValidator.parse(bytes);
        if (!m.id().equals(manifestId) || !m.version().equals(c.entry().version())) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("The manifest does not match its entry in the official list");
        }
        return new Loaded(m, bytes, sha);
    }

    /** A manifest named by a fetched list: same host as the list, never anywhere else. */
    private byte[] fetchBeside(String indexUrl, String relative) {
        URI base = URI.create(indexUrl);
        URI target = base.resolve(relative);
        if (!Objects.equals(base.getHost(), target.getHost()) || !"https".equals(target.getScheme())) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("The official list points outside its own site; refused");
        }
        return fetcher.get(target.toString(), ManifestValidator.MAX_BYTES);
    }

    GalleryIndex bundledIndex() {
        return parseIndex(bundled("index.json"));
    }

    private static byte[] bundled(String relative) {
        if (relative.contains("..") || relative.startsWith("/")) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Bad manifest path in the bundled list");
        }
        try (InputStream in = new ClassPathResource(BUNDLED_DIR + relative).getInputStream()) {
            return in.readNBytes(MAX_INDEX_BYTES);
        } catch (IOException e) {
            throw new IllegalStateException("Bundled gallery file missing: " + relative, e);
        }
    }

    GalleryIndex parseIndex(byte[] bytes) {
        GalleryIndex idx;
        try {
            idx = json.readValue(new String(bytes, StandardCharsets.UTF_8), GalleryIndex.class);
        } catch (JacksonException e) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("The official list is not valid JSON");
        }
        if (idx.schema() != 1 || idx.integrations() == null) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("The official list has an unknown format");
        }
        for (GalleryIndex.Entry e : idx.integrations()) {
            if (e.id() == null || e.manifest() == null || e.sha256() == null || e.version() == null || e.name() == null
                    || !e.sha256().matches("[0-9a-fA-F]{64}") || !e.version().matches("\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}")) {
                throw ApiError.GENERIC_BAD_REQUEST.createException("The official list has an incomplete entry");
            }
        }
        return idx;
    }

    private Optional<StoredIndex> storedIndex() {
        return jdbc.query("SELECT index_json, source_url, fetched_at FROM tsundoku_gallery_index WHERE id = 1",
                rs -> rs.next() ? Optional.of(new StoredIndex(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant())) : Optional.empty());
    }

    private Map<String, Object> read(String s) {
        try {
            return new LinkedHashMap<>(json.readValue(s, MAP));
        } catch (JacksonException e) {
            throw new IllegalStateException("Stored integration settings are not JSON", e);
        }
    }

    private String write(Object o) {
        return json.writeValueAsString(o);
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static <T> List<T> nz(List<T> l) {
        return l == null ? List.of() : l;
    }
}
