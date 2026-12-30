[CmdletBinding()]
param([switch]$CheckOnly, [int]$DesktopProcessId, [string]$AdminUser = 'admin',
      [Security.SecureString]$AdminPassword)
$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$python = if ($env:TRAINING_PYTHON) { $env:TRAINING_PYTHON } else { 'python' }
function Invoke-App([string]$route, $body) {
    $params = @{Uri = "$base$route"; WebSession = $session; TimeoutSec = 20}
    if ($null -ne $body) {
        $params.Method = 'Post'
        $params.Body = [Text.Encoding]::UTF8.GetBytes(($body | ConvertTo-Json -Compress))
        $params.ContentType = 'application/json; charset=utf-8'
    }
    $reply = Invoke-RestMethod @params
    if ($reply.code -ne 0) { throw $reply.msg }
    return $reply.data
}
$windows = @(Get-CimInstance Win32_Process | Where-Object {
    $_.Name -in @('java.exe','javaw.exe') -and
    $_.CommandLine -match '(?:^|\s)com\.insulator\.desktop\.DesktopMain(?:\s|$)' -and
    (!$DesktopProcessId -or $_.ProcessId -eq $DesktopProcessId)
})
if ($windows.Count -ne 1) { throw '请打开一个巡检桌面窗口。多实例时请指定 -DesktopProcessId。' }
$windowPid = $windows[0].ProcessId
$port = Get-NetTCPConnection -State Listen -OwningProcess $windowPid | Where-Object LocalAddress -eq '127.0.0.1' | Select-Object -First 1 -ExpandProperty LocalPort
if (!$port) { throw '找不到桌面应用的本地端口。' }
$base = "http://127.0.0.1:$port"
$session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$secret = if ($AdminPassword) { $AdminPassword.Copy() } else { Read-Host '请输入桌面管理员的登录密码' -AsSecureString }
try {
    $null = Invoke-App '/api/auth/login' @{username=$AdminUser;password=[Net.NetworkCredential]::new('', $secret).Password}
} finally { $secret.Dispose() }
$runs = Invoke-App '/api/training' $null
$run = $runs | Where-Object state -eq 'COMPLETED' | Select-Object -First 1
if (!$run -or !(Test-Path -LiteralPath $run.weights -PathType Leaf)) { throw '请先完成一次训练，再运行本工具。' }
Write-Host "选中最近完成的训练：$($run.id)，完成 $($run.completed) 轮。"
if (!$CheckOnly) {
    $answer = Read-Host '将把该模型设为本机桌面后续检测使用的版本。输入 Y 并回车以启用'
    if ($answer -ne 'Y') { return }
}
$dest = Join-Path $run.directory 'output/deployment'
$manifest = Join-Path $dest 'versions.json'
if ($env:TRAINING_PYTHONPATH) { $env:PYTHONPATH = $env:TRAINING_PYTHONPATH }
$env:PYTHONUTF8 = '1'
$bestScore = $run.bestMetrics.'metrics/mAP50(B)'
if ($null -eq $bestScore -and $run.completed -eq 1) {
    $bestScore = $run.metrics.'metrics/mAP50(B)'
}
if ($null -eq $bestScore) {
    $checkpoint = & $python (Join-Path $project 'python/checkpoint_metrics.py') --weights $run.weights
    if ($LASTEXITCODE -ne 0) { throw '读取最佳权重的验证指标失败，请检查 Python 环境和 best.pt。' }
    $bestScore = ($checkpoint | ConvertFrom-Json).bestMetrics.'metrics/mAP50(B)'
}
if (!(Test-Path -LiteralPath $manifest)) {
    & $python (Join-Path $project 'python/export_onnx.py') --weights $run.weights --output $dest --smoke
    if ($LASTEXITCODE -ne 0) { throw '权重导出失败，请查看上方输出。' }
}
$record = @(Get-Content -LiteralPath $manifest -Raw -Encoding UTF8 | ConvertFrom-Json)[0]
$digest = $record.weightSha256
if ($digest -notmatch '^[0-9a-f]{64}$' -or $record.inputSize -ne 1280 -or $record.classes -ne 1 -or
    $record.file -ne "$digest.onnx" -or $record.checkpoint -ne 'best.pt') { throw '最佳权重的 ONNX 清单无效。' }
$file = Join-Path $dest "$digest.onnx"
if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $digest) { throw '权重文件校验失败。' }
$dataRoot = Split-Path -Parent (Split-Path -Parent $run.directory)
$pointer = Join-Path $dataRoot 'selected-onnx.txt'
$versions = Invoke-App '/api/model/list' $null
$model = $versions | Where-Object { $_.weightSha256 -eq $digest } | Select-Object -First 1
if ($CheckOnly) { Write-Host "校验通过。ONNX、训练记录及本机管理员连接均正常。"; return }
if (!$model) {
    $id = Invoke-App '/api/model/save' @{
        modelCode='YOLO26n-CPLID'; modelVersion=$record.modelVersion; inputSize=1280
        modelKind='DET'; weightSha256=$digest; map50=$bestScore; isActive='N'
    }
} elseif ($null -ne $bestScore -and $model.map50 -ne $bestScore) {
    $id = Invoke-App '/api/model/save' @{
        modelId=$model.modelId; modelCode=$model.modelCode; modelVersion=$model.modelVersion
        inputSize=$model.inputSize; modelKind=$model.modelKind; weightSha256=$digest; map50=$bestScore
    }
} else {
    $id = $model.modelId
}
$encoding = New-Object Text.UTF8Encoding($true)
$priorPath = if (Test-Path -LiteralPath $pointer) { [IO.File]::ReadAllText($pointer) }
try {
    [IO.File]::WriteAllText($pointer,$file,$encoding)
    $null = Invoke-App '/api/model/toggle' @{modelId=$id;isActive='Y'}
} catch {
    if ($priorPath) { [IO.File]::WriteAllText($pointer,$priorPath,$encoding) } elseif (Test-Path -LiteralPath $pointer) { Remove-Item -LiteralPath $pointer }
    throw
}
Write-Host "已启用版本 $($record.modelVersion)。ONNX 模式下可直接发起检测。首次从离线模式切换时，请用启动器重新打开软件。"
