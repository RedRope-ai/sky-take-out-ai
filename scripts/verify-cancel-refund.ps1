param(
    [Parameter(Mandatory = $true)][long]$OrderId,
    [string]$BaseUrl = "http://localhost:8080",
    [string]$Username = "zhangsan",
    [string]$Password = "123456",
    [int]$TimeoutSec = 90,
    [string]$Reason = "验收测试：管理端取消"
)

$ErrorActionPreference = "Stop"

function Get-Md5([string]$text) {
    $bytes = [System.Text.Encoding]::UTF8.GetBytes($text)
    $md5 = [System.Security.Cryptography.MD5]::Create()
    try {
        return ([System.BitConverter]::ToString($md5.ComputeHash($bytes)) -replace "-", "").ToLower()
    } finally {
        $md5.Dispose()
    }
}

function Invoke-Api {
    param([string]$Method, [string]$Path, [string]$Token, $Body)
    $headers = @{}
    if ($Token) { $headers["token"] = $Token }
    $call = @{
        Uri        = "$BaseUrl$Path"
        Method     = $Method
        Headers    = $headers
        TimeoutSec = 30
    }
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 5
        $call["ContentType"] = "application/json; charset=utf-8"
        $call["Body"] = [System.Text.Encoding]::UTF8.GetBytes($json)
    }
    return Invoke-RestMethod @call
}

Write-Host "== 1. 管理端登录 ==" -ForegroundColor Cyan
$login = Invoke-Api -Method Post -Path "/admin/employee/login" -Token $null -Body @{
    username = $Username
    password = (Get-Md5 $Password)
}
if ($login.code -ne 1) {
    Write-Host "登录失败：$($login.msg)" -ForegroundColor Red
    Write-Host "库里 employee.password 必须存 md5(密码)。admin 那行如果是明文就登不上，用 zhangsan/123456 试。" -ForegroundColor Yellow
    exit 2
}
$token = $login.data.token
$empId = $login.data.id
Write-Host "登录成功，员工 id=$empId" -ForegroundColor Green

Write-Host "`n== 2. 取消前订单状态 ==" -ForegroundColor Cyan
$before = (Invoke-Api -Method Get -Path "/admin/order/details/$OrderId" -Token $token).data
if ($null -eq $before) { throw "订单 $OrderId 不存在" }
$before | Select-Object id, number, status, payStatus, orderTime | Format-List

if ($before.status -eq 5 -or $before.status -eq 6) {
    Write-Host "订单已是完成/已取消状态，不能取消。换一笔 status=2/3/4 的订单。" -ForegroundColor Red
    exit 2
}
if ($before.payStatus -ne 1) {
    Write-Host "注意：这笔订单 payStatus=$($before.payStatus)，不是已支付，不会生成退款任务。" -ForegroundColor Yellow
}

Write-Host "`n== 3. 调管理端取消接口 ==" -ForegroundColor Cyan
$resp = Invoke-Api -Method Put -Path "/admin/order/cancel" -Token $token -Body @{
    id           = $OrderId
    cancelReason = $Reason
}
Write-Host "接口返回：code=$($resp.code) msg=$($resp.msg)" -ForegroundColor Green

Write-Host "`n== 4. 轮询订单状态（每 2 秒，最多 $TimeoutSec 秒）==" -ForegroundColor Cyan
$deadline = (Get-Date).AddSeconds($TimeoutSec)
$lastStatus = $before.status
$lastPay = $before.payStatus
$finish = $null
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 2
    $now = (Invoke-Api -Method Get -Path "/admin/order/details/$OrderId" -Token $token).data
    $ts = (Get-Date).ToString("HH:mm:ss")
    if ($now.status -ne $lastStatus -or $now.payStatus -ne $lastPay) {
        Write-Host "[$ts] status: $lastStatus -> $($now.status)   payStatus: $lastPay -> $($now.payStatus)"
        $lastStatus = $now.status
        $lastPay = $now.payStatus
    }
    if ($now.payStatus -eq 2) { $finish = $now; break }
}

Write-Host "`n== 结果 ==" -ForegroundColor Cyan
if ($null -eq $finish) {
    Write-Host "超时：payStatus 仍是 $lastPay，退款任务可能没跑或失败了。" -ForegroundColor Red
} else {
    Write-Host "通过：订单 status=$($finish.status)（应为 6），payStatus=$($finish.payStatus)（应为 2）" -ForegroundColor Green
}

Write-Host "`n== 还要人工看两处 ==" -ForegroundColor Cyan
Write-Host "1) IDEA 控制台搜：[MOCK] 退款成功   （mock 退款执行过的证据）"
Write-Host "   再搜：退款任务处理失败 / 未拿到 / 扫描待退款任务"
Write-Host "2) 数据库执行（sky_take_out 库）："
Write-Host "   select id, order_id, order_number, amount, status, retry_count, last_error, next_retry_time, updated_at"
Write-Host "   from order_refund_task where order_id = $OrderId;"
Write-Host "   预期：1 行，status 由 0 变 1，retry_count=0，last_error 为空。"
Write-Host "   如果 30 秒后还是 status=0：看控制台有没有异常、定时任务是否被 @EnableScheduling 启用。"
Write-Host "`n想看完整链路（状态先变 6、任务再从 0 变 1），把脚本第 4 步的轮询时间和数据库查询对着看时间戳。"
