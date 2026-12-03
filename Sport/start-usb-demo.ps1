[CmdletBinding()]
param(
    [switch]$Install,
    [ValidateRange(1, 65535)][int]$Port = 18765,
    [string]$AdbPath = 'C:\Users\张家鸣\AppData\Local\Android\sdk-codex\platform-tools\adb.exe'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$database = Join-Path $root 'runtime\usb-demo.sqlite'
$apiDirectory = Join-Path $root 'backend\api-service'
$apk = Join-Path $root 'dist\竞衡Sport-USB本地演示版-20261126.apk'
$logDirectory = Join-Path $root 'runtime\logs'
$statusPath = Join-Path $root 'runtime\usb-demo-services.json'

if (-not (Test-Path -LiteralPath $database -PathType Leaf)) { throw "USB demo database is missing: $database" }
if (-not (Test-Path -LiteralPath $AdbPath -PathType Leaf)) { throw "adb.exe is missing: $AdbPath" }
if ($Install -and -not (Test-Path -LiteralPath $apk -PathType Leaf)) { throw "USB demo APK is missing: $apk" }

$node = (Get-Command node -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
$apiUrl = "http://127.0.0.1:$Port"
$existing = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
$process = $null

if (-not $existing) {
    $key = [Environment]::GetEnvironmentVariable('DEEPSEEK_API_KEY', 'Process')
    if ([string]::IsNullOrWhiteSpace($key)) { $key = [Environment]::GetEnvironmentVariable('DEEPSEEK_API_KEY', 'User') }
    if ([string]::IsNullOrWhiteSpace($key)) { throw 'DEEPSEEK_API_KEY is not configured for the current Windows user.' }
    New-Item -ItemType Directory -Force -Path $logDirectory | Out-Null
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $names = @('HOST','PORT','SQLITE_PATH','SPORT_LOCAL_DEMO_USER_ID','DEEPSEEK_BASE_URL','DEEPSEEK_API_MODE','DEEPSEEK_MODEL','DEEPSEEK_ALLOW_REMOTE','DEEPSEEK_DISABLE_THINKING','DEEPSEEK_API_KEY','DEEPSEEK_TIMEOUT_MS','DEEPSEEK_MAX_CONCURRENCY','DEEPSEEK_MAX_QUEUE','DEEPSEEK_QUEUE_TIMEOUT_MS')
    $backup = @{}
    foreach ($name in $names) { $backup[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
    try {
        $env:HOST = '127.0.0.1'
        $env:PORT = [string]$Port
        $env:SQLITE_PATH = $database
        $env:SPORT_LOCAL_DEMO_USER_ID = 'ATH-USB-DEMO'
        $env:DEEPSEEK_BASE_URL = 'https://api.deepseek.com'
        $env:DEEPSEEK_API_MODE = 'openai'
        $env:DEEPSEEK_MODEL = 'deepseek-flash'
        $env:DEEPSEEK_ALLOW_REMOTE = 'true'
        $env:DEEPSEEK_DISABLE_THINKING = 'true'
        $env:DEEPSEEK_API_KEY = $key
        $env:DEEPSEEK_TIMEOUT_MS = '30000'
        $env:DEEPSEEK_MAX_CONCURRENCY = '1'
        $env:DEEPSEEK_MAX_QUEUE = '8'
        $env:DEEPSEEK_QUEUE_TIMEOUT_MS = '10000'
        $process = Start-Process -FilePath $node -ArgumentList 'server.mjs' -WorkingDirectory $apiDirectory `
            -WindowStyle Hidden -PassThru `
            -RedirectStandardOutput (Join-Path $logDirectory "usb-api-$stamp.out.log") `
            -RedirectStandardError (Join-Path $logDirectory "usb-api-$stamp.err.log")
    } finally {
        foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $backup[$name], 'Process') }
        $key = $null
    }

    $deadline = [DateTime]::UtcNow.AddSeconds(20)
    while ([DateTime]::UtcNow -lt $deadline) {
        if ($process.HasExited) { throw "Local API exited with code $($process.ExitCode)." }
        try {
            $ready = Invoke-RestMethod -Uri "$apiUrl/v1/health/ready" -Method Get -TimeoutSec 2
            if ($ready.status -eq 'ok' -and $ready.database -eq 'ready') { break }
        } catch {}
        Start-Sleep -Milliseconds 400
    }
}

$session = Invoke-RestMethod -Uri "$apiUrl/v1/local-demo/session" -Method Post -ContentType 'application/json' -Body '{}' -TimeoutSec 10
if (-not $session.token -or $session.user.id -ne 'ATH-USB-DEMO') { throw 'Local demo session check failed.' }
try {
    Invoke-RestMethod -Uri "$apiUrl/v1/logout" -Method Post -Headers @{Authorization="Bearer $($session.token)"} -ContentType 'application/json' -Body '{}' -TimeoutSec 5 | Out-Null
} finally { $session = $null }

$deviceLines = @(& $AdbPath devices | Select-Object -Skip 1 | Where-Object { $_ -match "\tdevice$" })
if ($deviceLines.Count -ne 1) {
    throw "Expected exactly one authorized Android device; found $($deviceLines.Count). Enable USB debugging, authorize this computer, then run again."
}
$deviceSerial = ($deviceLines[0] -split "\s+")[0]
& $AdbPath -s $deviceSerial reverse "tcp:$Port" "tcp:$Port"
if ($LASTEXITCODE -ne 0) { throw 'adb reverse failed.' }
if ($Install) {
    & $AdbPath -s $deviceSerial install -r $apk
    if ($LASTEXITCODE -ne 0) { throw 'APK installation failed.' }
}

$pidValue = if ($process) { $process.Id } elseif ($existing) { @($existing)[0].OwningProcess } else { $null }
[ordered]@{
    updated_at = [DateTime]::UtcNow.ToString('o')
    api_pid = $pidValue
    api_url = $apiUrl
    database = $database
    device_serial = $deviceSerial
    adb_reverse = "tcp:$Port -> tcp:$Port"
    apk = $apk
} | ConvertTo-Json | Set-Content -LiteralPath $statusPath -Encoding UTF8

Write-Host '竞衡 USB 本地演示已就绪。'
Write-Host "电脑数据库：$database"
Write-Host "手机入口：登录页 → USB 本地演示 · 直接进入"
if (-not $Install) { Write-Host "如需自动安装：.\start-usb-demo.ps1 -Install" }
