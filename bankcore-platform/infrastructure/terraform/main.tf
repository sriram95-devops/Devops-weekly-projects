terraform {
  required_version = ">= 1.6"
  required_providers {
    kubernetes = {
      source  = "hashicorp/kubernetes"
      version = "~> 2.28"
    }
  }
}

provider "kubernetes" {
  config_path    = "~/.kube/config"
  config_context = var.kube_context
}

# ── Namespaces ────────────────────────────────────────────────────────────────

resource "kubernetes_namespace" "bankcore" {
  metadata {
    name = var.bankcore_namespace
    labels = {
      "app.kubernetes.io/part-of" = "bankcore-platform"
      "managed-by"                = "terraform"
    }
  }
}

resource "kubernetes_namespace" "monitoring" {
  metadata {
    name = var.monitoring_namespace
    labels = {
      "app.kubernetes.io/part-of" = "bankcore-platform"
      "managed-by"                = "terraform"
    }
  }
}

# ── Database credentials secret ───────────────────────────────────────────────

resource "kubernetes_secret" "db_credentials" {
  metadata {
    name      = "bankcore-db-secret"
    namespace = kubernetes_namespace.bankcore.metadata[0].name
  }
  data = {
    username = var.db_username
    password = var.db_password
  }
  type = "Opaque"

  depends_on = [kubernetes_namespace.bankcore]
}

# ── account-service ───────────────────────────────────────────────────────────

module "account_service" {
  source    = "./modules/microservice"
  name      = "account-service"
  namespace = kubernetes_namespace.bankcore.metadata[0].name
  image     = "${var.image_registry}/account-service:${var.image_tag}"
  replicas  = var.account_replicas
  port      = 8080
  env_vars = {
    MANAGEMENT_OTLP_TRACING_ENDPOINT = "http://jaeger.${var.bankcore_namespace}.svc.cluster.local:4318/v1/traces"
  }
}

# ── transaction-service ───────────────────────────────────────────────────────

module "transaction_service" {
  source    = "./modules/microservice"
  name      = "transaction-service"
  namespace = kubernetes_namespace.bankcore.metadata[0].name
  image     = "${var.image_registry}/transaction-service:${var.image_tag}"
  replicas  = var.transaction_replicas
  port      = 8081
  env_vars = {
    SERVER_PORT                       = "8081"
    ACCOUNT_SERVICE_URL               = "http://account-service.${var.bankcore_namespace}.svc.cluster.local:8080"
    MANAGEMENT_OTLP_TRACING_ENDPOINT  = "http://jaeger.${var.bankcore_namespace}.svc.cluster.local:4318/v1/traces"
  }
}

# ── payment-gateway ───────────────────────────────────────────────────────────

module "payment_gateway" {
  source    = "./modules/microservice"
  name      = "payment-gateway"
  namespace = kubernetes_namespace.bankcore.metadata[0].name
  image     = "${var.image_registry}/payment-gateway:${var.image_tag}"
  replicas  = var.payment_replicas
  port      = 8000
  node_port = var.payment_node_port
  env_vars = {
    REDIS_HOST               = "redis.${var.bankcore_namespace}.svc.cluster.local"
    TRANSACTION_SERVICE_URL  = "http://transaction-service.${var.bankcore_namespace}.svc.cluster.local:8081"
    FRAUD_AMOUNT_LIMIT       = tostring(var.fraud_amount_limit)
    FRAUD_RATE_LIMIT         = tostring(var.fraud_rate_limit)
  }
  secret_env_vars = {
    DB_HOST = { secret_name = "bankcore-db-secret", key = "host" }
    DB_USER = { secret_name = "bankcore-db-secret", key = "username" }
    DB_PASS = { secret_name = "bankcore-db-secret", key = "password" }
  }
}

# ── Jaeger (all-in-one) ───────────────────────────────────────────────────────

resource "kubernetes_deployment" "jaeger" {
  metadata {
    name      = "jaeger"
    namespace = kubernetes_namespace.bankcore.metadata[0].name
  }
  spec {
    replicas = 1
    selector {
      match_labels = { app = "jaeger" }
    }
    template {
      metadata {
        labels = { app = "jaeger" }
      }
      spec {
        container {
          name  = "jaeger"
          image = "jaegertracing/all-in-one:1.56"
          env {
            name  = "COLLECTOR_OTLP_ENABLED"
            value = "true"
          }
          port { container_port = 16686 }
          port { container_port = 4318 }
        }
      }
    }
  }
  depends_on = [kubernetes_namespace.bankcore]
}

resource "kubernetes_service" "jaeger" {
  metadata {
    name      = "jaeger"
    namespace = kubernetes_namespace.bankcore.metadata[0].name
  }
  spec {
    selector = { app = "jaeger" }
    port {
      name        = "ui"
      port        = 16686
      node_port   = var.jaeger_node_port
    }
    port {
      name = "otlp-http"
      port = 4318
    }
    type = "NodePort"
  }
  depends_on = [kubernetes_namespace.bankcore]
}

# ── HPA for payment-gateway (handles transaction volume spikes) ───────────────

resource "kubernetes_horizontal_pod_autoscaler_v2" "payment_gateway" {
  metadata {
    name      = "payment-gateway"
    namespace = kubernetes_namespace.bankcore.metadata[0].name
  }
  spec {
    scale_target_ref {
      api_version = "apps/v1"
      kind        = "Deployment"
      name        = "payment-gateway"
    }
    min_replicas = var.payment_replicas
    max_replicas = var.payment_max_replicas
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
  depends_on = [module.payment_gateway]
}
