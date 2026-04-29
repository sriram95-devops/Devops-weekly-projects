terraform {
  required_version = ">= 1.6"
  required_providers {
    kubernetes = {
      source  = "hashicorp/kubernetes"
      version = "~> 2.28"
    }
  }
}

variable "name"      { type = string }
variable "namespace" { type = string }
variable "image"     { type = string }
variable "replicas"  { type = number; default = 2 }
variable "port"      { type = number }
variable "node_port" { type = number; default = null }
variable "env_vars"  { type = map(string); default = {} }
variable "secret_env_vars" {
  type = map(object({ secret_name = string; key = string }))
  default = {}
}

resource "kubernetes_deployment" "this" {
  metadata {
    name      = var.name
    namespace = var.namespace
    labels    = { app = var.name }
  }
  spec {
    replicas = var.replicas
    selector {
      match_labels = { app = var.name }
    }
    template {
      metadata {
        labels = { app = var.name }
        annotations = {
          "prometheus.io/scrape" = "true"
          "prometheus.io/port"   = tostring(var.port)
          "prometheus.io/path"   = var.port == 8000 ? "/metrics" : "/actuator/prometheus"
        }
      }
      spec {
        container {
          name  = var.name
          image = var.image
          image_pull_policy = "Always"
          port { container_port = var.port }

          dynamic "env" {
            for_each = var.env_vars
            content {
              name  = env.key
              value = env.value
            }
          }

          dynamic "env" {
            for_each = var.secret_env_vars
            content {
              name = env.key
              value_from {
                secret_key_ref {
                  name = env.value.secret_name
                  key  = env.value.key
                }
              }
            }
          }

          readiness_probe {
            http_get {
              path = var.port == 8000 ? "/api/health" : "/actuator/health"
              port = var.port
            }
            initial_delay_seconds = 15
            period_seconds        = 10
          }

          resources {
            requests = { cpu = "100m", memory = "256Mi" }
            limits   = { cpu = "500m", memory = "512Mi" }
          }
        }
      }
    }
  }
}

resource "kubernetes_service" "this" {
  metadata {
    name      = var.name
    namespace = var.namespace
  }
  spec {
    selector = { app = var.name }
    port {
      port        = var.port
      target_port = var.port
      dynamic "node_port" {
        for_each = var.node_port != null ? [var.node_port] : []
        content { }
      }
    }
    type = var.node_port != null ? "NodePort" : "ClusterIP"
  }
}

output "service_name" { value = kubernetes_service.this.metadata[0].name }
output "deployment_name" { value = kubernetes_deployment.this.metadata[0].name }
