service {
  id      = "order-service"
  name    = "order-service"
  address = "10.77.0.20"
  port    = 8080

  check {
    id       = "order-service-readiness"
    name     = "order-service readiness via sidecar"
    http     = "http://10.77.0.20:21500/actuator/health/readiness"
    interval = "5s"
    timeout  = "2s"
  }

  connect {
    sidecar_service {
      address = "10.77.0.20"
      port    = 21000

      checks = [
        {
          name     = "Connect Sidecar Listening"
          tcp      = "10.77.0.20:21000"
          interval = "5s"
          timeout  = "2s"
        },
        {
          name          = "Connect Sidecar Aliasing order-service"
          alias_service = "order-service"
        }
      ]

      proxy {
        local_service_address = "127.0.0.1"
        local_service_port    = 8080

        upstreams = [
          {
            destination_name   = "inventory-service"
            local_bind_address = "127.0.0.1"
            local_bind_port    = 9191
          },
          {
            destination_name   = "pricing-service"
            local_bind_address = "127.0.0.1"
            local_bind_port    = 9192
          },
          {
            destination_name   = "shipping-service"
            local_bind_address = "127.0.0.1"
            local_bind_port    = 9193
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
