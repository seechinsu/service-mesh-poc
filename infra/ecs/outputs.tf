output "ecs_cluster_name" {
  description = "Name of the ECS cluster running the Consul control plane and service mesh."
  value       = aws_ecs_cluster.this.name
}

output "consul_dev_server_service" {
  description = "ECS service name for the private Consul dev-server."
  value       = module.dev_server.ecs_service_name
}

output "consul_bootstrap_token_secret_arn" {
  description = "Secrets Manager ARN storing the Consul ACL bootstrap token."
  value       = module.dev_server.bootstrap_token_secret_arn
}

output "alb_dns_name" {
  description = "DNS name of the public ALB forwarding traffic to the Consul API Gateway."
  value       = aws_lb.api_gateway.dns_name
}

output "cloudfront_domain_name" {
  description = "CloudFront HTTPS domain serving the React SPA and /api/* GraphQL proxy."
  value       = aws_cloudfront_distribution.frontend.domain_name
}

output "cloudfront_distribution_id" {
  description = "CloudFront distribution ID for cache invalidations after frontend deploys."
  value       = aws_cloudfront_distribution.frontend.id
}

output "frontend_bucket_name" {
  description = "Private S3 bucket name hosting the compiled React frontend assets."
  value       = aws_s3_bucket.frontend.id
}

output "ecr_repository_urls" {
  description = "Map of service names to ECR repository URLs."
  value       = { for name, repo in aws_ecr_repository.this : name => repo.repository_url }
}
