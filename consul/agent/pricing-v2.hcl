service {
  id      = "pricing-v2"
  name    = "pricing-service"
  address = "10.77.0.23"
  port    = 9090

  meta = {
    version = "v2"
  }

  check {
    id       = "pricing-v2-readiness"
    name     = "pricing-v2 readiness via sidecar"
    http     = "http://10.77.0.23:21500/actuator/health/readiness"
    interval = "5s"
    timeout  = "2s"
  }

  connect {
    sidecar_service {
      address = "10.77.0.23"
      port    = 21000

      meta = {
        version = "v2"
      }

      checks = [
        {
          name     = "Connect Sidecar Listening"
          tcp      = "10.77.0.23:21000"
          interval = "5s"
          timeout  = "2s"
        },
        {
          name          = "Connect Sidecar Aliasing pricing-v2"
          alias_service = "pricing-v2"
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
