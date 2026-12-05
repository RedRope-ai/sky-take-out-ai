param(
    [string]$Maven = "D:\develop\apache-maven-3.9.4\bin\mvn.cmd",
    [string]$JavaHome = "D:\develop\jkds\ms-17.0.20.1",
    [string]$BaseUrl = "http://localhost:8080",
    [string]$Username = "zhangsan",
    [string]$Password = "123456"
)

$ErrorActionPreference = "Stop"

function Test-Port([string]$hostName, [int]$port) {
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $task = $client.ConnectAsync($hostName, $port)
        return $task.Wait(1000) -and $client.Connected
    } catch {
        return $false
    } finally {
        $client.Dispose()
    }
}

Write-Host "== 环境检查 ==" -ForegroundColor Cyan
$ok = $true
foreach ($item in @(
    @{ name = "sky-server 8080"; port = 8080 },
    @{ name = "MySQL 3306"; port = 3306 },
    @{ name = "Redis 6379"; port = 6379 }
)) {
    if (Test-Port "127.0.0.1" $item.port) {
        Write-Host "  [OK]   $($item.name)" -ForegroundColor Green
    } else {
        Write-Host "  [FAIL] $($item.name) 没起来" -ForegroundColor Red
        $ok = $false
    }
}
if (-not $ok) {
    Write-Host "`n先把缺的服务起来。评测直接调用 ChatAppService，不需要 8090，但要 8080 提供业务接口。" -ForegroundColor Yellow
    exit 2
}

$mvnExists = Test-Path -LiteralPath $Maven
if (-not $mvnExists) { throw "找不到 maven：$Maven（用 -Maven 参数指定）" }
$javaExists = Test-Path -LiteralPath $JavaHome
if (-not $javaExists) { throw "找不到 JDK：$JavaHome（用 -JavaHome 参数指定 JDK 17）" }

$env:JAVA_HOME = $JavaHome

Write-Host "`n== 登录预检 ==" -ForegroundColor Cyan
$md5 = [System.Security.Cryptography.MD5]::Create()
$hash = -join ($md5.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($Password)) | ForEach-Object { $_.ToString("x2") })
try {
    $body = @{ username = $Username; password = $hash } | ConvertTo-Json
    $resp = Invoke-RestMethod -Uri "$BaseUrl/admin/employee/login" -Method Post `
        -ContentType "application/json; charset=utf-8" `
        -Body ([System.Text.Encoding]::UTF8.GetBytes($body)) -TimeoutSec 10
} catch {
    Write-Host "  [FAIL] 登录接口请求失败：$($_.Exception.Message)" -ForegroundColor Red
    exit 2
}
if ($resp.code -ne 1) {
    Write-Host "  [FAIL] 登录失败：$($resp.msg)" -ForegroundColor Red
    Write-Host "  账号密码不对。注意：库里 employee.password 必须存 md5(密码)，明文行登录不上。" -ForegroundColor Yellow
    Write-Host "  换账号：-Username zhangsan -Password 123456" -ForegroundColor Yellow
    exit 2
}
Write-Host "  [OK]   $Username 登录成功" -ForegroundColor Green

Write-Host "`n== 开始跑 24 题（每题一次真实模型调用，约 3~6 分钟，会产生少量 API 费用）==" -ForegroundColor Cyan
# 必须把工作目录切到 sky-agent：.env 和 eval/questions.csv 都按工作目录找
Push-Location "D:\develop\sky-take-out\sky-agent"
try {
    & $Maven -q -f "pom.xml" `
        "-Deval=true" `
        "-Dtest=AdminEvalRunner" `
        "-DskyBase=$BaseUrl" `
        "-DskyUser=$Username" `
        "-DskyPass=$Password" `
        test
    $code = $LASTEXITCODE
} finally {
    Pop-Location
}

Write-Host "`n退出码：$code" -ForegroundColor $(if ($code -eq 0) { "Green" } else { "Red" })
$latest = Get-ChildItem -LiteralPath "D:\develop\sky-take-out\sky-agent\eval\runs" -Directory -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if ($latest) {
    Write-Host "结果目录：$($latest.FullName)"
    Write-Host "  summary.md  自动可判的指标 + 未通过清单"
    Write-Host "  result.csv  每题一行，可直接用 Excel 打开"
    Write-Host "  raw\       每题完整回答"
} else {
    Write-Host "没找到结果目录，说明测试可能在启动上下文时就失败了，翻上面的报错。" -ForegroundColor Yellow
}
