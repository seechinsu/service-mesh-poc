package io.github.seechinsu.servicemesh.payment.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.seechinsu.servicemesh.proto.payment.AuthorizePaymentRequest;
import io.github.seechinsu.servicemesh.proto.payment.AuthorizePaymentResponse;
import io.github.seechinsu.servicemesh.proto.payment.PaymentServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Exercises the payment gRPC service over an in-process channel. Authorization of the
 * caller is the mesh's job, so these tests only cover request validation and the
 * deterministic dry-run receipt.
 */
class PaymentGrpcServiceTest {

    private io.grpc.Server server;

    private ManagedChannel channel;

    private PaymentServiceGrpc.PaymentServiceBlockingStub payment;

    @BeforeEach
    void startServer() throws IOException {
        String serverName = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(new PaymentGrpcService())
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
        payment = PaymentServiceGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void stopServer() throws InterruptedException {
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    @Test
    void authorizePaymentReturnsDryRunReceipt() {
        AuthorizePaymentResponse response = payment.authorizePayment(validRequest());

        assertEquals("AUTHORIZED", response.getStatus());
        assertTrue(response.getReceiptId().startsWith("dryrun-"));
        assertEquals(15, response.getReceiptId().length());
        assertEquals(response, payment.authorizePayment(validRequest()));
        assertNotEquals(
                response.getReceiptId(),
                payment.authorizePayment(validRequest().toBuilder()
                                .setAmountCents(1_500L)
                                .build())
                        .getReceiptId());
    }

    @Test
    void authorizePaymentRejectsBlankSku() {
        StatusRuntimeException error = assertThrows(
                StatusRuntimeException.class,
                () -> payment.authorizePayment(validRequest().toBuilder().setSku(" ").build()));

        assertEquals(Status.Code.INVALID_ARGUMENT, error.getStatus().getCode());
        assertTrue(error.getStatus().getDescription().contains("sku"));
    }

    @Test
    void authorizePaymentRejectsNonPositiveAmount() {
        StatusRuntimeException zero = assertThrows(
                StatusRuntimeException.class,
                () -> payment.authorizePayment(validRequest().toBuilder().setAmountCents(0).build()));
        assertEquals(Status.Code.INVALID_ARGUMENT, zero.getStatus().getCode());

        StatusRuntimeException negative = assertThrows(
                StatusRuntimeException.class,
                () -> payment.authorizePayment(
                        validRequest().toBuilder().setAmountCents(-499L).build()));
        assertEquals(Status.Code.INVALID_ARGUMENT, negative.getStatus().getCode());
        assertTrue(negative.getStatus().getDescription().contains("amount_cents"));
    }

    @Test
    void authorizePaymentRejectsBlankCurrency() {
        StatusRuntimeException empty = assertThrows(
                StatusRuntimeException.class,
                () -> payment.authorizePayment(
                        validRequest().toBuilder().setCurrency("").build()));
        assertEquals(Status.Code.INVALID_ARGUMENT, empty.getStatus().getCode());

        StatusRuntimeException blank = assertThrows(
                StatusRuntimeException.class,
                () -> payment.authorizePayment(
                        validRequest().toBuilder().setCurrency("  ").build()));
        assertEquals(Status.Code.INVALID_ARGUMENT, blank.getStatus().getCode());
        assertTrue(blank.getStatus().getDescription().contains("currency"));
    }

    private static AuthorizePaymentRequest validRequest() {
        return AuthorizePaymentRequest.newBuilder()
                .setSku("rubber-duck")
                .setAmountCents(499L)
                .setCurrency("USD")
                .build();
    }
}
