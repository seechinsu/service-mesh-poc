service {
  id      = "user-service"
  name    = "user-service"
  address = "10.77.0.26"
  port    = 8080

  check {
    id       = "user-service-readiness"
    name     = "user-service readiness via sidecar"
    http     = "http://10.77.0.26:21500/actuator/health/readiness"
    interval = "5s"
    timeout  = "2s"
  }

  connect {
    sidecar_service {
      address = "10.77.0.26"
      port    = 21000

      checks = [
        {
          name     = "Connect Sidecar Listening"
          tcp      = "10.77.0.26:21000"
          interval = "5s"
          timeout  = "2s"
        },
        {
          name          = "Connect Sidecar Aliasing user-service"
          alias_service = "user-service"
        }
      ]

      proxy {
        local_service_address = "127.0.0.1"
        local_service_port    = 8080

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
