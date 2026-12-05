<#
.SYNOPSIS
    启动 sky-agent：读取 sky-agent\.env，注入环境变量后执行 mvn spring-boot:run。
    脚本按自身位置定位仓库根，clone 到任何目录都能用。

.PARAMETER EnvFile
    指定 env 文件，默认 <仓库根>\sky-agent\.env。

.PARAMETER JavaHome
    指定 JDK 17 目录；不传则依次看 .env 的 JAVA_HOME、系统 JAVA_HOME。

.PARAMETER Strict
    必填项为空时直接退出（默认只告警）。

.EXAMPLE
    .\scripts\start-agent.ps1
    .\scripts\start-agent.ps1 -DryRun
    .\scripts\start-agent.ps1 -Restart
#>
param(
    [string]$EnvFile = '',
    [string]$JavaHome = '',
    [switch]$Strict,
    [switch]$DryRun,
    [switch]$Restart
)

$ErrorActionPreference = 'Stop'

function Info([string]$msg) { Write-Host $msg -ForegroundColor Cyan }
function Warn([string]$msg) { Write-Host $msg -ForegroundColor Yellow }
function Fail([string]$msg) { Write-Host $msg -ForegroundColor Red; exit 1 }

# ---------- 1. 定位目录 ----------
$ProjectRoot = Split-Path -Parent $PSScriptRoot
$AgentDir = Join-Path $ProjectRoot 'sky-agent'
if ([string]::IsNullOrWhiteSpace($EnvFile)) {
    $EnvFile = Join-Path $AgentDir '.env'
}

if (-not (Test-Path -LiteralPath (Join-Path $AgentDir 'pom.xml'))) {
    Fail "找不到 sky-agent 模块：$AgentDir"
}
if (-not (Test-Path -LiteralPath $EnvFile)) {
    Fail "找不到 $EnvFile`n请先复制模板：copy sky-agent\.env.example sky-agent\.env，并填好 Key。"
}

# ---------- 2. 默认值（.env 里的同名项会覆盖） ----------
$env:AGENT_DB_HOST     = '127.0.0.1'
$env:AGENT_DB_PORT     = '3306'
$env:AGENT_DB_USERNAME = 'root'
$env:SKY_BASE_URL      = 'http://127.0.0.1:8080'
$env:SERVER_PORT       = '8090'

# ---------- 3. 读取 .env ----------
$lineNo = 0
foreach ($line in (Get-Content -LiteralPath $EnvFile -Encoding UTF8)) {
    $lineNo++
    $text = $line.Trim()
    if ([string]::IsNullOrWhiteSpace($text) -or $text.StartsWith('#')) { continue }
    if ($text.StartsWith('export ')) { $text = $text.Substring(7).Trim() }

    $pos = $text.IndexOf('=')
    if ($pos -lt 1) {
        Warn "跳过第 $lineNo 行（格式应为 KEY=VALUE）：$text"
        continue
    }

    $key = $text.Substring(0, $pos).Trim()
    $val = $text.Substring($pos + 1).Trim()
    if ($val.Length -ge 2 -and
        (($val.StartsWith('"') -and $val.EndsWith('"')) -or
         ($val.StartsWith("'") -and $val.EndsWith("'")))) {
        $val = $val.Substring(1, $val.Length - 2)
    }
    [Environment]::SetEnvironmentVariable($key, $val, 'Process')
}

# ---------- 4. 必填项检查 ----------
$required = @('DEEPSEEK_API_KEY', 'SKY_JWT_ADMIN_SECRET', 'AGENT_DB_PASSWORD')
$missing = @($required | Where-Object { [string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($_)) })
if ($missing.Count -gt 0) {
    $msg = "以下配置还没填：" + ($missing -join ', ') + "。请编辑 $EnvFile 后重试。"
    if ($Strict) { Fail $msg } else { Warn $msg }
}
if ([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable('ZHIPU_API_KEY'))) {
    Warn "ZHIPU_API_KEY 未填：服务能起，但知识库检索会返回空。"
}

# ---------- 5. JDK / Maven ----------
function Test-Jdk17([string]$dir) {
    if ([string]::IsNullOrWhiteSpace($dir)) { return $false }
    $exe = Join-Path $dir 'bin\java.exe'
    if (-not (Test-Path $exe)) { return $false }
    # java -version 往 stderr 写，PS 5.1 在 Stop 模式下会当成异常，临时放开
    $old = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { $out = (& $exe -version 2>&1 | Out-String) } catch { $out = '' } finally { $ErrorActionPreference = $old }
    return ($out -match 'version "(1\.)?(1[7-9]|[2-9][0-9])')
}

$jdk = $JavaHome
if ([string]::IsNullOrWhiteSpace($jdk)) { $jdk = [Environment]::GetEnvironmentVariable('JAVA_HOME') }
if (-not (Test-Jdk17 $jdk)) {
    # 没配或配的不是 17：在常见安装位置里找一次
    $patterns = @(
        'C:\Program Files\Java\jdk-17*',
        'C:\Program Files\Java\jdk17*',
        'C:\Program Files\Eclipse Adoptium\jdk-17*',
        'C:\Program Files\Microsoft\jdk-17*',
        'C:\Program Files\Zulu\zulu-17*',
        "$env:LOCALAPPDATA\Programs\Eclipse Adoptium\jdk-17*",
        'D:\develop\jkds\*'
    )
    foreach ($p in $patterns) {
        $hit = Get-Item $p -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($hit -and (Test-Jdk17 $hit.FullName)) { $jdk = $hit.FullName; break }
    }
}
if (-not (Test-Jdk17 $jdk)) {
    Fail "没有可用的 JDK 17。请先装 JDK 17，然后任选一种：`n    .\scripts\start-agent.ps1 -JavaHome 'C:\Program Files\Java\jdk-17'`n    在 sky-agent\.env 里加一行 JAVA_HOME=C:\...\jdk-17`n    把 JAVA_HOME 设成系统环境变量"
}
$env:JAVA_HOME = $jdk

$mvnExe = (Get-Command mvn.cmd -ErrorAction SilentlyContinue).Source
if (-not $mvnExe) {
    $mavenHome = [Environment]::GetEnvironmentVariable('MAVEN_HOME')
    if ([string]::IsNullOrWhiteSpace($mavenHome)) {
        foreach ($p in @('C:\Program Files\apache-maven-*', 'D:\develop\apache-maven-*', "$env:USERPROFILE\apache-maven-*")) {
            $hit = Get-Item $p -ErrorAction SilentlyContinue | Select-Object -First 1
            if ($hit -and (Test-Path (Join-Path $hit.FullName 'bin\mvn.cmd'))) { $mavenHome = $hit.FullName; break }
        }
    }
    if ($mavenHome -and (Test-Path (Join-Path $mavenHome 'bin\mvn.cmd'))) {
        $env:MAVEN_HOME = $mavenHome
        $env:PATH = (Join-Path $mavenHome 'bin') + ';' + $env:PATH
        $mvnExe = Join-Path $mavenHome 'bin\mvn.cmd'
    }
}
if (-not $mvnExe) {
    Fail "找不到 mvn。请安装 Maven 3.8+ 并加入 PATH，或在 sky-agent\.env 里加一行 MAVEN_HOME=C:\...\apache-maven-3.9.x"
}

# ---------- 6. 试运行 ----------
$port = if ([string]::IsNullOrWhiteSpace($env:SERVER_PORT)) { '8090' } else { $env:SERVER_PORT }
$healthUrl = "http://127.0.0.1:$port/agent/health"

if ($DryRun) {
    Info "DryRun：配置已加载，未启动服务。"
    Info "仓库根       = $ProjectRoot"
    Info "JAVA_HOME    = $env:JAVA_HOME"
    Info "SKY_BASE_URL = $env:SKY_BASE_URL"
    Info "SERVER_PORT  = $port"
    Info "AGENT_DB     = $env:AGENT_DB_USERNAME@$env:AGENT_DB_HOST`:$env:AGENT_DB_PORT"
    foreach ($k in @('DEEPSEEK_API_KEY', 'ZHIPU_API_KEY', 'SKY_JWT_ADMIN_SECRET', 'AGENT_DB_PASSWORD')) {
        $v = [Environment]::GetEnvironmentVariable($k)
        $shown = if ([string]::IsNullOrWhiteSpace($v)) { '<未填写>' } else { '***已填写***' }
        Info "$k = $shown"
    }
    exit 0
}

# ---------- 7. 端口检查 ----------
$listener = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
if ($listener) {
    $isAgent = $false
    try {
        $resp = Invoke-RestMethod -Uri $healthUrl -TimeoutSec 2 -ErrorAction Stop
        $isAgent = ($resp.agent -eq 'UP')
    } catch {
    }

    if ($isAgent -and $Restart) {
        Warn "正在停止已有的 sky-agent 进程 PID $($listener.OwningProcess) ..."
        Stop-Process -Id $listener.OwningProcess -Force -ErrorAction SilentlyContinue
        Start-Sleep -Seconds 2
        $listener = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($listener) { Fail "端口 $port 仍被占用（PID $($listener.OwningProcess)），无法重启。" }
    } elseif ($isAgent) {
        Info "sky-agent 已经在运行（端口 $port），不用重复启动。"
        Info "健康检查：$healthUrl"
        Info "要重启就在命令后加 -Restart。"
        exit 0
    } else {
        Fail "端口 $port 被其他程序占用（PID $($listener.OwningProcess)）。请关闭它，或在 .env 里改 SERVER_PORT。"
    }
}

# ---------- 8. 启动 ----------
Set-Location -LiteralPath $AgentDir
Info "JAVA_HOME    = $env:JAVA_HOME"
Info "SKY_BASE_URL = $env:SKY_BASE_URL"
Info "启动 sky-agent，端口 $port，健康检查：$healthUrl"
& $mvnExe spring-boot:run
exit $LASTEXITCODE
