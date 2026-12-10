package org.booklore.tsundoku.gallery;

import org.booklore.exception.APIException;
import org.booklore.exception.ApiError;
import org.booklore.tsundoku.gallery.GalleryManifest.SettingSpec;
import org.booklore.tsundoku.gallery.GalleryManifest.SourceSpec;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Checks a manifest before anything is shown or stored (hl-67n.105). The same rules apply to
 * official and unofficial manifests: the checksum only says a download wasn't damaged, not that its
 * content is sensible. What a manifest can reach is limited to the hosts it declares, never an
 * address on the admin's own network (also enforced at connect time by {@link SafeFetcher}).
 */
public final class ManifestValidator {

    public static final int MAX_BYTES = 64 * 1024;

    static final Set<String> KINDS = Set.of(GalleryManifest.SOURCE, GalleryManifest.SERVICE);
    static final Set<String> SCOPES = Set.of("library:add", "queue:read", "queue:report", "settings:read");
    static final Set<String> SETTING_TYPES = Set.of("bool", "int", "string", "enum", "secret", "path", "library");
    static final Set<String> FORMATS = Set.of("EBOOK", "AUDIOBOOK");

    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9-]{2,63}");
    private static final Pattern VERSION = Pattern.compile("\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}");
    private static final Pattern SETTING_KEY = Pattern.compile("[a-z][a-z0-9_]{1,39}");
    private static final Pattern HOST = Pattern.compile("(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}");
    private static final Pattern IMAGE = Pattern.compile("[a-z0-9][a-z0-9._/:-]{2,200}");
    // Names that only ever mean "inside someone's network".
    private static final List<String> LOCAL_SUFFIXES = List.of(".local", ".lan", ".home", ".internal", ".home.arpa", ".localdomain", ".corp");

    private static final JsonMapper STRICT = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .build();

    private ManifestValidator() {
    }

    /** Parses and checks; throws a 400 listing every problem found. */
    public static GalleryManifest parse(byte[] bytes) {
        List<String> problems = new ArrayList<>();
        if (bytes == null || bytes.length == 0) {
            throw bad(List.of("The manifest is empty"));
        }
        if (bytes.length > MAX_BYTES) {
            throw bad(List.of("The manifest is larger than " + MAX_BYTES / 1024 + " KB"));
        }
        GalleryManifest m;
        try {
            m = STRICT.readValue(new String(bytes, StandardCharsets.UTF_8), GalleryManifest.class);
        } catch (JacksonException e) {
            // the parser's message names the field and position, never more than the manifest holds
            throw bad(List.of("Not a valid manifest: " + firstLine(e.getOriginalMessage())));
        }
        check(m, problems);
        if (!problems.isEmpty()) {
            throw bad(problems);
        }
        return m;
    }

    static void check(GalleryManifest m, List<String> p) {
        if (m.schema() != 1) p.add("schema must be 1");
        if (m.id() == null || !ID.matcher(m.id()).matches()) p.add("id must be 3-64 lowercase letters, digits or dashes");
        if (blank(m.name()) || m.name().length() > 80) p.add("name is required (at most 80 characters)");
        if (m.version() == null || !VERSION.matcher(m.version()).matches()) p.add("version must look like 1.2.3");
        if (!KINDS.contains(m.kind())) p.add("kind must be source or service");
        if (m.description() != null && m.description().length() > 1000) p.add("description is longer than 1000 characters");
        if (m.publisher() != null && m.publisher().length() > 80) p.add("publisher is longer than 80 characters");

        Set<String> contacts = checkContacts(m.contacts(), p);
        if (m.homepage() != null) checkUrl("homepage", m.homepage(), null, p);

        for (String s : nz(m.scopes())) {
            if (!SCOPES.contains(s)) p.add("unknown scope: " + s);
        }
        if (m.library() != null) {
            if (blank(m.library().defaultName()) || m.library().defaultName().length() > 80) p.add("library.defaultName is required (at most 80 characters)");
            if (nz(m.library().formats()).isEmpty()) p.add("library.formats needs EBOOK and/or AUDIOBOOK");
            for (String f : nz(m.library().formats())) {
                if (!FORMATS.contains(f)) p.add("unknown library format: " + f);
            }
        }
        checkSettings(nz(m.settings()), p);

        boolean service = GalleryManifest.SERVICE.equals(m.kind());
        if (service) {
            if (m.service() == null) p.add("a service integration needs a service section");
            else checkService(m.service(), p);
            if (!nz(m.sources()).isEmpty()) p.add("a service integration has no sources");
        } else if (GalleryManifest.SOURCE.equals(m.kind())) {
            if (m.service() != null) p.add("a source integration has no service section");
            if (nz(m.sources()).isEmpty()) p.add("a source integration needs at least one source");
            if (m.library() == null) p.add("a source integration needs a library section");
            checkSources(nz(m.sources()), contacts, p);
        }
    }

    private static Set<String> checkContacts(List<String> list, List<String> p) {
        Set<String> hosts = new HashSet<>();
        if (nz(list).size() > 10) p.add("at most 10 contacts");
        for (String h : nz(list)) {
            String host = h == null ? "" : h.toLowerCase(Locale.ROOT);
            if (!isPublicHostName(host)) {
                p.add("contact is not a public host name: " + h);
            } else {
                hosts.add(host);
            }
        }
        return hosts;
    }

    /** A DNS name with a public-looking suffix: no IP literals, no localhost, no LAN suffixes. */
    static boolean isPublicHostName(String host) {
        if (host == null || !HOST.matcher(host).matches()) return false;
        if (host.equals("localhost") || host.endsWith(".localhost")) return false;
        for (String s : LOCAL_SUFFIXES) {
            if (host.endsWith(s)) return false;
        }
        return true;
    }

    private static void checkSettings(List<SettingSpec> settings, List<String> p) {
        if (settings.size() > 40) p.add("at most 40 settings");
        Set<String> keys = new HashSet<>();
        for (SettingSpec s : settings) {
            String where = "setting " + s.key();
            if (s.key() == null || !SETTING_KEY.matcher(s.key()).matches()) {
                p.add("setting keys are 2-40 lowercase letters, digits or _: " + s.key());
                continue;
            }
            if (!keys.add(s.key())) p.add(where + " appears twice");
            if (!SETTING_TYPES.contains(s.type())) p.add(where + ": unknown type " + s.type());
            if (blank(s.label()) || s.label().length() > 80) p.add(where + ": label is required (at most 80 characters)");
            if (s.help() != null && s.help().length() > 500) p.add(where + ": help is longer than 500 characters");
            if ("enum".equals(s.type()) && nz(s.options()).isEmpty()) p.add(where + ": an enum needs options");
            if (s.min() != null && s.max() != null && s.min() > s.max()) p.add(where + ": min is above max");
            if ("secret".equals(s.type()) && s.defaultValue() != null) p.add(where + ": a secret has no default");
            if (s.defaultValue() != null && !SettingValues.fits(s, s.defaultValue())) p.add(where + ": the default does not fit the type");
        }
    }

    private static void checkSources(List<SourceSpec> sources, Set<String> contacts, List<String> p) {
        if (sources.size() > 10) p.add("at most 10 sources");
        Set<String> ids = new HashSet<>();
        for (SourceSpec s : sources) {
            String where = "source " + s.id();
            if (s.id() == null || !ID.matcher(s.id()).matches()) p.add("source ids are 3-64 lowercase letters, digits or dashes: " + s.id());
            else if (!ids.add(s.id())) p.add(where + " appears twice");
            if (blank(s.name()) || s.name().length() > 80) p.add(where + ": name is required (at most 80 characters)");
            if (SourceProtocol.parse(s.protocol()).isEmpty()) p.add(where + ": unknown protocol " + s.protocol() + " (Tsundoku only runs its own built-in ones)");
            if (s.url() == null) p.add(where + ": url is required");
            else checkUrl(where, s.url(), contacts, p);
            if (s.note() != null && s.note().length() > 300) p.add(where + ": note is longer than 300 characters");
        }
    }

    private static void checkService(GalleryManifest.ServiceSpec s, List<String> p) {
        if (s.image() == null || !IMAGE.matcher(s.image()).matches()) p.add("service.image is not an image reference");
        if (s.memoryMb() != null && (s.memoryMb() < 1 || s.memoryMb() > 65536)) p.add("service.memoryMb is out of range");
        if (s.imageMb() != null && (s.imageMb() < 1 || s.imageMb() > 65536)) p.add("service.imageMb is out of range");
        if (s.compose() != null && s.compose().length() > 4000) p.add("service.compose is longer than 4000 characters");
    }

    /** https only; when contacts is given, the host must be one of them. */
    static void checkUrl(String where, String url, Set<String> contacts, List<String> p) {
        URI u;
        try {
            u = URI.create(url);
        } catch (IllegalArgumentException e) {
            p.add(where + ": not a URL");
            return;
        }
        if (!"https".equalsIgnoreCase(u.getScheme())) p.add(where + ": only https URLs are allowed");
        if (u.getUserInfo() != null) p.add(where + ": no user names or passwords in URLs");
        String host = u.getHost() == null ? null : u.getHost().toLowerCase(Locale.ROOT);
        if (!isPublicHostName(host)) p.add(where + ": not a public host name");
        else if (contacts != null && !contacts.contains(host)) p.add(where + ": host " + host + " is not listed in contacts");
        if (u.getPort() != -1 && u.getPort() != 443) p.add(where + ": only the standard https port");
    }

    private static APIException bad(List<String> problems) {
        return ApiError.GENERIC_BAD_REQUEST.createException("The manifest was refused: " + String.join("; ", problems));
    }

    private static String firstLine(String s) {
        if (s == null) return "unreadable";
        int nl = s.indexOf('\n');
        String line = nl < 0 ? s : s.substring(0, nl);
        return line.length() > 200 ? line.substring(0, 200) : line;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static <T> List<T> nz(List<T> l) {
        return l == null ? List.of() : l;
    }
}
