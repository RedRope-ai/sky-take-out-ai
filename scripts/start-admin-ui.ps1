<#
.SYNOPSIS
    启动管理端前端（admin-web），默认 8888。
    脚本按自身位置定位仓库根，clone 到任何目录都能用。

.PARAMETER ProjectDir
    前端目录，默认 <仓库根>\admin-web，一般不用传。

.PARAMETER Port
    端口，默认 8888，通过 PORT 环境变量传给 vue-cli-service。

.PARAMETER Install
    首次运行：先 npm install 再启动。

.EXAMPLE
    .\scripts\start-admin-ui.ps1
    .\scripts\start-admin-ui.ps1 -Install
    .\scripts\start-admin-ui.ps1 -Port 8889 -Restart
#>
param(
    [string]$ProjectDir = '',
    [string]$Port = '8888',
    [switch]$Install,
    [switch]$DryRun,
    [switch]$Restart
)

$ErrorActionPreference = 'Stop'

function Info([string]$msg) { Write-Host $msg -ForegroundColor Cyan }
function Warn([string]$msg) { Write-Host $msg -ForegroundColor Yellow }
function Fail([string]$msg) { Write-Host $msg -ForegroundColor Red; exit 1 }

# ---------- 1. 定位前端目录 ----------
$ProjectRoot = Split-Path -Parent $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($ProjectDir)) {
    $ProjectDir = Join-Path $ProjectRoot 'admin-web'
}

if (-not (Test-Path -LiteralPath $ProjectDir)) {
    Fail "找不到前端目录：$ProjectDir`n请先确认 admin-web 已随仓库一起拉下来（npm run build 的产物不入库）。"
}
if (-not (Test-Path -LiteralPath (Join-Path $ProjectDir 'package.json'))) {
    Fail "目录里没有 package.json：$ProjectDir"
}

$npm = Get-Command npm.cmd -ErrorAction SilentlyContinue
if (-not $npm) {
    Fail "找不到 npm，请安装 Node.js 14/16 并加入 PATH。"
}

# ---------- 2. 依赖检查 ----------
$nodeModules = Join-Path $ProjectDir 'node_modules'
if (-not (Test-Path -LiteralPath $nodeModules)) {
    if ($Install) {
        Info "未发现 node_modules，先执行 npm install（首次约 3~5 分钟）..."
        Push-Location $ProjectDir
        try { & $npm.Source install } finally { Pop-Location }
        if ($LASTEXITCODE -ne 0) { Fail "npm install 失败，请检查网络或 Node 版本。" }
    } else {
        Fail "依赖未安装。请执行：`n    .\scripts\start-admin-ui.ps1 -Install`n或手动 cd admin-web; npm install"
    }
}

if ($DryRun) {
    Info "DryRun：配置检查通过，未启动服务。"
    Info "仓库根   = $ProjectRoot"
    Info "前端目录 = $ProjectDir"
    Info "npm      = $($npm.Source)"
    Info "端口     = $Port"
    Info "访问地址 = http://localhost:$Port"
    exit 0
}

# ---------- 3. 端口检查 ----------
$listener = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
if ($listener) {
    $proc = Get-CimInstance Win32_Process -Filter "ProcessId=$($listener.OwningProcess)" -ErrorAction SilentlyContinue
    $isNode = $proc -and ($proc.Name -match 'node')

    if ($isNode -and $Restart) {
        Warn "正在停止已有的前端进程 PID $($listener.OwningProcess) ..."
        Stop-Process -Id $listener.OwningProcess -Force -ErrorAction SilentlyContinue
        Start-Sleep -Seconds 2
        $listener = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($listener) { Fail "端口 $Port 仍被占用（PID $($listener.OwningProcess)），无法重启。" }
    } elseif ($isNode) {
        Info "前端开发服务已经在运行（端口 $Port）。"
        Info "访问地址：http://localhost:$Port"
        Info "要重启就在命令后加 -Restart。"
        exit 0
    } else {
        Fail "端口 $Port 被其他程序占用（PID $($listener.OwningProcess)）。请关闭它，或用 -Port 换端口。"
    }
}

# ---------- 4. 启动 ----------
$env:PORT = $Port
Set-Location -LiteralPath $ProjectDir
Info "启动管理端前端：npm run serve"
Info "前端目录：$ProjectDir"
Info "访问地址：http://localhost:$Port"
& $npm.Source run serve
exit $LASTEXITCODE
