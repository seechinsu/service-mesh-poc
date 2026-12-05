variable "aws_region" {
  description = "AWS region for the ECS Fargate and CloudFront POC stack."
  type        = string
  default     = "us-east-1"
}

variable "name_prefix" {
  description = "Prefix applied to AWS resource names."
  type        = string
  default     = "mesh-poc"
}

variable "vpc_cidr" {
  description = "CIDR block for the dedicated POC VPC."
  type        = string
  default     = "10.78.0.0/16"
}

variable "cpu_architecture" {
  description = "CPU architecture of the Cosmo Router and Spring Boot Fargate tasks."
  type        = string
  default     = "ARM64"

  validation {
    condition     = contains(["ARM64", "X86_64"], var.cpu_architecture)
    error_message = "cpu_architecture must be either ARM64 or X86_64."
  }
}

variable "image_tag" {
  description = "Container image tag pushed to ECR for Cosmo Router and the Spring Boot services."
  type        = string
  default     = "latest"
}

variable "allowed_cidr_blocks" {
  description = "Optional IPv4 CIDR blocks allowed direct HTTP access to the public ALB in addition to CloudFront."
  type        = list(string)
  default     = []
}

variable "log_retention_days" {
  description = "CloudWatch Logs retention period in days for ECS task logs."
  type        = number
  default     = 7
}
