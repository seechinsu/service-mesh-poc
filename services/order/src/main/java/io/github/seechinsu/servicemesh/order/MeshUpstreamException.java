package io.github.seechinsu.servicemesh.order;

import graphql.ErrorType;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class MeshUpstreamException extends RuntimeException {

    private static final Pattern ATTEMPT = Pattern.compile("\\battempt=([0-9]+)\\b");

    private final String service;
    private final Status.Code grpcStatus;
    private final int latencyMs;
    private final Integer attempt;

    MeshUpstreamException(String service, int latencyMs, StatusRuntimeException cause) {
        super(service + " returned " + cause.getStatus().getCode().name(), cause);
        this.service = service;
        this.grpcStatus = cause.getStatus().getCode();
        this.latencyMs = latencyMs;
        this.attempt = parseAttempt(cause.getStatus().getDescription());
    }

    MeshUpstreamException(String service, Status.Code grpcStatus, int latencyMs, String message, Integer attempt) {
        super(message);
        this.service = service;
        this.grpcStatus = grpcStatus;
        this.latencyMs = latencyMs;
        this.attempt = attempt;
    }

    Status.Code grpcStatus() {
        return grpcStatus;
    }

    Integer attempt() {
        return attempt;
    }

    GraphQLError toGraphQLError(DataFetchingEnvironment environment) {
        Map<String, Object> extensions = new LinkedHashMap<>();
        extensions.put("grpcStatus", grpcStatus.name());
        extensions.put("service", service);
        extensions.put("latencyMs", latencyMs);
        if (attempt != null) {
            extensions.put("attempt", attempt);
        }
        return GraphqlErrorBuilder.newError(environment)
                .message(getMessage())
                .errorType(ErrorType.DataFetchingException)
                .extensions(extensions)
                .build();
    }

    private static Integer parseAttempt(String description) {
        if (description != null) {
            Matcher matcher = ATTEMPT.matcher(description);
            if (matcher.find()) {
                try {
                    return Integer.parseInt(matcher.group(1));
                } catch (NumberFormatException ignored) {
                    // Ignore out-of-range values from upstream error descriptions.
                }
            }
        }
        return null;
    }
}
