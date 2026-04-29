# Week 2 — CI/CD: GitHub Actions + ArgoCD

> **Learning Goal:** By the end of this week you must be able to explain every line of the pipeline,
> break it deliberately, diagnose why it broke, and fix it — without looking at this guide.
> That is the real definition of "done".

---

## Why This Tool Exists — The Real Problem It Solves

### The world before CI/CD:
- Developer finishes code → manually builds JAR on laptop → manually SSHs to server → manually copies JAR → restarts service
- Different developers build on different machines → "works on my machine" bugs
- No one knows what version is running in production
- Rollback = phone call to someone who remembers the old steps

### What CI/CD actually gives you:
- **Repeatability** — every build runs the same way, on the same clean machine (GitHub runner)
- **Immutable image tags** — `abc1d2e3` (short SHA) tags mean you always know *exactly* what is deployed
- **Audit trail** — every deployment is a git commit; you can see who changed what and when
- **Automatic drift correction** — ArgoCD notices if someone does `kubectl apply` manually and reverts it

---

---

## Architecture

```
Developer
    │  git push
    ▼
GitHub Repo (app + k8s manifests)
    │
    ├─── GitHub Actions CI ──────────────────────────────────┐
    │    1. Build JAR (Gradle)                                │
    │    2. Build & push Docker image to Docker Hub           │
    │    3. Patch image tag in k8s/dev|test|stage/deployment  │
    │    4. git commit + push updated manifests               │
    │                                                         ▼
    └─── ArgoCD (running in K8s) ◄── polls every 3 min ──────┘
              │
              ├── App: catalog-dev   → namespace: dev
              ├── App: catalog-test  → namespace: test
              └── App: catalog-stage → namespace: stage
```

---

## Project Structure

```
week2/
├── app/                          ← Spring Boot catalog-service (Gradle)
│   ├── build.gradle
│   ├── settings.gradle
│   ├── Dockerfile
│   └── src/main/...
├── .github/
│   └── workflows/
│       └── ci.yml                ← GitHub Actions pipeline
├── k8s/
│   ├── dev/
│   │   ├── namespace.yaml
│   │   ├── deployment.yaml
│   │   └── service.yaml
│   ├── test/
│   │   ├── namespace.yaml
│   │   ├── deployment.yaml
│   │   └── service.yaml
│   └── stage/
│       ├── namespace.yaml
│       ├── deployment.yaml
│       └── service.yaml
└── argocd/
    ├── install-argocd.sh         ← Install ArgoCD to cluster
    ├── catalog-dev.yaml          ← ArgoCD Application (dev)
    ├── catalog-test.yaml         ← ArgoCD Application (test)
    └── catalog-stage.yaml        ← ArgoCD Application (stage)
```

---

## Step-by-Step Setup

### Prerequisites
- Minikube or K8s cluster running
- Docker Desktop installed
- GitHub account + Docker Hub account

### Step 1 — Add GitHub Secrets
In your repo → Settings → Secrets → Actions, add:

| Secret Name          | Value                          |
|----------------------|-------------------------------|
| `DOCKERHUB_USERNAME` | Your Docker Hub username       |
| `DOCKERHUB_TOKEN`    | Docker Hub Access Token        |
| `GH_PAT`             | GitHub Personal Access Token   |

### Step 2 — Install ArgoCD
```bash
argocd/install-argocd.sh
```

### Step 3 — Get ArgoCD Admin Password
```bash
kubectl -n argocd get secret argocd-initial-admin-secret \
  -o jsonpath="{.data.password}" | base64 --decode
```

### Step 4 — Apply ArgoCD Applications
```bash
kubectl apply -f argocd/catalog-dev.yaml
kubectl apply -f argocd/catalog-test.yaml
kubectl apply -f argocd/catalog-stage.yaml
```

### Step 5 — Trigger the Pipeline
```bash
# Make any code change, then:
git add . && git commit -m "feat: trigger CI" && git push
```

### Step 6 — Access ArgoCD UI
```bash
kubectl port-forward svc/argocd-server -n argocd 8080:443
# Open: https://localhost:8080  (admin / <password from Step 3>)
```

---

## UNDERSTAND BEFORE MOVING ON — Line-by-Line Study

### Why does ci.yml use `token: ${{ secrets.GH_PAT }}` in the checkout step?
The default `GITHUB_TOKEN` only has read access to the repo during a workflow run.
Step 8 pushes updated manifests back to the repo — that requires write access.
The PAT grants that write access. Without it, `git push` fails with a 403 error.

### Why is the image tag `${GITHUB_SHA::8}` (short SHA) instead of `latest`?
Using `latest` means you can never tell what exact code is running in production.
If you deploy `abc12345` to dev and `def67890` to stage, you can see at a glance they are different builds.
With `latest` both look identical — you cannot roll back to a specific version safely.

### Why does ArgoCD use `selfHeal: true`?
Someone might manually run `kubectl edit deployment catalog-service -n dev` and change something.
Without `selfHeal`, ArgoCD does nothing — the cluster drifts from Git.
With `selfHeal`, ArgoCD detects the drift within 3 minutes and restores the Git-defined state.
This enforces Git as the ONLY way to change production.

### Why three separate namespaces (dev / test / stage) instead of one?
Resource isolation: a crash loop in dev pods cannot consume all CPU and starve stage pods.
RBAC isolation: junior developers can have full access to `dev` but only read access to `stage`.
Config isolation: each namespace gets its own ConfigMaps/Secrets with environment-specific values.

---

## Debugging Lab — Break It, Then Fix It

These are MANDATORY exercises. Work through each one. The goal is to understand what each error message means and where to look.

### Debug 1 — Wrong Secret Name
**Break it:** In `.github/workflows/ci.yml` change `${{ secrets.DOCKERHUB_TOKEN }}` to `${{ secrets.DOCKERHUB_TOKENN }}` (extra N). Push a commit.

**What you will see:** GitHub Actions step "Log in to Docker Hub" shows:
```
Error: Username and password required
```

**How to diagnose:**
1. Go to GitHub → Actions → the failed run → click "Log in to Docker Hub"
2. The error is `Username and password required` — Docker Hub received an empty password
3. Go to Settings → Secrets → confirm the secret name is `DOCKERHUB_TOKEN` not `DOCKERHUB_TOKENN`

**Fix it:** Correct the secret name, push again.

**What you learned:** GitHub Actions silently uses an empty string for undefined secrets — it does NOT error on the variable reference itself.

---

### Debug 2 — ArgoCD Cannot Reach the Repo
**Break it:** In `argocd/catalog-dev.yaml` change the `repoURL` to a non-existent repo like `https://github.com/nobody/no-such-repo.git`. Apply it.
```bash
kubectl apply -f argocd/catalog-dev.yaml
```

**What you will see in ArgoCD UI:** App status shows "Unknown" with error badge.

**How to diagnose:**
```bash
# Check ArgoCD application conditions
kubectl describe application catalog-dev -n argocd

# Look at the argocd-application-controller logs
kubectl logs -n argocd -l app.kubernetes.io/name=argocd-application-controller --tail=50
```
You will see: `rpc error: code = Unknown desc = repository not found`

**Fix it:** Restore the correct repoURL, re-apply.

**What you learned:** ArgoCD app status "Unknown" almost always means it cannot read from Git. Check repo URL, credentials, network.

---

### Debug 3 — Image Pull Fails in the Pod
**Break it:** In `k8s/dev/deployment.yaml` change the image to `YOUR_DOCKERHUB_USERNAME/catalog-service:nonexistent-tag`. Apply directly:
```bash
kubectl apply -f k8s/dev/deployment.yaml
```

**What you will see:**
```bash
kubectl get pods -n dev
# STATUS: ImagePullBackOff
```

**How to diagnose:**
```bash
# Step 1 — Get the exact pod name
kubectl get pods -n dev

# Step 2 — Describe the pod (most useful command for pull errors)
kubectl describe pod <POD_NAME> -n dev

# In the Events section at the bottom you will see:
# Failed to pull image "...catalog-service:nonexistent-tag": 
#   rpc error: ... manifest unknown: manifest unknown
```

**Fix it:** Restore the correct tag, re-apply. Understand: `ImagePullBackOff` = K8s is retrying with exponential backoff. `ErrImagePull` = the actual failure.

**What you learned:** Always `kubectl describe pod` first for container startup issues. The Events section tells you everything.

---

### Debug 4 — Pod Starts But App Crashes (CrashLoopBackOff)
**Break it:** In `CatalogController.java` add a deliberate crash at startup:
```java
@PostConstruct
public void crash() {
    throw new RuntimeException("Deliberate crash for debug practice");
}
```
Build and push the image, let ArgoCD deploy it.

**What you will see:**
```bash
kubectl get pods -n dev
# STATUS: CrashLoopBackOff
```

**How to diagnose:**
```bash
# Step 1 — Logs of the crashed container
kubectl logs <POD_NAME> -n dev

# Step 2 — Logs of the PREVIOUS (crashed) container instance
kubectl logs <POD_NAME> -n dev --previous

# You will see the Java stack trace with "Deliberate crash for debug practice"
```

**Fix it:** Remove the `@PostConstruct` crash, rebuild, redeploy.

**What you learned:** `CrashLoopBackOff` means the app is starting then dying. The pod restarts repeatedly with exponential backoff (10s, 20s, 40s...). `--previous` flag is critical — logs of the current container are empty if it crashed immediately.

---

### Debug 5 — ArgoCD App is OutOfSync After Manual Change
**Break it:**
```bash
kubectl scale deployment catalog-service --replicas=5 -n dev
```

**What you will see in ArgoCD UI:** App turns yellow/orange with status "OutOfSync".

**How to diagnose:**
```bash
# ArgoCD CLI — see exactly what drifted
argocd app diff catalog-dev

# Output shows:
# -  replicas: 1   (what Git says)
# +  replicas: 5   (what cluster has)
```

**Fix it — Option A (accept Git wins):** Click "Sync" in ArgoCD UI — it reverts to 1 replica.
**Fix it — Option B (accept manual change and update Git):** Update `deployment.yaml` to `replicas: 5`, commit and push.

**What you learned:** `argocd app diff` is the most important debugging command for GitOps. It shows the exact diff between Git state and cluster state — like `git diff` but for Kubernetes.

---

## Debugging Command Reference Card

```bash
# GitHub Actions — no CLI needed, use the UI
# → Go to: repo → Actions → click failed run → click failed step

# ArgoCD — all debugging starts here
argocd app list                            # see all apps and their sync status
argocd app get catalog-dev                 # full details of one app
argocd app diff catalog-dev                # Git state vs cluster state
argocd app history catalog-dev             # deployment history
argocd app rollback catalog-dev <ID>       # rollback to a previous version
kubectl describe application catalog-dev -n argocd   # raw K8s events

# Pod debugging
kubectl get pods -n dev                    # see pod status
kubectl describe pod <NAME> -n dev         # events + container state (FIRST tool to use)
kubectl logs <NAME> -n dev                 # stdout of running container
kubectl logs <NAME> -n dev --previous      # stdout of last crashed container
kubectl exec -it <NAME> -n dev -- sh       # shell into the container

# Image debugging
docker pull YOUR_USERNAME/catalog-service:abc12345  # test if image exists
```

---

## Interview Questions — Answer These Before Calling This Week Complete

**Q1: What is the difference between CI and CD?**
CI (Continuous Integration): automated build + test every time code is pushed to Git.
CD (Continuous Delivery/Deployment): automated deployment of the built artifact to an environment.
In this project: GitHub Actions = CI. ArgoCD = CD.

**Q2: Why use a short SHA as the image tag instead of `v1.0`, `v1.1` etc?**
Manual version numbers require a human decision every commit and are easy to forget.
Short SHAs are automatic, unique, and directly link a running pod to an exact git commit.
You can run `git show abc12345` and see exactly what code is in production.

**Q3: What is the push vs pull model in CI/CD? Why does pull matter?**
Push model: CI pipeline calls `kubectl apply` — the pipeline has cluster credentials.
Pull model (ArgoCD): the agent running *inside* the cluster pulls from Git and applies changes.
Pull is safer because cluster credentials never leave the cluster — a compromised CI server cannot access production directly.

**Q4: ArgoCD shows status "Degraded". What does that mean and where do you look?**
Degraded means ArgoCD successfully deployed the manifests but the Kubernetes workload is not healthy — e.g., pods are in CrashLoopBackOff or ImagePullBackOff.
Look at: `kubectl get pods -n <namespace>` → find the bad pod → `kubectl describe pod` → check Events section.

**Q5: How do you roll back a bad deployment with ArgoCD?**
```bash
argocd app history catalog-dev          # find the good deployment ID
argocd app rollback catalog-dev <ID>    # rollback to it
```
This sets the cluster back to the image tag and config from that git commit.

**Q6: Why do we commit the updated manifest back to Git after building the image?**
ArgoCD watches Git — not Docker Hub. If you push a new image but don't update the manifest, ArgoCD sees no change in Git and deploys nothing. The manifest update is what triggers the deployment.

**Q7: What happens if two developers push at exactly the same time?**
Two GitHub Actions runs start simultaneously. Both try to update the image tag in the manifest and push.
The second push will fail with "non-fast-forward" error. The pipeline needs a `git pull --rebase` before the push step to handle this. This is a known real-world CI/CD problem.

---

## Project Completion Checklist

Do NOT move to Week 3 until you can check every box:

- [ ] I ran the full pipeline end-to-end at least once successfully
- [ ] I completed all 5 debug exercises and wrote down what I learned
- [ ] I can explain what `selfHeal: true` does WITHOUT reading this file
- [ ] I can explain why `latest` tag is dangerous WITHOUT reading this file
- [ ] I broke something deliberately, used `kubectl describe` and `kubectl logs` to find it, and fixed it
- [ ] I can answer all 7 interview questions above without looking at the answers
- [ ] I know what `argocd app diff` shows and when to use it
