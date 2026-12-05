package io.github.seechinsu.servicemesh.user;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsEntityFetcher;
import com.netflix.graphql.dgs.DgsQuery;
import com.netflix.graphql.dgs.InputArgument;
import io.github.seechinsu.servicemesh.user.generated.DgsConstants;
import io.github.seechinsu.servicemesh.user.generated.types.User;
import java.util.List;
import java.util.Map;

@DgsComponent
public class UserDataFetcher {

    private final UserRepository userRepository;

    public UserDataFetcher(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @DgsQuery
    public List<User> users() {
        return userRepository.findAll();
    }

    @DgsQuery
    public User user(@InputArgument String id) {
        return userRepository.findById(id).orElse(null);
    }

    @DgsEntityFetcher(name = DgsConstants.USER.TYPE_NAME)
    public User resolveUserEntity(Map<String, Object> values) {
        if (values == null) {
            return null;
        }
        Object rawId = values.get(DgsConstants.USER.Id);
        if (rawId == null) {
            return null;
        }
        return userRepository.findById(rawId.toString()).orElse(null);
    }
}
