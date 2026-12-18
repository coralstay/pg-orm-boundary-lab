# 1) Scale-to-zero Cloud Run Service (Control Plane, Status API, Capabilities, Manual Trigger, Benchmark)
resource "google_cloud_run_v2_service" "was_service" {
  name                = "settlebook-was-service"
  location            = var.region
  ingress             = "INGRESS_TRAFFIC_ALL"
  deletion_protection = false
  labels              = local.common_labels

  template {
    service_account = google_service_account.was_runtime.email
    timeout         = "120s"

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
          memory = "1Gi"
        }
        cpu_idle          = true
        startup_cpu_boost = true
      }

      env {
        name  = "SETTLEBOOK_WAS_MODE"
        value = "web"
      }
      env {
        name  = "SETTLEBOOK_WAS_ENVIRONMENT"
        value = "prod"
      }
      env {
        name  = "SPRING_DATASOURCE_USERNAME"
        value = "was_batch_admin"
      }
      env {
        name  = "SPRING_FLYWAY_USER"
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
      env {
        name = "SPRING_FLYWAY_PASSWORD"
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

# 2) Cloud Run v2 Job: Daily 03:00 KST Settlement Cutoff WAS-Compute Spring Batch
# Scales up only for batch duration (seconds), then $0.00 idle.
resource "google_cloud_run_v2_job" "was_cutoff_batch" {
  name                = "settlebook-was-cutoff-batch"
  location            = var.region
  deletion_protection = false
  labels              = local.common_labels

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
            cpu    = "2"
            memory = "1Gi"
          }
        }

        env {
          name  = "SETTLEBOOK_WAS_MODE"
          value = "batch"
        }
        env {
          name  = "SETTLEBOOK_WAS_ENVIRONMENT"
          value = "prod"
        }
        env {
          name  = "SETTLEBOOK_WAS_CUTOFF_TIMEZONE"
          value = "Asia/Seoul"
        }
        env {
          name  = "SPRING_DATASOURCE_USERNAME"
          value = "was_batch_admin"
        }
        env {
          name  = "SPRING_FLYWAY_USER"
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
        env {
          name = "SPRING_FLYWAY_PASSWORD"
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

# 3) Cloud Scheduler: triggers WAS-Compute cutoff batch every day at 03:00 KST (free tier <= 3 jobs = $0/mo)
resource "google_cloud_scheduler_job" "daily_cutoff_0300_kst" {
  name        = "settlebook-was-daily-cutoff-0300-kst"
  description = "Triggers settlebook-was-cutoff-batch Cloud Run Job daily at 03:00 KST"
  region      = var.region
  schedule    = "0 3 * * *"
  time_zone   = "Asia/Seoul"

  retry_config {
    retry_count = 1
  }

  http_target {
    http_method = "POST"
    uri         = "https://${var.region}-run.googleapis.com/apis/run.googleapis.com/v1/namespaces/${var.project_id}/jobs/${google_cloud_run_v2_job.was_cutoff_batch.name}:run"

    oauth_token {
      service_account_email = google_service_account.scheduler_invoker.email
    }
  }

  depends_on = [
    google_project_service.required,
    google_cloud_run_v2_job_iam_member.scheduler_run_job,
  ]
}
