data "aws_partition" "current" {}

locals {
  ecs_execution_policy_arn = "arn:${data.aws_partition.current.partition}:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy"
  consul_dataplane_image   = "hashicorp/consul-dataplane:2.1.1"
  log_configuration = {
    logDriver = "awslogs"
    options = {
      awslogs-group         = aws_cloudwatch_log_group.ecs.name
      awslogs-region        = var.aws_region
      awslogs-stream-prefix = "ecs"
    }
  }
}

resource "aws_ecs_cluster" "this" {
  name = "${var.name_prefix}-cluster"
}

resource "aws_cloudwatch_log_group" "ecs" {
  name              = "/ecs/${var.name_prefix}"
  retention_in_days = var.log_retention_days
}

resource "aws_iam_policy" "ecs_exec" {
  name        = "${var.name_prefix}-ecs-exec"
  description = "Allows ECS Exec SSM channels on service mesh Fargate tasks."

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect = "Allow"
      Action = [
        "ssmmessages:CreateControlChannel",
        "ssmmessages:CreateDataChannel",
        "ssmmessages:OpenControlChannel",
        "ssmmessages:OpenDataChannel",
      ]
      Resource = "*"
    }]
  })
}

resource "aws_security_group" "mesh_tasks" {
  name        = "${var.name_prefix}-mesh-tasks"
  description = "Private mesh workloads, API Gateway, and Consul controller"
  vpc_id      = aws_vpc.this.id
}

resource "aws_vpc_security_group_egress_rule" "mesh_https" {
  security_group_id = aws_security_group.mesh_tasks.id
  description       = "HTTPS for image pulls, AWS APIs and ECS Exec through NAT"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
}

resource "aws_vpc_security_group_ingress_rule" "mesh_envoy" {
  security_group_id            = aws_security_group.mesh_tasks.id
  referenced_security_group_id = aws_security_group.mesh_tasks.id
  ip_protocol                  = "tcp"
  from_port                    = 20000
  to_port                      = 20000
}

resource "aws_vpc_security_group_egress_rule" "mesh_envoy" {
  security_group_id            = aws_security_group.mesh_tasks.id
  referenced_security_group_id = aws_security_group.mesh_tasks.id
  ip_protocol                  = "tcp"
  from_port                    = 20000
  to_port                      = 20000
}
