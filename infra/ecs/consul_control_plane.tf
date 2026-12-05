locals {
  consul_server_ports = {
    https_api = { port = 8501, protocol = "tcp" }
    grpc_tls  = { port = 8503, protocol = "tcp" }
    rpc       = { port = 8300, protocol = "tcp" }
    serf_tcp  = { port = 8301, protocol = "tcp" }
    serf_udp  = { port = 8301, protocol = "udp" }
  }
}

module "dev_server" {
  source  = "hashicorp/consul-ecs/aws//modules/dev-server"
  version = "0.11.0"

  name                     = "${var.name_prefix}-consul-server"
  ecs_cluster_arn          = aws_ecs_cluster.this.arn
  vpc_id                   = aws_vpc.this.id
  subnet_ids               = aws_subnet.private[*].id
  launch_type              = "FARGATE"
  requires_compatibilities = ["FARGATE"]
  consul_image             = "hashicorp/consul:2.1.1"
  tls                      = true
  acls                     = true
  lb_enabled               = false
  log_configuration        = local.log_configuration

  depends_on = [aws_route_table_association.public, aws_route_table_association.private]
}

module "consul_controller" {
  source  = "hashicorp/consul-ecs/aws//modules/controller"
  version = "0.11.0"

  name_prefix                       = var.name_prefix
  ecs_cluster_arn                   = aws_ecs_cluster.this.arn
  region                            = var.aws_region
  subnets                           = aws_subnet.private[*].id
  security_groups                   = [aws_security_group.mesh_tasks.id]
  requires_compatibilities          = ["FARGATE"]
  launch_type                       = "FARGATE"
  consul_server_hosts               = module.dev_server.server_dns
  consul_bootstrap_token_secret_arn = module.dev_server.bootstrap_token_secret_arn
  tls                               = true
  consul_ca_cert_arn                = module.dev_server.ca_cert_arn
  log_configuration                 = local.log_configuration

  depends_on = [
    module.dev_server,
    aws_vpc_security_group_ingress_rule.consul_server,
    aws_vpc_security_group_egress_rule.to_consul_server,
    aws_vpc_security_group_egress_rule.mesh_https,
  ]
}

resource "aws_vpc_security_group_ingress_rule" "consul_server" {
  for_each = local.consul_server_ports

  security_group_id            = module.dev_server.security_group_id
  referenced_security_group_id = aws_security_group.mesh_tasks.id
  ip_protocol                  = each.value.protocol
  from_port                    = each.value.port
  to_port                      = each.value.port
}

resource "aws_vpc_security_group_egress_rule" "to_consul_server" {
  for_each = local.consul_server_ports

  security_group_id            = aws_security_group.mesh_tasks.id
  referenced_security_group_id = module.dev_server.security_group_id
  ip_protocol                  = each.value.protocol
  from_port                    = each.value.port
  to_port                      = each.value.port
}
