package io.github.seechinsu.servicemesh.shipping;

import io.github.seechinsu.servicemesh.proto.inventory.GetStockResponse;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingQuoteRequest;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingQuoteResponse;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingServiceGrpc;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ShippingGrpcService extends ShippingServiceGrpc.ShippingServiceImplBase {

    private static final Logger log = LoggerFactory.getLogger(ShippingGrpcService.class);

    private final InventoryGrpcClient inventoryClient;
    private final ShippingQuoteCalculator quoteCalculator;

    public ShippingGrpcService(InventoryGrpcClient inventoryClient, ShippingQuoteCalculator quoteCalculator) {
        this.inventoryClient = inventoryClient;
        this.quoteCalculator = quoteCalculator;
    }

    @Override
    public void getShippingQuote(
            ShippingQuoteRequest request, StreamObserver<ShippingQuoteResponse> responseObserver) {
        String rawSku = request.getSku();
        if (rawSku == null || rawSku.isBlank()) {
            responseObserver.onError(
                    Status.INVALID_ARGUMENT
                            .withDescription("sku must not be blank")
                            .asRuntimeException());
            return;
        }
        String sku = rawSku.trim();

        long startNanos = System.nanoTime();
        GetStockResponse stock;
        try {
            stock = inventoryClient.getStock(sku);
        } catch (StatusRuntimeException ex) {
            Status upstreamStatus = ex.getStatus();
            String description = buildUpstreamErrorDescription(upstreamStatus);
            log.warn("Inventory GetStock failed for sku={} status={}", sku, upstreamStatus.getCode());
            responseObserver.onError(
                    upstreamStatus.getCode().toStatus().withDescription(description).asRuntimeException());
            return;
        }
        long inventoryLatencyMs = TimeUnit.NANOSECONDS.toMillis(Math.max(0L, System.nanoTime() - startNanos));

        ShippingQuoteCalculator.Quote quote =
                quoteCalculator.calculate(stock.getWarehouseZone(), stock.getWeightGrams());

        ShippingQuoteResponse response = ShippingQuoteResponse.newBuilder()
                .setCarrier(quote.carrier())
                .setShippingCents(quote.shippingCents())
                .setCurrency(quote.currency())
                .setTransitDays(quote.transitDays())
                .setWarehouseZone(stock.getWarehouseZone())
                .setWeightGrams(stock.getWeightGrams())
                .setInventoryLatencyMs(inventoryLatencyMs)
                .build();

        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }

    private static String buildUpstreamErrorDescription(Status upstreamStatus) {
        String upstreamDescription = upstreamStatus.getDescription();
        if (upstreamDescription != null && !upstreamDescription.isBlank()) {
            return "inventory-service GetStock failed: " + upstreamDescription;
        }
        return "inventory-service GetStock failed with " + upstreamStatus.getCode().name();
    }
}
