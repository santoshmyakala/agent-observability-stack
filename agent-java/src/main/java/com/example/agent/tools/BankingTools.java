package com.example.agent.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

/**
 * Mock banking tools the agent can call. All data is fake and in-memory:
 * the point of the project is the tracing, not the banking.
 */
@Component
public class BankingTools {

    record Account(String id, String owner, String currency, BigDecimal balance) {
    }

    record Transaction(String date, String description, BigDecimal amount) {
    }

    private static final Map<String, Account> ACCOUNTS = Map.of(
            "ACC-1001", new Account("ACC-1001", "demo-user", "SEK", new BigDecimal("24850.75")),
            "ACC-2002", new Account("ACC-2002", "demo-user", "EUR", new BigDecimal("1310.20")));

    private static final Map<String, List<Transaction>> TRANSACTIONS = Map.of(
            "ACC-1001", List.of(
                    new Transaction("2026-12-27", "ICA Maxi", new BigDecimal("-842.50")),
                    new Transaction("2026-12-25", "Salary", new BigDecimal("32000.00")),
                    new Transaction("2026-12-22", "SL Access card", new BigDecimal("-1010.00")),
                    new Transaction("2026-12-20", "Rent", new BigDecimal("-9800.00"))),
            "ACC-2002", List.of(
                    new Transaction("2026-12-18", "Flight booking", new BigDecimal("-245.00")),
                    new Transaction("2026-12-02", "Transfer in", new BigDecimal("500.00"))));

    /** Fixed demo rates against SEK. */
    private static final Map<String, BigDecimal> RATES_TO_SEK = Map.of(
            "SEK", BigDecimal.ONE,
            "EUR", new BigDecimal("11.50"),
            "USD", new BigDecimal("10.60"),
            "INR", new BigDecimal("0.125"));

    private final ObjectMapper json;

    public BankingTools(ObjectMapper json) {
        this.json = json;
    }

    /** Tool definitions in OpenAI function-calling format. */
    public ArrayNode definitions() {
        ArrayNode tools = json.createArrayNode();
        tools.add(function("get_account_balance",
                "Get the current balance of a bank account.",
                Map.of("account_id", "Account id, e.g. ACC-1001"),
                List.of("account_id")));
        tools.add(function("get_recent_transactions",
                "List the most recent transactions on a bank account.",
                Map.of("account_id", "Account id, e.g. ACC-1001"),
                List.of("account_id")));
        tools.add(function("convert_currency",
                "Convert an amount between currencies (SEK, EUR, USD, INR).",
                Map.of("amount", "Amount to convert, as a number",
                        "from", "Source currency code",
                        "to", "Target currency code"),
                List.of("amount", "from", "to")));
        return tools;
    }

    /** Runs a tool and returns its JSON result as a string. Unknown tools return an error object. */
    public String execute(String name, JsonNode args) {
        return switch (name) {
            case "get_account_balance" -> balance(args.path("account_id").asText());
            case "get_recent_transactions" -> transactions(args.path("account_id").asText());
            case "convert_currency" -> convert(
                    args.path("amount").asText("0"),
                    args.path("from").asText(),
                    args.path("to").asText());
            default -> error("Unknown tool: " + name);
        };
    }

    private String balance(String accountId) {
        Account a = ACCOUNTS.get(accountId);
        if (a == null) {
            return error("Account not found: " + accountId);
        }
        ObjectNode out = json.createObjectNode();
        out.put("account_id", a.id());
        out.put("currency", a.currency());
        out.put("balance", a.balance());
        return out.toString();
    }

    private String transactions(String accountId) {
        List<Transaction> txs = TRANSACTIONS.get(accountId);
        if (txs == null) {
            return error("Account not found: " + accountId);
        }
        ArrayNode arr = json.createArrayNode();
        for (Transaction t : txs) {
            ObjectNode n = arr.addObject();
            n.put("date", t.date());
            n.put("description", t.description());
            n.put("amount", t.amount());
        }
        return arr.toString();
    }

    private String convert(String amountText, String from, String to) {
        BigDecimal fromRate = RATES_TO_SEK.get(from.toUpperCase());
        BigDecimal toRate = RATES_TO_SEK.get(to.toUpperCase());
        if (fromRate == null || toRate == null) {
            return error("Unsupported currency. Supported: " + RATES_TO_SEK.keySet());
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(amountText);
        } catch (NumberFormatException e) {
            return error("Invalid amount: " + amountText);
        }
        BigDecimal result = amount.multiply(fromRate).divide(toRate, 2, RoundingMode.HALF_UP);
        ObjectNode out = json.createObjectNode();
        out.put("amount", amount);
        out.put("from", from.toUpperCase());
        out.put("to", to.toUpperCase());
        out.put("result", result);
        out.put("note", "Demo rates, not real market data");
        return out.toString();
    }

    private String error(String message) {
        ObjectNode out = json.createObjectNode();
        out.put("error", message);
        return out.toString();
    }

    private ObjectNode function(String name, String description, Map<String, String> params, List<String> required) {
        ObjectNode tool = json.createObjectNode();
        tool.put("type", "function");
        ObjectNode fn = tool.putObject("function");
        fn.put("name", name);
        fn.put("description", description);
        ObjectNode schema = fn.putObject("parameters");
        schema.put("type", "object");
        ObjectNode props = schema.putObject("properties");
        params.forEach((p, desc) -> {
            ObjectNode prop = props.putObject(p);
            prop.put("type", "amount".equals(p) ? "number" : "string");
            prop.put("description", desc);
        });
        ArrayNode req = schema.putArray("required");
        required.forEach(req::add);
        return tool;
    }
}
