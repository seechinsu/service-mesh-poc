package io.github.seechinsu.servicemesh.pricing;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import io.github.seechinsu.servicemesh.proto.pricing.PriceRequest;
import io.github.seechinsu.servicemesh.proto.pricing.PriceResponse;
import io.github.seechinsu.servicemesh.proto.pricing.PricingServiceGrpc;
import io.github.seechinsu.servicemesh.proto.pricing.PricingServiceGrpc.PricingServiceBlockingStub;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class PricingGrpcServiceTest {

    private static final PriceRequest DUCK = PriceRequest.newBuilder().setSku("rubber-duck").build();

    private Server server;
    private ManagedChannel channel;

    @AfterEach
    void shutDown() throws InterruptedException {
        if (channel != null) {
            channel.shutdownNow().awaitTermination(5, SECONDS);
        }
        if (server != null) {
            server.shutdownNow().awaitTermination(5, SECONDS);
        }
    }

    @ParameterizedTest
    @CsvSource({"v1, 1999, 2500", "v2, 1799, 2250"})
    void getPriceReturnsConfiguredVersionAndPrices(String version, long duckCents, long fallbackCents) throws IOException {
        var stub = withDemo(start(version, true, 0), "regular-price", "1");
        assertPrice(stub.getPrice(DUCK), version, duckCents);
        assertPrice(stub.getPrice(PriceRequest.newBuilder().setSku("hat").build()), version, fallbackCents);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " \t"})
    void getPriceRejectsBlankSku(String sku) throws IOException {
        var stub = start("v1", true, 0);
        var error = assertThrows(StatusRuntimeException.class,
                () -> stub.getPrice(PriceRequest.newBuilder().setSku(sku).build()));
        assertEquals(Status.Code.INVALID_ARGUMENT, error.getStatus().getCode());
    }

    @Test
    void faultAttemptsAreIndependentByMethodAndDemoId() throws IOException {
        var stub = start("v1", true, 0);
        var demo = withDemo(stub, "order.1-A", "1");
        assertUnavailable(1, () -> demo.getControlPrice(DUCK));
        assertUnavailable(1, () -> demo.getRetryPrice(DUCK));
        assertEquals(2, demo.getControlPrice(DUCK).getAttempt());
        assertEquals(2, demo.getRetryPrice(DUCK).getAttempt());

        var fresh = withDemo(stub, "fresh", "1");
        assertUnavailable(1, () -> fresh.getControlPrice(DUCK));
        assertUnavailable(1, () -> fresh.getRetryPrice(DUCK));
    }

    @Test
    void missingInvalidAndOversizedDemoIdsAreIgnored() throws IOException {
        var stub = start("v1", true, 0);
        assertEquals(1, withDemo(stub, null, "1").getRetryPrice(DUCK).getAttempt());
        assertEquals(1, withDemo(stub, "invalid/id", "1").getRetryPrice(DUCK).getAttempt());
        assertEquals(1, withDemo(stub, "a".repeat(65), "1").getControlPrice(DUCK).getAttempt());
        assertUnavailable(1, () -> withDemo(stub, "a".repeat(64), "1").getControlPrice(DUCK));
    }

    @Test
    void malformedOrOutOfRangeFailFirstDoesNotConsumeAnAttempt() throws IOException {
        var stub = start("v1", true, 0);
        assertEquals(1, withDemo(stub, "same-id", null).getRetryPrice(DUCK).getAttempt());
        for (String value : new String[] {"0", "-1", "6", "junk", "99999999999"}) {
            assertEquals(1, withDemo(stub, "same-id", value).getRetryPrice(DUCK).getAttempt());
        }
        var demo = withDemo(stub, "same-id", "5");
        for (int attempt = 1; attempt <= 5; attempt++) {
            assertUnavailable(attempt, () -> demo.getRetryPrice(DUCK));
        }
        assertEquals(6, demo.getRetryPrice(DUCK).getAttempt());
    }

    @Test
    void slowPriceWaitsForConfiguredDelayInDemoMode() throws IOException {
        var stub = start("v1", true, 150);
        long started = System.nanoTime();
        assertPrice(stub.withDeadlineAfter(2, SECONDS).getSlowPrice(DUCK), "v1", 1999);
        assertTrue(System.nanoTime() - started >= Duration.ofMillis(150).toNanos());
    }

    @Test
    void disablingDemoModeSkipsDelayAndFaultInjection() throws IOException {
        var demo = withDemo(start("v1", false, 5000), "disabled-demo", "1");
        assertPrice(demo.withDeadlineAfter(2, SECONDS).getSlowPrice(DUCK), "v1", 1999);
        assertPrice(demo.getControlPrice(DUCK), "v1", 1999);
        assertPrice(demo.getRetryPrice(DUCK), "v1", 1999);
    }

    @Test
    void interruptionCancelsSlowPriceAndRestoresInterruptFlag() {
        var service = new PricingGrpcService(new PricingProperties("v1", true, 5000));
        StreamObserver<PriceResponse> observer = mock();
        Thread.currentThread().interrupt();
        try {
            service.getSlowPrice(DUCK, observer);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        var error = ArgumentCaptor.forClass(Throwable.class);
        verify(observer).onError(error.capture());
        assertEquals(Status.Code.CANCELLED, Status.fromThrowable(error.getValue()).getCode());
        verifyNoMoreInteractions(observer);
    }

    private PricingServiceBlockingStub start(String version, boolean demoMode, long delayMs) throws IOException {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name)
                .addService(new PricingGrpcService(new PricingProperties(version, demoMode, delayMs)))
                .intercept(new DemoMetadataInterceptor())
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(name).disableRetry().build();
        return PricingServiceGrpc.newBlockingStub(channel);
    }

    static PricingServiceBlockingStub withDemo(PricingServiceBlockingStub stub, String id, String failFirst) {
        Metadata headers = new Metadata();
        if (id != null) {
            headers.put(Metadata.Key.of("x-demo-id", Metadata.ASCII_STRING_MARSHALLER), id);
        }
        if (failFirst != null) {
            headers.put(Metadata.Key.of("x-fail-first", Metadata.ASCII_STRING_MARSHALLER), failFirst);
        }
        return stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
    }

    private static void assertUnavailable(int attempt, Executable call) {
        var error = assertThrows(StatusRuntimeException.class, call);
        assertEquals(Status.Code.UNAVAILABLE, error.getStatus().getCode());
        assertEquals("simulated transient failure attempt=" + attempt, error.getStatus().getDescription());
    }

    private static void assertPrice(PriceResponse response, String version, long cents) {
        assertEquals(version, response.getVersion());
        assertEquals(cents, response.getPriceCents());
        assertEquals("USD", response.getCurrency());
        assertEquals(1, response.getAttempt());
    }
}
