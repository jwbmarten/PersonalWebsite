package com.jake.api.memorycard;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/** Generated names and slugs for automatic enrollment (D83). Synthetic names only. */
class PlayerNamesTest {

    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");

    private static int codePoints(String text) {
        return text.codePointCount(0, text.length());
    }

    @Test
    void namesAreNormalizedTrimmedAndCollapsed() {
        assertThat(PlayerNames.fromDiscord("  Alex \t  Example \n")).isEqualTo("Alex Example");
        assertThat(PlayerNames.fromDiscord("Zoë")).isEqualTo("Zoë"); // NFC
        assertThat(PlayerNames.fromDiscord("A\u0000l​e‮x")).isEqualTo("Alex"); // control and format
        assertThat(PlayerNames.fromDiscord(" Sam 　Lee ")).isEqualTo("Sam Lee");
        assertThat(PlayerNames.fromDiscord("👨‍👩‍👧 family")).isEqualTo("👨‍👩‍👧 family"); // ZWJ kept
        assertThat(PlayerNames.fromDiscord("名前")).isEqualTo("名前");
    }

    @Test
    void emptyOrUnprintableNamesFallBack() {
        assertThat(PlayerNames.fromDiscord(null)).isEqualTo("Player");
        assertThat(PlayerNames.fromDiscord("")).isEqualTo("Player");
        assertThat(PlayerNames.fromDiscord(" ​\u0007 ")).isEqualTo("Player");
        assertThat(PlayerNames.fromDiscord("\uD800x")).isEqualTo("x"); // a lone surrogate is dropped
    }

    @Test
    void longNamesAreCutToFortyCodePointsWithoutSplittingPairs() {
        String long50 = "x".repeat(50);
        assertThat(PlayerNames.fromDiscord(long50)).isEqualTo("x".repeat(40));
        String emoji = "🎯".repeat(45);
        String cut = PlayerNames.fromDiscord(emoji);
        assertThat(codePoints(cut)).isEqualTo(40);
        assertThat(cut).isEqualTo("🎯".repeat(40));
        // A cut that ends on a space is trimmed.
        assertThat(PlayerNames.fromDiscord("y".repeat(39) + " tail")).isEqualTo("y".repeat(39));
        // Every generated name is accepted by the owner's validation.
        for (String raw : new String[] {long50, emoji, " ​ ", "Zoë 🎯", "y".repeat(39) + " tail"}) {
            String name = PlayerNames.fromDiscord(raw);
            assertThat(AdminService.publicName(name)).isEqualTo(name);
        }
    }

    @Test
    void duplicateNamesGetANumberIgnoringCase() {
        assertThat(PlayerNames.unique("Alex", Set.of())).isEqualTo("Alex");
        assertThat(PlayerNames.unique("Alex", Set.of("alex"))).isEqualTo("Alex (2)");
        assertThat(PlayerNames.unique("ALEX", Set.of("alex", "alex (2)"))).isEqualTo("ALEX (3)");
        String forty = "z".repeat(40);
        String second = PlayerNames.unique(forty, Set.of(forty));
        assertThat(second).isEqualTo("z".repeat(36) + " (2)");
        assertThat(codePoints(second)).isEqualTo(40);
    }

    @Test
    void slugsAreAsciiLowercaseAndHyphenated() {
        assertThat(PlayerNames.slug("Alex Example")).isEqualTo("alex-example");
        assertThat(PlayerNames.slug("Zoë")).isEqualTo("zoe");
        assertThat(PlayerNames.slug("  --Ünïcödé__Näme!!  ")).isEqualTo("unicode-name");
        assertThat(PlayerNames.slug("Alex (2)")).isEqualTo("alex-2");
        assertThat(PlayerNames.slug("🎯🎯")).isEqualTo("player");
        assertThat(PlayerNames.slug("名前")).isEqualTo("player");
        assertThat(PlayerNames.slug("ﬁve")).isEqualTo("five"); // NFKD compatibility
        String slug = PlayerNames.slug("a".repeat(39) + " b");
        assertThat(slug).isEqualTo("a".repeat(39));
        for (String name : new String[] {"Alex Example", "🎯", "a".repeat(39) + " b", "x-".repeat(30), "Player"}) {
            assertThat(PlayerNames.slug(name)).matches(SLUG).hasSizeLessThanOrEqualTo(40);
        }
    }

    @Test
    void slugsInUseGetANumber() {
        assertThat(PlayerNames.uniqueSlug("alex", Set.of())).isEqualTo("alex");
        assertThat(PlayerNames.uniqueSlug("alex", Set.of("alex"))).isEqualTo("alex-2");
        assertThat(PlayerNames.uniqueSlug("alex", Set.of("alex", "alex-2"))).isEqualTo("alex-3");
        String forty = "b".repeat(40);
        assertThat(PlayerNames.uniqueSlug(forty, Set.of(forty))).isEqualTo("b".repeat(38) + "-2");
        String hyphenAtCut = "c".repeat(37) + "-dd";
        assertThat(PlayerNames.uniqueSlug(hyphenAtCut, Set.of(hyphenAtCut))).isEqualTo("c".repeat(37) + "-2")
                .matches(SLUG);
    }
}
