output "results_bucket_url" {
  value = "gs://${google_storage_bucket.bench_results.name}"
}

output "bench_vm_service_account" {
  value = google_service_account.bench_vm.email
}

output "wif_provider_name" {
  value = google_iam_workload_identity_pool_provider.github.name
}

output "ci_verifier_service_account" {
  value = google_service_account.ci_verifier.email
}
