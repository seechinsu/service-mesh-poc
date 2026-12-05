package io.github.seechinsu.servicemesh.proto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.Descriptors.Descriptor;
import com.google.protobuf.Descriptors.FieldDescriptor;
import io.github.seechinsu.servicemesh.proto.inventory.DeleteStockRequest;
import io.github.seechinsu.servicemesh.proto.inventory.DeleteStockResponse;
import io.github.seechinsu.servicemesh.proto.inventory.GetStockRequest;
import io.github.seechinsu.servicemesh.proto.inventory.GetStockResponse;
import io.github.seechinsu.servicemesh.proto.inventory.InventoryServiceGrpc;
import io.github.seechinsu.servicemesh.proto.payment.AuthorizePaymentRequest;
import io.github.seechinsu.servicemesh.proto.payment.AuthorizePaymentResponse;
import io.github.seechinsu.servicemesh.proto.payment.PaymentServiceGrpc;
import io.github.seechinsu.servicemesh.proto.pricing.PriceRequest;
import io.github.seechinsu.servicemesh.proto.pricing.PriceResponse;
import io.github.seechinsu.servicemesh.proto.pricing.PricingServiceGrpc;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingQuoteRequest;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingQuoteResponse;
import io.github.seechinsu.servicemesh.proto.shipping.ShippingServiceGrpc;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProtoContractsTest {

    @Test
    void grpcFullMethodNamesMatchConsulL7Config() {
        assertEquals(
                "inventory.InventoryService/GetStock",
                InventoryServiceGrpc.getGetStockMethod().getFullMethodName());
        assertEquals(
                "inventory.InventoryService/DeleteStock",
                InventoryServiceGrpc.getDeleteStockMethod().getFullMethodName());

        assertEquals(
                "pricing.PricingService/GetPrice",
                PricingServiceGrpc.getGetPriceMethod().getFullMethodName());
        assertEquals(
                "pricing.PricingService/GetControlPrice",
                PricingServiceGrpc.getGetControlPriceMethod().getFullMethodName());
        assertEquals(
                "pricing.PricingService/GetRetryPrice",
                PricingServiceGrpc.getGetRetryPriceMethod().getFullMethodName());
        assertEquals(
                "pricing.PricingService/GetSlowPrice",
                PricingServiceGrpc.getGetSlowPriceMethod().getFullMethodName());

        assertEquals(
                "shipping.ShippingService/GetShippingQuote",
                ShippingServiceGrpc.getGetShippingQuoteMethod().getFullMethodName());

        assertEquals(
                "payment.PaymentService/AuthorizePayment",
                PaymentServiceGrpc.getAuthorizePaymentMethod().getFullMethodName());
    }

    @Test
    void fieldNumbersMatchFrozenSchemaOrder() {
        assertFieldOrder(GetStockRequest.getDescriptor(), List.of("sku"));
        assertFieldOrder(GetStockResponse.getDescriptor(), List.of("stock", "warehouse_zone", "weight_grams"));
        assertFieldOrder(DeleteStockRequest.getDescriptor(), List.of("sku"));
        assertFieldOrder(DeleteStockResponse.getDescriptor(), List.of("deleted"));

        assertFieldOrder(PriceRequest.getDescriptor(), List.of("sku"));
        assertFieldOrder(PriceResponse.getDescriptor(), List.of("price_cents", "currency", "version", "attempt"));

        assertFieldOrder(ShippingQuoteRequest.getDescriptor(), List.of("sku"));
        assertFieldOrder(
                ShippingQuoteResponse.getDescriptor(),
                List.of(
                        "carrier",
                        "shipping_cents",
                        "currency",
                        "transit_days",
                        "warehouse_zone",
                        "weight_grams",
                        "inventory_latency_ms"));

        assertFieldOrder(AuthorizePaymentRequest.getDescriptor(), List.of("sku", "amount_cents", "currency"));
        assertFieldOrder(AuthorizePaymentResponse.getDescriptor(), List.of("status", "receipt_id"));
    }

    @Test
    void generatedMessagesRoundTripSerialization() throws Exception {
        GetStockResponse stock = GetStockResponse.parseFrom(
                GetStockResponse.newBuilder()
                        .setStock(42)
                        .setWarehouseZone("us-east-1a")
                        .setWeightGrams(1250)
                        .build()
                        .toByteArray());
        assertEquals(42, stock.getStock());
        assertEquals("us-east-1a", stock.getWarehouseZone());
        assertEquals(1250, stock.getWeightGrams());

        DeleteStockResponse deleted = DeleteStockResponse.parseFrom(
                DeleteStockResponse.newBuilder().setDeleted(true).build().toByteArray());
        assertTrue(deleted.getDeleted());

        PriceResponse price = PriceResponse.parseFrom(
                PriceResponse.newBuilder()
                        .setPriceCents(4999L)
                        .setCurrency("USD")
                        .setVersion("v1")
                        .setAttempt(2)
                        .build()
                        .toByteArray());
        assertEquals(4999L, price.getPriceCents());
        assertEquals("USD", price.getCurrency());
        assertEquals("v1", price.getVersion());
        assertEquals(2, price.getAttempt());

        ShippingQuoteResponse shipping = ShippingQuoteResponse.parseFrom(
                ShippingQuoteResponse.newBuilder()
                        .setCarrier("MESH-EXPRESS")
                        .setShippingCents(750L)
                        .setCurrency("USD")
                        .setTransitDays(2)
                        .setWarehouseZone("us-east-1a")
                        .setWeightGrams(1250)
                        .setInventoryLatencyMs(14L)
                        .build()
                        .toByteArray());
        assertEquals("MESH-EXPRESS", shipping.getCarrier());
        assertEquals(750L, shipping.getShippingCents());
        assertEquals("USD", shipping.getCurrency());
        assertEquals(2, shipping.getTransitDays());
        assertEquals("us-east-1a", shipping.getWarehouseZone());
        assertEquals(1250, shipping.getWeightGrams());
        assertEquals(14L, shipping.getInventoryLatencyMs());

        AuthorizePaymentResponse payment = AuthorizePaymentResponse.parseFrom(
                AuthorizePaymentResponse.newBuilder()
                        .setStatus("AUTHORIZED")
                        .setReceiptId("rcpt-demo-001")
                        .build()
                        .toByteArray());
        assertEquals("AUTHORIZED", payment.getStatus());
        assertEquals("rcpt-demo-001", payment.getReceiptId());
    }

    private static void assertFieldOrder(Descriptor descriptor, List<String> expectedNames) {
        List<FieldDescriptor> fields = descriptor.getFields();
        assertEquals(expectedNames.size(), fields.size(), descriptor.getFullName());
        for (int i = 0; i < expectedNames.size(); i++) {
            FieldDescriptor field = fields.get(i);
            assertEquals(i + 1, field.getNumber(), descriptor.getFullName() + "." + field.getName());
            assertEquals(expectedNames.get(i), field.getName(), descriptor.getFullName());
        }
    }
}
