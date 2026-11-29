# 停止本地 RabbitMQ
# 用法: pwsh -File .\scripts\rabbitmq-stop.ps1
$ErrorActionPreference = 'Stop'

$root    = "$env:LOCALAPPDATA\Programs\rabbitmq-stack"
$erlHome = "$root\erlang"
$sbin    = "$root\rabbitmq\rabbitmq_server-4.4.1\sbin"

$env:ERLANG_HOME = $erlHome
$env:RABBITMQ_BASE = "$root\data"
$env:PATH = "$erlHome\bin;$sbin;$env:PATH"

& "$sbin\rabbitmqctl.bat" shutdown
