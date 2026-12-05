package io.github.seechinsu.servicemesh.pricing;

import io.github.seechinsu.servicemesh.proto.pricing.PriceRequest;
import io.github.seechinsu.servicemesh.proto.pricing.PriceResponse;
import io.github.seechinsu.servicemesh.proto.pricing.PricingServiceGrpc;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
final class PricingGrpcService extends PricingServiceGrpc.PricingServiceImplBase {

    private static final Logger log = LoggerFactory.getLogger(PricingGrpcService.class);

    private final PricingProperties properties;
    private final AttemptTracker attempts = new AttemptTracker(1_000);

    PricingGrpcService(PricingProperties properties) {
        this.properties = properties;
    }

    @Override
    public void getPrice(PriceRequest request, StreamObserver<PriceResponse> observer) {
        if (validateSku(request, observer)) {
            sendPrice("GetPrice", request, 1, observer);
        }
    }

    @Override
    public void getControlPrice(PriceRequest request, StreamObserver<PriceResponse> observer) {
        getFaultDemoPrice("GetControlPrice", request, observer);
    }

    @Override
    public void getRetryPrice(PriceRequest request, StreamObserver<PriceResponse> observer) {
        getFaultDemoPrice("GetRetryPrice", request, observer);
    }

    @Override
    public void getSlowPrice(PriceRequest request, StreamObserver<PriceResponse> observer) {
        if (!validateSku(request, observer)) {
            return;
        }
        if (properties.demoMode()) {
            try {
                Thread.sleep(properties.slowDelayMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                logAttempt("GetSlowPrice", 1, Status.Code.CANCELLED);
                observer.onError(Status.CANCELLED.withDescription("slow demo interrupted").asRuntimeException());
                return;
            }
        }
        sendPrice("GetSlowPrice", request, 1, observer);
    }

    private void getFaultDemoPrice(String methodName, PriceRequest request, StreamObserver<PriceResponse> observer) {
        if (!validateSku(request, observer)) {
            return;
        }
        String demoId = DemoMetadataInterceptor.DEMO_ID.get();
        int failFirst = properties.demoMode() && demoId != null ? DemoMetadataInterceptor.FAIL_FIRST.get() : 0;
        int attempt = failFirst > 0 ? attempts.nextAttempt(methodName, demoId) : 1;
        if (attempt <= failFirst) {
            logAttempt(methodName, attempt, Status.Code.UNAVAILABLE);
            // No response headers or message: Envoy needs a trailers-only status to retry.
            observer.onError(Status.UNAVAILABLE.withDescription("simulated transient failure attempt=" + attempt)
                    .asRuntimeException());
            return;
        }
        sendPrice(methodName, request, attempt, observer);
    }

    private static boolean validateSku(PriceRequest request, StreamObserver<PriceResponse> observer) {
        if (request.getSku().isBlank()) {
            observer.onError(Status.INVALID_ARGUMENT.withDescription("sku must not be blank").asRuntimeException());
            return false;
        }
        return true;
    }

    private void sendPrice(String methodName, PriceRequest request, int attempt, StreamObserver<PriceResponse> observer) {
        boolean v2 = "v2".equals(properties.version());
        long cents = "rubber-duck".equals(request.getSku()) ? (v2 ? 1799 : 1999) : (v2 ? 2250 : 2500);
        PriceResponse response = PriceResponse.newBuilder()
                .setPriceCents(cents)
                .setCurrency("USD")
                .setVersion(properties.version())
                .setAttempt(attempt)
                .build();
        logAttempt(methodName, attempt, Status.Code.OK);
        observer.onNext(response);
        observer.onCompleted();
    }

    private void logAttempt(String methodName, int attempt, Status.Code outcome) {
        String demoId = DemoMetadataInterceptor.DEMO_ID.get();
        if (demoId != null) {
            log.atInfo()
                    .addKeyValue("demoId", demoId)
                    .addKeyValue("method", methodName)
                    .addKeyValue("version", properties.version())
                    .addKeyValue("attempt", attempt)
                    .addKeyValue("outcome", outcome)
                    .log("Pricing request");
        }
    }
}
