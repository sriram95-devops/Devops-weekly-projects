#!/usr/bin/env bash
# Install ArgoCD into the cluster

echo "Creating argocd namespace..."
kubectl create namespace argocd

echo "Installing ArgoCD..."
kubectl apply -n argocd \
  -f https://raw.githubusercontent.com/argoproj/argo-cd/stable/manifests/install.yaml

echo "Waiting for ArgoCD pods to be ready..."
kubectl wait --for=condition=ready pod -l app.kubernetes.io/name=argocd-server \
  -n argocd --timeout=180s

echo ""
echo "=========================================================="
echo " ArgoCD installed!"
echo ""
echo " Get admin password:"
echo "   kubectl -n argocd get secret argocd-initial-admin-secret \\"
echo "     -o jsonpath='{.data.password}' | base64 --decode"
echo ""
echo " Port-forward UI:"
echo "   kubectl port-forward svc/argocd-server -n argocd 8080:443"
echo ""
echo " Open: https://localhost:8080  (user: admin)"
echo "=========================================================="
