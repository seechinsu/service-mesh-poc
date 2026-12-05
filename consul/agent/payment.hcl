service {
  id      = "payment-service"
  name    = "payment-service"
  address = "10.77.0.25"
  port    = 9090

  check {
    id       = "payment-service-readiness"
    name     = "payment-service readiness via sidecar"
    http     = "http://10.77.0.25:21500/actuator/health/readiness"
    interval = "5s"
    timeout  = "2s"
  }

  connect {
    sidecar_service {
      address = "10.77.0.25"
      port    = 21000

      checks = [
        {
          name     = "Connect Sidecar Listening"
          tcp      = "10.77.0.25:21000"
          interval = "5s"
          timeout  = "2s"
        },
        {
          name          = "Connect Sidecar Aliasing payment-service"
          alias_service = "payment-service"
        }
      ]

      proxy {
        local_service_address = "127.0.0.1"
        local_service_port    = 9090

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
