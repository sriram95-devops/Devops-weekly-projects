# Demo Project: Spring Boot + Prometheus + Grafana + Jaeger on Kubernetes

## Architecture

```
┌──────────────────────────────────────────────────────────────┐
│                    Kubernetes (namespace: demo)               │
│                                                              │
│  ┌─────────────┐    ┌─────────────┐    ┌──────────────────┐  │
│  │ user-service│───▶│order-service│───▶│inventory-service │  │
│  │  :30080     │    │  :30081     │    │    :30082        │  │
│  └──────┬──────┘    └──────┬──────┘    └────────┬─────────┘  │
│         │                  │                    │             │
│         └──────────────────┴────────────────────┘             │
│                     Traces (OTLP HTTP)                        │
│                            │                                  │
│                     ┌──────▼──────┐                           │
│                     │   Jaeger    │  :30686 (UI)              │
│                     └─────────────┘                           │
│                                                              │
│         Metrics /actuator/prometheus                          │
│         ┌─────────────────────────────┐                       │
│         │         Prometheus          │  :30090 (UI)          │
│         └──────────────┬──────────────┘                       │
│                        │ PromQL queries                       │
│                 ┌──────▼──────┐                               │
│                 │   Grafana   │  :30300 (UI)                  │
│                 └─────────────┘                               │
└──────────────────────────────────────────────────────────────┘
```

## Prerequisites

| Tool | Version | Purpose |
|------|---------|---------|
| Java JDK | 17+ | Build Spring Boot apps |
| Gradle | 8.x | Build tool |
| Docker | 24+ | Build container images |
| kubectl | latest | Deploy to K8s |
| Minikube | latest | Local K8s cluster |

## Quick Start

### Step 1 — Start Minikube

```bat
minikube start --memory=4096 --cpus=4
```

### Step 2 — Build Everything

```bat
build-all.bat
```

This will:
1. Generate Gradle wrappers for all 3 services
2. Build JAR files (`bootJar`)
3. Build Docker images

### Step 3 — Load Images into Minikube

```bat
minikube image load user-service:latest
minikube image load order-service:latest
minikube image load inventory-service:latest
```

### Step 4 — Deploy to Kubernetes

```bat
deploy-all.bat
```

### Step 5 — Get Minikube IP

```bat
minikube ip
```

Use the returned IP in the URLs below.

---

## Access the UIs

| Service | URL | Credentials |
|---------|-----|-------------|
| User Service | `http://<NODE_IP>:30080/api/users` | - |
| Order Service | `http://<NODE_IP>:30081/api/orders` | - |
| Inventory Service | `http://<NODE_IP>:30082/api/inventory` | - |
| **Prometheus** | `http://<NODE_IP>:30090` | - |
| **Grafana** | `http://<NODE_IP>:30300` | admin / admin123 |
| **Jaeger** | `http://<NODE_IP>:30686` | - |

---

## Testing the Observability Stack

### Generate traces (triggers multi-service chain)

```bat
:: User calls order-service which calls inventory-service
curl http://<NODE_IP>:30080/api/users/1/orders
curl http://<NODE_IP>:30081/api/orders/101/detail
```

### Prometheus — Target Health
1. Open `http://<NODE_IP>:30090`
2. Go to **Status → Targets**
3. You will see all 3 services with state **UP**

### Prometheus — Example Queries
```promql
# Request rate per service
rate(http_server_requests_seconds_count[1m])

# P99 latency
histogram_quantile(0.99, rate(http_server_requests_seconds_bucket[1m]))

# JVM heap usage
jvm_memory_used_bytes{area="heap"}
```

### Grafana — View Dashboard
1. Open `http://<NODE_IP>:30300`
2. Login: **admin / admin123**
3. Go to **Dashboards → Demo → Demo Services Dashboard**
4. You will see: request rates, P99 latency, heap memory, threads, error rate, GC pause

### Jaeger — View Traces
1. Open `http://<NODE_IP>:30686`
2. Select **Service: user-service**
3. Click **Find Traces**
4. Click on a trace to see the full span: `user-service → order-service → inventory-service`

---

## Project Structure

```
Weekly_projects/
├── user-service/               # Spring Boot app (port 8080)
│   ├── build.gradle
│   ├── Dockerfile
│   └── src/main/java/com/demo/userservice/
├── order-service/              # Spring Boot app (port 8080)
│   ├── build.gradle
│   ├── Dockerfile
│   └── src/main/java/com/demo/orderservice/
├── inventory-service/          # Spring Boot app (port 8080)
│   ├── build.gradle
│   ├── Dockerfile
│   └── src/main/java/com/demo/inventoryservice/
├── k8s/
│   ├── namespace.yaml
│   ├── apps/                   # App deployments + services
│   ├── prometheus/             # Prometheus config + deployment
│   ├── grafana/                # Grafana datasource + dashboard
│   └── jaeger/                 # Jaeger all-in-one deployment
├── build-all.bat               # Build JARs + Docker images
├── deploy-all.bat              # Apply all K8s manifests
└── teardown.bat                # Delete demo namespace
```

---

## How Observability Works

### Prometheus Metrics
Each Spring Boot app exposes `/actuator/prometheus` via **Micrometer**.  
Prometheus scrapes these endpoints every 15 seconds.  
Key metrics: `http_server_requests_seconds_*`, `jvm_memory_*`, `jvm_threads_*`, `jvm_gc_pause_*`.

### Grafana Visualization
Grafana reads raw metrics from Prometheus via **PromQL**.  
The pre-provisioned dashboard shows HTTP throughput, latency, JVM health, and error rates.

### Jaeger Distributed Tracing
Each app sends **OpenTelemetry traces** via OTLP HTTP to Jaeger (`http://jaeger:4318/v1/traces`).  
Spring Boot auto-instruments all HTTP requests and propagates trace context (`traceparent` header) between services.  
Jaeger displays the full call chain: `user-service → order-service → inventory-service`.
