package io.github.seechinsu.servicemesh.payment.grpc;

import io.github.seechinsu.servicemesh.proto.payment.AuthorizePaymentRequest;
import io.github.seechinsu.servicemesh.proto.payment.AuthorizePaymentResponse;
import io.github.seechinsu.servicemesh.proto.payment.PaymentServiceGrpc;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.util.Locale;
import java.util.Objects;
import org.springframework.grpc.server.service.GrpcService;

/**
 * Deterministic dry-run {@code payment.PaymentService} implementation.
 *
 * <p>No money moves and no card data exists: the service validates the request and
 * returns a reproducible {@code AUTHORIZED} receipt. Caller identity is enforced
 * entirely by the mesh (default-deny intentions plus L7 RBAC), so there is intentionally
 * no application-level allowlist here.
 */
@GrpcService
public class PaymentGrpcService extends PaymentServiceGrpc.PaymentServiceImplBase {

    private static final String AUTHORIZED = "AUTHORIZED";

    @Override
    public void authorizePayment(
            AuthorizePaymentRequest request, StreamObserver<AuthorizePaymentResponse> responseObserver) {
        String sku = request.getSku().strip();
        long amountCents = request.getAmountCents();
        String currency = request.getCurrency().strip();
        if (sku.isEmpty()) {
            responseObserver.onError(invalidArgument("sku must not be blank"));
            return;
        }
        if (amountCents <= 0) {
            responseObserver.onError(invalidArgument("amount_cents must be greater than zero"));
            return;
        }
        if (currency.isEmpty()) {
            responseObserver.onError(invalidArgument("currency must not be blank"));
            return;
        }
        responseObserver.onNext(AuthorizePaymentResponse.newBuilder()
                .setStatus(AUTHORIZED)
                .setReceiptId(receiptId(sku, amountCents, currency))
                .build());
        responseObserver.onCompleted();
    }

    /**
     * Returns a short, deterministic receipt id so repeat requests in the demo produce the
     * same receipt while different requests stay distinguishable.
     */
    private static String receiptId(String sku, long amountCents, String currency) {
        int fingerprint = Objects.hash(sku, amountCents, currency.toUpperCase(Locale.ROOT));
        return "dryrun-" + String.format("%08x", fingerprint);
    }

    private static StatusRuntimeException invalidArgument(String description) {
        return Status.INVALID_ARGUMENT.withDescription(description).asRuntimeException();
    }
}
