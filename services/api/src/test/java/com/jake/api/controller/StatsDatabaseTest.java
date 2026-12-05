package com.jake.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jake.api.TestcontainersConfiguration;

/**
 * The public analytics endpoints against PostgreSQL (a disposable Testcontainers database, never
 * pwDEV): referrers and paths are reduced in the responses (VisitUrls), stored rows are not.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StatsDatabaseTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void syntheticVisits() {
        jdbc.update("DELETE FROM page_views");
        insert("/memorycard?date=2026-12-01", "https://user:secret@www.Example.com:8443/reset/abc?token=xyz#f", 3);
        insert("/memorycard#top", "https://example.com?email=someone@example.org", 2);
        insert("/memorycard", "https://news.example.org/story/123", 1);
        insert("/", null, 1);
        insert("/stats?utm_source=x", "android-app://com.example.app/", 1);
        insert("/status", "http://192.0.2.7:8088/private", 2);
        insert("/status", "https://[2001:db8::5]/y", 1);
    }

    private void insert(String path, String referrer, int times) {
        for (int i = 0; i < times; i++) {
            jdbc.update("INSERT INTO page_views (path, country, ip, referrer, user_agent) VALUES (?, 'US', '203.0.113.9', ?, 'test')",
                    path, referrer);
        }
    }

    private List<Map<String, Object>> getList(String url) throws Exception {
        String body = mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("secret", "token", "xyz", "someone", "8443", "reset", "story", "utm_", "date=", "203.0.113.9", "192.0.2.7", "2001:db8");
        return mapper.readValue(body, new TypeReference<>() { });
    }

    @Test
    void topReferrersGroupByHostOnly() throws Exception {
        assertThat(getList("/stats/top-referrers?limit=10")).containsExactly(
                Map.of("domain", "example.com", "hits", 5),
                Map.of("domain", "(ip address)", "hits", 3),
                Map.of("domain", "(direct / none)", "hits", 2),
                Map.of("domain", "news.example.org", "hits", 1));
    }

    @Test
    void topPagesGroupByPathWithoutQueryOrFragment() throws Exception {
        assertThat(getList("/stats/top-pages?limit=10")).containsExactly(
                Map.of("path", "/memorycard", "hits", 6),
                Map.of("path", "/status", "hits", 3),
                Map.of("path", "/", "hits", 1),
                Map.of("path", "/stats", "hits", 1));
    }

    @Test
    void recentVisitsShowOriginsAndBarePaths() throws Exception {
        List<Map<String, Object>> recent = getList("/stats/recent?limit=100");
        assertThat(recent).hasSize(11);
        assertThat(recent).extracting(r -> r.get("referrer")).containsOnly(
                "https://www.example.com", "https://example.com", "https://news.example.org", null);
        assertThat(recent).extracting(r -> r.get("path")).containsOnly("/memorycard", "/", "/stats", "/status");
        // The stored rows are unchanged.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM page_views WHERE referrer LIKE '%token=xyz%'", Integer.class))
                .isEqualTo(3);
    }
}
