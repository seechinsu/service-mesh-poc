package io.github.seechinsu.servicemesh.shipping;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ShippingProperties.class)
public class InventoryChannelConfiguration {

    private static final long SHUTDOWN_TIMEOUT_SECONDS = 5L;

    @Bean
    ManagedChannel inventoryManagedChannel(ShippingProperties properties) {
        // Plaintext HTTP/2 to the local Envoy upstream; Envoy upgrades to SPIFFE mTLS and owns retries.
        return ManagedChannelBuilder.forTarget(properties.inventoryTarget())
                .usePlaintext()
                .disableRetry()
                .build();
    }

    @Bean
    DisposableBean inventoryManagedChannelShutdown(ManagedChannel inventoryManagedChannel) {
        return () -> shutdownChannel(inventoryManagedChannel);
    }

    static void shutdownChannel(ManagedChannel channel) {
        if (channel == null || channel.isShutdown()) {
            return;
        }
        channel.shutdown();
        try {
            if (!channel.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                channel.shutdownNow();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            channel.shutdownNow();
        }
    }
}
