variable "project_id" {
  description = "Dedicated GCP project ID for settlebook-was-batch (WAS-Compute offloading architecture)"
  type        = string
  default     = "settlebook-was-batch-coralstay"
}

variable "region" {
  description = "GCP region (Seoul)"
  type        = string
  default     = "asia-northeast3"
}

variable "github_repository" {
  description = "GitHub repository allowed to deploy via keyless OIDC"
  type        = string
  default     = "coralstay/settlebook-was-batch"
}

variable "billing_account_id" {
  description = "GCP billing account ID for monthly budget guardrails"
  type        = string
  default     = ""
}

variable "monthly_budget_amount" {
  description = "Monthly net budget guard in KRW"
  type        = number
  default     = 25000
}

variable "budget_currency" {
  description = "Currency for billing budget alert"
  type        = string
  default     = "KRW"
}

variable "db_tier" {
  description = "Minimal Cloud SQL tier proving WAS-Compute offloading keeps DB at smallest footprint"
  type        = string
  default     = "db-f1-micro"
}

variable "cloud_run_max_instances" {
  description = "Maximum Cloud Run service scale-out instances"
  type        = number
  default     = 4
}

variable "service_image" {
  description = "Initial bootstrap image for Cloud Run service (real image deployed via CI/CD digest)"
  type        = string
  default     = "us-docker.pkg.dev/cloudrun/container/hello"
}

variable "job_image" {
  description = "Initial bootstrap image for Cloud Run 03:00 KST cutoff batch job"
  type        = string
  default     = "us-docker.pkg.dev/cloudrun/container/hello"
}

locals {
  common_labels = {
    service     = "settlebook-was-batch"
    environment = "prod"
    managed_by  = "terraform"
    arch_mode   = "was-compute-offload"
  }
}
