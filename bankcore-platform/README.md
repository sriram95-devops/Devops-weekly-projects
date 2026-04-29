# BankCore Platform — Real Banking Application

> A production-grade banking system built progressively across 5 DevOps weeks.
> Every tool you learned has a concrete banking use-case, a real failure mode, and a measurable consequence.

---

## The Business Context

**BankCore** is a digital banking platform with three core capabilities:

| Capability | Service | Tech |
|---|---|---|
| Account management (open, deposit, withdraw) | `account-service` | Spring Boot |
| Transaction recording and history | `transaction-service` | Spring Boot |
| Payment processing with fraud detection | `payment-gateway` | Python FastAPI |
| Real-time transaction alerts | `notification-service` | Spring Boot |

**Why these are realistic problems:**
- A bank cannot afford downtime → observability (Week 1) is not optional
- Every production deployment must be reviewed → CI/CD + GitOps (Weeks 2, 5) are mandatory
- Infra cannot be provisioned manually → Terraform (Week 3) prevents "snowflake servers"
- Container security is compliance-critical → non-root Docker (Week 4) is a PCI-DSS requirement
- Fraud costs real money → Redis rate limiting in payment-gateway catches duplicate submissions

---

## Full System Architecture

```
                            ┌─────────────────────────────────────────────┐
                            │          BankCore Platform                   │
                            │                                             │
  Customer / Mobile App     │  ┌──────────────────────────────────────┐   │
        │                   │  │  Nginx API Gateway (:80)             │   │
        │ HTTPS             │  │  /api/accounts  → account-service    │   │
        └──────────────────►│  │  /api/transactions → txn-service     │   │
                            │  │  /api/payments  → payment-gateway    │   │
                            │  └───┬────────┬──────────┬─────────────┘   │
                            │      │        │          │                  │
                            │      ▼        ▼          ▼                  │
                            │  ┌────────┐ ┌────────┐ ┌──────────────┐   │
                            │  │account │ │txn     │ │payment-      │   │
                            │  │service │ │service │ │gateway       │   │
                            │  │:8080   │ │:8081   │ │(FastAPI):8082│   │
                            │  └────┬───┘ └───┬────┘ └──┬─────┬─────┘   │
                            │       │         │          │     │          │
                            │       │  calls  │ calls    │     │          │
                            │       └────◄────┘◄─────────┘     │          │
                            │                              ┌────▼───┐     │
                            │                              │PostgreS│     │
                            │                              │QL: txns│     │
                            │                              └────────┘     │
                            │                              ┌────────┐     │
                            │                              │ Redis  │     │
                            │                              │(fraud/ │     │
                            │                              │ rate)  │     │
                            │                              └────────┘     │
                            └─────────────────────────────────────────────┘

Observability Stack (Week 1):
  Prometheus  → scrapes /actuator/prometheus from all Java services
  Grafana     → dashboards: transaction rate, error rate, P99 latency, fraud rejections
  Jaeger      → distributed traces: payment → transaction → account (3-hop)

Payment Flow Trace:
  POST /api/payments
    └── payment-gateway  ──► fraud check (Redis)
          └── transaction-service  ──► validate + record transaction
                └── account-service  ──► check balance, debit account
```

---

## How Each Week Builds This Platform

| Week | Tool | What It Does for BankCore |
|---|---|---|
| **Week 1** | Spring Boot + K8s + Prometheus + Jaeger | Core services deployed; every transaction traced end-to-end |
| **Week 2** | GitHub Actions + ArgoCD | Push a commit → pipeline builds image → auto-deploys to dev; no manual `kubectl apply` |
| **Week 3** | Terraform | All K8s namespaces, services, HPA provisioned from code; drift detected automatically |
| **Week 4** | Docker multi-stage + Compose | payment-gateway container is non-root, minimal, with fraud detection built in |
| **Week 5** | ArgoCD + Kustomize | Dev runs 1 replica; prod runs 5; GitOps rollback on bad payment-gateway release |

---

## Project Structure

```
bankcore-platform/
├── README.md
│
├── services/
│   ├── account-service/          ← Spring Boot: account CRUD + balance management
│   ├── transaction-service/      ← Spring Boot: transaction recording, calls account-service
│   └── payment-gateway/          ← Python FastAPI: payment processing + fraud detection
│
├── infrastructure/
│   ├── k8s/                      ← Kubernetes manifests (Week 1)
│   │   ├── namespace.yaml
│   │   ├── account-service/
│   │   ├── transaction-service/
│   │   ├── payment-gateway/
│   │   ├── prometheus/
│   │   ├── grafana/
│   │   └── jaeger/
│   ├── docker/                   ← Docker Compose for local dev (Week 4)
│   │   ├── docker-compose.yml
│   │   └── nginx/nginx.conf
│   └── terraform/                ← IaC for K8s resources (Week 3)
│       ├── main.tf
│       ├── variables.tf
│       └── modules/
│
├── .github/
│   └── workflows/
│       └── ci.yml                ← GitHub Actions CI/CD (Week 2)
│
└── gitops/                       ← ArgoCD + Kustomize (Week 5)
    ├── base/
    ├── environments/
    │   ├── dev/
    │   ├── test/
    │   └── prod/
    └── argocd/
        ├── app-of-apps.yaml
        └── applications/
```

---

## Quick Start (Local Docker Compose)

```bash
cd bankcore-platform/infrastructure/docker
docker compose up --build

# Test account creation
curl -X POST http://localhost/api/accounts \
  -H "Content-Type: application/json" \
  -d '{"customerName":"Alice Johnson","email":"alice@bank.com","accountType":"SAVINGS","initialDeposit":1000.00}'

# Get balance
curl http://localhost/api/accounts/BK-00000001/balance

# Process a payment (will be fraud-checked)
curl -X POST http://localhost/api/payments \
  -H "Content-Type: application/json" \
  -d '{"fromAccount":"BK-00000001","toAccount":"BK-00000002","amount":250.00,"reference":"PAY-REF-001","description":"Rent payment"}'

# Check transaction history
curl http://localhost/api/transactions/account/BK-00000001
```

---

## Real-World Failure Scenarios You Will Encounter

### 1. Account balance race condition
Two payment requests hit simultaneously for the same account.
Both check balance (sufficient), both debit — account goes negative.
**Fix:** transaction-service uses optimistic locking + 409 Conflict on duplicate reference.

### 2. Fraud rejection cascade
A payment is rejected by the fraud check. But the transaction was already recorded as PENDING.
**Fix:** payment-gateway rejects BEFORE calling transaction-service. Validation → Fraud check → Record → Debit.

### 3. Jaeger shows a broken trace
payment-gateway is Python (FastAPI), account/transaction services are Java.
Trace context must propagate via W3C `traceparent` HTTP header across language boundaries.
**Fix:** `opentelemetry-instrumentation-fastapi` auto-propagates the header.

### 4. Grafana shows a spike in `payment_fraud_rejections_total`
A script is hammering the payments endpoint with the same reference.
Redis catches it as duplicate within 60 seconds.
**Action:** Alert fires → check ArgoCD if this is a known deployment → check logs for source IP.

### 5. ArgoCD shows payment-gateway "Degraded" after deploy
New image tag pushed but health check fails.
PostgreSQL migration hasn't run → app starts, tries to query non-existent table → 500.
**Fix:** Add an init-container that runs DB migrations before the app starts.

---

## Monitoring Dashboards

After deploying (Week 1 path), access:

| Tool | URL | What to look at |
|---|---|---|
| Grafana | http://localhost:30300 | BankCore dashboard: transaction rate, fraud rejection rate, P99 latency |
| Prometheus | http://localhost:30090 | Raw metrics: `bankcore_payment_total`, `bankcore_fraud_rejections_total` |
| Jaeger | http://localhost:30686 | Search service: `payment-gateway` → see 3-hop traces |

---

## Key Metrics to Watch in Production

```
# Transaction throughput
rate(bankcore_transaction_total[5m])

# Payment fraud rejection rate (alert if > 5%)
rate(bankcore_fraud_rejections_total[5m]) / rate(bankcore_payment_total[5m])

# Account service P99 latency
histogram_quantile(0.99, rate(http_server_requests_seconds_bucket{application="account-service"}[5m]))

# Failed payments (alert if > 1%)
rate(bankcore_payment_total{status="FAILED"}[5m]) / rate(bankcore_payment_total[5m])
```
