package io.github.seechinsu.servicemesh.order;

import io.github.seechinsu.servicemesh.order.generated.types.DeleteInventoryResult;
import io.github.seechinsu.servicemesh.order.generated.types.PaymentHop;
import io.github.seechinsu.servicemesh.order.generated.types.PriceHop;
import io.github.seechinsu.servicemesh.order.generated.types.PricingScenario;
import io.github.seechinsu.servicemesh.order.generated.types.ShippingHop;
import io.github.seechinsu.servicemesh.order.generated.types.StockHop;
import io.github.seechinsu.servicemesh.proto.inventory.DeleteStockRequest;
import io.github.seechinsu.servicemesh.proto.inventory.GetStockRequest;
import io.github.seechinsu.servicemesh.proto.inventory.InventoryServiceGrpc.InventoryServiceBlockingStub;
import io.github.seechinsu.servicemesh.proto.payment.AuthorizePaymentRequest;
import io.github.seechinsu.servicemesh.proto.payment.PaymentServiceGrpc.PaymentServiceBlockingStub;
import io.github.seechinsu.servicemesh.proto.pricing.PriceRequest;
import io.github.seechinsu.servicemesh.proto.pricing.PriceResponse;
import io.github.seechinsu.servicemesh.proto.pricing.PricingServiceGrpc.PricingServiceBlockingStub;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingQuoteRequest;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingServiceGrpc.ShippingServiceBlockingStub;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.AbstractStub;
import io.grpc.stub.MetadataUtils;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
final class OrderUpstreams {

    private static final Logger log = LoggerFactory.getLogger(OrderUpstreams.class);
    private static final String INVENTORY = "inventory-service";

    private final InventoryServiceBlockingStub inventory;
    private final PricingServiceBlockingStub pricing;
    private final ShippingServiceBlockingStub shipping;
    private final PaymentServiceBlockingStub payment;
    private final long deadlineMs;

    OrderUpstreams(InventoryServiceBlockingStub inventory, PricingServiceBlockingStub pricing,
            ShippingServiceBlockingStub shipping, PaymentServiceBlockingStub payment,
            @Value("${order.grpc-deadline-ms}") long deadlineMs) {
        if (deadlineMs <= 2_000) {
            throw new IllegalArgumentException("order.grpc-deadline-ms must exceed the 2000 ms mesh timeout");
        }
        this.inventory = inventory;
        this.pricing = pricing;
        this.shipping = shipping;
        this.payment = payment;
        this.deadlineMs = deadlineMs;
    }

    StockHop stock(String sku, DemoHeaders headers) {
        GetStockRequest request = GetStockRequest.newBuilder().setSku(sku).build();
        var rpc = call(INVENTORY, inventory, headers, stub -> stub.getStock(request));
        var stock = rpc.response();
        return new StockHop(sku, stock.getStock(), stock.getWarehouseZone(), stock.getWeightGrams(), rpc.latencyMs());
    }

    PriceHop price(String sku, PricingScenario scenario, DemoHeaders headers) {
        PriceRequest request = PriceRequest.newBuilder().setSku(sku).build();
        RpcResult<PriceResponse> rpc;
        try {
            rpc = call("pricing-service", pricing, headers, stub -> switch (scenario) {
                case NORMAL -> stub.getPrice(request);
                case CONTROL -> stub.getControlPrice(request);
                case RETRY -> stub.getRetryPrice(request);
                case SLOW -> stub.getSlowPrice(request);
            });
        } catch (MeshUpstreamException failure) {
            logPricing(headers, scenario, failure.grpcStatus(), "unknown", failure.attempt());
            throw failure;
        }
        PriceResponse price = rpc.response();
        int priceCents;
        try {
            priceCents = toGraphqlInt("pricing-service", rpc.latencyMs(), "priceCents",
                    price.getPriceCents(), price.getAttempt());
        } catch (MeshUpstreamException failure) {
            logPricing(headers, scenario, failure.grpcStatus(), price.getVersion(), price.getAttempt());
            throw failure;
        }
        logPricing(headers, scenario, Status.Code.OK, price.getVersion(), price.getAttempt());
        return new PriceHop(sku, priceCents, price.getCurrency(),
                price.getVersion(), price.getAttempt(), rpc.latencyMs());
    }

    ShippingHop shipping(String sku, DemoHeaders headers) {
        ShippingQuoteRequest request = ShippingQuoteRequest.newBuilder().setSku(sku).build();
        var rpc = call("shipping-service", shipping, headers, stub -> stub.getShippingQuote(request));
        var quote = rpc.response();
        int shippingCents = toGraphqlInt("shipping-service", rpc.latencyMs(), "shippingCents",
                quote.getShippingCents(), null);
        int inventoryLatencyMs = toGraphqlInt("shipping-service", rpc.latencyMs(), "inventoryLatencyMs",
                quote.getInventoryLatencyMs(), null);
        return new ShippingHop(quote.getCarrier(), shippingCents, quote.getCurrency(),
                quote.getTransitDays(), quote.getWarehouseZone(), quote.getWeightGrams(),
                inventoryLatencyMs, rpc.latencyMs());
    }

    PaymentHop authorize(String sku, int totalCents, String currency, DemoHeaders headers) {
        AuthorizePaymentRequest request = AuthorizePaymentRequest.newBuilder()
                .setSku(sku).setAmountCents(totalCents).setCurrency(currency).build();
        var rpc = call("payment-service", payment, headers, stub -> stub.authorizePayment(request));
        return new PaymentHop(rpc.response().getStatus(), rpc.response().getReceiptId(), rpc.latencyMs());
    }

    DeleteInventoryResult deleteInventory(String sku, DemoHeaders headers) {
        DeleteStockRequest request = DeleteStockRequest.newBuilder().setSku(sku).build();
        var rpc = call(INVENTORY, inventory, headers, stub -> stub.deleteStock(request));
        return new DeleteInventoryResult(sku, rpc.response().getDeleted(), rpc.latencyMs());
    }

    private <S extends AbstractStub<S>, T> RpcResult<T> call(String service, S stub, DemoHeaders headers,
            Function<S, T> invoke) {
        long start = System.nanoTime();
        try {
            T response = invoke.apply(stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers.metadata()))
                    .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS));
            return new RpcResult<>(response, elapsedMs(start));
        } catch (StatusRuntimeException failure) {
            throw new MeshUpstreamException(service, elapsedMs(start), failure);
        }
    }

    private static int toGraphqlInt(String service, int latencyMs, String field, long value, Integer attempt) {
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new MeshUpstreamException(service, Status.Code.OUT_OF_RANGE, latencyMs,
                    service + " returned out-of-range " + field, attempt);
        }
        return (int) value;
    }

    private static int elapsedMs(long start) {
        long millis = TimeUnit.NANOSECONDS.toMillis(Math.max(0L, System.nanoTime() - start));
        return (int) Math.min(Integer.MAX_VALUE, millis);
    }

    private static void logPricing(DemoHeaders headers, PricingScenario scenario, Status.Code status,
            String version, Integer attempt) {
        log.atInfo()
                .addKeyValue("demoId", headers.demoId())
                .addKeyValue("scenario", scenario)
                .addKeyValue("grpcStatus", status)
                .addKeyValue("version", version)
                .addKeyValue("attempt", attempt)
                .log("Pricing exchange");
    }

    private record RpcResult<T>(T response, int latencyMs) {
    }
}
