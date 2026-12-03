package com.jake.api.memorycard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The internal API's web layer, with no database: the token filter, strict request parsing
 * and error bodies. Synthetic IDs only.
 */
class InternalApiWebTest {

    static final String TOKEN = "synthetic-test-token-0123456789abcdef";

    static final String VALID_BATCH = """
            {"parserSetVersion": "0.2.0", "messages": [{
              "messageId": "100", "channelId": "12", "authorId": "1001",
              "postedAt": "2026-03-03T14:03:11.123456789Z", "editedAt": null,
              "results": [{"game": "tradle", "position": 0, "puzzle": {"number": 1727},
                           "solved": true, "attempts": 1, "maxAttempts": 6,
                           "details": {"grid": ["🟩🟩🟩🟩🟩"]}, "parserVersion": "tradle/1", "warnings": []}],
              "issues": []}]}""";

    @Nested
    @WebMvcTest({IngestController.class, AdminController.class})
    @TestPropertySource(properties = "MEMORYCARD_INGEST_TOKEN=" + TOKEN)
    class WithToken {

        @Autowired MockMvc mvc;
        @MockitoBean IngestService ingest;
        @MockitoBean AdminService admin;

        private MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request) {
            return request.header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON);
        }

        @Test
        void aMissingOrWrongTokenGets401WithoutDetail() throws Exception {
            mvc.perform(get("/internal/memorycard/status")).andExpect(status().isUnauthorized())
                    .andExpect(header().string("WWW-Authenticate", "Bearer"));
            mvc.perform(get("/internal/memorycard/status").header("Authorization", "Bearer wrong"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(get("/internal/memorycard/status").header("Authorization", TOKEN))
                    .andExpect(status().isUnauthorized());
            verifyNoInteractions(admin);
        }

        @Test
        void theRightTokenIsAccepted() throws Exception {
            mvc.perform(authorized(get("/internal/memorycard/status"))).andExpect(status().isOk());
            mvc.perform(get("/internal/memorycard/status").header("Authorization", "bearer " + TOKEN))
                    .andExpect(status().isOk());
        }

        @ParameterizedTest
        @ValueSource(strings = {"X-Forwarded-For", "X-Forwarded-Host", "Forwarded", "CF-Connecting-IP", "CF-Ray"})
        void aRequestThatCameThroughAProxyGets404EvenWithTheToken(String headerName) throws Exception {
            mvc.perform(authorized(get("/internal/memorycard/status")).header(headerName, "203.0.113.7"))
                    .andExpect(status().isNotFound());
            verifyNoInteractions(admin);
        }

        @Test
        void aValidBatchIsParsedWithInstantsAtMicrosecondPrecision() throws Exception {
            when(ingest.ingest(any(), anyBoolean(), anyList())).thenReturn(List.of());
            mvc.perform(authorized(put("/internal/memorycard/messages")).content(VALID_BATCH))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.messages").isArray());
            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<IngestService.MessageInput>> captor = ArgumentCaptor.forClass(List.class);
            verify(ingest).ingest(eq("0.2.0"), eq(false), captor.capture());
            IngestService.MessageInput input = captor.getValue().get(0);
            assertThat(input.messageId()).isEqualTo(100);
            assertThat(input.authorId()).isEqualTo(1001);
            assertThat(input.postedAt()).isEqualTo(Instant.parse("2026-03-03T14:03:11.123456Z"));
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "not json",
                "{\"parserSetVersion\": \"0.2.0\"}",
                "{\"parserSetVersion\": \"0.2.0\", \"messages\": [], \"extra\": 1}",
                "{\"parserSetVersion\": \"0.2.0\", \"messages\": []} trailing",
                "{\"parserSetVersion\": \"0.2.0\", \"parserSetVersion\": \"0.3.0\", \"messages\": []}",
                "{\"parserSetVersion\": \"bad version!\", \"messages\": []}"})
        void aStructurallyBrokenBatchIs400(String body) throws Exception {
            mvc.perform(authorized(put("/internal/memorycard/messages")).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("malformed_request"));
            verifyNoInteractions(ingest);
        }

        /** The privacy guard: no field can carry Memorycard's local-only detail, raw text or content. */
        @Test
        void extraFieldsThatCouldCarryTextAreRejected() throws Exception {
            List<String> bodies = List.of(
                    VALID_BATCH.replace("\"issues\": []", "\"issues\": [{\"game\": \"maptap\", \"position\": 1,"
                            + " \"severity\": \"error\", \"reason\": \"round_count\", \"detail\": \"SECRET commentary\"}]"),
                    VALID_BATCH.replace("\"warnings\": []", "\"warnings\": [], \"content\": \"SECRET commentary\""),
                    VALID_BATCH.replace("\"issues\": []", "\"issues\": [], \"text\": \"SECRET commentary\""));
            for (String body : bodies) {
                mvc.perform(authorized(put("/internal/memorycard/messages")).content(body))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.error").value("malformed_request"))
                        .andExpect(result -> assertThat(result.getResponse().getContentAsString()).doesNotContain("SECRET"));
            }
            verifyNoInteractions(ingest);
        }

        @ParameterizedTest
        @ValueSource(strings = {"\"attempts\": \"1\"", "\"attempts\": 1.0", "\"attempts\": true"})
        void typeCoercionIsRejected(String attempts) throws Exception {
            mvc.perform(authorized(put("/internal/memorycard/messages"))
                            .content(VALID_BATCH.replace("\"attempts\": 1", attempts)))
                    .andExpect(status().isBadRequest());
            verifyNoInteractions(ingest);
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "-5", "12345678901234567890", "1e5", "abc"})
        void discordIdsMustBePositiveDecimalStringsAndAreNeverEchoed(String id) throws Exception {
            mvc.perform(authorized(put("/internal/memorycard/messages"))
                            .content(VALID_BATCH.replace("\"authorId\": \"1001\"", "\"authorId\": \"" + id + "\"")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("invalid_id"))
                    .andExpect(result -> assertThat(result.getResponse().getContentAsString()).doesNotContain(id));
            mvc.perform(authorized(put("/internal/memorycard/messages"))
                            .content(VALID_BATCH.replace("\"authorId\": \"1001\"", "\"authorId\": 1001")))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void moreThan100MessagesIs413() throws Exception {
            String message = VALID_BATCH.substring(VALID_BATCH.indexOf("{\n  \"messageId\""),
                    VALID_BATCH.lastIndexOf("]}"));
            String body = "{\"parserSetVersion\": \"0.2.0\", \"messages\": ["
                    + String.join(",", java.util.Collections.nCopies(101, message)) + "]}";
            mvc.perform(authorized(put("/internal/memorycard/messages")).content(body))
                    .andExpect(status().isPayloadTooLarge())
                    .andExpect(jsonPath("$.error").value("batch_too_large"));
            verifyNoInteractions(ingest);
        }

        @Test
        void aDatabaseOutageIs503() throws Exception {
            when(ingest.ingest(any(), anyBoolean(), anyList())).thenThrow(new IngestService.DatabaseUnavailableException());
            mvc.perform(authorized(put("/internal/memorycard/messages")).content(VALID_BATCH))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.error").value("database_unavailable"));
        }

        @Test
        void unexpectedErrorsAreGenericAndDoNotLeakTheirMessage() throws Exception {
            when(admin.status()).thenThrow(new IllegalStateException("SECRET value from a database row"));
            mvc.perform(authorized(get("/internal/memorycard/status")))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.error").value("internal_error"))
                    .andExpect(result -> assertThat(result.getResponse().getContentAsString()).doesNotContain("SECRET"));
        }

        @Test
        void deletionsAndFailuresParseIdsStrictly() throws Exception {
            mvc.perform(authorized(post("/internal/memorycard/messages/deletions"))
                            .content("{\"channelId\": \"12\", \"messageIds\": [\"100\", \"x\"],"
                                    + " \"observedAt\": \"2026-03-04T09:00:00Z\"}"))
                    .andExpect(status().isBadRequest());
            mvc.perform(authorized(post("/internal/memorycard/failures"))
                            .content("{\"messageId\": \"100\", \"channelId\": \"12\", \"errorCode\": \"bot_exception\","
                                    + " \"detail\": \"x\"}"))
                    .andExpect(status().isBadRequest());
            verifyNoInteractions(ingest, admin);
        }
    }

    @Nested
    @WebMvcTest({IngestController.class, AdminController.class})
    @TestPropertySource(properties = "MEMORYCARD_INGEST_TOKEN=")
    class WithoutToken {

        @Autowired MockMvc mvc;
        @MockitoBean IngestService ingest;
        @MockitoBean AdminService admin;

        @Test
        void everyInternalPathIs404AsIfItDidNotExist() throws Exception {
            mvc.perform(get("/internal/memorycard/status").header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isNotFound());
            mvc.perform(put("/internal/memorycard/messages").contentType(MediaType.APPLICATION_JSON).content(VALID_BATCH))
                    .andExpect(status().isNotFound());
            verifyNoInteractions(ingest, admin);
        }
    }

    @Nested
    @WebMvcTest({IngestController.class, AdminController.class})
    @TestPropertySource(properties = "MEMORYCARD_INGEST_TOKEN=too-short")
    class WithAShortToken {

        @Autowired MockMvc mvc;
        @MockitoBean IngestService ingest;
        @MockitoBean AdminService admin;

        @Test
        void aTokenShorterThan32CharactersDisablesTheApi() throws Exception {
            mvc.perform(get("/internal/memorycard/status").header("Authorization", "Bearer too-short"))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void internalPathsAreRecognizedWhateverTheirCaseOrRepeatedSlashes() {
        assertThat(InternalTokenFilter.isInternalPath("/internal")).isTrue();
        assertThat(InternalTokenFilter.isInternalPath("/internal/memorycard/status")).isTrue();
        assertThat(InternalTokenFilter.isInternalPath("//internal//memorycard")).isTrue();
        assertThat(InternalTokenFilter.isInternalPath("/INTERNAL/memorycard")).isTrue();
        assertThat(InternalTokenFilter.isInternalPath("/internals")).isFalse();
        assertThat(InternalTokenFilter.isInternalPath("/stats/summary")).isFalse();
    }
}
