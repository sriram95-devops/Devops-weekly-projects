# Week 5 — GitOps: ArgoCD + Kustomize Multi-Environment

> **Learning Goal:** By the end of this week you must be able to explain what GitOps is and
> what it is NOT, diagnose every ArgoCD sync failure, explain the App-of-Apps pattern,
> and recover from any broken environment without touching `kubectl apply` manually.

---

## Why This Tool Exists — The Real Problem It Solves

### The world before GitOps:
- CI pipeline has `kubectl apply` at the end → pipeline must hold cluster credentials → security risk
- Someone applies a hotfix directly with `kubectl` at 2am → it works → nobody updates Git → the next deploy reverts the hotfix → production breaks again
- "What is actually deployed in prod right now?" → nobody knows for certain
- Rolling back = finding an old pipeline run and replaying it → slow, error-prone

### What GitOps (ArgoCD) actually gives you:
- **Git = truth** — the cluster state is always derived from Git. If it's not in Git, it won't exist in the cluster.
- **No pipeline credentials** — ArgoCD runs INSIDE the cluster and pulls from Git. Your CI pipeline never touches `kubectl`.
- **Drift detection** — ArgoCD continuously compares Git state to cluster state. Any manual change triggers an alert (and auto-correction with `selfHeal`).
- **Audit trail** — every change to production has a Git commit, an author, a timestamp, and a PR review. You get this for free.
- **Instant rollback** — revert the Git commit → ArgoCD auto-deploys the previous version.

---

## Architecture — Two-Repo GitOps Pattern

```
┌─────────────────────────────────────┐
│  app-repo/  (source code)           │
│  ├── Dockerfile                     │
│  ├── build.gradle                   │
│  └── src/...                        │
│                                     │
│  CI Pipeline (GitHub Actions):      │
│  1. Build & push image to DockerHub │
│  2. Update image tag in gitops-repo │
└──────────────────────┬──────────────┘
                       │ git push image tag
                       ▼
┌─────────────────────────────────────┐
│  gitops-repo/  (K8s manifests)      │   ◄── ArgoCD watches this repo
│  ├── base/                          │
│  │   ├── deployment.yaml            │
│  │   ├── service.yaml               │
│  │   └── kustomization.yaml         │
│  ├── environments/                  │
│  │   ├── dev/     (1 replica)       │
│  │   ├── test/    (2 replicas)      │
│  │   └── stage/   (3 replicas)      │
│  └── argocd/                        │
│      ├── app-of-apps.yaml           │
│      └── applications/              │
│          ├── notify-dev.yaml        │
│          ├── notify-test.yaml       │
│          └── notify-stage.yaml      │
└──────────────────────┬──────────────┘
                       │ pull & apply
                       ▼
        ┌──────────────────────────────┐
        │  Kubernetes Cluster          │
        │  ├── ns: dev   (1 replica)   │
        │  ├── ns: test  (2 replicas)  │
        │  └── ns: stage (3 replicas)  │
        └──────────────────────────────┘
```

---

## Project Structure

```
week5/
├── README.md
├── app-repo/
│   ├── Dockerfile
│   ├── settings.gradle
│   ├── build.gradle
│   └── src/main/java/com/demo/notify/
└── gitops-repo/
    ├── base/
    │   ├── kustomization.yaml
    │   ├── deployment.yaml
    │   └── service.yaml
    ├── environments/
    │   ├── dev/    kustomization.yaml + patch-replicas.yaml
    │   ├── test/   kustomization.yaml + patch-replicas.yaml
    │   └── stage/  kustomization.yaml + patch-replicas.yaml
    └── argocd/
        ├── app-of-apps.yaml
        └── applications/
            ├── notify-dev.yaml
            ├── notify-test.yaml
            └── notify-stage.yaml
```

---

## Step-by-Step Setup

### Step 1 — Install ArgoCD
```bash
kubectl create namespace argocd
kubectl apply -n argocd -f https://raw.githubusercontent.com/argoproj/argo-cd/stable/manifests/install.yaml
kubectl wait --for=condition=ready pod -l app.kubernetes.io/name=argocd-server -n argocd --timeout=180s
```

### Step 2 — Register the GitOps Repo with ArgoCD
```bash
argocd login localhost:8080 --username admin --password <PASSWORD> --insecure
argocd repo add https://github.com/YOUR_USERNAME/YOUR_GITOPS_REPO.git \
  --username YOUR_GITHUB_USERNAME \
  --password YOUR_GITHUB_PAT
```

### Step 3 — Deploy App-of-Apps
```bash
kubectl apply -f gitops-repo/argocd/app-of-apps.yaml
```

### Step 4 — Access ArgoCD UI
```bash
kubectl port-forward svc/argocd-server -n argocd 8080:443
# Open: https://localhost:8080
```

---

## UNDERSTAND BEFORE MOVING ON — Kustomize Base + Overlay Deep Dive

### Why not just have three separate copies of deployment.yaml?
If you have `k8s/dev/deployment.yaml`, `k8s/test/deployment.yaml`, `k8s/stage/deployment.yaml` as full copies:
- You change the liveness probe path → you must update 3 files → easy to miss one → inconsistency
- A forgotten copy = production runs with different config than dev → bugs only in prod

Kustomize solves this with **base + overlays**:
- `base/deployment.yaml` = the shared, common definition
- `environments/dev/kustomization.yaml` = ONLY what's different for dev (replica count, image tag, namespace)
- `environments/stage/kustomization.yaml` = ONLY what's different for stage

**Prove it works:**
```bash
# Preview what ArgoCD will actually apply to dev (requires kustomize CLI)
kubectl kustomize gitops-repo/environments/dev

# Preview for stage
kubectl kustomize gitops-repo/environments/stage

# Compare the outputs — only replicas and namespace differ
```

### Why does the App-of-Apps pattern exist?
Without it, you'd manually run `kubectl apply -f notify-dev.yaml`, `kubectl apply -f notify-test.yaml`, `kubectl apply -f notify-stage.yaml` every time you add a new application. With 50 services across 3 environments = 150 manual applies.

App-of-Apps: one `app-of-apps.yaml` points ArgoCD to the `argocd/applications/` folder. ArgoCD auto-discovers and manages all child apps in that folder. Add a new app = create one YAML file and push to Git.

---

## Debugging Lab — Break It, Then Fix It

### Debug 1 — App Status "Unknown" (Cannot Reach Git)
**Break it:** In `notify-dev.yaml`, change `repoURL` to `https://github.com/nobody/fake-repo.git`. Apply it.

**What you will see in ArgoCD UI:** Status = "Unknown" with a red error icon.

**How to diagnose:**
```bash
# Most useful command first
kubectl describe application notify-dev -n argocd
# Look at: Conditions section — "ComparisonError"

# OR ArgoCD CLI
argocd app get notify-dev
# Look for: Message: ... rpc error ... repository not found

# Check ArgoCD can reach the repo
argocd repo list
# Look for: STATUS column — should be "Successful", not "Failed"
```

**Fix it:** Restore the correct `repoURL`. Understand: "Unknown" = ArgoCD cannot read Git. "Degraded" = Git read ok, but K8s resources unhealthy.

**What you learned:** "Unknown" and "Degraded" are two completely different problems. "Unknown" → look at repo connection. "Degraded" → look at pod status.

---

### Debug 2 — Kustomize Fails to Render (YAML Error in Overlay)
**Break it:** In `gitops-repo/environments/dev/patch-replicas.yaml`, introduce an indentation error:
```yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: notify-service
spec:
replicas: 1    # WRONG: replicas is not indented under spec
```

Push to Git.

**What you will see:** ArgoCD UI shows "OutOfSync" then attempts to sync → error badge.

**How to diagnose:**
```bash
argocd app sync notify-dev   # force a sync and see the error

# Output:
# FATA[0001] rpc error: code = Unknown desc = 
#   error building the kubernetes objects from the repository:
#   error running Kustomize: ... mapping values are not allowed here
```

**Fix it locally first before pushing:**
```bash
kubectl kustomize gitops-repo/environments/dev
# This runs Kustomize locally and shows you the error immediately
# Always run this before pushing a Kustomize change
```

**What you learned:** `kubectl kustomize <path>` is your local validation tool — it renders the final YAML without applying it. Use this to catch YAML errors before they reach ArgoCD.

---

### Debug 3 — Self-Heal Demonstration (Manual Drift)
**Step 1:** Verify your app is Synced:
```bash
argocd app get notify-dev   # Status: Synced
kubectl get deployment notify-service -n dev
# DESIRED: 1
```

**Step 2:** Manually scale the deployment:
```bash
kubectl scale deployment notify-service --replicas=10 -n dev
kubectl get deployment notify-service -n dev
# DESIRED: 10  ← drift from Git
```

**Step 3:** Watch ArgoCD detect and fix it:
```bash
# Watch in real-time (ArgoCD polls every 3 minutes by default)
kubectl get deployment notify-service -n dev -w

# OR force immediate sync via UI or CLI
argocd app sync notify-dev
# After sync: DESIRED is back to 1
```

**Step 4:** Check what ArgoCD saw as the diff BEFORE it healed:
```bash
argocd app diff notify-dev
# Shows:
# spec:
# -  replicas: 1   (Git state)
# +  replicas: 10  (cluster state)
```

**What you learned:** This is the core value of GitOps. Someone's 2am hotfix (`kubectl scale`) is automatically reverted to what Git says. The incident is visible in Git history. Nobody can sneak changes into production.

---

### Debug 4 — prune: true Deletes a Service
**Understand before you run this:** `prune: true` means "if a resource exists in the cluster but NOT in Git, ArgoCD will DELETE it". This is powerful but dangerous.

**Step 1:** Delete `service.yaml` from `gitops-repo/base/`. Push to Git.

**Step 2:** Watch ArgoCD:
```bash
argocd app sync notify-dev
kubectl get svc -n dev
# notify-service service is GONE — ArgoCD deleted it because it's not in Git anymore
```

**Step 3:** Restore `service.yaml` to `gitops-repo/base/`. Push. ArgoCD recreates the service.

**What you learned:** `prune: true` is the feature that makes "remove a resource = delete the file from Git" work. Without it, old resources accumulate in the cluster forever. But with it, an accidental file deletion = real deletion in production. Always use Git PRs with reviews for GitOps config changes.

---

### Debug 5 — Rollback via Git Revert
**Scenario:** A bad image tag was deployed. The pods are in `CrashLoopBackOff`.

**Simulate it:**
- In `gitops-repo/environments/dev/kustomization.yaml`, change `newTag` to `broken-tag`
- Push to Git
- ArgoCD syncs → pods fail with `ImagePullBackOff`

**How to rollback:**
```bash
# Option 1 — ArgoCD CLI rollback (revert to previous sync)
argocd app history notify-dev    # find the last good deployment ID
argocd app rollback notify-dev <ID>

# Option 2 — Git revert (the GitOps way — preferred)
git log gitops-repo/environments/dev/kustomization.yaml   # find the bad commit
git revert <COMMIT_HASH>
git push
# ArgoCD sees the new commit (which reverts the bad tag) and syncs
```

**Why Option 2 is better for production:**
Option 1 (ArgoCD rollback) temporarily makes the cluster state disagree with Git — it's a shortcut.
Option 2 (git revert) creates a new commit that fixes the issue — Git remains the truth, full audit trail.

**What you learned:** True GitOps rollback = revert the Git commit. The rollback itself is a traceable, reviewable change.

---

## Debugging Command Reference Card

```bash
# ArgoCD app status
argocd app list                     # all apps with status
argocd app get <app>                # full details: sync status, health, conditions
argocd app diff <app>               # Git state vs cluster state (most useful debug tool)
argocd app history <app>            # deployment history with IDs
argocd app rollback <app> <ID>      # rollback to a previous deployment

# Sync operations
argocd app sync <app>               # force immediate sync
argocd app sync <app> --dry-run     # show what sync would do without doing it
argocd app sync <app> --force       # sync even if resource is annotated to skip

# Repo and project management
argocd repo list                    # check repos and their connection status
argocd repo get https://...         # test repo connectivity

# Kustomize local validation (BEFORE pushing to Git)
kubectl kustomize gitops-repo/environments/dev      # render dev overlay
kubectl kustomize gitops-repo/environments/stage    # render stage overlay
kubectl kustomize gitops-repo/environments/dev | kubectl apply --dry-run=client -f -
# ^ full dry-run: render Kustomize + validate against K8s schema

# Investigate ArgoCD internals
kubectl logs -n argocd -l app.kubernetes.io/name=argocd-application-controller --tail=100
kubectl describe application <app> -n argocd    # events and conditions
```

---

## Interview Questions — Answer These Before Calling This Week Complete

**Q1: What is GitOps and how is it different from traditional CI/CD?**
GitOps is a deployment pattern where Git is the ONLY source of truth for cluster state. An agent (ArgoCD) inside the cluster continuously reconciles the cluster to match Git. Traditional CI/CD uses a push model — the pipeline has cluster credentials and runs `kubectl apply`. GitOps uses pull — the agent inside pulls from Git. No pipeline ever directly writes to the cluster.

**Q2: ArgoCD shows an app as "Degraded". Where do you look first?**
"Degraded" means Git read was OK and manifests applied, but the K8s workload is unhealthy.
```bash
kubectl get pods -n <namespace>     # find the failing pod
kubectl describe pod <name>         # Events section shows ImagePullBackOff, CrashLoopBackOff etc.
kubectl logs <pod> --previous       # logs of the crashed container
```

**Q3: What is the difference between ArgoCD "Synced" and "Healthy"?**
"Synced" = the cluster has the same manifests as Git (ArgoCD applied them successfully).
"Healthy" = the K8s workloads defined in those manifests are actually running and passing health checks.
A deployment can be "Synced" but "Degraded" if the pods are in CrashLoopBackOff. You need BOTH green.

**Q4: Why do we use two separate repos (app-repo and gitops-repo) in GitOps?**
If CI commits the updated image tag to the same repo as the source code, every deployment creates a git commit in the source history — polluting it with CI noise. Separate repos: app-repo has only meaningful code changes; gitops-repo has only deployment state changes. Teams can also give different access: developers have write to app-repo; only CI bot has write to gitops-repo.

**Q5: What does `prune: true` do and why is it dangerous?**
`prune: true` tells ArgoCD: "if a Kubernetes resource exists in the cluster but its manifest no longer exists in Git, delete it". This is essential for keeping the cluster clean — it means "delete a resource = delete its file from Git". It's dangerous because an accidental file deletion (wrong `git rm`, merge conflict) = real production deletion. Protect gitops-repo with branch protection and mandatory PR reviews.

**Q6: What is the App-of-Apps pattern and why is it used?**
Instead of applying each ArgoCD Application manifest manually, you create ONE "parent" Application that watches a folder containing all the child Application manifests. When you add a new service, you just add its Application YAML to that folder and push. ArgoCD auto-discovers it and starts managing it. No manual `kubectl apply` needed.

**Q7: How do you promote an image tag from dev to stage in GitOps?**
Edit `gitops-repo/environments/stage/kustomization.yaml` and change the `newTag` to the SHA that passed dev testing. Open a PR. Have someone review it. Merge. ArgoCD detects the commit to the stage overlay and automatically deploys it. The merge commit IS the deployment record — it has reviewer, timestamp, and the exact image tag.

---

## Project Completion Checklist

Do NOT consider this week done until you can check every box:

- [ ] I deployed the app-of-apps and saw all 3 child apps appear in ArgoCD UI automatically
- [ ] I ran the self-heal demo (Debug 3) and watched ArgoCD revert my manual change in real-time
- [ ] I deliberately caused a Kustomize YAML error and used `kubectl kustomize` to find it locally before pushing
- [ ] I performed a rollback using `git revert` (not just ArgoCD UI)
- [ ] I used `argocd app diff` to see exactly what changed between Git and cluster
- [ ] I can explain the difference between "Unknown", "OutOfSync", "Synced", "Degraded", "Healthy" without reading this file
- [ ] I can answer all 7 interview questions above without looking at the answers
- [ ] I understand why two repos are better than one for GitOps

---

## Architecture — Two-Repo GitOps Pattern

```
┌─────────────────────────────────────┐
│  app-repo/  (source code)           │
│  ├── Dockerfile                     │
│  ├── build.gradle                   │
│  └── src/...                        │
│                                     │
│  CI Pipeline (GitHub Actions):      │
│  1. Build & push image to DockerHub │
│  2. Update image tag in gitops-repo │
└──────────────────────┬──────────────┘
                       │ git push image tag
                       ▼
┌─────────────────────────────────────┐
│  gitops-repo/  (K8s manifests)      │   ◄── ArgoCD watches this repo
│  ├── base/                          │
│  │   ├── deployment.yaml            │
│  │   ├── service.yaml               │
│  │   └── kustomization.yaml         │
│  ├── environments/                  │
│  │   ├── dev/     (1 replica)       │
│  │   ├── test/    (2 replicas)      │
│  │   └── stage/   (3 replicas)      │
│  └── argocd/                        │
│      ├── app-of-apps.yaml           │
│      └── applications/              │
│          ├── notify-dev.yaml        │
│          ├── notify-test.yaml       │
│          └── notify-stage.yaml      │
└──────────────────────┬──────────────┘
                       │ pull & apply
                       ▼
        ┌──────────────────────────────┐
        │  Kubernetes Cluster          │
        │  ├── ns: dev   (1 replica)   │
        │  ├── ns: test  (2 replicas)  │
        │  └── ns: stage (3 replicas)  │
        └──────────────────────────────┘
```

---

## Project Structure

```
week5/
├── README.md
├── app-repo/                    ← Application source (simulates separate repo)
│   ├── Dockerfile
│   ├── settings.gradle
│   ├── build.gradle
│   └── src/main/java/com/demo/notify/
│       ├── NotifyServiceApplication.java
│       ├── controller/NotifyController.java
│       └── resources/application.properties
└── gitops-repo/                 ← GitOps config (what ArgoCD watches)
    ├── base/                    ← shared K8s manifests (Kustomize base)
    │   ├── kustomization.yaml
    │   ├── deployment.yaml
    │   └── service.yaml
    ├── environments/
    │   ├── dev/
    │   │   ├── kustomization.yaml   ← overlays: namespace, image tag, replicas
    │   │   └── patch-replicas.yaml
    │   ├── test/
    │   │   ├── kustomization.yaml
    │   │   └── patch-replicas.yaml
    │   └── stage/
    │       ├── kustomization.yaml
    │       └── patch-replicas.yaml
    └── argocd/
        ├── app-of-apps.yaml         ← root ArgoCD Application
        └── applications/
            ├── notify-dev.yaml
            ├── notify-test.yaml
            └── notify-stage.yaml
```

---

## Step-by-Step Setup

### Step 1 — Install ArgoCD (if not already done from Week 2)
```bash
kubectl create namespace argocd
kubectl apply -n argocd -f https://raw.githubusercontent.com/argoproj/argo-cd/stable/manifests/install.yaml
kubectl wait --for=condition=ready pod -l app.kubernetes.io/name=argocd-server -n argocd --timeout=180s
```

### Step 2 — Register the GitOps Repo with ArgoCD
```bash
# Login to ArgoCD CLI
argocd login localhost:8080 --username admin --password <PASSWORD> --insecure

# Add the gitops repo (use your real GitHub URL)
argocd repo add https://github.com/YOUR_USERNAME/YOUR_GITOPS_REPO.git \
  --username YOUR_GITHUB_USERNAME \
  --password YOUR_GITHUB_PAT
```

### Step 3 — Deploy App-of-Apps (bootstraps all environments)
```bash
kubectl apply -f gitops-repo/argocd/app-of-apps.yaml
```
This creates one "parent" ArgoCD app that manages all child apps.

### Step 4 — Watch Sync in ArgoCD UI
```bash
kubectl port-forward svc/argocd-server -n argocd 8080:443
# Open: https://localhost:8080
```
You'll see: `notify-root` → `notify-dev`, `notify-test`, `notify-stage`

### Step 5 — Verify Deployments
```bash
kubectl get pods -n dev
kubectl get pods -n test
kubectl get pods -n stage

# Check replica counts match environment definitions
kubectl get deployments -A | grep notify
```

### Step 6 — Test GitOps Reconciliation (Drift Detection)
```bash
# Manually change a deployment (simulates manual drift)
kubectl scale deployment notify-service --replicas=10 -n dev

# Wait ~3 minutes — ArgoCD will self-heal and restore to 1 replica
kubectl get deployment notify-service -n dev -w
```

### Step 7 — Promote an Image Tag (simulate CI update)
Edit `gitops-repo/environments/dev/kustomization.yaml`, change `newTag`:
```bash
git add . && git commit -m "ci: promote image to abc12345" && git push
# ArgoCD detects the change and syncs automatically
```

---

## Key Concepts Learned
- **App-of-Apps pattern** — one root ArgoCD app manages all child apps
- **Kustomize base + overlays** — shared manifests with per-env patches
- **Self-healing** — ArgoCD reverses manual changes automatically
- **Image tag promotion** — change a tag in Git → ArgoCD deploys it
- **`prune: true`** — ArgoCD deletes K8s resources removed from Git
- **Two-repo separation** — app code changes don't trigger GitOps repo noise
