package com.jake.api.memorycard;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Public names and slugs generated for automatic enrollment (D83) and for owner updates that
 * leave the slug out. Pure functions; the caller holds the identity lock and passes the names and
 * slugs already taken.
 *
 * <p>A generated name is the Discord name NFC-normalized, with control, format (except the
 * zero-width joiner, which emoji sequences need) and line-separator characters removed,
 * whitespace runs collapsed to one space, trimmed and cut to {@value AdminService#MAX_NAME_LENGTH}
 * code points; nothing left means {@value #FALLBACK_NAME}. A name another player already shows
 * (ignoring case) gets " (2)", " (3)" and so on. A slug is the name decomposed (NFKD) with its
 * accents dropped, lower-cased, with every run of other characters turned into one hyphen; nothing
 * left means {@value #FALLBACK_SLUG}. A slug in use gets "-2", "-3" and so on.
 */
final class PlayerNames {

    static final String FALLBACK_NAME = "Player";
    static final String FALLBACK_SLUG = "player";
    private static final int MAX = AdminService.MAX_NAME_LENGTH;
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NOT_SLUG = Pattern.compile("[^a-z0-9]+");

    private PlayerNames() {
    }

    /** A valid public name from a Discord name; never null or blank. */
    static String fromDiscord(String raw) {
        if (raw == null) {
            return FALLBACK_NAME;
        }
        StringBuilder name = new StringBuilder();
        boolean space = false;
        for (int cp : Normalizer.normalize(raw, Normalizer.Form.NFC).codePoints().toArray()) {
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
                space = true;
                continue;
            }
            if (!printable(cp)) {
                continue;
            }
            if (space && !name.isEmpty()) {
                name.append(' ');
            }
            space = false;
            name.appendCodePoint(cp);
        }
        String cut = cut(name.toString(), MAX).strip();
        return cut.isEmpty() ? FALLBACK_NAME : cut;
    }

    /** {@code name}, or the first of "name (2)", "name (3)"… that no one in {@code taken} uses. */
    static String unique(String name, Set<String> takenLowerCase) {
        if (!takenLowerCase.contains(name.toLowerCase(Locale.ROOT))) {
            return name;
        }
        for (int n = 2; ; n++) {
            String suffix = " (" + n + ")";
            String candidate = cut(name, MAX - suffix.length()).strip() + suffix;
            if (!takenLowerCase.contains(candidate.toLowerCase(Locale.ROOT))) {
                return candidate;
            }
        }
    }

    /** A slug matching the V4 check, derived from a name. */
    static String slug(String name) {
        String plain = MARKS.matcher(Normalizer.normalize(name, Normalizer.Form.NFKD)).replaceAll("");
        String slug = trimHyphens(NOT_SLUG.matcher(plain.toLowerCase(Locale.ROOT)).replaceAll("-"));
        slug = trimHyphens(slug.length() > MAX ? slug.substring(0, MAX) : slug);
        return slug.isEmpty() ? FALLBACK_SLUG : slug;
    }

    /** {@code slug}, or the first of "slug-2", "slug-3"… not in {@code taken}. */
    static String uniqueSlug(String slug, Set<String> taken) {
        if (!taken.contains(slug)) {
            return slug;
        }
        for (int n = 2; ; n++) {
            String suffix = "-" + n;
            String base = trimHyphens(slug.length() > MAX - suffix.length() ? slug.substring(0, MAX - suffix.length()) : slug);
            String candidate = base + suffix;
            if (!taken.contains(candidate)) {
                return candidate;
            }
        }
    }

    /** The same characters {@link AdminService#publicName} accepts. */
    static boolean printable(int cp) {
        int type = Character.getType(cp);
        return type != Character.CONTROL && type != Character.LINE_SEPARATOR && type != Character.PARAGRAPH_SEPARATOR
                && type != Character.UNASSIGNED && type != Character.SURROGATE && type != Character.PRIVATE_USE
                && (type != Character.FORMAT || cp == 0x200D);
    }

    /** At most {@code max} code points, never splitting a surrogate pair. */
    private static String cut(String text, int max) {
        if (text.codePointCount(0, text.length()) <= max) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, max));
    }

    private static String trimHyphens(String slug) {
        int start = 0;
        int end = slug.length();
        while (start < end && slug.charAt(start) == '-') {
            start++;
        }
        while (end > start && slug.charAt(end - 1) == '-') {
            end--;
        }
        return slug.substring(start, end);
    }
}
