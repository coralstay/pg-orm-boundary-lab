resource "google_secret_manager_secret" "datasource_url" {
  secret_id = "was-batch-datasource-url"
  labels    = local.common_labels
  replication {
    auto {}
  }
  depends_on = [google_project_service.required]
}

resource "google_secret_manager_secret_version" "datasource_url" {
  secret      = google_secret_manager_secret.datasource_url.id
  secret_data = "jdbc:postgresql://${google_sql_database_instance.postgres.private_ip_address}:5432/${google_sql_database.was_settlement.name}?sslmode=require"
}

resource "google_secret_manager_secret" "db_admin_password" {
  secret_id = "was-batch-db-admin-password"
  labels    = local.common_labels
  replication {
    auto {}
  }
  depends_on = [google_project_service.required]
}

resource "google_secret_manager_secret_version" "db_admin_password" {
  secret      = google_secret_manager_secret.db_admin_password.id
  secret_data = random_password.db_admin_password.result
}

resource "google_secret_manager_secret" "db_app_password" {
  secret_id = "was-batch-db-app-password"
  labels    = local.common_labels
  replication {
    auto {}
  }
  depends_on = [google_project_service.required]
}

resource "google_secret_manager_secret_version" "db_app_password" {
  secret      = google_secret_manager_secret.db_app_password.id
  secret_data = random_password.db_app_password.result
}
