package com.jake.api.controller;

import com.jake.api.service.TrackingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Web-layer tests (no database) for /track input handling. */
@WebMvcTest(TrackingController.class)
class TrackingControllerTest {

  @Autowired MockMvc mvc;
  @MockitoBean TrackingService tracking;

  @Test
  void validRequestIsAcceptedAndLogged() throws Exception {
    mvc.perform(post("/track").param("path", "/stats").header("CF-IPCountry", "us"))
        .andExpect(status().isAccepted());
    verify(tracking).logVisit(eq("/stats"), eq("US"), isNull(), isNull(), isNull(), isNull());
  }

  @Test
  void missingPathWithoutUsableRefererIsRejectedWith400() throws Exception {
    mvc.perform(post("/track")).andExpect(status().isBadRequest());
    mvc.perform(post("/track").header("Referer", "https://elsewhere.example/page"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(tracking); // previously reached the NOT NULL insert and caused a 500
  }

  @Test
  void missingPathFallsBackToSameHostReferer() throws Exception {
    mvc.perform(post("/track").header("Referer", "http://localhost/status?x=1"))
        .andExpect(status().isAccepted());
    verify(tracking).logVisit(eq("/status?x=1"), isNull(), isNull(), eq("http://localhost/status?x=1"), isNull(), isNull());
  }

  @Test
  void invalidCountryHeaderIsStoredAsUnknownInsteadOfFailing() throws Exception {
    mvc.perform(post("/track").param("path", "/").header("CF-IPCountry", "USA"))
        .andExpect(status().isAccepted());
    verify(tracking).logVisit(eq("/"), isNull(), any(), any(), any(), any());
  }

  @Test
  void normalizeCountry() {
    assertThat(TrackingController.normalizeCountry("us")).isEqualTo("US");
    assertThat(TrackingController.normalizeCountry(" GB ")).isEqualTo("GB");
    assertThat(TrackingController.normalizeCountry("T1")).isEqualTo("T1");
    assertThat(TrackingController.normalizeCountry("USA")).isNull();
    assertThat(TrackingController.normalizeCountry("")).isNull();
    assertThat(TrackingController.normalizeCountry("u$")).isNull();
    assertThat(TrackingController.normalizeCountry(null)).isNull();
  }
}
