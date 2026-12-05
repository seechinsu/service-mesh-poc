service {
  id      = "graphql-router"
  name    = "graphql-router"
  address = "10.77.0.15"
  port    = 3002

  check {
    id       = "graphql-router-readiness"
    name     = "graphql-router readiness via sidecar"
    http     = "http://10.77.0.15:21500/health"
    interval = "5s"
    timeout  = "2s"
  }

  connect {
    sidecar_service {
      address = "10.77.0.15"
      port    = 21000

      checks = [
        {
          name     = "Connect Sidecar Listening"
          tcp      = "10.77.0.15:21000"
          interval = "5s"
          timeout  = "2s"
        },
        {
          name          = "Connect Sidecar Aliasing graphql-router"
          alias_service = "graphql-router"
        }
      ]

      proxy {
        local_service_address = "127.0.0.1"
        local_service_port    = 3002

        upstreams = [
          {
            destination_name   = "user-service"
            local_bind_address = "127.0.0.1"
            local_bind_port    = 9190
          },
          {
            destination_name   = "order-service"
            local_bind_address = "127.0.0.1"
            local_bind_port    = 9195
          }
        ]

        expose {
          checks = false
          paths {
            path            = "/health"
            local_path_port = 3002
            listener_port   = 21500
            protocol        = "http"
          }
        }
      }
    }
  }
}
