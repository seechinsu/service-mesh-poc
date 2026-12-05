locals {
  gateway_port = 8443
}

data "aws_ec2_managed_prefix_list" "cloudfront" {
  name = "com.amazonaws.global.cloudfront.origin-facing"
}

resource "aws_security_group" "alb" {
  name        = "${var.name_prefix}-alb"
  description = "Public ALB ingress from CloudFront and optional operator CIDRs"
  vpc_id      = aws_vpc.this.id
}

resource "aws_security_group" "gateway" {
  name        = "${var.name_prefix}-api-gateway"
  description = "ALB access to the private Consul API Gateway listener"
  vpc_id      = aws_vpc.this.id
}

resource "aws_vpc_security_group_ingress_rule" "alb_cloudfront" {
  security_group_id = aws_security_group.alb.id
  prefix_list_id    = data.aws_ec2_managed_prefix_list.cloudfront.id
  ip_protocol       = "tcp"
  from_port         = 80
  to_port           = 80
}

resource "aws_vpc_security_group_ingress_rule" "alb_direct" {
  for_each = toset(var.allowed_cidr_blocks)

  security_group_id = aws_security_group.alb.id
  cidr_ipv4         = each.key
  ip_protocol       = "tcp"
  from_port         = 80
  to_port           = 80
}

resource "aws_vpc_security_group_egress_rule" "alb_gateway" {
  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = aws_security_group.gateway.id
  ip_protocol                  = "tcp"
  from_port                    = local.gateway_port
  to_port                      = local.gateway_port
}

resource "aws_vpc_security_group_ingress_rule" "gateway_alb" {
  security_group_id            = aws_security_group.gateway.id
  referenced_security_group_id = aws_security_group.alb.id
  ip_protocol                  = "tcp"
  from_port                    = local.gateway_port
  to_port                      = local.gateway_port
}

resource "aws_lb" "api_gateway" {
  name               = "${var.name_prefix}-alb"
  internal           = false
  load_balancer_type = "application"
  subnets            = aws_subnet.public[*].id
  security_groups    = [aws_security_group.alb.id]
}

resource "aws_lb_target_group" "api_gateway" {
  name                 = "${var.name_prefix}-api-gw-tg"
  port                 = local.gateway_port
  protocol             = "HTTP"
  target_type          = "ip"
  vpc_id               = aws_vpc.this.id
  deregistration_delay = 10

  health_check {
    path                = "/health"
    protocol            = "HTTP"
    healthy_threshold   = 2
    unhealthy_threshold = 5
    interval            = 30
    timeout             = 5
  }
}

resource "aws_lb_listener" "api_gateway" {
  load_balancer_arn = aws_lb.api_gateway.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.api_gateway.arn
  }
}

module "api_gateway" {
  source  = "hashicorp/consul-ecs/aws//modules/gateway-task"
  version = "0.11.0"

  family                        = "${var.name_prefix}-api-gateway"
  consul_service_name           = "api-gateway" # Matches the entries under consul/ecs.
  ecs_cluster_arn               = aws_ecs_cluster.this.arn
  kind                          = "api-gateway"
  lan_port                      = local.gateway_port
  requires_compatibilities      = ["FARGATE"]
  subnets                       = aws_subnet.private[*].id
  security_groups               = [aws_security_group.mesh_tasks.id, aws_security_group.gateway.id]
  consul_server_hosts           = module.dev_server.server_dns
  consul_ca_cert_arn            = module.dev_server.ca_cert_arn
  consul_dataplane_image        = local.consul_dataplane_image
  tls                           = true
  acls                          = true
  enable_transparent_proxy      = false
  lb_enabled                    = false
  lb_create_security_group      = false
  additional_task_role_policies = [aws_iam_policy.ecs_exec.arn]
  log_configuration             = local.log_configuration

  custom_load_balancer_config = [{
    target_group_arn = aws_lb_target_group.api_gateway.arn
    container_name   = "consul-dataplane"
    container_port   = local.gateway_port
  }]

  depends_on = [
    aws_lb_listener.api_gateway,
    aws_vpc_security_group_egress_rule.alb_gateway,
    aws_vpc_security_group_ingress_rule.gateway_alb,
    module.consul_controller,
  ]
}
