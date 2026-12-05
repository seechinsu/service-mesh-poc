package io.github.seechinsu.servicemesh.shipping;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "shipping")
public record ShippingProperties(String inventoryTarget, long inventoryDeadlineMs) {

    public static final String DEFAULT_INVENTORY_TARGET = "127.0.0.1:9191";
    public static final long DEFAULT_INVENTORY_DEADLINE_MS = 4000L;

    public ShippingProperties {
        if (inventoryTarget == null || inventoryTarget.isBlank()) {
            inventoryTarget = DEFAULT_INVENTORY_TARGET;
        }
        if (inventoryDeadlineMs <= 0) {
            inventoryDeadlineMs = DEFAULT_INVENTORY_DEADLINE_MS;
        }
    }
}
