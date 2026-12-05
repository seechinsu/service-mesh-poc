package io.github.seechinsu.servicemesh.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.netflix.graphql.dgs.DgsQueryExecutor;
import graphql.ExecutionResult;
import io.github.seechinsu.servicemesh.order.InProcessUpstreams.Call;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(InProcessUpstreams.class)
@ExtendWith(OutputCaptureExtension.class)
class OrderSubgraphTest {

    private static final String QUOTE = """
            query {
              quote%s {
                sku scenario
                stock { stock warehouseZone weightGrams }
                price { priceCents currency version attempt }
                shipping { carrier shippingCents currency transitDays warehouseZone weightGrams inventoryLatencyMs }
                payment { status receiptId }
                totalCents
              }
            }
            """;

    @Autowired
    private DgsQueryExecutor dgs;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InProcessUpstreams upstreams;

    @BeforeEach
    void clearCalls() {
        upstreams.calls.clear();
    }

    @Test
    void quoteReturnsAllHopsWithPerCallDeadlines() {
        ExecutionResult result = dgs.execute(QUOTE.formatted(""));
        assertThat(result.getErrors()).isEmpty();
        assertThat(quote(result))
                .containsEntry("sku", "rubber-duck")
                .containsEntry("scenario", "NORMAL")
                .containsEntry("stock", Map.of("stock", 42, "warehouseZone", "us-east-a", "weightGrams", 250))
                .containsEntry("price", Map.of("priceCents", 1999, "currency", "USD", "version", "v1", "attempt", 1))
                .containsEntry("shipping", Map.of("carrier", "DuckPost", "shippingCents", 499, "currency", "USD",
                        "transitDays", 2, "warehouseZone", "us-east-a", "weightGrams", 250, "inventoryLatencyMs", 17))
                .containsEntry("payment", Map.of("status", "AUTHORIZED", "receiptId", "rubber-duck-USD-2498"))
                .containsEntry("totalCents", 2498);
        assertThat(upstreams.calls).extracting(Call::method)
                .containsExactly("GetStock", "GetPrice", "GetShippingQuote", "AuthorizePayment");
        assertThat(upstreams.calls).allSatisfy(call -> assertThat(call.deadlineMs()).isBetween(4_000L, 8_000L));
    }

    @Test
    void federationExposesSdlAndResolvesUserQuote() {
        String sdl = dgs.executeAndExtractJsonPath("{ _service { sdl } }", "data._service.sdl");
        assertThat(sdl).contains("https://specs.apollo.dev/federation/v2.0")
                .containsPattern("type User @key\\(fields\\s*:\\s*\"id\"");

        ExecutionResult result = dgs.execute("""
                {
                  _entities(representations: [{__typename: "User", id: "u-2"}]) {
                    ... on User { id quote { price { version } } }
                  }
                }
                """);
        assertThat(result.getErrors()).isEmpty();
        assertThat(result.toSpecification()).containsEntry("data", Map.of("_entities", List.of(
                Map.of("id", "u-2", "quote", Map.of("price", Map.of("version", "v1"))))));
        assertThat(upstreams.calls).extracting(Call::method)
                .containsExactly("GetStock", "GetPrice", "GetShippingQuote", "AuthorizePayment");
    }

    @ParameterizedTest
    @CsvSource({"NORMAL,GetPrice,1", "CONTROL,GetControlPrice,1", "RETRY,GetRetryPrice,2", "SLOW,GetSlowPrice,1"})
    void priceOnlyRoutesExactlyOnceAndForwardsValidatedHeaders(String scenario, String method, int attempt,
            CapturedOutput output) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Canary", "TrUe");
        headers.set("X-Demo-Id", "demo-123.a_B");
        headers.set("X-Fail-First", "5");
        ExecutionResult result = dgs.execute("{ priceOnly(scenario: %s) { attempt } }".formatted(scenario),
                Map.of(), Map.of(), headers);
        assertThat(result.getErrors()).isEmpty();
        assertThat(result.toSpecification()).containsEntry("data", Map.of("priceOnly", Map.of("attempt", attempt)));
        assertThat(upstreams.calls).singleElement()
                .extracting(Call::method, Call::canary, Call::demoId, Call::failFirst)
                .containsExactly(method, "true", "demo-123.a_B", "5");
        assertThat(output.getOut().lines().filter(line -> line.contains("Pricing exchange")))
                .singleElement().asString().contains("\"demoId\":\"demo-123.a_B\"", "\"scenario\":\"" + scenario + "\"",
                        "\"grpcStatus\":\"OK\"", "\"version\":\"v1\"", "\"attempt\":" + attempt);
    }

    @Test
    void invalidHeadersAreNeitherForwardedNorLogged(CapturedOutput output) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Canary", "true\r\nx-other: true");
        headers.set("X-Demo-Id", "invalid\r\ninjected");
        headers.set("X-Fail-First", "6");
        assertThat(dgs.execute("{ priceOnly { version } }", Map.of(), Map.of(), headers).getErrors()).isEmpty();
        assertThat(upstreams.calls).singleElement()
                .extracting(Call::canary, Call::demoId, Call::failFirst).containsOnlyNulls();
        assertThat(output.getOut().lines().filter(line -> line.contains("Pricing exchange")))
                .singleElement().asString().contains("\"demoId\":\"none\"");
        assertThat(output.getOut()).doesNotContain("injected");
    }

    @Test
    void quoteKeepsPriceAndPaymentWhenInventoryAndShippingAreDenied() {
        ExecutionResult result = dgs.execute(QUOTE.formatted("(sku: \"denied\")"));
        assertThat(result.getErrors()).extracting(error -> error.getExtensions().get("service"))
                .containsExactly("inventory-service", "shipping-service");
        assertThat(result.getErrors()).allSatisfy(error -> assertThat(error.getExtensions())
                .containsEntry("grpcStatus", "PERMISSION_DENIED").containsKey("latencyMs"));
        assertThat(quote(result)).containsEntry("stock", null).containsEntry("shipping", null)
                .containsEntry("price", Map.of("priceCents", 1999, "currency", "USD", "version", "v1", "attempt", 1))
                .containsEntry("payment", Map.of("status", "AUTHORIZED", "receiptId", "denied-USD-1999"))
                .containsEntry("totalCents", 1999);
    }

    @Test
    void quoteSkipsPaymentWhenPriceFails() {
        ExecutionResult result = dgs.execute(QUOTE.formatted("(sku: \"price-failed\", scenario: CONTROL)"));
        assertThat(meshError(result, "pricing-service", "UNAVAILABLE")).containsEntry("attempt", 1);
        assertThat(quote(result))
                .containsEntry("price", null).containsEntry("payment", null).containsEntry("totalCents", null);
        assertThat(upstreams.calls).extracting(Call::method)
                .containsExactly("GetStock", "GetControlPrice", "GetShippingQuote");
    }

    @Test
    void quoteHandlesOutOfRangePriceWithoutDroppingHealthyHops() {
        ExecutionResult result = dgs.execute(QUOTE.formatted("(sku: \"price-overflow\")"));
        assertThat(meshError(result, "pricing-service", "OUT_OF_RANGE")).containsEntry("attempt", 1);
        assertThat(quote(result))
                .containsEntry("stock", Map.of("stock", 42, "warehouseZone", "us-east-a", "weightGrams", 250))
                .containsEntry("price", null)
                .containsEntry("shipping", Map.of("carrier", "DuckPost", "shippingCents", 499, "currency", "USD",
                        "transitDays", 2, "warehouseZone", "us-east-a", "weightGrams", 250, "inventoryLatencyMs", 17))
                .containsEntry("payment", null)
                .containsEntry("totalCents", null);
        assertThat(upstreams.calls).extracting(Call::method)
                .containsExactly("GetStock", "GetPrice", "GetShippingQuote");
    }

    @Test
    void quoteHandlesOutOfRangeShippingWithoutDroppingPriceOrPayment() {
        ExecutionResult result = dgs.execute(QUOTE.formatted("(sku: \"shipping-overflow\")"));
        assertThat(meshError(result, "shipping-service", "OUT_OF_RANGE")).doesNotContainKey("attempt");
        assertThat(quote(result))
                .containsEntry("stock", Map.of("stock", 42, "warehouseZone", "us-east-a", "weightGrams", 250))
                .containsEntry("price", Map.of("priceCents", 1999, "currency", "USD", "version", "v1", "attempt", 1))
                .containsEntry("shipping", null)
                .containsEntry("payment", Map.of("status", "AUTHORIZED", "receiptId", "shipping-overflow-USD-1999"))
                .containsEntry("totalCents", 1999);
    }

    @Test
    void quoteHandlesTotalOverflowWithoutDroppingHopsOrAuthorizingTruncatedAmount() {
        ExecutionResult result = dgs.execute(QUOTE.formatted("(sku: \"total-overflow\")"));
        assertThat(meshError(result, "order-service", "OUT_OF_RANGE")).doesNotContainKey("attempt");
        assertThat(quote(result))
                .containsEntry("stock", Map.of("stock", 42, "warehouseZone", "us-east-a", "weightGrams", 250))
                .containsEntry("price", Map.of("priceCents", Integer.MAX_VALUE, "currency", "USD", "version", "v1", "attempt", 1))
                .containsEntry("shipping", Map.of("carrier", "DuckPost", "shippingCents", 499, "currency", "USD",
                        "transitDays", 2, "warehouseZone", "us-east-a", "weightGrams", 250, "inventoryLatencyMs", 17))
                .containsEntry("payment", null)
                .containsEntry("totalCents", null);
        assertThat(upstreams.calls).extracting(Call::method)
                .containsExactly("GetStock", "GetPrice", "GetShippingQuote");
    }

    @Test
    void deleteInventoryMapsPermissionDenied() {
        ExecutionResult result = dgs.execute("mutation { deleteInventory { deleted } }");
        assertThat(meshError(result, "inventory-service", "PERMISSION_DENIED")).doesNotContainKey("attempt");
        assertThat(upstreams.calls).extracting(Call::method).containsExactly("DeleteStock");
    }

    @Test
    void controlAndSlowMapPricingErrorsWithoutRetrying() {
        ExecutionResult control = dgs.execute("{ priceOnly(sku: \"price-failed\", scenario: CONTROL) { version } }");
        assertThat(meshError(control, "pricing-service", "UNAVAILABLE")).containsEntry("attempt", 1);
        ExecutionResult slow = dgs.execute("{ priceOnly(sku: \"price-failed\", scenario: SLOW) { version } }");
        assertThat(meshError(slow, "pricing-service", "DEADLINE_EXCEEDED")).doesNotContainKey("attempt");
        assertThat(upstreams.calls).extracting(Call::method).containsExactly("GetControlPrice", "GetSlowPrice");
    }

    @Test
    void servesGraphqlAndActuatorReadinessOverHttp() throws Exception {
        mockMvc.perform(post("/graphql").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Canary", "TRUE")
                        .content("""
                                {"query": "{ priceOnly { version } }"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors").doesNotExist())
                .andExpect(jsonPath("$.data.priceOnly.version").value("v1"));
        assertThat(upstreams.calls).singleElement().satisfies(call -> assertThat(call.canary()).isEqualTo("true"));
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    private static Map<String, Object> quote(ExecutionResult result) {
        Map<String, Map<String, Object>> data = result.getData();
        return data.get("quote");
    }

    private static Map<String, Object> meshError(ExecutionResult result, String service, String status) {
        assertThat(result.getErrors()).hasSize(1);
        Map<String, Object> extensions = result.getErrors().getFirst().getExtensions();
        assertThat(extensions).containsEntry("service", service).containsEntry("grpcStatus", status);
        assertThat(extensions.get("latencyMs"))
                .isInstanceOfSatisfying(Integer.class, latency -> assertThat(latency).isNotNegative());
        return extensions;
    }
}
