# 启动本地 RabbitMQ（zip 安装版，无需管理员权限）
# 用法: pwsh -File .\scripts\rabbitmq-start.ps1
$ErrorActionPreference = 'Stop'

$root    = "$env:LOCALAPPDATA\Programs\rabbitmq-stack"
$erlHome = "$root\erlang"
$rmqHome = "$root\rabbitmq\rabbitmq_server-4.4.1"
$sbin    = "$rmqHome\sbin"

if (-not (Test-Path "$sbin\rabbitmq-server.bat")) {
    throw "未找到 RabbitMQ，请先解压 Erlang 与 RabbitMQ 到 $root"
}

$env:ERLANG_HOME = $erlHome
$env:RABBITMQ_BASE = "$root\data"
$env:PATH = "$erlHome\bin;$sbin;$env:PATH"

$listening = Get-NetTCPConnection -State Listen -LocalPort 5672 -ErrorAction SilentlyContinue
if ($listening) {
    Write-Output "RabbitMQ 已在运行（5672 已监听），无需重复启动。"
    exit 0
}

$logDir = "$env:RABBITMQ_BASE\log"
New-Item -ItemType Directory -Force -Path $logDir | Out-Null

Write-Output "正在启动 RabbitMQ (rabbit@$env:COMPUTERNAME) ..."
$proc = Start-Process -FilePath "$sbin\rabbitmq-server.bat" `
    -RedirectStandardOutput "$logDir\console.log" `
    -RedirectStandardError  "$logDir\console.err" `
    -WindowStyle Hidden -PassThru

for ($i = 0; $i -lt 60; $i++) {
    Start-Sleep -Seconds 1
    if (Get-NetTCPConnection -State Listen -LocalPort 5672 -ErrorAction SilentlyContinue) {
        Write-Output "RabbitMQ 已就绪：AMQP 127.0.0.1:5672，管理台 http://127.0.0.1:15672 (guest/guest)"
        exit 0
    }
}

Write-Output "启动超时，请查看日志：$logDir\console.log"
exit 1
