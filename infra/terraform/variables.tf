variable "project_id" {
  description = "Dedicated Google Cloud Platform project ID for pg-orm-boundary-lab"
  type        = string
  default     = "settlebook-was-batch-coralstay"
}

variable "region" {
  description = "Google Cloud Platform region (Seoul)"
  type        = string
  default     = "asia-northeast3"
}

variable "github_repository" {
  description = "GitHub repository permitted to authenticate via keyless OIDC"
  type        = string
  default     = "coralstay/pg-orm-boundary-lab"
}

variable "billing_account_id" {
  description = "Optional Google Cloud Billing account ID for monthly budget guardrails"
  type        = string
  default     = ""
}

variable "monthly_budget_amount" {
  description = "Monthly net budget guard in KRW (<= $15 USD equivalent)"
  type        = number
  default     = 20000
}

variable "budget_currency" {
  description = "Currency code for billing budget alert"
  type        = string
  default     = "KRW"
}

locals {
  common_labels = {
    service     = "pg-orm-boundary-lab"
    environment = "bench"
    managed_by  = "terraform"
  }
}
