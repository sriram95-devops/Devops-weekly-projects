# ── Namespaces ──────────────────────────────────────────────────────────────

module "app_namespace" {
  source = "./modules/namespace"
  name   = var.app_namespace
  labels = {
    "managed-by" = "terraform"
    "project"    = "week3"
  }
}

module "monitoring_namespace" {
  source = "./modules/namespace"
  name   = var.monitoring_namespace
  labels = {
    "managed-by" = "terraform"
    "project"    = "week3"
  }
}

# ── App Config (ConfigMap) ────────────────────────────────────────────────────

resource "kubernetes_config_map" "app_config" {
  metadata {
    name      = "app-config"
    namespace = module.app_namespace.name
  }

  data = {
    APP_ENV      = "terraform-managed"
    LOG_LEVEL    = "INFO"
    SERVICE_NAME = "payment-service"
  }

  depends_on = [module.app_namespace]
}

# ── Payment Service ──────────────────────────────────────────────────────────

module "payment_service" {
  source    = "./modules/microservice"
  name      = "payment-service"
  namespace = module.app_namespace.name
  image     = var.payment_image
  replicas  = var.payment_replicas
  node_port = var.payment_node_port
  env_vars  = {
    SPRING_PROFILES_ACTIVE = "terraform"
    APP_ENV                = "terraform-managed"
  }
  depends_on = [kubernetes_config_map.app_config]
}

# ── HorizontalPodAutoscaler ───────────────────────────────────────────────────

resource "kubernetes_horizontal_pod_autoscaler_v2" "payment_hpa" {
  metadata {
    name      = "payment-service-hpa"
    namespace = module.app_namespace.name
  }

  spec {
    scale_target_ref {
      api_version = "apps/v1"
      kind        = "Deployment"
      name        = "payment-service"
    }

    min_replicas = 2
    max_replicas = 5

    metric {
      type = "Resource"
      resource {
        name = "cpu"
        target {
          type                = "Utilization"
          average_utilization = 70
        }
      }
    }
  }

  depends_on = [module.payment_service]
}

# ── Prometheus (Monitoring Namespace) ────────────────────────────────────────

resource "kubernetes_deployment" "prometheus" {
  metadata {
    name      = "prometheus"
    namespace = module.monitoring_namespace.name
    labels    = { app = "prometheus" }
  }

  spec {
    replicas = 1

    selector {
      match_labels = { app = "prometheus" }
    }

    template {
      metadata {
        labels = { app = "prometheus" }
      }

      spec {
        container {
          name  = "prometheus"
          image = "prom/prometheus:v2.51.0"

          port {
            container_port = 9090
          }

          resources {
            requests = {
              memory = "256Mi"
              cpu    = "100m"
            }
            limits = {
              memory = "512Mi"
              cpu    = "500m"
            }
          }
        }
      }
    }
  }

  depends_on = [module.monitoring_namespace]
}

resource "kubernetes_service" "prometheus" {
  metadata {
    name      = "prometheus"
    namespace = module.monitoring_namespace.name
    labels    = { app = "prometheus" }
  }

  spec {
    selector = { app = "prometheus" }

    port {
      port        = 9090
      target_port = 9090
      node_port   = var.prometheus_node_port
    }

    type = "NodePort"
  }

  depends_on = [kubernetes_deployment.prometheus]
}
