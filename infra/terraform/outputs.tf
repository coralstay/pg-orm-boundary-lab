output "service_url" {
  value = google_cloud_run_v2_service.was_service.uri
}

output "jpa_first_job_name" {
  value = google_cloud_run_v2_job.batch_jpa_first.name
}

output "schema_first_db_job_name" {
  value = google_cloud_run_v2_job.batch_schema_first_db.name
}

output "workflow_name" {
  value = google_workflows_workflow.daily_comparison.name
}

output "scheduler_job_name" {
  value = google_cloud_scheduler_job.daily_cutoff_0300_kst.name
}

output "artifact_registry_url" {
  value = "${var.region}-docker.pkg.dev/${var.project_id}/${google_artifact_registry_repository.containers.repository_id}"
}

output "cloud_sql_instance_name" {
  value = google_sql_database_instance.postgres.name
}

output "cloud_sql_private_ip" {
  value = google_sql_database_instance.postgres.private_ip_address
}

output "wif_provider_name" {
  value = google_iam_workload_identity_pool_provider.github.name
}

output "ci_deployer_service_account" {
  value = google_service_account.ci_deployer.email
}
