output "app_namespace" {
  description = "Application namespace"
  value       = module.app_namespace.name
}

output "monitoring_namespace" {
  description = "Monitoring namespace"
  value       = module.monitoring_namespace.name
}

output "payment_service_node_port" {
  description = "NodePort for payment-service — access via http://MINIKUBE_IP:<port>/api/payments"
  value       = var.payment_node_port
}

output "prometheus_node_port" {
  description = "NodePort for Prometheus — access via http://MINIKUBE_IP:<port>"
  value       = var.prometheus_node_port
}

output "payment_replicas" {
  description = "Current replica count for payment-service"
  value       = var.payment_replicas
}
