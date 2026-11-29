package org.booklore.tsundoku.report;

import java.util.regex.Pattern;

/**
 * Takes secrets and personal details out of text that goes into a problem report (hl-67n.41):
 * the report is shown to the user and then leaves the server, so nothing in it may let someone
 * sign in as them or reach their other services.
 */
public final class Redact {

    private static final Pattern JWT = Pattern.compile("eyJ[\\w-]{5,}\\.[\\w-]{5,}\\.[\\w-]*");
    private static final Pattern BEARER = Pattern.compile("(?i)(bearer|basic)\\s+[\\w.~+/=-]{8,}");
    private static final Pattern KEY_VALUE = Pattern.compile(
            "(?i)(token|apikey|api_key|api-key|key|password|passwd|secret|authorization|cookie|session)(\"?\\s*[=:]\\s*\"?)[^\\s\"&,;}]+");
    private static final Pattern QUERY = Pattern.compile("(https?://[^\\s?\"']+|/[\\w./-]+)\\?[^\\s\"']+");
    private static final Pattern EMAIL = Pattern.compile("[\\w.%+-]+@[\\w-]+(\\.[\\w-]+)+");
    private static final Pattern IPV4 = Pattern.compile("\\b(\\d{1,3})\\.(\\d{1,3})\\.\\d{1,3}\\.\\d{1,3}\\b");

    private Redact() {
    }

    public static String text(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        String out = JWT.matcher(s).replaceAll("[token]");
        out = BEARER.matcher(out).replaceAll("$1 [hidden]");
        out = KEY_VALUE.matcher(out).replaceAll("$1$2[hidden]");
        out = QUERY.matcher(out).replaceAll("$1?[query hidden]");
        out = EMAIL.matcher(out).replaceAll("[email]");
        out = IPV4.matcher(out).replaceAll("$1.$2.x.x");
        return out;
    }
}
