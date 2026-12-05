package io.github.seechinsu.servicemesh.shipping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.seechinsu.servicemesh.proto.shipping.ShippingQuoteRequest;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.server.autoconfigure.GrpcServerProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.grpc.server.lifecycle.GrpcServerLifecycle;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.grpc.server.port=0"})
class ShippingApplicationTests {

    @LocalServerPort
    private int httpPort;

    @Autowired
    private GrpcServerLifecycle grpcServerLifecycle;

    @Autowired
    private GrpcServerProperties grpcServerProperties;

    @Autowired
    private ShippingGrpcService shippingGrpcService;

    @Autowired
    private InventoryGrpcClient inventoryGrpcClient;

    @Autowired
    private ManagedChannel inventoryManagedChannel;

    @Autowired
    private ShippingProperties shippingProperties;

    @Test
    void contextLoadsAndExposesReadinessProbeOnLoopback() throws Exception {
        assertNotNull(shippingGrpcService);
        assertNotNull(inventoryGrpcClient);
        assertNotNull(inventoryManagedChannel);
        assertFalse(inventoryManagedChannel.isShutdown());
        assertEquals("127.0.0.1", grpcServerProperties.getAddress().getHostAddress());
        assertEquals("127.0.0.1:9191", shippingProperties.inventoryTarget());
        assertEquals(4000L, shippingProperties.inventoryDeadlineMs());

        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(
                        HttpRequest.newBuilder()
                                .uri(URI.create("http://127.0.0.1:" + httpPort + "/actuator/health/readiness"))
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"status\":\"UP\""), "Unexpected readiness body: " + response.body());
    }

    @Test
    void grpcServerBindsOnLoopbackAndServesShippingService() throws Exception {
        assertTrue(grpcServerLifecycle.isRunning());
        int grpcPort = grpcServerLifecycle.getPort();
        assertTrue(grpcPort > 0);

        ManagedChannel channel = ManagedChannelBuilder.forAddress("127.0.0.1", grpcPort)
                .usePlaintext()
                .disableRetry()
                .build();
        try {
            ShippingServiceGrpc.ShippingServiceBlockingStub stub = ShippingServiceGrpc.newBlockingStub(channel);
            StatusRuntimeException ex = assertThrows(
                    StatusRuntimeException.class,
                    () -> stub.withDeadlineAfter(3, TimeUnit.SECONDS)
                            .getShippingQuote(ShippingQuoteRequest.newBuilder().setSku(" ").build()));
            assertEquals(Status.Code.INVALID_ARGUMENT, ex.getStatus().getCode());
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }
}
