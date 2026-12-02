package com.jake.api.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Web-layer tests (no database): parameter validation and query wiring. */
@WebMvcTest(StatsController.class)
class StatsControllerTest {

  @Autowired MockMvc mvc;
  @MockitoBean JdbcTemplate jdbc;

  @ParameterizedTest
  @ValueSource(strings = {
      "/stats/top-pages?limit=-1",
      "/stats/top-pages?limit=0",
      "/stats/top-pages?limit=101",
      "/stats/top-referrers?limit=-1",
      "/stats/top-countries?limit=0",
      "/stats/recent?limit=1000",
      "/stats/summary?days=0",
      "/stats/summary?days=-5",
      "/stats/traffic-by-day?days=366",
      "/stats/top-pages?limit=abc",
  })
  void outOfRangeOrInvalidParametersAreRejectedWith400(String url) throws Exception {
    mvc.perform(get(url)).andExpect(status().isBadRequest());
    verifyNoInteractions(jdbc); // invalid input never reaches SQL
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "/stats/top-pages", "/stats/top-pages?limit=1", "/stats/top-pages?limit=100",
      "/stats/top-referrers?limit=10", "/stats/top-countries?limit=10", "/stats/recent?limit=5",
      "/stats/traffic-by-day?days=1", "/stats/traffic-by-day?days=365",
  })
  void inRangeParametersAndDefaultsAreAccepted(String url) throws Exception {
    mvc.perform(get(url)).andExpect(status().isOk());
  }

  @Test
  void summaryReturnsCountsWithoutIps() throws Exception {
    when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(14))).thenReturn(3);
    mvc.perform(get("/stats/summary"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalVisits").value(3))
        .andExpect(jsonPath("$.sinceDays").value(14))
        .andExpect(jsonPath("$.ip").doesNotExist());
  }

  @Test
  @SuppressWarnings("unchecked")
  void trafficByDayBucketsByExplicitUtcDays() throws Exception {
    mvc.perform(get("/stats/traffic-by-day?days=7")).andExpect(status().isOk());
    // The bucketing must not depend on the JVM/session timezone.
    verify(jdbc).query(contains("at time zone 'UTC'"), any(RowMapper.class), eq(7));
    verify(jdbc, never()).query(contains("date_trunc('day', created_at)"), any(RowMapper.class), any());
  }
}
