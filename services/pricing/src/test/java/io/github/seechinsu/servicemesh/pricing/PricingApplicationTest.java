package io.github.seechinsu.servicemesh.pricing;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.seechinsu.servicemesh.proto.pricing.PriceRequest;
import io.github.seechinsu.servicemesh.proto.pricing.PricingServiceGrpc;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.LocalGrpcServerPort;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "spring.grpc.server.port=0")
@AutoConfigureRestTestClient
@ExtendWith(OutputCaptureExtension.class)
class PricingApplicationTest {

    @Autowired
    private RestTestClient http;

    @LocalGrpcServerPort
    private int grpcPort;

    @Test
    void readinessIsUpOverHttp() {
        http.get().uri("/actuator/health/readiness").exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    void globalInterceptorEnablesTrailersOnlyFailureOverHttp2(CapturedOutput output) throws InterruptedException {
        var channel = ManagedChannelBuilder.forAddress("127.0.0.1", grpcPort).usePlaintext().disableRetry().build();
        try {
            var headers = new AtomicReference<Metadata>();
            var trailers = new AtomicReference<Metadata>();
            var stub = PricingServiceGrpc.newBlockingStub(channel)
                    .withInterceptors(MetadataUtils.newCaptureMetadataInterceptor(headers, trailers));
            var demo = PricingGrpcServiceTest.withDemo(stub, "network-demo", "1");
            var request = PriceRequest.newBuilder().setSku("rubber-duck").build();

            var error = assertThrows(StatusRuntimeException.class,
                    () -> demo.withDeadlineAfter(5, SECONDS).getRetryPrice(request));
            assertEquals(Status.Code.UNAVAILABLE, error.getStatus().getCode());
            assertNull(headers.get(), "the retryable failure must not send initial headers");
            assertNotNull(trailers.get());
            var response = demo.withDeadlineAfter(5, SECONDS).getRetryPrice(request);
            assertEquals(2, response.getAttempt());
            assertEquals("v1", response.getVersion());

            var invalid = PricingGrpcServiceTest.withDemo(stub, "invalid/demo", "1");
            assertEquals(1, invalid.withDeadlineAfter(5, SECONDS).getRetryPrice(request).getAttempt());
            assertThat(output.getOut()).doesNotContain("invalid/demo");
            assertThat(output.getOut().lines().filter(line -> line.contains("Pricing request")).toList())
                    .satisfiesExactly(
                            line -> assertThat(line).contains("\"demoId\":\"network-demo\"", "\"method\":\"GetRetryPrice\"",
                                    "\"version\":\"v1\"", "\"attempt\":1", "\"outcome\":\"UNAVAILABLE\""),
                            line -> assertThat(line).contains("\"demoId\":\"network-demo\"", "\"method\":\"GetRetryPrice\"",
                                    "\"version\":\"v1\"", "\"attempt\":2", "\"outcome\":\"OK\""));
        } finally {
            channel.shutdownNow().awaitTermination(5, SECONDS);
        }
    }
}
