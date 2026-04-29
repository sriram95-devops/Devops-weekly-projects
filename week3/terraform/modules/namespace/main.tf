resource "kubernetes_namespace" "this" {
  metadata {
    name   = var.name
    labels = var.labels
  }
}

output "name" {
  value = kubernetes_namespace.this.metadata[0].name
}
