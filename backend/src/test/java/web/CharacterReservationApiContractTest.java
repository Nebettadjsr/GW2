package web;

import application.CachedCraftingProfitService;
import application.CraftingProfitService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import craft.CharacterAllocation;
import craft.CraftingSettings;
import model.AccountScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import repo.DiscChoice;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** STORY-MAT-008: request validation and effective settings of the character reservation fields. */
class CharacterReservationApiContractTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final List<CraftingSettings> calls = new ArrayList<>();
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        CachedCraftingProfitService service = new CachedCraftingProfitService(null, null, null, null, null, null, null, null) {
            @Override
            public ProfitOutcome profit(AccountScope scope, DiscChoice choice, CraftingSettings settings,
                    KeyedAdmission keyed, application.access.AccountContext readContext) {
                calls.add(settings);
                return new ProfitOutcome(new CraftingProfitService.ProfitData(List.of(), List.of(),
                        Map.of(), Map.of(), Map.of()), null);
            }
        };
        mvc = MockMvcBuilders.standaloneSetup(new CraftingProfitApiController(service,
                        new web.access.AccountAccessHttp("")))
                .defaultRequest(AuthorizedRequests.defaultRequest())
                .setControllerAdvice(new ApiExceptionHandler()).build();
    }

    private static String stack(String character, int slot, int reserved, int observed) {
        return "{\"character\":\"" + character + "\",\"slot\":" + slot + ",\"itemId\":200,\"reservedUnits\":" + reserved
                + ",\"observedCount\":" + observed + ",\"binding\":\"Account\",\"boundTo\":null}";
    }

    private static String settings(String quantities, String allocations) {
        return "{\"materialProtectionEnabled\":true,\"protectedCharacterQuantities\":" + quantities
                + (allocations == null ? "" : ",\"protectedCharacterAllocations\":" + allocations) + "}";
    }

    private org.springframework.test.web.servlet.ResultActions send(String settings) throws Exception {
        return mvc.perform(post("/api/crafting/profit").contentType(MediaType.APPLICATION_JSON)
                .content("{\"settings\":" + settings + "}"));
    }

    @Test
    void validFieldsAreSortedEchoedAndPassedToCalculation() throws Exception {
        String body = send(settings("{\"Bran\":{\"200\":30},\"Aria\":{\"200\":250,\"201\":0}}",
                "[" + stack("Aria", 9, 100, 100) + "," + stack("Aria", 2, 150, 200) + "]"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode echoed = JSON.readTree(body).get("settings");

        assertEquals(JSON.readTree("{\"Aria\":{\"200\":250},\"Bran\":{\"200\":30}}"), echoed.get("protectedCharacterQuantities"),
                "zero clears an item target");
        assertEquals(2, echoed.get("protectedCharacterAllocations").get(0).get("slot").asInt());
        assertEquals("Aria", echoed.get("protectedCharacterAllocations").get(0).get("character").asText());
        CraftingSettings passed = calls.getFirst();
        assertEquals(Map.of("Aria", Map.of(200, 250), "Bran", Map.of(200, 30)), passed.protectedCharacterQuantities);
        assertEquals(List.of(new CharacterAllocation("Aria", 2, 200, 150, 200, "Account", null),
                new CharacterAllocation("Aria", 9, 200, 100, 100, "Account", null)), passed.protectedCharacterAllocations);
        assertTrue(passed.hasFiniteReservations());
    }

    @Test
    void absentFieldsMeanNoCharacterReservation() throws Exception {
        JsonNode echoed = JSON.readTree(send("{\"materialProtectionEnabled\":true}").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("settings");
        assertTrue(echoed.get("protectedCharacterQuantities").isEmpty());
        assertTrue(echoed.get("protectedCharacterAllocations").isEmpty());
        assertTrue(calls.getFirst().protectedCharacterQuantities.isEmpty());
        assertEquals(false, calls.getFirst().hasFiniteReservations());
    }

    @Test
    void maximumTargetIsAcceptedAndStaysUnshrunk() throws Exception {
        JsonNode echoed = JSON.readTree(send(settings("{\"Aria\":{\"200\":2147483647}}", null)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("settings");
        assertEquals(Integer.MAX_VALUE, echoed.get("protectedCharacterQuantities").get("Aria").get("200").asInt());
    }

    static Stream<Object[]> invalid() {
        String ok = stack("Aria", 0, 250, 250);
        List<Object[]> c = new ArrayList<>();
        c.add(new Object[]{"fractional target", settings("{\"Aria\":{\"200\":1.5}}", null), "protectedCharacterQuantities"});
        c.add(new Object[]{"negative target", settings("{\"Aria\":{\"200\":-1}}", null), "protectedCharacterQuantities"});
        c.add(new Object[]{"target above int", settings("{\"Aria\":{\"200\":2147483648}}", null), "protectedCharacterQuantities"});
        c.add(new Object[]{"string target", settings("{\"Aria\":{\"200\":\"5\"}}", null), "protectedCharacterQuantities"});
        c.add(new Object[]{"bad item key", settings("{\"Aria\":{\"x\":5}}", null), "protectedCharacterQuantities"});
        c.add(new Object[]{"non-positive item key", settings("{\"Aria\":{\"0\":5}}", null), "protectedCharacterQuantities"});
        c.add(new Object[]{"blank name", settings("{\" \":{\"200\":5}}", null), "protectedCharacterQuantities"});
        c.add(new Object[]{"items not an object", settings("{\"Aria\":5}", null), "protectedCharacterQuantities"});
        c.add(new Object[]{"allocations not an array", settings("{\"Aria\":{\"200\":250}}", "{}"), "protectedCharacterAllocations"});
        c.add(new Object[]{"entry not an object", settings("{\"Aria\":{\"200\":250}}", "[5]"), "protectedCharacterAllocations"});
        c.add(new Object[]{"missing character", settings("{\"Aria\":{\"200\":250}}",
                "[" + ok.replace("\"character\":\"Aria\",", "") + "]"), "protectedCharacterAllocations"});
        c.add(new Object[]{"reserved above observed", settings("{\"Aria\":{\"200\":251}}",
                "[" + stack("Aria", 0, 251, 250) + "]"), "protectedCharacterAllocations"});
        c.add(new Object[]{"negative slot", settings("{\"Aria\":{\"200\":250}}",
                "[" + stack("Aria", -1, 250, 250) + "]"), "protectedCharacterAllocations"});
        c.add(new Object[]{"fractional slot", settings("{\"Aria\":{\"200\":250}}",
                "[" + ok.replace("\"slot\":0", "\"slot\":0.5") + "]"), "protectedCharacterAllocations"});
        c.add(new Object[]{"duplicate character and slot", settings("{\"Aria\":{\"200\":500}}",
                "[" + ok + "," + ok + "]"), "protectedCharacterAllocations"});
        c.add(new Object[]{"no target for the item", settings("{\"Bran\":{\"200\":250}}", "[" + ok + "]"),
                "protectedCharacterAllocations"});
        c.add(new Object[]{"wrong reserved sum", settings("{\"Aria\":{\"200\":249}}", "[" + ok + "]"),
                "protectedCharacterAllocations"});
        return c.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalid")
    void invalidInputIsRejectedNamingTheFieldBeforeCalculation(String label, String settings, String field) throws Exception {
        String body = send(settings).andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        assertTrue(body.contains(field), label + ": message must name " + field + " but was " + body);
        assertTrue(calls.isEmpty(), label + " must not reach calculation");
    }

    @Test
    void sameSlotOnDifferentCharactersIsAllowed() throws Exception {
        send(settings("{\"Aria\":{\"200\":250},\"Bran\":{\"200\":250}}",
                "[" + stack("Aria", 0, 250, 250) + "," + stack("Bran", 0, 250, 250) + "]")).andExpect(status().isOk());
        assertEquals(2, calls.getFirst().protectedCharacterAllocations.size());
    }
}
