service {
  id      = "pricing-v1"
  name    = "pricing-service"
  address = "10.77.0.22"
  port    = 9090

  meta = {
    version = "v1"
  }

  check {
    id       = "pricing-v1-readiness"
    name     = "pricing-v1 readiness via sidecar"
    http     = "http://10.77.0.22:21500/actuator/health/readiness"
    interval = "5s"
    timeout  = "2s"
  }

  connect {
    sidecar_service {
      address = "10.77.0.22"
      port    = 21000

      meta = {
        version = "v1"
      }

      checks = [
        {
          name     = "Connect Sidecar Listening"
          tcp      = "10.77.0.22:21000"
          interval = "5s"
          timeout  = "2s"
        },
        {
          name          = "Connect Sidecar Aliasing pricing-v1"
          alias_service = "pricing-v1"
        }
      ]

      proxy {
        local_service_address = "127.0.0.1"
        local_service_port    = 9090

        # Diagnostic upstreams for negative zero-trust lateral-movement probes.
        upstreams = [
          {
            destination_name   = "inventory-service"
            local_bind_address = "127.0.0.1"
            local_bind_port    = 9191
          },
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
