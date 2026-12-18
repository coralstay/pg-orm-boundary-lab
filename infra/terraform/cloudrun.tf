# 1) Scale-to-zero Cloud Run Service (Read-Only Twin Benchmark Comparison API)
resource "google_cloud_run_v2_service" "was_service" {
  name                = "settlebook-was-service"
  location            = var.region
  ingress             = "INGRESS_TRAFFIC_ALL"
  deletion_protection = false
  labels              = local.common_labels

  template {
    service_account = google_service_account.was_runtime.email
    timeout         = "60s"

    scaling {
      min_instance_count = 0
      max_instance_count = var.cloud_run_max_instances
    }

    vpc_access {
      network_interfaces {
        network    = google_compute_network.vpc.id
        subnetwork = google_compute_subnetwork.run_subnet.id
      }
      egress = "PRIVATE_RANGES_ONLY"
    }

    containers {
      image = var.service_image

      ports {
        container_port = 8080
      }

      resources {
        limits = {
          cpu    = "1"
          memory = "512Mi"
        }
        cpu_idle          = true
        startup_cpu_boost = true
      }

      env {
        name  = "SPRING_DATASOURCE_USERNAME"
        value = "was_batch_admin"
      }
      env {
        name = "SPRING_DATASOURCE_URL"
        value_source {
          secret_key_ref {
            secret  = google_secret_manager_secret.datasource_url.secret_id
            version = "latest"
          }
        }
      }
      env {
        name = "SPRING_DATASOURCE_PASSWORD"
        value_source {
          secret_key_ref {
            secret  = google_secret_manager_secret.db_admin_password.secret_id
            version = "latest"
          }
        }
      }
    }
  }

  lifecycle {
    ignore_changes = [template[0].containers[0].image, scaling, traffic]
  }

  depends_on = [
    google_project_service.required,
    google_secret_manager_secret_iam_member.runtime_secret_access,
    google_secret_manager_secret_version.datasource_url,
    google_secret_manager_secret_version.db_admin_password,
  ]
}

resource "google_cloud_run_v2_service_iam_member" "was_service_public" {
  project  = google_cloud_run_v2_service.was_service.project
  location = google_cloud_run_v2_service.was_service.location
  name     = google_cloud_run_v2_service.was_service.name
  role     = "roles/run.invoker"
  member   = "allUsers"
}

# 2A) Control Group A Cloud Run Job: Pure JPA-First (IDENTICAL 1 vCPU / 1 GiB spec)
resource "google_cloud_run_v2_job" "batch_jpa_first" {
  name                = "settlebook-batch-jpa-first"
  location            = var.region
  deletion_protection = false
  labels              = merge(local.common_labels, { control_group = "jpa-first" })

  template {
    task_count = 1

    template {
      service_account = google_service_account.was_runtime.email
      timeout         = "600s"
      max_retries     = 1

      vpc_access {
        network_interfaces {
          network    = google_compute_network.vpc.id
          subnetwork = google_compute_subnetwork.run_subnet.id
        }
        egress = "PRIVATE_RANGES_ONLY"
      }

      containers {
        image = var.job_image

        resources {
          limits = {
            cpu    = "1"
            memory = "1Gi"
          }
        }

        env {
          name  = "EXPERIMENT_ORDERS_PER_TENANT"
          value = "1000"
        }
        env {
          name  = "EXPERIMENT_CUTOFF_TIMEZONE"
          value = "Asia/Seoul"
        }
        env {
          name  = "SPRING_DATASOURCE_USERNAME"
          value = "was_batch_admin"
        }
        env {
          name = "SPRING_DATASOURCE_URL"
          value_source {
            secret_key_ref {
              secret  = google_secret_manager_secret.datasource_url.secret_id
              version = "latest"
            }
          }
        }
        env {
          name = "SPRING_DATASOURCE_PASSWORD"
          value_source {
            secret_key_ref {
              secret  = google_secret_manager_secret.db_admin_password.secret_id
              version = "latest"
            }
          }
        }
      }
    }
  }

  lifecycle {
    ignore_changes = [template[0].template[0].containers[0].image]
  }

  depends_on = [
    google_project_service.required,
    google_secret_manager_secret_iam_member.runtime_secret_access,
    google_secret_manager_secret_version.datasource_url,
    google_secret_manager_secret_version.db_admin_password,
  ]
}

# 2B) Control Group B Cloud Run Job: Pure Schema-First DB (IDENTICAL 1 vCPU / 1 GiB spec)
resource "google_cloud_run_v2_job" "batch_schema_first_db" {
  name                = "settlebook-batch-schema-first-db"
  location            = var.region
  deletion_protection = false
  labels              = merge(local.common_labels, { control_group = "schema-first-db" })

  template {
    task_count = 1

    template {
      service_account = google_service_account.was_runtime.email
      timeout         = "600s"
      max_retries     = 1

      vpc_access {
        network_interfaces {
          network    = google_compute_network.vpc.id
          subnetwork = google_compute_subnetwork.run_subnet.id
        }
        egress = "PRIVATE_RANGES_ONLY"
      }

      containers {
        image = var.job_image

        resources {
          limits = {
            cpu    = "1"
            memory = "1Gi"
          }
        }

        env {
          name  = "EXPERIMENT_ORDERS_PER_TENANT"
          value = "1000"
        }
        env {
          name  = "EXPERIMENT_CUTOFF_TIMEZONE"
          value = "Asia/Seoul"
        }
        env {
          name  = "SPRING_DATASOURCE_USERNAME"
          value = "was_batch_admin"
        }
        env {
          name = "SPRING_DATASOURCE_URL"
          value_source {
            secret_key_ref {
              secret  = google_secret_manager_secret.datasource_url.secret_id
              version = "latest"
            }
          }
        }
        env {
          name = "SPRING_DATASOURCE_PASSWORD"
          value_source {
            secret_key_ref {
              secret  = google_secret_manager_secret.db_admin_password.secret_id
              version = "latest"
            }
          }
        }
      }
    }
  }

  lifecycle {
    ignore_changes = [template[0].template[0].containers[0].image]
  }

  depends_on = [
    google_project_service.required,
    google_secret_manager_secret_iam_member.runtime_secret_access,
    google_secret_manager_secret_version.datasource_url,
    google_secret_manager_secret_version.db_admin_password,
  ]
}

# 3) Google Cloud Workflows: Strict Sequential Orchestrator (batch-jpa-first -> 15s cooldown -> batch-schema-first-db)
# Free tier <= 5,000 steps/month ($0.00/mo)
resource "google_workflows_workflow" "daily_comparison" {
  name            = "settlebook-daily-comparison-workflow"
  region          = var.region
  description     = "Strictly sequential 03:00 KST execution of jpa-first then schema-first-db with 15s DB cooldown"
  service_account = google_service_account.workflow_runner.id
  source_contents = file("${path.module}/../../workflows/daily-comparison-workflow.yaml")
  labels          = local.common_labels

  depends_on = [
    google_project_service.required,
    google_cloud_run_v2_job.batch_jpa_first,
    google_cloud_run_v2_job.batch_schema_first_db,
    google_project_iam_member.workflow_runner_roles,
  ]
}

# 4) Cloud Scheduler: triggers Google Cloud Workflows every day at 03:00 KST ($0.00/mo free tier)
resource "google_cloud_scheduler_job" "daily_cutoff_0300_kst" {
  name        = "settlebook-was-daily-cutoff-0300-kst"
  description = "Triggers settlebook-daily-comparison-workflow daily at 03:00 KST (JPA-First vs Schema-First DB)"
  region      = var.region
  schedule    = "0 3 * * *"
  time_zone   = "Asia/Seoul"

  retry_config {
    retry_count = 1
  }

  http_target {
    http_method = "POST"
    uri         = "https://workflowexecutions.googleapis.com/v1/projects/${var.project_id}/locations/${var.region}/workflows/${google_workflows_workflow.daily_comparison.name}/executions"
    body        = base64encode("{\"argument\":\"{\\\"ordersPerTenant\\\":\\\"1000\\\"}\"}")

    oauth_token {
      service_account_email = google_service_account.scheduler_invoker.email
    }
  }

  depends_on = [
    google_project_service.required,
    google_workflows_workflow.daily_comparison,
    google_project_iam_member.scheduler_workflows_invoker,
  ]
}
