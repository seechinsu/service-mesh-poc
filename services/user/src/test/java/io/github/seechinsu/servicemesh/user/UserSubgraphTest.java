package io.github.seechinsu.servicemesh.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.netflix.graphql.dgs.DgsQueryExecutor;
import graphql.ExecutionResult;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class UserSubgraphTest {

    private static final Pattern USER_KEY_DIRECTIVE =
            Pattern.compile("type\\s+User\\s+@key\\(\\s*fields\\s*:\\s*\"id\"");

    @Autowired
    private DgsQueryExecutor dgsQueryExecutor;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private Environment environment;

    @Test
    void usersQueryReturnsAllSeededUsersInDeterministicOrder() {
        ExecutionResult result = dgsQueryExecutor.execute("""
                query {
                  users {
                    id
                    name
                    tier
                  }
                }
                """);

        assertThat(result.getErrors()).isEmpty();
        Map<String, Object> data = result.getData();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> users = (List<Map<String, Object>>) data.get("users");

        assertThat(users).containsExactly(
                Map.of("id", "u-1", "name", "Alice Duckworth", "tier", "STANDARD"),
                Map.of("id", "u-2", "name", "Bob Mallard", "tier", "CANARY"),
                Map.of("id", "u-3", "name", "Charlie Drake", "tier", "STANDARD"));
    }

    @Test
    void userQueryReturnsMatchingUserAndNullWhenMissing() {
        ExecutionResult found = dgsQueryExecutor.execute("""
                query {
                  user(id: "u-2") {
                    id
                    name
                    tier
                  }
                }
                """);

        assertThat(found.getErrors()).isEmpty();
        Map<String, Object> foundData = found.getData();
        assertThat(foundData.get("user"))
                .isEqualTo(Map.of("id", "u-2", "name", "Bob Mallard", "tier", "CANARY"));

        ExecutionResult missing = dgsQueryExecutor.execute("""
                query {
                  user(id: "missing") {
                    id
                    name
                    tier
                  }
                }
                """);

        assertThat(missing.getErrors()).isEmpty();
        Map<String, Object> missingData = missing.getData();
        assertThat(missingData).containsKey("user");
        assertThat(missingData.get("user")).isNull();
    }

    @Test
    void federationServiceSdlExposesUserKeyAndTier() {
        ExecutionResult result = dgsQueryExecutor.execute("""
                query {
                  _service {
                    sdl
                  }
                }
                """);

        assertThat(result.getErrors()).isEmpty();
        Map<String, Object> data = result.getData();
        @SuppressWarnings("unchecked")
        Map<String, Object> service = (Map<String, Object>) data.get("_service");
        String sdl = (String) service.get("sdl");

        assertThat(sdl)
                .isNotBlank()
                .contains("https://specs.apollo.dev/federation/v2.0")
                .containsPattern(USER_KEY_DIRECTIVE)
                .contains("UserTier");
    }

    @Test
    void federationEntitiesResolvesUserAndHandlesUnknownId() {
        String query = """
                query($representations: [_Any!]!) {
                  _entities(representations: $representations) {
                    ... on User {
                      id
                      name
                      tier
                    }
                  }
                }
                """;

        ExecutionResult result = dgsQueryExecutor.execute(
                query,
                Map.of("representations", List.of(
                        Map.of("__typename", "User", "id", "u-2"),
                        Map.of("__typename", "User", "id", "missing"))));

        assertThat(result.getErrors()).isEmpty();
        Map<String, Object> data = result.getData();
        @SuppressWarnings("unchecked")
        List<Object> entities = (List<Object>) data.get("_entities");

        assertThat(entities).hasSize(2);
        assertThat(entities.get(0))
                .isEqualTo(Map.of("id", "u-2", "name", "Bob Mallard", "tier", "CANARY"));
        assertThat(entities.get(1)).isNull();
    }

    @Test
    void graphqlHttpEndpointServesQueries() throws Exception {
        mockMvc.perform(post("/graphql")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "query": "query { user(id: \\"u-2\\") { id name tier } }"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors").doesNotExist())
                .andExpect(jsonPath("$.data.user.id").value("u-2"))
                .andExpect(jsonPath("$.data.user.name").value("Bob Mallard"))
                .andExpect(jsonPath("$.data.user.tier").value("CANARY"));
    }

    @Test
    void actuatorReadinessProbeReportsUp() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void serverBindsStrictlyToLoopbackPort8080() {
        assertThat(environment.getProperty("server.address")).isEqualTo("127.0.0.1");
        assertThat(environment.getProperty("server.port")).isEqualTo("8080");
    }
}
