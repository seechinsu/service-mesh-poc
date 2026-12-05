package io.github.seechinsu.servicemesh.shipping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.seechinsu.servicemesh.proto.inventory.GetStockRequest;
import io.github.seechinsu.servicemesh.proto.inventory.GetStockResponse;
import io.github.seechinsu.servicemesh.proto.inventory.InventoryServiceGrpc;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingQuoteRequest;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingQuoteResponse;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingServiceGrpc;
import io.grpc.Context;
import io.grpc.Deadline;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ShippingGrpcServiceTest {

    private static final int INBOUND_METADATA_LIMIT = 8 * 1024;

    private Server inventoryServer;
    private ManagedChannel inventoryChannel;
    private Server shippingServer;
    private ManagedChannel shippingChannel;
    private ShippingServiceGrpc.ShippingServiceBlockingStub shippingStub;

    private final AtomicInteger inventoryCallCount = new AtomicInteger();
    private final AtomicReference<String> lastRequestedSku = new AtomicReference<>();
    private final AtomicReference<Deadline> lastObservedDeadline = new AtomicReference<>();
    private final AtomicReference<BiConsumer<GetStockRequest, StreamObserver<GetStockResponse>>> inventoryBehavior =
            new AtomicReference<>();

    @BeforeEach
    void setUp() throws IOException {
        inventoryCallCount.set(0);
        lastRequestedSku.set(null);
        lastObservedDeadline.set(null);

        String inventoryServerName = InProcessServerBuilder.generateName();
        InventoryServiceGrpc.InventoryServiceImplBase stubInventoryService =
                new InventoryServiceGrpc.InventoryServiceImplBase() {
                    @Override
                    public void getStock(
                            GetStockRequest request, StreamObserver<GetStockResponse> responseObserver) {
                        inventoryCallCount.incrementAndGet();
                        lastRequestedSku.set(request.getSku());
                        lastObservedDeadline.set(Context.current().getDeadline());
                        inventoryBehavior.get().accept(request, responseObserver);
                    }
                };

        inventoryServer = InProcessServerBuilder.forName(inventoryServerName)
                .directExecutor()
                .addService(stubInventoryService)
                .build()
                .start();
        inventoryChannel = InProcessChannelBuilder.forName(inventoryServerName)
                .directExecutor()
                .maxInboundMetadataSize(INBOUND_METADATA_LIMIT)
                .build();

        InventoryGrpcClient inventoryClient = new InventoryGrpcClient(inventoryChannel, 4000L);
        ShippingGrpcService shippingService =
                new ShippingGrpcService(inventoryClient, new ShippingQuoteCalculator());

        String shippingServerName = InProcessServerBuilder.generateName();
        shippingServer = InProcessServerBuilder.forName(shippingServerName)
                .directExecutor()
                .addService(shippingService)
                .build()
                .start();
        shippingChannel = InProcessChannelBuilder.forName(shippingServerName)
                .directExecutor()
                .maxInboundMetadataSize(INBOUND_METADATA_LIMIT)
                .build();
        shippingStub = ShippingServiceGrpc.newBlockingStub(shippingChannel);
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        shutdownChannel(shippingChannel);
        shutdownServer(shippingServer);
        shutdownChannel(inventoryChannel);
        shutdownServer(inventoryServer);
    }

    @ParameterizedTest
    @CsvSource({
        "DUCK-001, us-east-a, 1250, DuckExpress, 699, 2",
        "DUCK-002, us-west-b, 400, PacificWing, 699, 4",
        "DUCK-003, us-west-b, 1600, PacificWing, 999, 4",
        "DUCK-004, eu-central-1, 750, StandardPost, 699, 3"
    })
    void getShippingQuoteCallsInventoryAndComputesDeterministicQuote(
            String sku,
            String warehouseZone,
            int weightGrams,
            String expectedCarrier,
            long expectedShippingCents,
            int expectedTransitDays) {
        inventoryBehavior.set((request, observer) -> {
            observer.onNext(GetStockResponse.newBuilder()
                    .setStock(25)
                    .setWarehouseZone(warehouseZone)
                    .setWeightGrams(weightGrams)
                    .build());
            observer.onCompleted();
        });

        ShippingQuoteResponse response = shippingStub.getShippingQuote(
                ShippingQuoteRequest.newBuilder().setSku(sku).build());

        assertEquals(1, inventoryCallCount.get());
        assertEquals(sku, lastRequestedSku.get());
        assertEquals(expectedCarrier, response.getCarrier());
        assertEquals(expectedShippingCents, response.getShippingCents());
        assertEquals("USD", response.getCurrency());
        assertEquals(expectedTransitDays, response.getTransitDays());
        assertEquals(warehouseZone, response.getWarehouseZone());
        assertEquals(weightGrams, response.getWeightGrams());
        assertTrue(response.getInventoryLatencyMs() >= 0L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t\n"})
    void blankSkuReturnsInvalidArgumentWithoutCallingInventory(String blankSku) {
        inventoryBehavior.set((request, observer) -> {
            throw new AssertionError("InventoryService.GetStock must not be called for blank SKU");
        });

        StatusRuntimeException ex = assertThrows(
                StatusRuntimeException.class,
                () -> shippingStub.getShippingQuote(
                        ShippingQuoteRequest.newBuilder().setSku(blankSku).build()));

        assertEquals(Status.Code.INVALID_ARGUMENT, ex.getStatus().getCode());
        assertEquals(0, inventoryCallCount.get());
    }

    @Test
    void propagatesUpstreamPermissionDeniedStatus() {
        inventoryBehavior.set((request, observer) -> observer.onError(
                Status.PERMISSION_DENIED
                        .withDescription("RBAC: access denied")
                        .asRuntimeException()));

        StatusRuntimeException ex = assertThrows(
                StatusRuntimeException.class,
                () -> shippingStub.getShippingQuote(
                        ShippingQuoteRequest.newBuilder().setSku("DUCK-001").build()));

        assertEquals(1, inventoryCallCount.get());
        assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());
        assertNotNull(ex.getStatus().getDescription());
        assertTrue(ex.getStatus().getDescription().contains("RBAC: access denied"));
    }

    @Test
    void propagatesUpstreamUnavailableStatus() {
        inventoryBehavior.set((request, observer) -> observer.onError(
                Status.UNAVAILABLE
                        .withDescription("upstream connect error")
                        .asRuntimeException()));

        StatusRuntimeException ex = assertThrows(
                StatusRuntimeException.class,
                () -> shippingStub.getShippingQuote(
                        ShippingQuoteRequest.newBuilder().setSku("DUCK-001").build()));

        assertEquals(1, inventoryCallCount.get());
        assertEquals(Status.Code.UNAVAILABLE, ex.getStatus().getCode());
        assertNotNull(ex.getStatus().getDescription());
        assertTrue(ex.getStatus().getDescription().contains("upstream connect error"));
    }

    @Test
    void propagatesUpstreamDeadlineExceededStatus() {
        inventoryBehavior.set((request, observer) -> observer.onError(
                Status.DEADLINE_EXCEEDED
                        .withDescription("deadline expired")
                        .asRuntimeException()));

        StatusRuntimeException ex = assertThrows(
                StatusRuntimeException.class,
                () -> shippingStub.getShippingQuote(
                        ShippingQuoteRequest.newBuilder().setSku("DUCK-001").build()));

        assertEquals(1, inventoryCallCount.get());
        assertEquals(Status.Code.DEADLINE_EXCEEDED, ex.getStatus().getCode());
        assertNotNull(ex.getStatus().getDescription());
        assertTrue(ex.getStatus().getDescription().contains("deadline expired"));
    }

    @Test
    void truncatesOversizedUpstreamDescriptionInsteadOfExceedingInboundMetadataLimit() {
        // Inventory's description fits on its own, but adding Shipping's prefix would exceed the limit.
        inventoryBehavior.set((request, observer) -> observer.onError(
                Status.PERMISSION_DENIED
                        .withDescription("a".repeat(INBOUND_METADATA_LIMIT - 16))
                        .asRuntimeException()));

        StatusRuntimeException ex = assertThrows(
                StatusRuntimeException.class,
                () -> shippingStub.getShippingQuote(
                        ShippingQuoteRequest.newBuilder().setSku("DUCK-001").build()));

        assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());
        assertEquals(
                "inventory-service GetStock failed: " + "a".repeat(256) + "...",
                ex.getStatus().getDescription());
    }

    @Test
    void truncationDoesNotSplitSurrogatePairAtBoundary() {
        String detailBeforeSurrogatePair = "\u20AC".repeat(255);
        inventoryBehavior.set((request, observer) -> observer.onError(
                Status.PERMISSION_DENIED
                        .withDescription(detailBeforeSurrogatePair + "\uD83D\uDE9A" + "z".repeat(64))
                        .asRuntimeException()));

        StatusRuntimeException ex = assertThrows(
                StatusRuntimeException.class,
                () -> shippingStub.getShippingQuote(
                        ShippingQuoteRequest.newBuilder().setSku("DUCK-001").build()));

        assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());
        assertEquals(
                "inventory-service GetStock failed: " + detailBeforeSurrogatePair + "...",
                ex.getStatus().getDescription());
    }

    @Test
    void preservesSurroundingWhitespaceOnNonblankSku() {
        String rawSku = "  DUCK-001  ";
        inventoryBehavior.set((request, observer) -> {
            observer.onNext(GetStockResponse.newBuilder()
                    .setStock(12)
                    .setWarehouseZone("us-east-a")
                    .setWeightGrams(300)
                    .build());
            observer.onCompleted();
        });

        shippingStub.getShippingQuote(ShippingQuoteRequest.newBuilder().setSku(rawSku).build());

        assertEquals(1, inventoryCallCount.get());
        assertEquals(rawSku, lastRequestedSku.get());
    }

    @Test
    void outboundInventoryCallCarriesConfiguredDeadline() {
        inventoryBehavior.set((request, observer) -> {
            observer.onNext(GetStockResponse.newBuilder()
                    .setStock(12)
                    .setWarehouseZone("us-east-a")
                    .setWeightGrams(300)
                    .build());
            observer.onCompleted();
        });

        shippingStub.getShippingQuote(ShippingQuoteRequest.newBuilder().setSku("DUCK-001").build());

        Deadline deadline = lastObservedDeadline.get();
        assertNotNull(deadline, "Expected outbound GetStock call to carry a gRPC deadline");
        long remainingMs = deadline.timeRemaining(TimeUnit.MILLISECONDS);
        assertTrue(remainingMs > 0L && remainingMs <= 4000L, "Expected deadline in (0, 4000]ms, got " + remainingMs);
    }

    private static void shutdownChannel(ManagedChannel channel) throws InterruptedException {
        if (channel != null) {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private static void shutdownServer(Server server) throws InterruptedException {
        if (server != null) {
            server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }
}
