package com.jake.api.controller;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Reduces stored visit URLs to what the public statistics may show. Stored rows are unchanged.
 *
 * <ul>
 *   <li>A referrer becomes its origin, scheme and host only: user information, port, path, query
 *       and fragment can all carry personal data (tokens, e-mail addresses, search terms), so none
 *       of them is returned. Anything that is not an absolute http(s) URL with a host is null.
 *       A host that is an IP address is withheld as well (null; {@code (ip address)} in the
 *       referrer counts): statistics never return IP addresses, and a referring page served
 *       from an address rather than a name is often a private network.</li>
 *   <li>A page path loses its query and fragment. The path itself is the requested route, which
 *       a visitor controls; it is still shown, because it is what the page statistics are.</li>
 * </ul>
 *
 * The aggregate queries in {@link StatsController} apply the same rules in SQL
 * ({@link #REFERRER_HOST_SQL}, {@link #PATH_SQL}).
 */
final class VisitUrls {

    /** A referrer's host, lowercased, without a leading {@code www.}; null unless http(s). */
    static final String REFERRER_HOST_SQL = "lower(substring(referrer from "
            + "'(?i)^https?://(?:[^/?#@]*@)?(?:www\\.)?(\\[[^]/?#]*\\]|[^/?#@:\\[]+)'))";

    /**
     * Whether a lowercased host is an IP address: an IPv6 literal in brackets, or a host whose
     * last label is a number (decimal or 0x hex), which URL parsers read as IPv4 ({@code 1.2.3.4},
     * {@code 127.1}, {@code 2130706433}, {@code 0x7f.1}). No top-level domain is numeric.
     */
    static final String IP_HOST_REGEX = "^\\[|(^|\\.)(0x[0-9a-f]*|[0-9]+)\\.?$";

    private static final Pattern IP_HOST = Pattern.compile(IP_HOST_REGEX);

    /** The referrer column of the counts: a host, {@code (ip address)} or {@code (direct / none)}. */
    static final String REFERRER_DOMAIN_SQL = "coalesce(case when " + REFERRER_HOST_SQL + " ~ '"
            + IP_HOST_REGEX + "' then '(ip address)' else " + REFERRER_HOST_SQL + " end, '(direct / none)')";

    /** A page path without its query or fragment; an empty result is the root. */
    static final String PATH_SQL = "coalesce(nullif(substring(path from '^[^?#]*'), ''), '/')";

    private VisitUrls() {
    }

    static String referrerOrigin(String referrer) {
        if (referrer == null || referrer.isBlank()) {
            return null;
        }
        try {
            URI uri = new URI(referrer.strip());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null || host.isEmpty()) {
                return null;
            }
            scheme = scheme.toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) {
                return null;
            }
            host = host.toLowerCase(Locale.ROOT);
            if (IP_HOST.matcher(host).find()) {
                return null;
            }
            return scheme + "://" + host;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    static String pathOnly(String path) {
        if (path == null) {
            return null;
        }
        int end = path.length();
        int query = path.indexOf('?');
        int fragment = path.indexOf('#');
        if (query >= 0) {
            end = query;
        }
        if (fragment >= 0 && fragment < end) {
            end = fragment;
        }
        String stripped = path.substring(0, end);
        return stripped.isEmpty() ? "/" : stripped;
    }
}
