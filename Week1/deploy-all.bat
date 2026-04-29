@echo off
echo ============================================================
echo  Deploying full stack to Kubernetes (namespace: demo)
echo ============================================================

echo.
echo [1/5] Creating namespace...
kubectl apply -f k8s\namespace.yaml

echo.
echo [2/5] Deploying Jaeger (tracing backend)...
kubectl apply -f k8s\jaeger\deployment.yaml

echo.
echo [3/5] Deploying Prometheus (metrics backend)...
kubectl apply -f k8s\prometheus\configmap.yaml
kubectl apply -f k8s\prometheus\deployment.yaml

echo.
echo [4/5] Deploying Grafana (visualization)...
kubectl apply -f k8s\grafana\datasource-configmap.yaml
kubectl apply -f k8s\grafana\dashboard-configmap.yaml
kubectl apply -f k8s\grafana\deployment.yaml

echo.
echo [5/5] Deploying application services...
kubectl apply -f k8s\apps\user-service.yaml
kubectl apply -f k8s\apps\order-service.yaml
kubectl apply -f k8s\apps\inventory-service.yaml

echo.
echo ============================================================
echo  Waiting for pods to be ready...
echo ============================================================
kubectl wait --for=condition=ready pod -l app=jaeger      -n demo --timeout=120s
kubectl wait --for=condition=ready pod -l app=prometheus  -n demo --timeout=120s
kubectl wait --for=condition=ready pod -l app=grafana     -n demo --timeout=120s
kubectl wait --for=condition=ready pod -l app=user-service      -n demo --timeout=120s
kubectl wait --for=condition=ready pod -l app=order-service     -n demo --timeout=120s
kubectl wait --for=condition=ready pod -l app=inventory-service -n demo --timeout=120s

echo.
echo ============================================================
echo  All services deployed!
echo.
echo  Access URLs (Minikube - run: minikube ip to get NODE_IP):
echo.
echo    User Service     : http://NODE_IP:30080/api/users
echo    Order Service    : http://NODE_IP:30081/api/orders
echo    Inventory Service: http://NODE_IP:30082/api/inventory
echo.
echo    Prometheus UI    : http://NODE_IP:30090
echo    Grafana UI       : http://NODE_IP:30300  (admin / admin123)
echo    Jaeger UI        : http://NODE_IP:30686
echo.
echo  To get NODE_IP run:  minikube ip
echo ============================================================
