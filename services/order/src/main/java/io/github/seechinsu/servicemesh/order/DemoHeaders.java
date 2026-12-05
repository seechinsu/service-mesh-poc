package io.github.seechinsu.servicemesh.order;

import io.grpc.Metadata;
import java.util.regex.Pattern;

record DemoHeaders(Metadata metadata, String demoId) {

    private static final Pattern VALID_DEMO_ID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    static DemoHeaders validated(String canary, String demoId, String failFirst) {
        Metadata metadata = new Metadata();
        if ("true".equalsIgnoreCase(canary)) {
            put(metadata, "x-canary", "true");
        }
        if (demoId != null && VALID_DEMO_ID.matcher(demoId).matches()) {
            put(metadata, "x-demo-id", demoId);
        } else {
            demoId = "none";
        }
        if (failFirst != null) {
            try {
                int parsed = Integer.parseInt(failFirst);
                if (parsed >= 0 && parsed <= 5) {
                    put(metadata, "x-fail-first", Integer.toString(parsed));
                }
            } catch (NumberFormatException ignored) {
                // Ignore malformed values rather than forwarding raw metadata.
            }
        }
        return new DemoHeaders(metadata, demoId);
    }

    private static void put(Metadata metadata, String name, String value) {
        metadata.put(Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER), value);
    }
}
