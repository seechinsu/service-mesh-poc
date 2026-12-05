package io.github.seechinsu.servicemesh.order;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsData;
import com.netflix.graphql.dgs.DgsEntityFetcher;
import com.netflix.graphql.dgs.DgsMutation;
import com.netflix.graphql.dgs.DgsQuery;
import com.netflix.graphql.dgs.InputArgument;
import graphql.execution.DataFetcherResult;
import graphql.schema.DataFetchingEnvironment;
import io.github.seechinsu.servicemesh.order.generated.DgsConstants;
import io.github.seechinsu.servicemesh.order.generated.types.DeleteInventoryResult;
import io.github.seechinsu.servicemesh.order.generated.types.PaymentHop;
import io.github.seechinsu.servicemesh.order.generated.types.PriceHop;
import io.github.seechinsu.servicemesh.order.generated.types.PricingScenario;
import io.github.seechinsu.servicemesh.order.generated.types.QuoteResult;
import io.github.seechinsu.servicemesh.order.generated.types.ShippingHop;
import io.github.seechinsu.servicemesh.order.generated.types.StockHop;
import io.github.seechinsu.servicemesh.order.generated.types.User;
import io.grpc.Status;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import org.springframework.web.bind.annotation.RequestHeader;

@DgsComponent
public class OrderDataFetcher {

    private static final String DEFAULT_SKU = "rubber-duck";

    private final OrderUpstreams upstreams;

    OrderDataFetcher(OrderUpstreams upstreams) {
        this.upstreams = upstreams;
    }

    @DgsData(parentType = DgsConstants.QUERY_TYPE, field = DgsConstants.QUERY.Quote)
    @DgsData(parentType = DgsConstants.USER.TYPE_NAME, field = DgsConstants.USER.Quote)
    public DataFetcherResult<QuoteResult> quote(@InputArgument String sku, @InputArgument PricingScenario scenario,
            @RequestHeader(value = "X-Canary", required = false) String canary,
            @RequestHeader(value = "X-Demo-Id", required = false) String demoId,
            @RequestHeader(value = "X-Fail-First", required = false) String failFirst,
            DataFetchingEnvironment environment) {
        return buildQuote(Objects.requireNonNullElse(sku, DEFAULT_SKU),
                Objects.requireNonNullElse(scenario, PricingScenario.NORMAL),
                DemoHeaders.validated(canary, demoId, failFirst), environment);
    }

    @DgsEntityFetcher(name = DgsConstants.USER.TYPE_NAME)
    public User resolveUserEntity(Map<String, Object> values) {
        Object id = values.get(DgsConstants.USER.Id);
        return id == null ? null : User.newBuilder().id(id.toString()).build();
    }

    @DgsQuery
    public PriceHop priceOnly(@InputArgument String sku, @InputArgument PricingScenario scenario,
            @RequestHeader(value = "X-Canary", required = false) String canary,
            @RequestHeader(value = "X-Demo-Id", required = false) String demoId,
            @RequestHeader(value = "X-Fail-First", required = false) String failFirst) {
        return upstreams.price(Objects.requireNonNullElse(sku, DEFAULT_SKU),
                Objects.requireNonNullElse(scenario, PricingScenario.NORMAL), DemoHeaders.validated(canary, demoId, failFirst));
    }

    @DgsMutation
    public DeleteInventoryResult deleteInventory(@InputArgument String sku,
            @RequestHeader(value = "X-Canary", required = false) String canary,
            @RequestHeader(value = "X-Demo-Id", required = false) String demoId,
            @RequestHeader(value = "X-Fail-First", required = false) String failFirst) {
        return upstreams.deleteInventory(Objects.requireNonNullElse(sku, DEFAULT_SKU),
                DemoHeaders.validated(canary, demoId, failFirst));
    }

    private DataFetcherResult<QuoteResult> buildQuote(String sku, PricingScenario scenario, DemoHeaders headers,
            DataFetchingEnvironment environment) {
        var result = DataFetcherResult.<QuoteResult>newResult();
        StockHop stock = hop(result, environment, () -> upstreams.stock(sku, headers));
        PriceHop price = hop(result, environment, () -> upstreams.price(sku, scenario, headers));
        ShippingHop shipping = hop(result, environment, () -> upstreams.shipping(sku, headers));

        Integer total = null;
        PaymentHop payment = null;
        if (price != null) {
            long totalLong = (long) price.getPriceCents() + (shipping == null ? 0L : (long) shipping.getShippingCents());
            if (totalLong < Integer.MIN_VALUE || totalLong > Integer.MAX_VALUE) {
                result.error(new MeshUpstreamException("order-service", Status.Code.OUT_OF_RANGE, 0,
                        "quote totalCents overflows 32-bit GraphQL Int", null).toGraphQLError(environment));
            } else {
                int amount = (int) totalLong;
                total = amount;
                payment = hop(result, environment, () -> upstreams.authorize(sku, amount, price.getCurrency(), headers));
            }
        }
        return result.data(new QuoteResult(sku, scenario, stock, price, shipping, payment, total)).build();
    }

    private static <T> T hop(DataFetcherResult.Builder<QuoteResult> result, DataFetchingEnvironment environment,
            Supplier<T> call) {
        try {
            return call.get();
        } catch (MeshUpstreamException failure) {
            result.error(failure.toGraphQLError(environment));
            return null;
        }
    }
}
