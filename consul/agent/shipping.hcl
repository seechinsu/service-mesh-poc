service {
  id      = "shipping-service"
  name    = "shipping-service"
  address = "10.77.0.24"
  port    = 9090

  check {
    id       = "shipping-service-readiness"
    name     = "shipping-service readiness via sidecar"
    http     = "http://10.77.0.24:21500/actuator/health/readiness"
    interval = "5s"
    timeout  = "2s"
  }

  connect {
    sidecar_service {
      address = "10.77.0.24"
      port    = 21000

      checks = [
        {
          name     = "Connect Sidecar Listening"
          tcp      = "10.77.0.24:21000"
          interval = "5s"
          timeout  = "2s"
        },
        {
          name          = "Connect Sidecar Aliasing shipping-service"
          alias_service = "shipping-service"
        }
      ]

      proxy {
        local_service_address = "127.0.0.1"
        local_service_port    = 9090

        upstreams = [
          {
            destination_name   = "inventory-service"
            local_bind_address = "127.0.0.1"
            local_bind_port    = 9191
          },
          # Diagnostic upstream for negative zero-trust lateral-movement probe.
          {
            destination_name   = "payment-service"
            local_bind_address = "127.0.0.1"
            local_bind_port    = 9194
          }
        ]

        expose {
          checks = false
          paths {
            path            = "/actuator/health/readiness"
            local_path_port = 8080
            listener_port   = 21500
            protocol        = "http"
          }
        }
      }
    }
  }
}
