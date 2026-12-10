package org.booklore.tsundoku.publicdomain;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Standard Ebooks as a public domain source (hl-67n.105.4.2, Jarod's choice of 12-08): without a Patrons Circle
 * e-mail only the public new-releases feed is listed and each book links to its page there; with one, the whole
 * catalogue is searched and books are downloaded in the app. The feeds take the e-mail as an HTTP login with an
 * empty password ("enter your email address and leave the password field blank", standardebooks.org/feeds).
 * A book is known by its slug, {@code author/title[/translator]}; on the wire "/" becomes "~" so it fits a path
 * segment.
 */
public final class StandardEbooks {

    /** The source's id in the integration's manifest. */
    public static final String SOURCE = "standard-ebooks";
    static final String BASE = "https://standardebooks.org";
    static final String NEW_RELEASES = BASE + "/feeds/atom/new-releases";
    static final int PAGE = 50;
    static final String SETTING = "standard_ebooks_email";
    private static final String ATOM = "http://www.w3.org/2005/Atom";
    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*(/[a-z0-9]+(-[a-z0-9]+)*){1,4}");

    public record Entry(String slug, String title, String authors) {
    }

    private StandardEbooks() {
    }

    /** Search the whole catalogue (Patrons Circle only); an empty query lists it. {@code page} counts from 0. */
    static String searchUrl(String query, int page) {
        return BASE + "/feeds/atom/all?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8)
                + "&per-page=" + PAGE + "&page=" + (Math.max(0, page) + 1);
    }

    /** The "Recommended compatible epub" download: in the feeds it is always this shape (checked on 15 of 15). */
    static String epubUrl(String slug) {
        return BASE + "/ebooks/" + slug + "/downloads/" + slug.replace('/', '_') + ".epub?source=feed";
    }

    static String pageUrl(String slug) {
        return BASE + "/ebooks/" + slug;
    }

    static String toId(String slug) {
        return slug.replace('/', '~');
    }

    /** The slug for an id from a request, if it is one. */
    static Optional<String> slug(String id) {
        if (id == null || id.length() > 200) {
            return Optional.empty();
        }
        String s = id.replace('~', '/');
        return SLUG.matcher(s).matches() ? Optional.of(s) : Optional.empty();
    }

    /** Request headers for a feed or a download; with an e-mail, the Patrons Circle login. */
    static Map<String, String> headers(String email, boolean feed) {
        String accept = feed ? "application/atom+xml" : "application/epub+zip";
        if (email == null) {
            return Map.of("Accept", accept);
        }
        String login = Base64.getEncoder().encodeToString((email + ":").getBytes(StandardCharsets.UTF_8));
        return Map.of("Accept", accept, "Authorization", "Basic " + login);
    }

    /** The e-mail from the integration's secrets, or null. */
    static String email(Map<String, String> secrets) {
        String e = secrets == null ? null : secrets.get(SETTING);
        return e == null || e.isBlank() ? null : e.strip();
    }

    /** The books in an Atom feed, in its order. Entries whose id is not a Standard Ebooks book are skipped. */
    static List<Entry> entries(byte[] atom) {
        Document doc = parse(atom);
        List<Entry> out = new ArrayList<>();
        NodeList list = doc.getElementsByTagNameNS(ATOM, "entry");
        for (int i = 0; i < list.getLength(); i++) {
            Element e = (Element) list.item(i);
            String id = text(e, "id");
            String prefix = BASE + "/ebooks/";
            if (!id.startsWith(prefix)) {
                continue;
            }
            String slug = id.substring(prefix.length()).toLowerCase(Locale.ROOT);
            String title = text(e, "title");
            if (!SLUG.matcher(slug).matches() || title.isBlank()) {
                continue;
            }
            List<String> names = new ArrayList<>();
            NodeList authors = e.getElementsByTagNameNS(ATOM, "author");
            for (int a = 0; a < authors.getLength(); a++) {
                String n = text((Element) authors.item(a), "name");
                if (!n.isBlank()) {
                    names.add(n);
                }
            }
            out.add(new Entry(slug, GutenbergCatalog.cut(title, 1000), GutenbergCatalog.cut(String.join(", ", names), 1000)));
        }
        return out;
    }

    private static String text(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element el && ATOM.equals(el.getNamespaceURI()) && name.equals(el.getLocalName())) {
                return el.getTextContent().strip();
            }
        }
        return "";
    }

    /** A feed is data from the network: no DTDs, no external entities, no includes. */
    private static Document parse(byte[] xml) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            f.setNamespaceAware(true);
            DocumentBuilder b = f.newDocumentBuilder();
            return b.parse(new ByteArrayInputStream(xml));
        } catch (Exception e) {
            throw new IllegalArgumentException("Not a Standard Ebooks feed: " + e.getMessage(), e);
        }
    }
}
