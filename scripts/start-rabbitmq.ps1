# 本地启动 RabbitMQ（Docker 方式）
# 用法: powershell -ExecutionPolicy Bypass -File scripts/start-rabbitmq.ps1

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
Set-Location $root

function Test-DockerEngine {
    docker info 2>&1 | Out-Null
    return $LASTEXITCODE -eq 0
}

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    Write-Host "未找到 docker 命令。请安装 Docker Desktop: https://www.docker.com/products/docker-desktop/" -ForegroundColor Red
    exit 1
}

if (-not (Test-DockerEngine)) {
    Write-Host "Docker 引擎未运行。" -ForegroundColor Yellow
    Write-Host "  1. 从开始菜单打开「Docker Desktop」，等待左下角变为 Running"
    Write-Host "  2. 或 PowerShell(管理员): Start-Service com.docker.service"
    Write-Host "  3. 再执行: docker compose up -d"
    Write-Host ""
    Write-Host "若不用 Docker，请安装 Windows 版 RabbitMQ: https://www.rabbitmq.com/install-windows.html"
    Write-Host "  （需先装 Erlang: https://www.erlang.org/downloads）"
    exit 1
}

Write-Host "Starting RabbitMQ (docker compose)..." -ForegroundColor Green
docker compose up -d
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host ""
Write-Host "RabbitMQ ready:" -ForegroundColor Green
Write-Host "  AMQP:      127.0.0.1:5672  (guest/guest)"
Write-Host "  管理台:    http://localhost:15672"
Write-Host "  队列名:    dingtalk.inbound.main"
Write-Host ""
Write-Host "Next: mvn spring-boot:run"
