package com.jake.api.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Public statistics never return credentials, ports, paths, queries or fragments of referrers. */
class VisitUrlsTest {

    @ParameterizedTest
    @CsvSource(nullValues = "NULL", value = {
            "https://www.google.com/search?q=private+words#frag, https://www.google.com",
            "https://user:secret@Example.COM:8443/reset/abc123?token=xyz, https://example.com",
            "HTTP://news.example.org/a/b/c, http://news.example.org",
            "https://example.com?email=a@b.c, https://example.com",
            "https://[2001:db8::1]:8080/p, https://[2001:db8::1]",
            "android-app://com.example.app/, NULL",
            "javascript:alert(1), NULL",
            "/relative/path?x=1, NULL",
            "not a url with spaces, NULL",
            "'', NULL",
            "NULL, NULL",
    })
    void referrersAreReducedToTheirOrigin(String stored, String expected) {
        assertThat(VisitUrls.referrerOrigin(stored)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "NULL", value = {
            "/memorycard?date=2026-12-01, /memorycard",
            "/stats#recent, /stats",
            "/a?b#c, /a",
            "/a#b?c, /a",
            "?utm_source=x, /",
            "/, /",
            "NULL, NULL",
    })
    void pathsLoseTheirQueryAndFragment(String stored, String expected) {
        assertThat(VisitUrls.pathOnly(stored)).isEqualTo(expected);
    }
}
