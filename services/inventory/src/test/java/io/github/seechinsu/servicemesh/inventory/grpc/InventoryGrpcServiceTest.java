package io.github.seechinsu.servicemesh.inventory.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.seechinsu.servicemesh.proto.inventory.DeleteStockRequest;
import io.github.seechinsu.servicemesh.proto.inventory.DeleteStockResponse;
import io.github.seechinsu.servicemesh.proto.inventory.GetStockRequest;
import io.github.seechinsu.servicemesh.proto.inventory.GetStockResponse;
import io.github.seechinsu.servicemesh.proto.inventory.InventoryServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Exercises the gRPC service over an in-process channel, exactly as a mesh caller would
 * see it (minus mTLS and L7 RBAC, which live in Envoy).
 */
class InventoryGrpcServiceTest {

    private io.grpc.Server server;

    private ManagedChannel channel;

    private InventoryServiceGrpc.InventoryServiceBlockingStub inventory;

    @BeforeEach
    void startServer() throws IOException {
        String serverName = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(new InventoryGrpcService())
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
        inventory = InventoryServiceGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void stopServer() throws InterruptedException {
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    @Test
    void getStockReturnsKnownSkuFromCatalog() {
        GetStockResponse rubberDuck = inventory.getStock(stockRequest("rubber-duck"));
        assertEquals(42, rubberDuck.getStock());
        assertEquals("us-east-a", rubberDuck.getWarehouseZone());
        assertEquals(250, rubberDuck.getWeightGrams());

        GetStockResponse mallardPro = inventory.getStock(stockRequest("mallard-pro"));
        assertEquals(15, mallardPro.getStock());
        assertEquals("us-west-b", mallardPro.getWarehouseZone());
        assertEquals(480, mallardPro.getWeightGrams());
    }

    @Test
    void getStockFallsBackDeterministicallyForUnknownSkus() {
        GetStockResponse first = inventory.getStock(stockRequest("not-in-the-catalog"));
        assertEquals(10, first.getStock());
        assertEquals("us-east-a", first.getWarehouseZone());
        assertEquals(300, first.getWeightGrams());
        assertTrue(first.getStock() > 0);

        assertEquals(first, inventory.getStock(stockRequest("not-in-the-catalog")));
        assertEquals(first, inventory.getStock(stockRequest("another-unknown-sku")));
    }

    @Test
    void getStockRejectsBlankSku() {
        StatusRuntimeException empty = assertThrows(
                StatusRuntimeException.class, () -> inventory.getStock(stockRequest("")));
        assertEquals(Status.Code.INVALID_ARGUMENT, empty.getStatus().getCode());

        StatusRuntimeException blank = assertThrows(
                StatusRuntimeException.class, () -> inventory.getStock(stockRequest("   ")));
        assertEquals(Status.Code.INVALID_ARGUMENT, blank.getStatus().getCode());
        assertTrue(blank.getStatus().getDescription().contains("sku"));
    }

    @Test
    void deleteStockIsHarmlessDryRunAndLeavesStockUnchanged() {
        int stockBefore = inventory.getStock(stockRequest("rubber-duck")).getStock();

        DeleteStockResponse response =
                inventory.deleteStock(DeleteStockRequest.newBuilder().setSku("rubber-duck").build());

        assertFalse(response.getDeleted());
        assertEquals(stockBefore, inventory.getStock(stockRequest("rubber-duck")).getStock());
    }

    @Test
    void deleteStockRejectsBlankSku() {
        StatusRuntimeException empty = assertThrows(
                StatusRuntimeException.class,
                () -> inventory.deleteStock(DeleteStockRequest.newBuilder().setSku("").build()));
        assertEquals(Status.Code.INVALID_ARGUMENT, empty.getStatus().getCode());

        StatusRuntimeException blank = assertThrows(
                StatusRuntimeException.class,
                () -> inventory.deleteStock(DeleteStockRequest.newBuilder().setSku("  ").build()));
        assertEquals(Status.Code.INVALID_ARGUMENT, blank.getStatus().getCode());
        assertTrue(blank.getStatus().getDescription().contains("sku"));
    }

    private static GetStockRequest stockRequest(String sku) {
        return GetStockRequest.newBuilder().setSku(sku).build();
    }
}
