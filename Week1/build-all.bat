@echo off
echo ============================================================
echo  Step 1: Generating Gradle Wrappers (requires Gradle 8.x)
echo ============================================================

for %%s in (user-service order-service inventory-service) do (
    echo.
    echo -- Generating wrapper for %%s ...
    pushd %%s
    gradle wrapper --gradle-version 8.6
    popd
)

echo.
echo ============================================================
echo  Step 2: Building JAR files
echo ============================================================

for %%s in (user-service order-service inventory-service) do (
    echo.
    echo -- Building %%s ...
    pushd %%s
    call gradlew.bat bootJar -x test --no-daemon
    if errorlevel 1 (
        echo ERROR: Build failed for %%s
        exit /b 1
    )
    popd
)

echo.
echo ============================================================
echo  Step 3: Building Docker images
echo ============================================================

for %%s in (user-service order-service inventory-service) do (
    echo.
    echo -- Building Docker image %%s:latest ...
    docker build -t %%s:latest %%s
    if errorlevel 1 (
        echo ERROR: Docker build failed for %%s
        exit /b 1
    )
)

echo.
echo ============================================================
echo  All builds completed successfully!
echo  Docker images built:
echo    - user-service:latest
echo    - order-service:latest
echo    - inventory-service:latest
echo.
echo  If using Minikube, run:
echo    minikube image load user-service:latest
echo    minikube image load order-service:latest
echo    minikube image load inventory-service:latest
echo ============================================================
