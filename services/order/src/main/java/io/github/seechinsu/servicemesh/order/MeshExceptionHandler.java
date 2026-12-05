package io.github.seechinsu.servicemesh.order;

import com.netflix.graphql.dgs.exceptions.DefaultDataFetcherExceptionHandler;
import graphql.execution.DataFetcherExceptionHandlerParameters;
import graphql.execution.DataFetcherExceptionHandlerResult;
import java.util.concurrent.CompletableFuture;
import org.springframework.stereotype.Component;

@Component
final class MeshExceptionHandler extends DefaultDataFetcherExceptionHandler {

    @Override
    public CompletableFuture<DataFetcherExceptionHandlerResult> handleException(
            DataFetcherExceptionHandlerParameters parameters) {
        if (parameters.getException() instanceof MeshUpstreamException failure) {
            return CompletableFuture.completedFuture(DataFetcherExceptionHandlerResult
                    .newResult(failure.toGraphQLError(parameters.getDataFetchingEnvironment())).build());
        }
        return super.handleException(parameters);
    }
}
