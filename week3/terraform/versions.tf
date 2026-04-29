terraform {
  required_version = ">= 1.6.0"

  required_providers {
    kubernetes = {
      source  = "hashicorp/kubernetes"
      version = "~> 2.28"
    }
  }
}

# Uses current kubeconfig context (Minikube / kind / any local cluster)
provider "kubernetes" {
  config_path    = "~/.kube/config"
  config_context = var.kube_context
}
