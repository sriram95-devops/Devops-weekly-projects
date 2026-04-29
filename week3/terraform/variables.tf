variable "kube_context" {
  description = "kubectl context to use (run: kubectl config get-contexts)"
  type        = string
  default     = "minikube"
}

variable "app_namespace" {
  description = "Kubernetes namespace for the application"
  type        = string
  default     = "terraform-demo"
}

variable "monitoring_namespace" {
  description = "Kubernetes namespace for monitoring stack"
  type        = string
  default     = "terraform-monitoring"
}

variable "payment_image" {
  description = "Docker image for the payment service"
  type        = string
  default     = "payment-service:latest"
}

variable "payment_replicas" {
  description = "Number of payment-service pod replicas"
  type        = number
  default     = 3
}

variable "payment_node_port" {
  description = "NodePort for the payment service"
  type        = number
  default     = 32080
}

variable "prometheus_node_port" {
  description = "NodePort for Prometheus"
  type        = number
  default     = 32090
}
