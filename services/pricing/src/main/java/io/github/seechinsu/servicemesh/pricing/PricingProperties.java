package io.github.seechinsu.servicemesh.pricing;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("pricing")
record PricingProperties(String version, boolean demoMode, long slowDelayMs) {

    PricingProperties {
        if (!"v1".equals(version) && !"v2".equals(version)) {
            throw new IllegalArgumentException("pricing.version must be v1 or v2");
        }
        if (slowDelayMs < 0) {
            throw new IllegalArgumentException("pricing.slow-delay-ms must not be negative");
        }
    }
}
