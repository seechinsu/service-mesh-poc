package io.github.seechinsu.servicemesh.shipping;

import java.util.Locale;
import org.springframework.stereotype.Component;

@Component
public class ShippingQuoteCalculator {

    static final String CURRENCY = "USD";
    private static final int WEIGHT_TIER_GRAMS = 500;
    private static final long WEIGHT_TIER_SURCHARGE_CENTS = 100L;

    public Quote calculate(String warehouseZone, int weightGrams) {
        String normalizedZone = warehouseZone == null ? "" : warehouseZone.trim().toLowerCase(Locale.ROOT);
        long weightSurcharge = (Math.max(0, weightGrams) / (long) WEIGHT_TIER_GRAMS) * WEIGHT_TIER_SURCHARGE_CENTS;

        return switch (normalizedZone) {
            case "us-east-a" -> new Quote("DuckExpress", 499L + weightSurcharge, CURRENCY, 2);
            case "us-west-b" -> new Quote("PacificWing", 699L + weightSurcharge, CURRENCY, 4);
            default -> new Quote("StandardPost", 599L + weightSurcharge, CURRENCY, 3);
        };
    }

    public record Quote(String carrier, long shippingCents, String currency, int transitDays) {}
}
