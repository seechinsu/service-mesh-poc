package io.github.seechinsu.servicemesh.inventory;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Inventory service: an east-west gRPC backend behind the Consul + Envoy mesh.
 *
 * <p>The application owns no discovery, TLS or retry logic; the mesh handles mTLS, load
 * balancing and L7 RBAC. Both listeners bind strictly to loopback.
 */
@SpringBootApplication
public class InventoryApplication {

    public static void main(String[] args) {
        SpringApplication.run(InventoryApplication.class, args);
    }
}
