package com.example.agent.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BankingToolsTest {

    private final ObjectMapper json = new ObjectMapper();
    private final BankingTools tools = new BankingTools(json);

    @Test
    void definesThreeFunctionTools() {
        assertThat(tools.definitions()).hasSize(3);
        assertThat(tools.definitions().get(0).path("type").asText()).isEqualTo("function");
    }

    @Test
    void returnsBalanceForKnownAccount() throws Exception {
        JsonNode out = json.readTree(tools.execute("get_account_balance",
                json.readTree("{\"account_id\":\"ACC-1001\"}")));
        assertThat(out.path("currency").asText()).isEqualTo("SEK");
        assertThat(out.path("balance").decimalValue()).isPositive();
    }

    @Test
    void returnsErrorForUnknownAccount() throws Exception {
        JsonNode out = json.readTree(tools.execute("get_account_balance",
                json.readTree("{\"account_id\":\"NOPE\"}")));
        assertThat(out.has("error")).isTrue();
    }

    @Test
    void convertsCurrency() throws Exception {
        JsonNode out = json.readTree(tools.execute("convert_currency",
                json.readTree("{\"amount\":100,\"from\":\"EUR\",\"to\":\"SEK\"}")));
        assertThat(out.path("result").decimalValue()).isEqualByComparingTo("1150.00");
    }

    @Test
    void unknownToolReturnsError() throws Exception {
        JsonNode out = json.readTree(tools.execute("transfer_money", json.createObjectNode()));
        assertThat(out.path("error").asText()).contains("Unknown tool");
    }
}
