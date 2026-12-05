package io.github.seechinsu.servicemesh.order;

import io.github.seechinsu.servicemesh.proto.inventory.DeleteStockResponse;
import io.github.seechinsu.servicemesh.proto.inventory.GetStockResponse;
import io.github.seechinsu.servicemesh.proto.inventory.InventoryServiceGrpc;
import io.github.seechinsu.servicemesh.proto.payment.AuthorizePaymentResponse;
import io.github.seechinsu.servicemesh.proto.payment.PaymentServiceGrpc;
import io.github.seechinsu.servicemesh.proto.pricing.PriceRequest;
import io.github.seechinsu.servicemesh.proto.pricing.PriceResponse;
import io.github.seechinsu.servicemesh.proto.pricing.PricingServiceGrpc;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingQuoteResponse;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingServiceGrpc;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerMethodDefinition;
import io.grpc.ServerServiceDefinition;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.ServerCalls;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration(proxyBeanMethods = false)
class InProcessUpstreams implements ServerInterceptor {

    final List<Call> calls = new CopyOnWriteArrayList<>();

    @Bean(destroyMethod = "shutdownNow")
    Server upstreamServer() throws IOException {
        return InProcessServerBuilder.forName(InProcessServerBuilder.generateName()).directExecutor().intercept(this)
                .addService(ServerServiceDefinition.builder(InventoryServiceGrpc.getServiceDescriptor())
                        .addMethod(rpc(InventoryServiceGrpc.getGetStockMethod(), request -> {
                            denyIfRequested(request.getSku());
                            return GetStockResponse.newBuilder().setStock(42).setWarehouseZone("us-east-a")
                                    .setWeightGrams(250).build();
                        }))
                        .addMethod(rpc(InventoryServiceGrpc.getDeleteStockMethod(), request -> {
                            throw Status.PERMISSION_DENIED.asRuntimeException();
                        })).build())
                .addService(ServerServiceDefinition.builder(PricingServiceGrpc.getServiceDescriptor())
                        .addMethod(rpc(PricingServiceGrpc.getGetPriceMethod(), request -> priceForSku(request.getSku(), 1)))
                        .addMethod(rpc(PricingServiceGrpc.getGetControlPriceMethod(),
                                request -> priceOrFail(request, Status.UNAVAILABLE.withDescription("failure attempt=1"))))
                        .addMethod(rpc(PricingServiceGrpc.getGetRetryPriceMethod(), request -> price(2)))
                        .addMethod(rpc(PricingServiceGrpc.getGetSlowPriceMethod(),
                                request -> priceOrFail(request, Status.DEADLINE_EXCEEDED))).build())
                .addService(ServerServiceDefinition.builder(ShippingServiceGrpc.getServiceDescriptor())
                        .addMethod(rpc(ShippingServiceGrpc.getGetShippingQuoteMethod(), request -> {
                            denyIfRequested(request.getSku());
                            long shippingCents = "shipping-overflow".equals(request.getSku())
                                    ? (long) Integer.MAX_VALUE + 1L : 499L;
                            return ShippingQuoteResponse.newBuilder().setCarrier("DuckPost").setShippingCents(shippingCents)
                                    .setCurrency("USD").setTransitDays(2).setWarehouseZone("us-east-a")
                                    .setWeightGrams(250).setInventoryLatencyMs(17).build();
                        })).build())
                .addService(ServerServiceDefinition.builder(PaymentServiceGrpc.getServiceDescriptor())
                        .addMethod(rpc(PaymentServiceGrpc.getAuthorizePaymentMethod(), request ->
                                AuthorizePaymentResponse.newBuilder().setStatus("AUTHORIZED").setReceiptId(
                                        "%s-%s-%d".formatted(request.getSku(), request.getCurrency(), request.getAmountCents()))
                                        .build())).build())
                .build().start();
    }

    @Bean(destroyMethod = "shutdownNow")
    ManagedChannel inProcessChannel(Server upstreamServer) {
        return InProcessChannelBuilder.forAddress(upstreamServer.getListenSockets().getFirst())
                .directExecutor().disableRetry().build();
    }

    @Bean
    @Primary
    InventoryServiceGrpc.InventoryServiceBlockingStub testInventoryClient(@Qualifier("inProcessChannel") ManagedChannel channel) {
        return InventoryServiceGrpc.newBlockingStub(channel);
    }

    @Bean
    @Primary
    PricingServiceGrpc.PricingServiceBlockingStub testPricingClient(@Qualifier("inProcessChannel") ManagedChannel channel) {
        return PricingServiceGrpc.newBlockingStub(channel);
    }

    @Bean
    @Primary
    ShippingServiceGrpc.ShippingServiceBlockingStub testShippingClient(@Qualifier("inProcessChannel") ManagedChannel channel) {
        return ShippingServiceGrpc.newBlockingStub(channel);
    }

    @Bean
    @Primary
    PaymentServiceGrpc.PaymentServiceBlockingStub testPaymentClient(@Qualifier("inProcessChannel") ManagedChannel channel) {
        return PaymentServiceGrpc.newBlockingStub(channel);
    }

    @Override
    public <Req, Resp> ServerCall.Listener<Req> interceptCall(
            ServerCall<Req, Resp> call, Metadata headers, ServerCallHandler<Req, Resp> next) {
        var deadline = Context.current().getDeadline();
        calls.add(new Call(call.getMethodDescriptor().getBareMethodName(),
                deadline == null ? -1 : deadline.timeRemaining(TimeUnit.MILLISECONDS),
                header(headers, "x-canary"), header(headers, "x-demo-id"), header(headers, "x-fail-first")));
        return next.startCall(call, headers);
    }

    private static String header(Metadata headers, String name) {
        return headers.get(Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER));
    }

    private static <Req, Resp> ServerMethodDefinition<Req, Resp> rpc(
            MethodDescriptor<Req, Resp> method, Function<Req, Resp> response) {
        return ServerMethodDefinition.create(method, ServerCalls.asyncUnaryCall((request, observer) -> {
            try {
                observer.onNext(response.apply(request));
                observer.onCompleted();
            } catch (StatusRuntimeException failure) {
                observer.onError(failure);
            }
        }));
    }

    private static PriceResponse priceForSku(String sku, int attempt) {
        long cents = switch (sku) {
            case "price-overflow" -> (long) Integer.MAX_VALUE + 1L;
            case "total-overflow" -> Integer.MAX_VALUE;
            default -> 1999L;
        };
        return PriceResponse.newBuilder().setPriceCents(cents).setCurrency("USD").setVersion("v1")
                .setAttempt(attempt).build();
    }

    private static PriceResponse price(int attempt) {
        return priceForSku("rubber-duck", attempt);
    }

    private static void denyIfRequested(String sku) {
        if ("denied".equals(sku)) {
            throw Status.PERMISSION_DENIED.asRuntimeException();
        }
    }

    private static PriceResponse priceOrFail(PriceRequest request, Status status) {
        if ("price-failed".equals(request.getSku())) {
            throw status.asRuntimeException();
        }
        return price(1);
    }

    record Call(String method, long deadlineMs, String canary, String demoId, String failFirst) {
    }
}
