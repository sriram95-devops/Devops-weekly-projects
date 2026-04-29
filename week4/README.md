# Week 4 — Containerization: Docker Deep Dive

> **Learning Goal:** By the end of this week you must understand why container images are built in layers,
> what happens when a container runs as root, how to trace a networking failure between containers,
> and how to recover lost database data. You must be able to debug any Docker issue from the error message alone.

---

## Why This Tool Exists — The Real Problem It Solves

### The world before containers:
- "It works on my machine" — developer has Python 3.9, server has Python 3.6 → dependency crashes
- Deploying a new service = 2-day ticket to the infrastructure team to provision a VM
- Two services need different versions of the same library → cannot co-exist on the same server
- Scaling a service = more VMs → each boot takes minutes

### What Docker actually gives you:
- **Portability** — the container image contains the app AND its exact dependencies. It runs identically on your laptop, the CI server, and production.
- **Isolation** — each container has its own filesystem, process space, and network interface. Services cannot accidentally talk to each other unless you explicitly connect them on a network.
- **Speed** — containers start in seconds, not minutes. Scaling = adding more containers.
- **Immutability** — the image is read-only. You never "patch" a running container — you build a new image.

---

## Architecture

```
Browser / curl
    │
    ▼  :80
┌─────────────────────────────────────────────────────┐
│  Nginx (reverse proxy)                               │
│  /api/*  ──► product-api:8000                        │
└───────────────────────┬─────────────────────────────┘
                        │
                        ▼ :8000
              ┌─────────────────────┐
              │  product-api        │
              │  (Python FastAPI)   │
              └──────┬──────┬───────┘
                     │      │
              :5432  │      │  :6379
         ┌───────────┘      └──────────────┐
         ▼                                  ▼
  ┌─────────────┐                  ┌──────────────┐
  │  PostgreSQL │                  │  Redis       │
  │  (products  │                  │  (cache)     │
  │   database) │                  └──────────────┘
  └─────────────┘

Networks:  frontend (nginx ↔ api)
           backend  (api ↔ postgres ↔ redis)
Volumes:   postgres-data, redis-data
```

---

## Project Structure

```
week4/
├── README.md
├── docker-compose.yml         ← full stack (all services)
├── docker-compose.dev.yml     ← dev overrides (hot-reload, no nginx)
├── product-api/
│   ├── Dockerfile             ← multi-stage build
│   ├── .dockerignore
│   ├── requirements.txt
│   └── app/
│       ├── main.py            ← FastAPI app
│       ├── models.py          ← Pydantic models
│       ├── database.py        ← PostgreSQL connection
│       └── cache.py           ← Redis cache helper
└── nginx/
    └── nginx.conf             ← reverse proxy config
```

---

## Step-by-Step Setup

### Prerequisites
```bash
docker --version    # Docker Engine 24+
docker compose version
```

### Step 1 — Build and Start Full Stack
```bash
cd week4
docker compose up --build
```

### Step 2 — Test the API
```bash
curl http://localhost/api/products
curl http://localhost/api/products/1
curl http://localhost/api/health
```

### Step 3 — Inspect the Containers
```bash
docker compose ps
docker compose logs product-api
docker compose exec product-api sh
docker compose exec postgres psql -U demouser -d productdb -c "\dt"
```

### Step 4 — Cleanup
```bash
docker compose down --volumes
docker system prune -f
```

---

## UNDERSTAND BEFORE MOVING ON — Layer Caching Deep Dive

### Why does Dockerfile instruction order matter?
Open `product-api/Dockerfile`. Look at the build stage:
```dockerfile
COPY requirements.txt .
RUN pip install --no-cache-dir --prefix=/install -r requirements.txt
COPY app/ ./app/
```
The `COPY requirements.txt` and `pip install` are before `COPY app/`.

**Why?** Docker caches each layer. If you change a line of Python code in `app/main.py` and rebuild:
- `COPY requirements.txt` → cache HIT (requirements didn't change)
- `RUN pip install` → cache HIT (requirements didn't change) — saves 60 seconds
- `COPY app/` → cache MISS (code changed) — only this layer rebuilds

**Prove it:** Run `docker compose build` twice. Second build should say "CACHED" for pip install.

**Now break the cache order:** Move `COPY app/ ./app/` ABOVE `RUN pip install` and rebuild. Every rebuild now reinstalls all packages even for a 1-line code change.

### Why does multi-stage build matter for image size?
```bash
# See sizes
docker images
```
The builder stage contains gcc, libpq-dev, the full pip cache — hundreds of MB.
The final runtime image contains only what's needed to RUN the app.

```bash
# How much smaller is the final image vs if you used one stage?
# Build a single-stage version and compare:
docker build --target builder -t product-api-builder .
docker images product-api-builder   # note the size
docker images week4-product-api     # compare
```

---

## Debugging Lab — Break It, Then Fix It

### Debug 1 — Container Can't Reach Another Container (Network Isolation)
**Break it:** In `docker-compose.yml`, remove the `backend` network from `product-api`. Leave only `frontend`.

```yaml
product-api:
  networks:
    - frontend    # removed backend
```

Restart: `docker compose up --build`

**What you will see:**
```bash
curl http://localhost/api/products
# {"detail": "Internal Server Error"}

docker compose logs product-api
# sqlalchemy.exc.OperationalError: could not connect to server: Connection refused
# Is the server running on host "postgres" (172.x.x.x) and accepting TCP/IP connections on port 5432?
```

**How to diagnose:**
```bash
# Shell into the product-api container
docker compose exec product-api sh

# Try to reach postgres from inside the container
ping postgres          # should fail: ping: bad address 'postgres'
nc -zv postgres 5432   # Connection refused or Name not found
```

**Fix it:** Restore `backend` to product-api's networks. Only containers on the SAME network can resolve each other by service name.

**What you learned:** Docker network names are DNS — `postgres` resolves to the postgres container's IP ONLY if they share a network. This is why nginx can't reach postgres directly — it's only on `frontend`.

---

### Debug 2 — Volume Data Loss
**Scenario:** Understand the difference between a named volume and a bind mount.

**Step 1** — Start the stack, add data via psql:
```bash
docker compose up -d
docker compose exec postgres psql -U demouser -d productdb \
  -c "INSERT INTO products(name,category,price,stock) VALUES('Test Item','Test',1.0,1);"
```

**Step 2** — Stop containers (keep volumes):
```bash
docker compose down       # does NOT delete volumes
docker compose up -d
docker compose exec postgres psql -U demouser -d productdb -c "SELECT * FROM products;"
# Your "Test Item" is still there — volumes survive container restarts
```

**Step 3** — Now destroy volumes:
```bash
docker compose down --volumes    # --volumes deletes named volumes
docker compose up -d
docker compose exec postgres psql -U demouser -d productdb -c "SELECT * FROM products;"
# Test Item is GONE — volumes were wiped
```

**What you learned:** `docker compose down` ≠ `docker compose down --volumes`. In production, NEVER use `--volumes` unless you want permanent data deletion. This is one of the most common accidental data loss mistakes.

---

### Debug 3 — Running as Root (Security Issue)
**Break it:** In the Dockerfile, comment out `USER appuser`. Rebuild and start.

```bash
docker compose exec product-api sh
whoami    # root
id        # uid=0(root)
```

**Why is this dangerous?**
If your app has a path traversal vulnerability, an attacker who gets inside the container is now root.
As root inside the container they can read ALL files, potentially escape to the host depending on Docker config.

**Prove the protection works:** With `USER appuser` restored:
```bash
docker compose exec product-api sh
whoami    # appuser
# Try to write to a system directory:
touch /etc/hack    # touch: /etc/hack: Permission denied
```

**What you learned:** The principle of least privilege. A container process should only have the permissions it needs. Non-root user is a security baseline, not optional.

---

### Debug 4 — Health Check Failure Cascade
**Break it:** In `product-api/app/main.py`, change the health endpoint to return a 500:
```python
@app.get("/api/health")
def health():
    raise HTTPException(status_code=500, detail="Unhealthy")
```
Rebuild: `docker compose up --build`

**What you will see:**
```bash
docker compose ps
# product-api    ...    unhealthy
# nginx          ...    waiting (depends on product-api: service_healthy)
```

**How to diagnose:**
```bash
# See health check output directly
docker inspect week4-product-api-1 | python -m json.tool | grep -A 20 '"Health"'

# Or simpler
docker compose ps   # shows "(health: unhealthy)"
docker compose logs product-api   # shows 500 error
```

**Fix it:** Restore the health endpoint to return 200. Notice Nginx won't start until product-api is healthy — this is `depends_on: condition: service_healthy` in action.

**What you learned:** `depends_on: condition: service_healthy` is different from `depends_on: condition: service_started`. Started = container process exists. Healthy = container passes its health check. In real systems, use `service_healthy` to prevent routing traffic to a container that hasn't finished initialising.

---

### Debug 5 — The .dockerignore Is Missing
**Break it:** Delete `product-api/.dockerignore`. Create a `.env` file with sensitive data:
```bash
echo "DB_PASS=SuperSecret123" > product-api/.env
```
Rebuild the image.

**Prove the secret is in the image:**
```bash
docker run --rm week4-product-api cat /app/.env
# DB_PASS=SuperSecret123
```

**Fix it:** Restore `.dockerignore` with `.env` in it. Rebuild and try again:
```bash
docker run --rm week4-product-api cat /app/.env
# cat: can't open '/app/.env': No such file or directory
```

**What you learned:** Without `.dockerignore`, `COPY . .` copies EVERYTHING — including `.env` files, test data, local credentials. This is how secrets end up in Docker Hub public images. Always use `.dockerignore`.

---

## Debugging Command Reference Card

```bash
# Container status and health
docker compose ps                          # status + health of all containers
docker compose logs <service>              # stdout of a service
docker compose logs -f <service>           # follow logs in real-time
docker inspect <container>                 # full JSON metadata including health

# Get inside a container (most powerful debug tool)
docker compose exec <service> sh           # shell into running container
docker compose run --rm <service> sh       # start a new container with shell

# Network debugging (from inside the container)
ping <service-name>                        # test DNS resolution
nc -zv <service-name> <port>               # test TCP connectivity
wget -O- http://<service>:<port>/path      # test HTTP from inside

# Image inspection
docker images                              # list images and sizes
docker history <image>                     # show layers and sizes
docker inspect <image>                     # full image metadata

# Build debugging
docker build --no-cache .                  # force full rebuild (skip cache)
docker build --target builder .            # build only up to a specific stage

# Cleanup
docker compose down                        # stop containers (keep volumes)
docker compose down --volumes              # stop + delete volumes (DATA LOSS)
docker system prune -f                     # remove stopped containers, dangling images
docker volume ls                           # list named volumes
docker volume inspect <volume>             # see where volume data lives on host
```

---

## Interview Questions — Answer These Before Calling This Week Complete

**Q1: What is the difference between an image and a container?**
An image is a read-only template — like a class in OOP. A container is a running instance of that image — like an object. Multiple containers can run from the same image simultaneously. Stopping a container does not delete the image.

**Q2: Why does instruction order in a Dockerfile matter for build speed?**
Docker caches each layer. A cache miss on any layer invalidates all subsequent layers. Putting `COPY requirements.txt` and `RUN pip install` before `COPY app/` means code changes only invalidate the final `COPY app/` layer — pip install is still cached. Reversing the order means every code change triggers a full pip install.

**Q3: What does `docker compose down --volumes` do differently from `docker compose down`?**
`down` stops and removes containers and networks but leaves named volumes intact. `--volumes` also deletes named volumes — permanently destroying any data stored in them (database files, etc). In production, `--volumes` should almost never be used unless you intend to wipe the database.

**Q4: A container shows status "unhealthy". How do you investigate?**
```bash
docker inspect <container> | grep -A 20 '"Health"'
# or
docker compose ps   # shows health status
docker compose logs <service>   # shows what the health check is hitting
```
The inspect output shows the last 5 health check results including the output and exit code.

**Q5: What is the danger of running a container as root?**
If an attacker exploits a vulnerability in your app, they're now root inside the container. Root inside a container can read all mounted files, write to shared namespaces, and in some configurations escape to the host. Always use `USER <non-root>` in production images.

**Q6: Two services are on different Docker networks. Can they reach each other by service name?**
No. Docker service-name DNS resolution only works between containers on the SAME network. If `nginx` is only on `frontend` and `postgres` is only on `backend`, nginx cannot resolve `postgres` by name. This is intentional isolation — you explicitly allow communication by putting services on shared networks.

**Q7: What is a multi-stage Docker build and what problem does it solve?**
A multi-stage build uses multiple `FROM` instructions. The first stage (builder) has all build tools (compilers, dev dependencies). The final stage only copies the compiled artifact — not the build tools. This dramatically reduces final image size and attack surface. A Java app might go from 800MB (builder with JDK) to 120MB (runtime with JRE only).

---

## Project Completion Checklist

Do NOT move to Week 5 until you can check every box:

- [ ] I started the full stack and called every API endpoint successfully
- [ ] I ran `docker compose down` and `docker compose down --volumes` and observed the difference
- [ ] I completed all 5 debug exercises
- [ ] I proved that `.dockerignore` prevents secrets from entering the image
- [ ] I can explain cache invalidation and layer order without reading this file
- [ ] I shelled into a running container and tested network connectivity between services
- [ ] I can answer all 7 interview questions above without looking at the answers
- [ ] I know what `docker inspect` shows and when to use it vs `docker logs`

---

## Architecture

```
Browser / curl
    │
    ▼  :80
┌─────────────────────────────────────────────────────┐
│  Nginx (reverse proxy)                               │
│  /api/*  ──► product-api:8000                        │
└───────────────────────┬─────────────────────────────┘
                        │
                        ▼ :8000
              ┌─────────────────────┐
              │  product-api        │
              │  (Python FastAPI)   │
              └──────┬──────┬───────┘
                     │      │
              :5432  │      │  :6379
         ┌───────────┘      └──────────────┐
         ▼                                  ▼
  ┌─────────────┐                  ┌──────────────┐
  │  PostgreSQL │                  │  Redis       │
  │  (products  │                  │  (cache)     │
  │   database) │                  └──────────────┘
  └─────────────┘

Networks:  frontend (nginx ↔ api)
           backend  (api ↔ postgres ↔ redis)
Volumes:   postgres-data, redis-data
```

---

## Project Structure

```
week4/
├── README.md
├── docker-compose.yml         ← full stack (all services)
├── docker-compose.dev.yml     ← dev overrides (hot-reload, no nginx)
├── product-api/
│   ├── Dockerfile             ← multi-stage build
│   ├── .dockerignore
│   ├── requirements.txt
│   └── app/
│       ├── main.py            ← FastAPI app
│       ├── models.py          ← Pydantic models
│       ├── database.py        ← PostgreSQL connection
│       └── cache.py           ← Redis cache helper
└── nginx/
    └── nginx.conf             ← reverse proxy config
```

---

## Step-by-Step Setup

### Prerequisites
```bash
docker --version    # Docker Engine 24+
docker compose version
```

### Step 1 — Build and Start Full Stack
```bash
cd week4
docker compose up --build
```

### Step 2 — Test the API
```bash
# All products
curl http://localhost/api/products

# Single product
curl http://localhost/api/products/1

# Health check
curl http://localhost/api/health

# Cache hit test (second call should be faster)
curl http://localhost/api/products
```

### Step 3 — Inspect the Containers
```bash
# Running containers
docker compose ps

# Container logs
docker compose logs product-api

# Shell into api container
docker compose exec product-api sh

# View PostgreSQL data
docker compose exec postgres psql -U demouser -d productdb -c "\dt"
```

### Step 4 — Dev Mode (hot-reload, no nginx)
```bash
docker compose -f docker-compose.dev.yml up --build
# API direct at http://localhost:8000
# Code changes auto-reload — no rebuild needed
```

### Step 5 — Image Analysis
```bash
# Check image size (multi-stage result)
docker images week4-product-api

# Inspect layers
docker history week4-product-api:latest

# Scan for vulnerabilities
docker scout cves week4-product-api:latest
```

### Step 6 — Tag & Push to Docker Hub
```bash
docker tag week4-product-api:latest YOUR_USERNAME/product-api:1.0.0
docker push YOUR_USERNAME/product-api:1.0.0
```

### Step 7 — Cleanup
```bash
docker compose down --volumes   # stop + remove containers and volumes
docker system prune -f          # clean up dangling images/cache
```

---

## Key Docker Concepts Demonstrated

| Concept | Where |
|---------|-------|
| Multi-stage build | `product-api/Dockerfile` |
| Non-root user | `Dockerfile` — `USER appuser` |
| `.dockerignore` | Excludes `__pycache__`, `.env`, `*.pyc` |
| HEALTHCHECK | Dockerfile + compose healthcheck |
| Named volumes | `postgres-data`, `redis-data` in compose |
| Custom networks | `frontend`, `backend` networks |
| Env var injection | `environment:` and `.env` file |
| Service dependencies | `depends_on:` with condition |
| Dev overrides | `docker-compose.dev.yml` |

---

## Key Concepts Learned
- **Layers are cached** — order instructions from least-to-most-changing for fastest builds
- **Multi-stage = small images** — builder stage has all build tools; runtime stage has only the JRE/runtime
- **Never run as root** — create a dedicated user in the Dockerfile
- **Health checks prevent bad traffic** — compose only routes to healthy containers
- **Volumes survive container restarts** — postgres data is safe even after `docker compose down`
- **Networks = isolation** — nginx can reach api; api can reach db; nginx cannot reach db directly
