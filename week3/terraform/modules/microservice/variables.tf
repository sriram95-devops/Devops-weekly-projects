variable "name" {
  description = "Name of the microservice"
  type        = string
}

variable "namespace" {
  description = "Kubernetes namespace"
  type        = string
}

variable "image" {
  description = "Docker image (name:tag)"
  type        = string
}

variable "replicas" {
  description = "Number of replicas"
  type        = number
  default     = 1
}

variable "container_port" {
  description = "Port the container listens on"
  type        = number
  default     = 8080
}

variable "node_port" {
  description = "NodePort for the Service"
  type        = number
}

variable "env_vars" {
  description = "Environment variables to inject"
  type        = map(string)
  default     = {}
}

variable "depends_on" {
  description = "Explicit dependencies"
  default     = []
}
