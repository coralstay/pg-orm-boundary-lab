data "google_project" "current" {
  project_id = var.project_id
}

resource "google_project_service" "required" {
  for_each = toset([
    "compute.googleapis.com",
    "storage.googleapis.com",
    "iam.googleapis.com",
    "iamcredentials.googleapis.com",
    "logging.googleapis.com",
  ])

  project            = var.project_id
  service            = each.value
  disable_on_destroy = false
}

# Least-privilege custom role allowing ephemeral VMs to self-delete ONLY was-bench-* instances
resource "google_project_iam_custom_role" "vm_self_delete" {
  role_id     = "pgOrmBenchVmSelfDelete"
  title       = "PG-ORM Boundary Lab Ephemeral VM Self-Delete"
  description = "Allows ephemeral benchmark VMs to inspect and delete only their own was-bench-* instance"
  permissions = [
    "compute.instances.get",
    "compute.instances.delete",
  ]
  depends_on = [google_project_service.required]
}

resource "google_service_account" "bench_vm" {
  account_id   = "pg-orm-bench-vm"
  display_name = "PG-ORM Boundary Lab Ephemeral Benchmark VM"
  depends_on   = [google_project_service.required]
}

resource "google_project_iam_member" "bench_vm_self_delete" {
  project = var.project_id
  role    = google_project_iam_custom_role.vm_self_delete.name
  member  = "serviceAccount:${google_service_account.bench_vm.email}"

  condition {
    title       = "RestrictSelfDeleteToWasBenchPrefix"
    description = "Permits deleting only ephemeral instances named was-bench-*"
    expression  = "resource.type == 'compute.googleapis.com/Instance' && resource.name.extract('/instances/{name}').startsWith('was-bench-')"
  }
}

resource "google_project_iam_member" "bench_vm_log_writer" {
  project = var.project_id
  role    = "roles/logging.logWriter"
  member  = "serviceAccount:${google_service_account.bench_vm.email}"
}

resource "google_storage_bucket_iam_member" "bench_vm_results_creator" {
  bucket = google_storage_bucket.bench_results.name
  role   = "roles/storage.objectCreator"
  member = "serviceAccount:${google_service_account.bench_vm.email}"
}

# Keyless GitHub Actions OIDC Workload Identity Federation (bound strictly to coralstay/pg-orm-boundary-lab)
resource "google_service_account" "ci_verifier" {
  account_id   = "pg-orm-ci-verifier"
  display_name = "GitHub Actions Keyless Verifier"
  depends_on   = [google_project_service.required]
}

resource "google_iam_workload_identity_pool" "github" {
  workload_identity_pool_id = "pg-orm-lab-github-pool"
  display_name              = "PG-ORM Boundary Lab GitHub Pool"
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
  service_account_id = google_service_account.ci_verifier.name
  role               = "roles/iam.workloadIdentityUser"
  member             = "principalSet://iam.googleapis.com/${google_iam_workload_identity_pool.github.name}/attribute.repository/${var.github_repository}"
}
