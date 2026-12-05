package io.github.seechinsu.servicemesh.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.seechinsu.servicemesh.proto.payment.AuthorizePaymentRequest;
import io.github.seechinsu.servicemesh.proto.payment.AuthorizePaymentResponse;
import io.github.seechinsu.servicemesh.proto.payment.PaymentServiceGrpc;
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
            "spring.grpc.server.inprocess.name=payment-application-tests",
            "spring.grpc.server.port=0"
        })
class PaymentApplicationTests {

    private static final String IN_PROCESS_SERVER = "payment-application-tests";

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
            AuthorizePaymentResponse response = PaymentServiceGrpc.newBlockingStub(channel)
                    .authorizePayment(AuthorizePaymentRequest.newBuilder()
                            .setSku("rubber-duck")
                            .setAmountCents(499L)
                            .setCurrency("USD")
                            .build());
            assertEquals("AUTHORIZED", response.getStatus());
            assertTrue(response.getReceiptId().startsWith("dryrun-"));
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }
}
