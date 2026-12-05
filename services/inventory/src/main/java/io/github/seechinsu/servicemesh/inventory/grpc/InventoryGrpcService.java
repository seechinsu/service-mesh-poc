package io.github.seechinsu.servicemesh.inventory.grpc;

import io.github.seechinsu.servicemesh.proto.inventory.DeleteStockRequest;
import io.github.seechinsu.servicemesh.proto.inventory.DeleteStockResponse;
import io.github.seechinsu.servicemesh.proto.inventory.GetStockRequest;
import io.github.seechinsu.servicemesh.proto.inventory.GetStockResponse;
import io.github.seechinsu.servicemesh.proto.inventory.InventoryServiceGrpc;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.util.Locale;
import java.util.Map;
import org.springframework.grpc.server.service.GrpcService;

/**
 * Deterministic, in-memory {@code inventory.InventoryService} implementation.
 *
 * <p>There is no database and no state: every call is computed from the request so that
 * demo runs are reproducible. Access control is not implemented here either — Consul
 * intentions plus Envoy L7 RBAC decide who may reach {@code GetStock} or
 * {@code DeleteStock}.
 */
@GrpcService
public class InventoryGrpcService extends InventoryServiceGrpc.InventoryServiceImplBase {

    private static final Stock FALLBACK = new Stock(10, "us-east-a", 300);

    private static final Map<String, Stock> CATALOG =
            Map.of(
                    "rubber-duck", new Stock(42, "us-east-a", 250),
                    "mallard-pro", new Stock(15, "us-west-b", 480));

    @Override
    public void getStock(GetStockRequest request, StreamObserver<GetStockResponse> responseObserver) {
        String sku = request.getSku().strip();
        if (sku.isEmpty()) {
            responseObserver.onError(invalidArgument("sku must not be blank"));
            return;
        }
        Stock stock = CATALOG.getOrDefault(sku.toLowerCase(Locale.ROOT), FALLBACK);
        responseObserver.onNext(GetStockResponse.newBuilder()
                .setStock(stock.stock())
                .setWarehouseZone(stock.warehouseZone())
                .setWeightGrams(stock.weightGrams())
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void deleteStock(DeleteStockRequest request, StreamObserver<DeleteStockResponse> responseObserver) {
        String sku = request.getSku().strip();
        if (sku.isEmpty()) {
            responseObserver.onError(invalidArgument("sku must not be blank"));
            return;
        }
        // Harmless dry run: nothing is deleted and no state exists to mutate. Reaching this
        // handler at all already proves the caller passed the destination Envoy L7 RBAC
        // filter (remote callers get PERMISSION_DENIED before the RPC is delivered).
        responseObserver.onNext(DeleteStockResponse.newBuilder().setDeleted(false).build());
        responseObserver.onCompleted();
    }

    private static StatusRuntimeException invalidArgument(String description) {
        return Status.INVALID_ARGUMENT.withDescription(description).asRuntimeException();
    }

    private record Stock(int stock, String warehouseZone, int weightGrams) {}
}
