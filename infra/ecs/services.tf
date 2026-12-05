locals {
  java_services = {
    user-service = { port = 8080 }
    order-service = {
      port = 8080
      upstreams = {
        inventory-service = 9191
        pricing-service   = 9192
        shipping-service  = 9193
        payment-service   = 9194
      }
    }
    inventory-service = { port = 9090 }
    pricing-v1 = {
      port                = 9090
      consul_service_name = "pricing-service"
      consul_service_meta = { version = "v1" }
      # Test-only upstreams for default-deny checks.
      upstreams = { inventory-service = 9191, payment-service = 9194 }
    }
    pricing-v2 = {
      port                = 9090
      consul_service_name = "pricing-service"
      consul_service_meta = { version = "v2" }
    }
    shipping-service = {
      port = 9090
      # Payment is a test-only upstream.
      upstreams = { inventory-service = 9191, payment-service = 9194 }
    }
    payment-service = { port = 9090 }
  }

  mesh_services = merge(local.java_services, {
    graphql-router = {
      port      = 3002
      upstreams = { user-service = 9190, order-service = 9195 }
    }
  })
  java_environment = [{ name = "JAVA_TOOL_OPTIONS", value = "-XX:ActiveProcessorCount=1 -XX:MaxRAMPercentage=50.0" }]
}

module "mesh_task" {
  for_each = local.mesh_services
  source   = "hashicorp/consul-ecs/aws//modules/mesh-task"
  version  = "0.11.0"

  family              = "${var.name_prefix}-${each.key}-template"
  consul_service_name = try(each.value.consul_service_name, each.key)
  consul_service_meta = try(each.value.consul_service_meta, {})
  port                = each.value.port
  upstreams = [for service, port in try(each.value.upstreams, {}) : {
    destinationName  = service
    localBindAddress = "127.0.0.1"
    localBindPort    = port
  }]

  requires_compatibilities           = ["FARGATE"]
  cpu                                = each.key == "graphql-router" ? 512 : 1024
  memory                             = each.key == "graphql-router" ? 1024 : 2048
  enable_transparent_proxy           = false
  tls                                = true
  acls                               = true
  consul_dataplane_image             = local.consul_dataplane_image
  consul_server_hosts                = module.dev_server.server_dns
  consul_ca_cert_arn                 = module.dev_server.ca_cert_arn
  additional_task_role_policies      = [aws_iam_policy.ecs_exec.arn]
  additional_execution_role_policies = [local.ecs_execution_policy_arn]
  log_configuration                  = local.log_configuration

  container_definitions = [{
    name      = each.key
    image     = "${aws_ecr_repository.this[try(each.value.consul_service_name, each.key)].repository_url}:${var.image_tag}"
    essential = true
    cpu       = each.key == "graphql-router" ? 256 : 768
    environment = concat(
      each.key == "graphql-router" ? [] : local.java_environment,
      try([{ name = "PRICING_VERSION", value = each.value.consul_service_meta.version }], [])
    )
    healthCheck = {
      command = ["CMD-SHELL", each.key == "graphql-router" ? (
        "curl -fsS http://127.0.0.1:3002/health || wget -qO /dev/null http://127.0.0.1:3002/health || exit 1"
      ) : "curl -fsS http://127.0.0.1:8080/actuator/health/readiness || exit 1"]
      interval    = 15
      timeout     = 5
      retries     = 3
      startPeriod = each.key == "graphql-router" ? 30 : 60
    }
    logConfiguration = local.log_configuration
  }]
}

# mesh-task v0.11.0 doesn't expose runtime_platform. Reuse its generated task
# (including Consul containers, roles, volumes and tags) under the runnable family
# with an explicit architecture. Read the exact template revision, not latest.
data "aws_ecs_task_definition" "mesh_template" {
  for_each        = local.mesh_services
  task_definition = module.mesh_task[each.key].task_definition_arn
  depends_on      = [module.mesh_task]
}

resource "aws_ecs_task_definition" "mesh" {
  for_each = data.aws_ecs_task_definition.mesh_template

  family                   = "${var.name_prefix}-${each.key}"
  network_mode             = each.value.network_mode
  requires_compatibilities = each.value.requires_compatibilities
  cpu                      = each.value.cpu
  memory                   = each.value.memory
  container_definitions    = each.value.container_definitions
  task_role_arn            = each.value.task_role_arn
  execution_role_arn       = each.value.execution_role_arn
  tags                     = module.mesh_task[each.key].task_tags

  runtime_platform {
    cpu_architecture        = var.cpu_architecture
    operating_system_family = "LINUX"
  }

  dynamic "volume" {
    for_each = each.value.volume
    content {
      name = volume.value.name
    }
  }
}

resource "aws_ecs_service" "mesh" {
  for_each = aws_ecs_task_definition.mesh

  name                   = each.value.family
  cluster                = aws_ecs_cluster.this.arn
  task_definition        = each.value.arn
  desired_count          = 1
  launch_type            = "FARGATE"
  enable_execute_command = true
  propagate_tags         = "TASK_DEFINITION"

  network_configuration {
    subnets          = aws_subnet.private[*].id
    security_groups  = [aws_security_group.mesh_tasks.id]
    assign_public_ip = false
  }

  depends_on = [module.consul_controller, aws_vpc_security_group_ingress_rule.mesh_envoy]
}
