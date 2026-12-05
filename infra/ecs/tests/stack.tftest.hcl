mock_provider "aws" {
  mock_data "aws_availability_zones" {
    defaults = { names = ["us-east-1a", "us-east-1b"] }
  }

  mock_data "aws_partition" {
    defaults = { partition = "aws" }
  }
}
mock_provider "null" {}
mock_provider "random" {}
mock_provider "tls" {}

run "private_mesh_and_frontend" {
  command = plan

  assert {
    condition = toset(keys(aws_ecs_service.mesh)) == toset([
      "graphql-router", "user-service", "order-service", "inventory-service",
      "pricing-v1", "pricing-v2", "shipping-service", "payment-service",
      ]) && alltrue([
      for service in aws_ecs_service.mesh : service.launch_type == "FARGATE" &&
      service.enable_execute_command && !one(service.network_configuration).assign_public_ip
    ])
    error_message = "The router and all seven Java workloads must run on private Fargate tasks with ECS Exec."
  }

  assert {
    condition = alltrue([
      for task in aws_ecs_task_definition.mesh : one(task.runtime_platform).cpu_architecture == "ARM64"
    ]) && length(aws_ecr_repository.this) == 7
    error_message = "The mesh must default to ARM64 and the pricing variants must share one of seven repositories."
  }

  assert {
    condition = alltrue([
      aws_s3_bucket_public_access_block.frontend.block_public_acls,
      aws_s3_bucket_public_access_block.frontend.block_public_policy,
      aws_s3_bucket_public_access_block.frontend.ignore_public_acls,
      aws_s3_bucket_public_access_block.frontend.restrict_public_buckets,
    ]) && aws_cloudfront_origin_access_control.frontend.signing_behavior == "always"
    error_message = "CloudFront must sign requests to the private S3 origin."
  }

  assert {
    condition = one(aws_cloudfront_distribution.frontend.ordered_cache_behavior).path_pattern == "/api/*" && contains(
      one(aws_cloudfront_distribution.frontend.ordered_cache_behavior).allowed_methods, "POST"
    ) && length(aws_vpc_security_group_ingress_rule.alb_direct) == 0
    error_message = "GraphQL POST must be forwarded through CloudFront without direct ALB ingress by default."
  }
}

run "x86_workloads" {
  command = plan

  variables {
    cpu_architecture = "X86_64"
  }

  assert {
    condition     = alltrue([for task in aws_ecs_task_definition.mesh : one(task.runtime_platform).cpu_architecture == "X86_64"])
    error_message = "The architecture override must reach every runnable mesh workload."
  }
}
