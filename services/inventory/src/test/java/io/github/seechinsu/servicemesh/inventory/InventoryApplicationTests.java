package io.github.seechinsu.servicemesh.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.seechinsu.servicemesh.proto.inventory.GetStockRequest;
import io.github.seechinsu.servicemesh.proto.inventory.GetStockResponse;
import io.github.seechinsu.servicemesh.proto.inventory.InventoryServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.inprocess.InProcessChannelBuilder;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Boots the real application context: the Actuator readiness probe must answer on the
 * loopback HTTP port and the gRPC service must be registered with the gRPC server.
 *
 * <p>The tests use an in-process gRPC server and an ephemeral HTTP port so that parallel
 * Gradle workers never contend for the production 127.0.0.1:9090 / :8080 listeners.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "server.address=127.0.0.1",
            "spring.grpc.server.inprocess.name=inventory-application-tests",
            "spring.grpc.server.port=0"
        })
class InventoryApplicationTests {

    private static final String IN_PROCESS_SERVER = "inventory-application-tests";

    @Value("${local.server.port}")
    private int httpPort;

    @Test
    void readinessProbeReportsUp() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + httpPort + "/actuator/health/readiness"))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();

        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.body().contains("\"status\":\"UP\""), response.body());
    }

    @Test
    void grpcServiceIsRegisteredWithTheSpringGrpcServer() throws Exception {
        ManagedChannel channel = InProcessChannelBuilder.forName(IN_PROCESS_SERVER).build();
        try {
            GetStockResponse response = InventoryServiceGrpc.newBlockingStub(channel)
                    .getStock(GetStockRequest.newBuilder().setSku("rubber-duck").build());
            assertEquals(42, response.getStock());
            assertEquals("us-east-a", response.getWarehouseZone());
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }
}
