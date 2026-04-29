@echo off
echo ============================================================
echo  Tearing down demo namespace (removes everything)
echo ============================================================
kubectl delete namespace demo
echo Done.
