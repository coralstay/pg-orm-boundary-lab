data "google_project" "current" {
  project_id = var.project_id
}

resource "google_service_account" "was_runtime" {
  account_id   = "was-batch-runtime"
  display_name = "Settlebook WAS Batch Runtime Service Account"
  depends_on   = [google_project_service.required]
}

resource "google_project_iam_member" "was_runtime_roles" {
  for_each = toset([
    "roles/cloudsql.client",
    "roles/monitoring.metricWriter",
    "roles/logging.logWriter",
  ])

  project = var.project_id
  role    = each.value
  member  = "serviceAccount:${google_service_account.was_runtime.email}"
}

resource "google_secret_manager_secret_iam_member" "runtime_secret_access" {
  for_each = toset([
    google_secret_manager_secret.datasource_url.secret_id,
    google_secret_manager_secret.db_admin_password.secret_id,
    google_secret_manager_secret.db_app_password.secret_id,
  ])

  secret_id = each.value
  role      = "roles/secretmanager.secretAccessor"
  member    = "serviceAccount:${google_service_account.was_runtime.email}"
}

# Dedicated least-privilege SA for Cloud Scheduler (03:00 KST) -> Cloud Workflows trigger
resource "google_service_account" "scheduler_invoker" {
  account_id   = "was-batch-scheduler"
  display_name = "Cloud Scheduler 03:00 KST Workflow Trigger Invoker"
  depends_on   = [google_project_service.required]
}

resource "google_project_iam_member" "scheduler_workflows_invoker" {
  project = var.project_id
  role    = "roles/workflows.invoker"
  member  = "serviceAccount:${google_service_account.scheduler_invoker.email}"
}

# Dedicated least-privilege SA for Google Cloud Workflows -> sequential Cloud Run Jobs execution
resource "google_service_account" "workflow_runner" {
  account_id   = "was-batch-workflow-runner"
  display_name = "Cloud Workflows Sequential Twin Batch Runner"
  depends_on   = [google_project_service.required]
}

resource "google_project_iam_member" "workflow_runner_roles" {
  for_each = toset([
    "roles/run.developer",
    "roles/logging.logWriter",
  ])

  project = var.project_id
  role    = each.value
  member  = "serviceAccount:${google_service_account.workflow_runner.email}"
}

# Keyless GitHub Actions OIDC Workload Identity Federation
resource "google_service_account" "ci_deployer" {
  account_id   = "was-batch-ci-deployer"
  display_name = "GitHub Actions CI/CD Keyless Deployer"
  depends_on   = [google_project_service.required]
}

resource "google_project_iam_member" "ci_roles" {
  for_each = toset([
    "roles/artifactregistry.writer",
    "roles/run.admin",
    "roles/monitoring.viewer",
    "roles/workflows.editor",
    "roles/workflows.invoker",
  ])

  project = var.project_id
  role    = each.value
  member  = "serviceAccount:${google_service_account.ci_deployer.email}"
}

resource "google_service_account_iam_member" "ci_act_as_runtime" {
  service_account_id = google_service_account.was_runtime.name
  role               = "roles/iam.serviceAccountUser"
  member             = "serviceAccount:${google_service_account.ci_deployer.email}"
}

resource "google_service_account_iam_member" "ci_act_as_workflow_runner" {
  service_account_id = google_service_account.workflow_runner.name
  role               = "roles/iam.serviceAccountUser"
  member             = "serviceAccount:${google_service_account.ci_deployer.email}"
}

resource "google_iam_workload_identity_pool" "github" {
  workload_identity_pool_id = "was-batch-github-pool"
  display_name              = "Settlebook WAS Batch GitHub Pool"
  depends_on                = [google_project_service.required]
}

resource "google_iam_workload_identity_pool_provider" "github" {
  # checkov:skip=CKV_GCP_125:attribute_condition enforces repository_owner, exact repository, and refs/heads/main
  workload_identity_pool_id          = google_iam_workload_identity_pool.github.workload_identity_pool_id
  workload_identity_pool_provider_id = "github-oidc"
  display_name                       = "GitHub Actions OIDC Provider"

  attribute_mapping = {
    "google.subject"             = "assertion.sub"
    "attribute.repository_owner" = "assertion.repository_owner"
    "attribute.repository"       = "assertion.repository"
    "attribute.ref"              = "assertion.ref"
  }

  attribute_condition = "assertion.repository_owner == '${split("/", var.github_repository)[0]}' && assertion.repository == '${var.github_repository}' && assertion.ref == 'refs/heads/main'"

  oidc {
    issuer_uri = "https://token.actions.githubusercontent.com"
  }
}

resource "google_service_account_iam_member" "github_wif_binding" {
  service_account_id = google_service_account.ci_deployer.name
  role               = "roles/iam.workloadIdentityUser"
  member             = "principalSet://iam.googleapis.com/${google_iam_workload_identity_pool.github.name}/attribute.repository/${var.github_repository}"
}

resource "google_billing_budget" "monthly_guard" {
  count           = var.billing_account_id != "" ? 1 : 0
  billing_account = var.billing_account_id
  display_name    = "Settlebook WAS Batch Monthly Budget Guard"

  budget_filter {
    projects               = ["projects/${data.google_project.current.number}"]
    credit_types_treatment = "INCLUDE_ALL_CREDITS"
  }

  amount {
    specified_amount {
      currency_code = var.budget_currency
      units         = tostring(var.monthly_budget_amount)
    }
  }

  threshold_rules {
    threshold_percent = 0.5
  }
  threshold_rules {
    threshold_percent = 0.8
  }
  threshold_rules {
    threshold_percent = 1.0
  }
}
