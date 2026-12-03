[CmdletBinding()]
param(
    [ValidateRange(1, 65535)][int]$Port = 18765,
    [string]$AdbPath = 'C:\Users\张家鸣\AppData\Local\Android\sdk-codex\platform-tools\adb.exe'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$statusPath = Join-Path $PSScriptRoot 'runtime\usb-demo-services.json'
if (Test-Path -LiteralPath $statusPath -PathType Leaf) {
    $status = Get-Content -Raw -LiteralPath $statusPath | ConvertFrom-Json
    if (Test-Path -LiteralPath $AdbPath -PathType Leaf) {
        if ($status.device_serial) {
            & $AdbPath -s ([string]$status.device_serial) reverse --remove "tcp:$Port" | Out-Null
        } else {
            $deviceLines = @(& $AdbPath devices | Select-Object -Skip 1 | Where-Object { $_ -match "\tdevice$" })
            if ($deviceLines.Count -eq 1) {
                $deviceSerial = ($deviceLines[0] -split "\s+")[0]
                & $AdbPath -s $deviceSerial reverse --remove "tcp:$Port" | Out-Null
            }
        }
    }
    if ($status.api_pid) {
        $process = Get-Process -Id ([int]$status.api_pid) -ErrorAction SilentlyContinue
        if ($process -and $process.ProcessName -eq 'node') { Stop-Process -Id $process.Id }
    }
}
Write-Host '竞衡 USB 本地演示服务已停止；SQLite 数据仍保留。'
