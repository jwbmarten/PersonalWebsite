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

    private void registerAndIngest() throws Exception {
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
                .andExpect(status().isOk());
    }

    /** Memorycard formats this exact document in its recap golden test. */
    @Test
    void theRecapDataOfTheSyntheticBatchMatchesTheFixture() throws Exception {
        registerAndIngest();
        String actual = mvc.perform(MockMvcRequestBuilders.get("/internal/memorycard/recaps/2026-11-28")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        if (System.getenv("MEMORYCARD_DUMP_CONTRACT") != null) {
            System.out.println("CONTRACT-RECAP-DATA " + actual);
        }
        org.skyscreamer.jsonassert.JSONAssert.assertEquals(fixture("recap-data.json"), actual, true);
    }

    /**
     * Each recap state response has exactly the fields of its example in {@code recap-claim.json},
     * which Memorycard's client tests parse. Values such as tokens and times differ per run.
     */
    @Test
    void recapStateResponsesHaveTheDocumentedShapes() throws Exception {
        registerAndIngest();
        JsonNode examples = mapper.readTree(fixture("recap-claim.json"));
        String channelId = mapper.readTree(fixture("channel-registration.json")).get("channelId").asText();
        String path = "/internal/memorycard/recaps/2026-11-28";
        String claimBody = "{\"channelId\":\"" + channelId + "\"}";
        clock.set(java.time.Instant.parse("2026-11-29T13:00:00Z"));

        JsonNode claimed = postJson(path + "/claim", claimBody);
        assertSameFields(examples.get("claimed"), claimed);
        assertSameFields(examples.get("busy"), postJson(path + "/claim", claimBody));
        JsonNode sending = postJson(path + "/sending", "{\"channelId\":\"" + channelId + "\",\"claimToken\":\""
                + claimed.get("claimToken").asText() + "\"}");
        assertSameFields(examples.get("sending"), sending);

        clock.set(java.time.Instant.parse("2026-11-29T13:30:00Z"));
        JsonNode takeover = postJson(path + "/claim", claimBody);
        assertSameFields(examples.get("takeover"), takeover);
        String posted = mvc.perform(MockMvcRequestBuilders.put(path).header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"channelId\":\"" + channelId + "\",\"claimToken\":\""
                                + takeover.get("claimToken").asText()
                                + "\",\"status\":\"posted\",\"messageId\":\"1574801768448000999\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertSameFields(examples.get("posted"), mapper.readTree(posted));
        assertSameFields(examples.get("done"), postJson(path + "/claim", claimBody));
    }

    private JsonNode postJson(String path, String body) throws Exception {
        return mapper.readTree(mvc.perform(MockMvcRequestBuilders.post(path).header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static void assertSameFields(JsonNode example, JsonNode actual) {
        assertThat(example).as("example").isNotNull();
        List<String> expected = new ArrayList<>();
        example.fieldNames().forEachRemaining(expected::add);
        List<String> fields = new ArrayList<>();
        actual.fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(actual.get("state") == null ? null : actual.get("state").asText())
                .isEqualTo(example.get("state") == null ? null : example.get("state").asText());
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
