variable "kube_context" {
  description = "Kubernetes context from ~/.kube/config to use"
  type        = string
  default     = "minikube"
}

variable "bankcore_namespace" {
  description = "Namespace for all BankCore application services"
  type        = string
  default     = "bankcore"
}

variable "monitoring_namespace" {
  description = "Namespace for monitoring stack (Prometheus, Grafana)"
  type        = string
  default     = "bankcore-monitoring"
}

variable "image_registry" {
  description = "Docker Hub username or registry prefix"
  type        = string
  # Replace with your Docker Hub username
  default     = "YOUR_DOCKERHUB_USERNAME"
}

variable "image_tag" {
  description = "Image tag to deploy (set by CI pipeline)"
  type        = string
  default     = "latest"
}

variable "account_replicas" {
  description = "Initial replicas for account-service"
  type        = number
  default     = 2
  validation {
    condition     = var.account_replicas >= 1 && var.account_replicas <= 10
    error_message = "account_replicas must be between 1 and 10"
  }
}

variable "transaction_replicas" {
  description = "Initial replicas for transaction-service"
  type        = number
  default     = 2
}

variable "payment_replicas" {
  description = "Minimum replicas for payment-gateway (HPA will scale up)"
  type        = number
  default     = 2
}

variable "payment_max_replicas" {
  description = "Maximum replicas for payment-gateway HPA"
  type        = number
  default     = 10
}

variable "payment_node_port" {
  description = "NodePort for payment-gateway external access"
  type        = number
  default     = 32080
  validation {
    condition     = var.payment_node_port >= 30000 && var.payment_node_port <= 32767
    error_message = "NodePort must be in the range 30000-32767"
  }
}

variable "jaeger_node_port" {
  description = "NodePort for Jaeger UI"
  type        = number
  default     = 30686
}

variable "db_username" {
  description = "PostgreSQL username for payment-gateway"
  type        = string
  sensitive   = true
  default     = "bankuser"
}

variable "db_password" {
  description = "PostgreSQL password for payment-gateway"
  type        = string
  sensitive   = true
  default     = "bankpass"
}

variable "fraud_amount_limit" {
  description = "Maximum single payment amount before fraud rejection (USD)"
  type        = number
  default     = 10000
}

variable "fraud_rate_limit" {
  description = "Maximum payments per account per 60 seconds before rate limiting"
  type        = number
  default     = 5
}
