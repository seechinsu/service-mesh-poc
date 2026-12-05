package io.github.seechinsu.servicemesh.order;

import io.github.seechinsu.servicemesh.proto.inventory.InventoryServiceGrpc;
import io.github.seechinsu.servicemesh.proto.payment.PaymentServiceGrpc;
import io.github.seechinsu.servicemesh.proto.pricing.PricingServiceGrpc;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class UpstreamConfiguration {

    @Bean(destroyMethod = "shutdown")
    ManagedChannel inventoryChannel(@Value("${order.upstreams.inventory}") String target) {
        return channel(target);
    }

    @Bean(destroyMethod = "shutdown")
    ManagedChannel pricingChannel(@Value("${order.upstreams.pricing}") String target) {
        return channel(target);
    }

    @Bean(destroyMethod = "shutdown")
    ManagedChannel shippingChannel(@Value("${order.upstreams.shipping}") String target) {
        return channel(target);
    }

    @Bean(destroyMethod = "shutdown")
    ManagedChannel paymentChannel(@Value("${order.upstreams.payment}") String target) {
        return channel(target);
    }

    @Bean
    InventoryServiceGrpc.InventoryServiceBlockingStub inventoryClient(@Qualifier("inventoryChannel") ManagedChannel channel) {
        return InventoryServiceGrpc.newBlockingStub(channel);
    }

    @Bean
    PricingServiceGrpc.PricingServiceBlockingStub pricingClient(@Qualifier("pricingChannel") ManagedChannel channel) {
        return PricingServiceGrpc.newBlockingStub(channel);
    }

    @Bean
    ShippingServiceGrpc.ShippingServiceBlockingStub shippingClient(@Qualifier("shippingChannel") ManagedChannel channel) {
        return ShippingServiceGrpc.newBlockingStub(channel);
    }

    @Bean
    PaymentServiceGrpc.PaymentServiceBlockingStub paymentClient(@Qualifier("paymentChannel") ManagedChannel channel) {
        return PaymentServiceGrpc.newBlockingStub(channel);
    }

    private static ManagedChannel channel(String target) {
        // Reuse one HTTP/2 connection per upstream and let Envoy route and retry individual RPCs.
        return ManagedChannelBuilder.forTarget(target).usePlaintext().disableRetry().build();
    }
}
