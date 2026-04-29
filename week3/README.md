# Week 3 — Infrastructure as Code: Terraform + Kubernetes

> **Learning Goal:** By the end of this week you must be able to explain what the state file is,
> what happens when it gets out of sync, how to recover it, and why you never edit it manually.
> You must be able to debug every common Terraform error from the error message alone.

---

## Why This Tool Exists — The Real Problem It Solves

### The world before IaC:
- Someone SSHs into a server, runs commands, forgets to document them
- Six months later: "why is there a random port open on this server?" — nobody knows
- New environment setup = copy-paste from memory + guessing
- Two environments (dev vs prod) slowly diverge — bugs only appear in prod

### What Terraform actually gives you:
- **Version-controlled infrastructure** — every change is a git commit with an author
- **Reproducible environments** — `terraform apply` on a clean machine gives you an identical environment
- **Drift detection** — `terraform plan` after someone manually changed something shows you exactly what drifted
- **Dependency management** — Terraform knows the namespace must exist before a deployment goes in — you don't have to manage that order manually

---

## Architecture

```
Terraform CLI
    │
    │  terraform init / plan / apply
    ▼
terraform.tfstate  ←──────────────────────────────────────────┐
    │                                                          │
    ▼                                                   (state tracking)
Kubernetes Cluster (Minikube)
    │
    ├── Namespace: terraform-demo
    │       ├── ConfigMap: app-config
    │       ├── Deployment: payment-service (3 replicas)
    │       ├── Service: payment-service (NodePort)
    │       └── HPA: payment-service (min 2, max 5)
    │
    └── Namespace: terraform-monitoring
            ├── Deployment: prometheus (1 replica)
            └── Service: prometheus (NodePort)
```

---

## Project Structure

```
week3/
├── README.md
└── terraform/
    ├── versions.tf          ← required providers & versions
    ├── main.tf              ← root: calls modules
    ├── variables.tf         ← input variables
    ├── outputs.tf           ← outputs (service URLs, etc.)
    └── modules/
        ├── namespace/
        │   ├── main.tf
        │   └── variables.tf
        └── microservice/
            ├── main.tf
            ├── variables.tf
            └── outputs.tf
```

---

## Step-by-Step Setup

### Prerequisites
```bash
# Install Terraform (Windows - winget)
winget install HashiCorp.Terraform

# Verify
terraform version

# Ensure kubectl is configured and cluster is running
kubectl cluster-info
```

### Step 1 — Init Terraform
```bash
cd week3/terraform
terraform init
```
Downloads the Kubernetes provider plugin.

### Step 2 — Preview Changes
```bash
terraform plan
```
Shows exactly what will be created — no changes made yet.

### Step 3 — Apply (Create Resources)
```bash
terraform apply
# Type 'yes' when prompted
```

### Step 4 — Verify Resources
```bash
kubectl get all -n terraform-demo
kubectl get hpa -n terraform-demo
kubectl get configmap -n terraform-demo
```

### Step 5 — Modify and Re-apply
Edit `variables.tf` to change `payment_replicas` from 3 to 5, then:
```bash
terraform plan    # shows: "1 to update"
terraform apply   # applies the change
```

### Step 6 — Destroy All Resources
```bash
terraform destroy
# Type 'yes' to confirm
```
Terraform removes everything it created — namespaces, deployments, services, HPA.

---

## UNDERSTAND BEFORE MOVING ON — The State File Deep Dive

### What is `terraform.tfstate` and why is it dangerous?
After your first `terraform apply`, open `terraform.tfstate` in a text editor.
You will see every resource Terraform created with its real Kubernetes resource IDs.
This file IS Terraform's memory. If it's deleted, Terraform thinks nothing was created — even though the namespace and pods are still running.

**Never:**
- Edit it manually
- Delete it
- Commit it to a public Git repo (it can contain secrets)
- Let two people run `terraform apply` at the same time (race condition on the state file)

### What is a Terraform Plan and how to read it?
When you run `terraform plan` you see lines starting with:
```
+ resource will be CREATED
~ resource will be UPDATED in-place
- resource will be DESTROYED
-/+ resource will be DESTROYED then RECREATED (replace)
```
The `-/+` (destroy + recreate) is the dangerous one. In production this means downtime unless you have `create_before_destroy = true` lifecycle rule.

### What is idempotency and why does it matter?
Run `terraform apply` a second time immediately after the first.
It should say: `No changes. Infrastructure is up-to-date.`
This is idempotency — applying the same config twice has no effect.
Contrast with a bash script: running `kubectl create namespace terraform-demo` twice gives you an error.

---

## Debugging Lab — Break It, Then Fix It

### Debug 1 — Wrong kubeconfig Context
**Break it:** In `variables.tf`, change `default = "minikube"` to `default = "wrong-context"`.
Run `terraform plan`.

**What you will see:**
```
Error: Post "https://...": dial tcp ... connection refused
```
or
```
Error: no configuration has been provided, try setting KUBERNETES_HOST environment variable
```

**How to diagnose:**
```bash
# List all available contexts
kubectl config get-contexts

# See which one is currently active
kubectl config current-context

# The name here must match what you put in variables.tf
```

**Fix it:** Set `default` in `variables.tf` to match your actual context name exactly.

**What you learned:** The Kubernetes provider in Terraform uses your kubeconfig — same as `kubectl`. Always verify your context before running Terraform on infrastructure.

---

### Debug 2 — State Drift (Manual Change Outside Terraform)
**Scenario:** After `terraform apply` succeeds, someone manually deletes the namespace:
```bash
kubectl delete namespace terraform-demo
```

Now run `terraform plan`:
```bash
terraform plan
```

**What you will see:**
```
# module.payment_service.kubernetes_deployment.this will be created
# kubernetes_config_map.app_config will be created
...
Plan: 4 to add, 0 to change, 0 to destroy.
```
Terraform detected the resources are gone and wants to recreate them.

**Now the dangerous case — resources exist OUTSIDE Terraform:**
```bash
kubectl create namespace manual-namespace
# Now add it to main.tf manually... but terraform doesn't know it exists
terraform apply   # Error: namespaces "manual-namespace" already exists
```

**How to fix (import the existing resource):**
```bash
terraform import module.app_namespace.kubernetes_namespace.this manual-namespace
```
This tells Terraform: "this existing resource is now mine to manage".

**What you learned:** `terraform import` is the escape hatch when resources exist in the real world but not in the state file.

---

### Debug 3 — The Destroy Order Problem
**Break it:** In `main.tf`, remove the `depends_on = [module.app_namespace]` from `kubernetes_config_map.app_config`.

Run `terraform destroy`.

**What might happen:**
Terraform tries to delete the ConfigMap and the Namespace at the same time. The namespace deletion cascades and removes everything inside it — but Terraform doesn't know that. It then tries to delete the already-gone ConfigMap and gets:
```
Error: configmaps "app-config" not found
```

**Fix it:** Restore `depends_on`. Terraform uses this to build a dependency graph and knows to destroy in the correct reverse order.

**What you learned:** `depends_on` is not optional decoration — it controls the create AND destroy ordering. Missing it causes race conditions on apply and errors on destroy.

---

### Debug 4 — The Tainted Resource
**Scenario:** A resource is half-created (network blip during apply, manual partial edit). Terraform's state says it exists but it's broken.

**Simulate it:**
```bash
# After apply, corrupt a deployment manually
kubectl patch deployment payment-service -n terraform-demo \
  -p '{"spec":{"template":{"spec":{"containers":[{"name":"payment-service","image":"BROKEN_IMAGE"}]}}}}'
```

**Run terraform plan:** It shows no changes — because the metadata hasn't changed, only the image.

**Force Terraform to recreate it:**
```bash
terraform taint module.payment_service.kubernetes_deployment.this
terraform apply
```
`taint` marks a resource for forced recreation on next apply, regardless of what the plan says.

In newer Terraform (1.x), use:
```bash
terraform apply -replace=module.payment_service.kubernetes_deployment.this
```

**What you learned:** `taint` / `-replace` is the tool for "this resource is broken, recreate it from scratch".

---

### Debug 5 — Variable Validation Failure
**Break it:** In `variables.tf`, change:
```hcl
variable "payment_node_port" {
  default = 32080
}
```
to:
```hcl
variable "payment_node_port" {
  default = 80   # NodePort range is 30000-32767
}
```

Run `terraform apply`.

**What you will see:**
```
Error: Invalid value for input variable
  The value "80" is not valid for input variable "payment_node_port".
  NodePort must be in range 30000-32767
```
(Only if you add a validation block — add one now as a learning exercise.)

Add this to the variable in `variables.tf`:
```hcl
validation {
  condition     = var.payment_node_port >= 30000 && var.payment_node_port <= 32767
  error_message = "NodePort must be in range 30000-32767."
}
```

**What you learned:** Terraform `validation` blocks catch bad input values before any API calls are made. This is better than letting Kubernetes reject it mid-apply.

---

## Debugging Command Reference Card

```bash
# State inspection — use these constantly
terraform state list                          # list all resources Terraform manages
terraform state show <RESOURCE_ADDRESS>       # show one resource's current state
terraform show                                # show entire current state human-readable

# Planning and drift detection
terraform plan                                # what would change if I apply?
terraform plan -out=tfplan                    # save plan to file
terraform apply tfplan                        # apply exactly the saved plan (no prompt)

# When things go wrong
terraform validate                            # check .tf syntax without calling any API
terraform fmt                                 # fix formatting
terraform refresh                             # re-read real infrastructure into state (deprecated in 1.x, use plan -refresh-only)
terraform plan -refresh-only                  # detect drift without proposing changes

# Import existing resources
terraform import <resource_address> <real_id> # bring unmanaged resource under Terraform

# Force recreation
terraform apply -replace=<resource_address>   # destroy + recreate one resource

# Nuclear option
terraform destroy                             # remove EVERYTHING Terraform manages
```

---

## Interview Questions — Answer These Before Calling This Week Complete

**Q1: What is the Terraform state file and what happens if you delete it?**
The state file maps your .tf configuration to real-world resource IDs. If deleted, Terraform forgets everything it created — running `terraform apply` again would try to create duplicates, causing errors (or actually creating duplicates if the provider allows it). Never delete it. Store it in remote backend (S3, Azure Blob, Terraform Cloud) in production.

**Q2: What is the difference between `terraform plan` and `terraform apply`?**
`plan` is a dry-run: reads .tf files, reads state, reads real infrastructure, and shows you exactly what would change. Nothing is created or modified. `apply` executes the planned changes. In production: always `plan` first, review it, then `apply`.

**Q3: Someone ran `kubectl apply` directly on your namespace and changed a replica count. How do you detect this with Terraform?**
Run `terraform plan`. It will show `~ resource will be updated` with the diff between what Git/.tf says and what the cluster has. This is Terraform's drift detection.

**Q4: What does `-/+` mean in a Terraform plan output?**
The resource will be destroyed and recreated (replaced). This cannot be done in-place. For K8s this usually means the pod will have downtime unless the deployment has rolling update strategy. Watch for this in production plans — it's the most impactful type of change.

**Q5: What is a Terraform module and why use one?**
A module is a reusable block of .tf files — like a function. In this project the `microservice` module is called once for `payment-service` but could be called again for `order-service` with different variables. Without modules, you'd copy-paste the same deployment/service code for every service.

**Q6: What is `depends_on` in Terraform and when is it required?**
Terraform automatically determines dependency order when one resource references another (e.g., namespace name). But when there is an *implicit* dependency — like "the deployment needs the namespace but doesn't reference it by variable" — you must add `depends_on` manually. Missing it causes race conditions where Terraform creates resources in the wrong order.

**Q7: A colleague says "just edit the tfstate file to fix the issue". What do you say?**
Never manually edit the state file. Use proper commands: `terraform import` to add unmanaged resources, `terraform state rm` to remove a resource from state without deleting it, `terraform state mv` to rename/move. Manual edits corrupt the state JSON and can cause Terraform to destroy real resources.

---

## Project Completion Checklist

Do NOT move to Week 4 until you can check every box:

- [ ] I ran `terraform init`, `plan`, `apply`, and `destroy` successfully
- [ ] I opened `terraform.tfstate` and can explain what each section means
- [ ] I completed all 5 debug exercises
- [ ] I deliberately caused a state drift (manual kubectl change), then used `terraform plan` to detect it
- [ ] I added a `validation` block to a variable (Debug 5)
- [ ] I can explain what `-/+` means in a plan without reading this file
- [ ] I can answer all 7 interview questions above without looking at the answers
- [ ] I know when to use `terraform import` and when to use `terraform state rm`
