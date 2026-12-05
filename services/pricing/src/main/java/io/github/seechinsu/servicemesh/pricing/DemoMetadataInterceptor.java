package io.github.seechinsu.servicemesh.pricing;

import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import java.util.regex.Pattern;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;

@Component
@GlobalServerInterceptor
final class DemoMetadataInterceptor implements ServerInterceptor {

    static final Context.Key<String> DEMO_ID = Context.key("pricing-demo-id");
    static final Context.Key<Integer> FAIL_FIRST = Context.keyWithDefault("pricing-fail-first", 0);

    private static final Metadata.Key<String> DEMO_ID_HEADER =
            Metadata.Key.of("x-demo-id", Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> FAIL_FIRST_HEADER =
            Metadata.Key.of("x-fail-first", Metadata.ASCII_STRING_MARSHALLER);
    private static final Pattern VALID_DEMO_ID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {
        String demoId = headers.get(DEMO_ID_HEADER);
        if (demoId != null && !VALID_DEMO_ID.matcher(demoId).matches()) {
            demoId = null;
        }
        Context context = Context.current()
                .withValues(DEMO_ID, demoId, FAIL_FIRST, parseFailFirst(headers.get(FAIL_FIRST_HEADER)));
        return Contexts.interceptCall(context, call, headers, next);
    }

    private static int parseFailFirst(String value) {
        if (value != null) {
            try {
                int parsed = Integer.parseInt(value);
                if (parsed >= 0 && parsed <= 5) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
                // Invalid metadata does not activate the demo.
            }
        }
        return 0;
    }
}
