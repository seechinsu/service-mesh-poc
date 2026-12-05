service {
  id      = "inventory-service"
  name    = "inventory-service"
  address = "10.77.0.21"
  port    = 9090

  check {
    id       = "inventory-service-readiness"
    name     = "inventory-service readiness via sidecar"
    http     = "http://10.77.0.21:21500/actuator/health/readiness"
    interval = "5s"
    timeout  = "2s"
  }

  connect {
    sidecar_service {
      address = "10.77.0.21"
      port    = 21000

      checks = [
        {
          name     = "Connect Sidecar Listening"
          tcp      = "10.77.0.21:21000"
          interval = "5s"
          timeout  = "2s"
        },
        {
          name          = "Connect Sidecar Aliasing inventory-service"
          alias_service = "inventory-service"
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
