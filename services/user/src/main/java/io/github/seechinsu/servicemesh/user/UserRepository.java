package io.github.seechinsu.servicemesh.user;

import io.github.seechinsu.servicemesh.user.generated.types.User;
import io.github.seechinsu.servicemesh.user.generated.types.UserTier;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    private final Map<String, UserRecord> usersById;

    public UserRepository() {
        Map<String, UserRecord> seeded = new LinkedHashMap<>();
        seeded.put("u-1", new UserRecord("u-1", "Alice Duckworth", UserTier.STANDARD));
        seeded.put("u-2", new UserRecord("u-2", "Bob Mallard", UserTier.CANARY));
        seeded.put("u-3", new UserRecord("u-3", "Charlie Drake", UserTier.STANDARD));
        this.usersById = Collections.unmodifiableMap(seeded);
    }

    public List<User> findAll() {
        return usersById.values().stream()
                .map(UserRecord::toGraphqlUser)
                .toList();
    }

    public Optional<User> findById(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(usersById.get(id)).map(UserRecord::toGraphqlUser);
    }

    private record UserRecord(String id, String name, UserTier tier) {
        private User toGraphqlUser() {
            return User.newBuilder()
                    .id(id)
                    .name(name)
                    .tier(tier)
                    .build();
        }
    }
}
