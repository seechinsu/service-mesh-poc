locals {
  ecr_repositories = toset([
    "graphql-router",
    "user-service",
    "order-service",
    "inventory-service",
    "pricing-service",
    "shipping-service",
    "payment-service",
  ])
}

resource "aws_ecr_repository" "this" {
  for_each = local.ecr_repositories

  name                 = "${var.name_prefix}/${each.key}"
  image_tag_mutability = "MUTABLE"
  force_delete         = true

  image_scanning_configuration {
    scan_on_push = true
  }
}
