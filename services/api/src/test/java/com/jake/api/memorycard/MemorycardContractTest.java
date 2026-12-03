package com.jake.api.memorycard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The contract shared with Memorycard (its {@code tests/contract/}; copies here under
 * {@code memorycard-contract/}, kept identical by Memorycard's {@code check_contract_sync.py}).
 * The request was produced by Memorycard's real parser and serializer from synthetic shares;
 * the full stack (filter, strict JSON, validation, reconciliation, PostgreSQL) must answer
 * exactly the expected response, and accept exactly the reason codes Memorycard can emit.
 */
class MemorycardContractTest extends MemorycardDatabaseTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    private static String fixture(String name) throws IOException {
        try (InputStream in = MemorycardContractTest.class.getResourceAsStream("/memorycard-contract/" + name)) {
            assertThat(in).as(name).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void theSyntheticBatchProducesTheExpectedOutcomes() throws Exception {
        JsonNode registration = mapper.readTree(fixture("channel-registration.json"));
        mvc.perform(MockMvcRequestBuilders.put("/internal/memorycard/channels/" + registration.get("channelId").asText())
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registration.get("body").toString()))
                .andExpect(status().isOk());

        mvc.perform(MockMvcRequestBuilders.put("/internal/memorycard/messages")
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fixture("ingest-request.json")))
                .andExpect(status().isOk())
                .andExpect(content().json(fixture("ingest-response.json"), true));

        // Replaying the same batch changes nothing (D27).
        mvc.perform(MockMvcRequestBuilders.put("/internal/memorycard/messages")
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fixture("ingest-request.json")))
                .andExpect(status().isOk())
                .andExpect(content().json(fixture("ingest-response.json")
                        .replace("\"created\"", "\"unchanged\""), true));
        assertThat(counted()).containsExactly(
                "1001 geohistory 2026-11-28 911",
                "1001 maptap 2026-11-28 884",
                "1002 maptap 2026-11-28 884",
                "1001 tradle 1728 3",
                "1002 tradle 1728 2");
    }

    @Test
    void theServerAcceptsExactlyTheReasonCodesMemorycardCanEmit() throws Exception {
        JsonNode codes = mapper.readTree(fixture("reason-codes.json"));
        assertThat(ReasonCodes.PARSER_ERRORS).containsExactlyInAnyOrderElementsOf(strings(codes.get("errors")));
        assertThat(ReasonCodes.PARSER_WARNINGS).containsExactlyInAnyOrderElementsOf(strings(codes.get("warnings")));
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asText()));
        return values;
    }
}
