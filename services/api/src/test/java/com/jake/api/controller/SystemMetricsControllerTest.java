package com.jake.api.controller;

import com.jake.api.model.SystemMetricSample;
import com.jake.api.service.SystemMetricsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Metrics timestamps must be unambiguous UTC instants, not zone-less local times. */
@WebMvcTest(SystemMetricsController.class)
class SystemMetricsControllerTest {

  @Autowired MockMvc mvc;
  @MockitoBean SystemMetricsService service;

  private static final SystemMetricSample SAMPLE =
      new SystemMetricSample(Instant.parse("2026-12-02T19:21:52.999Z"), 48.5, 8.0, 16.9);

  @Test
  void historySerializesTimestampsAsIsoUtcInstants() throws Exception {
    when(service.getMetricHistory()).thenReturn(List.of(SAMPLE));
    mvc.perform(get("/system/history"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].timestamp").value("2026-12-02T19:21:52.999Z"))
        .andExpect(jsonPath("$[0].cpuUsagePercent").value(8.0));
  }

  @Test
  void currentSerializesTimestampAsIsoUtcInstant() throws Exception {
    when(service.getCurrentMetric()).thenReturn(SAMPLE);
    mvc.perform(get("/system/current"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.timestamp").value("2026-12-02T19:21:52.999Z"));
  }

  @Test
  void currentIsEmptyBeforeTheFirstSample() throws Exception {
    when(service.getCurrentMetric()).thenReturn(null);
    mvc.perform(get("/system/current")).andExpect(status().isOk());
  }
}
