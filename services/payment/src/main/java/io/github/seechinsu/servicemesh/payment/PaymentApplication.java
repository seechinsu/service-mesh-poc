package io.github.seechinsu.servicemesh.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Payment service: the zero-trust "vault" of the mesh demo.
 *
 * <p>Only Consul intentions and Envoy L7 RBAC decide which workloads may call this
 * service; the application deliberately enforces no caller allowlist and no TLS of its
 * own. Both listeners bind strictly to loopback.
 */
@SpringBootApplication
public class PaymentApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaymentApplication.class, args);
    }
}
