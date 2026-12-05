# Local Docker Compose Consul dev-server config (10.77.0.10 on 10.77.0.0/24).
# Dev mode is selected at runtime via: consul agent -dev -config-dir=/consul/config
datacenter = "dc1"
node_name  = "consul"
data_dir   = "/consul/data"

bind_addr      = "0.0.0.0"
advertise_addr = "10.77.0.10"
client_addr    = "0.0.0.0"

ports {
  http     = 8500
  https    = -1
  grpc     = 8502
  grpc_tls = -1
}

connect {
  enabled = true
}

ui_config {
  enabled = true
}

acl {
  enabled = false
}
