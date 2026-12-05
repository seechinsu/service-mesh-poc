package io.github.seechinsu.servicemesh.shipping;

import io.github.seechinsu.servicemesh.proto.inventory.GetStockRequest;
import io.github.seechinsu.servicemesh.proto.inventory.GetStockResponse;
import io.github.seechinsu.servicemesh.proto.inventory.InventoryServiceGrpc;
import io.grpc.ManagedChannel;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class InventoryGrpcClient {

    private final InventoryServiceGrpc.InventoryServiceBlockingStub blockingStub;
    private final long deadlineMs;

    @Autowired
    public InventoryGrpcClient(ManagedChannel inventoryManagedChannel, ShippingProperties properties) {
        this(inventoryManagedChannel, properties.inventoryDeadlineMs());
    }

    public InventoryGrpcClient(ManagedChannel channel, long deadlineMs) {
        this.blockingStub = InventoryServiceGrpc.newBlockingStub(channel);
        this.deadlineMs = deadlineMs;
    }

    public GetStockResponse getStock(String sku) {
        GetStockRequest request = GetStockRequest.newBuilder().setSku(sku).build();
        return blockingStub
                .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
                .getStock(request);
    }
}
