[CmdletBinding()]
param(
    [string]$RuntimeDirectory = (Join-Path $PSScriptRoot 'runtime'),
    [string]$NodePath = '',
    [string]$OllamaPath = '',
    [string]$OllamaModelsDirectory = '',
    [string]$Model = 'deepseek-r1:1.5b',
    [ValidateRange(1, 65535)][int]$ApiPort = 18765,
    [string]$ApiListenAddress = '0.0.0.0',
    [string]$AccountId = 'ATH-LOCAL',
    [string]$AccountUsername = 'jingheng',
    [string]$AccountName = '竞衡本地用户',
    [ValidateSet('athlete', 'patient')][string]$AccountRole = 'athlete',
    [SecureString]$AccountPassword,
    [switch]$UpdateAccountCredential,
    [switch]$SkipModelPull
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$apiDirectory = Join-Path $PSScriptRoot 'backend\api-service'
$databasePath = Join-Path $RuntimeDirectory 'sport-local.sqlite'
$logDirectory = Join-Path $RuntimeDirectory 'logs'
$statusPath = Join-Path $RuntimeDirectory 'local-services.json'
$workspaceDirectory = Split-Path $PSScriptRoot -Parent
$portableOllama = Join-Path $workspaceDirectory '.codex-tools\ollama\ollama.exe'
$portableModels = Join-Path $workspaceDirectory '.codex-tools\ollama-models'
$environmentBackup = @{}

function Resolve-Program {
    param(
        [string]$ExplicitPath,
        [string]$CommandName,
        [string[]]$Candidates = @()
    )
    if ($ExplicitPath) {
        if (-not (Test-Path -LiteralPath $ExplicitPath -PathType Leaf)) {
            throw "Executable does not exist: $ExplicitPath"
        }
        return (Resolve-Path -LiteralPath $ExplicitPath).Path
    }
    foreach ($candidate in $Candidates) {
        if ($candidate -and (Test-Path -LiteralPath $candidate -PathType Leaf)) {
            return (Resolve-Path -LiteralPath $candidate).Path
        }
    }
    $command = Get-Command $CommandName -CommandType Application -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if (-not $command) {
        throw "Cannot find $CommandName. Install it or pass its full path."
    }
    return $command.Source
}

function Set-ProcessEnvironment {
    param([hashtable]$Values)
    foreach ($entry in $Values.GetEnumerator()) {
        if (-not $script:environmentBackup.ContainsKey($entry.Key)) {
            $script:environmentBackup[$entry.Key] = [Environment]::GetEnvironmentVariable($entry.Key, 'Process')
        }
        [Environment]::SetEnvironmentVariable($entry.Key, [string]$entry.Value, 'Process')
    }
}

function Restore-ProcessEnvironment {
    foreach ($entry in $script:environmentBackup.GetEnumerator()) {
        [Environment]::SetEnvironmentVariable($entry.Key, $entry.Value, 'Process')
    }
}

function Convert-SecureStringToPlainText {
    param([Parameter(Mandatory)][SecureString]$Value)
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Value)
    try {
        return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
    }
}

function Read-ConfirmedPassword {
    while ($true) {
        $first = Read-Host '请设置本地账号密码（12–128 个字符，不会写入磁盘）' -AsSecureString
        $second = Read-Host '请再输入一次' -AsSecureString
        $plainFirst = Convert-SecureStringToPlainText $first
        $plainSecond = Convert-SecureStringToPlainText $second
        try {
            if ($plainFirst.Length -lt 12 -or $plainFirst.Length -gt 128) {
                Write-Warning '密码长度必须为 12–128 个字符。'
                continue
            }
            if ($plainFirst -cne $plainSecond) {
                Write-Warning '两次输入不一致。'
                continue
            }
            return $first
        } finally {
            $plainFirst = $null
            $plainSecond = $null
        }
    }
}

function Test-JsonEndpoint {
    param([Parameter(Mandatory)][string]$Uri)
    try {
        $null = Invoke-RestMethod -Uri $Uri -Method Get -TimeoutSec 3
        return $true
    } catch {
        return $false
    }
}

function Wait-JsonEndpoint {
    param(
        [Parameter(Mandatory)][string]$Uri,
        [Parameter(Mandatory)][int]$Seconds,
        [Diagnostics.Process]$Process
    )
    $deadline = [DateTime]::UtcNow.AddSeconds($Seconds)
    while ([DateTime]::UtcNow -lt $deadline) {
        if ($Process -and $Process.HasExited) {
            throw "Process exited before it became ready (exit code $($Process.ExitCode))."
        }
        if (Test-JsonEndpoint $Uri) { return }
        Start-Sleep -Milliseconds 500
    }
    throw "Timed out waiting for $Uri"
}

if (-not (Test-Path -LiteralPath $apiDirectory -PathType Container)) {
    throw "Backend directory does not exist: $apiDirectory"
}
if ($AccountId -notmatch '^[\p{L}\p{N}][\p{L}\p{N}._:@-]{0,99}$') { throw 'Invalid AccountId.' }
if ($AccountUsername -notmatch '^[\p{L}\p{N}][\p{L}\p{N}._@-]{2,63}$') { throw 'Invalid AccountUsername.' }
if ([string]::IsNullOrWhiteSpace($AccountName) -or $AccountName.Trim().Length -gt 100) { throw 'Invalid AccountName.' }
if ($Model.Length -lt 1 -or $Model.Length -gt 128 -or $Model -match '[\x00\r\n]') { throw 'Invalid Model.' }
if ($ApiListenAddress -notin @('0.0.0.0', '127.0.0.1', '::1')) {
    throw 'ApiListenAddress must be 0.0.0.0, 127.0.0.1 or ::1.'
}

New-Item -ItemType Directory -Force -Path $RuntimeDirectory, $logDirectory | Out-Null
$databaseWasAbsent = -not (Test-Path -LiteralPath $databasePath -PathType Leaf)
$nodeExecutable = Resolve-Program -ExplicitPath $NodePath -CommandName 'node'
$nodeVersionText = (& $nodeExecutable --version).Trim().TrimStart('v')
$nodeVersion = $null
if (-not [Version]::TryParse($nodeVersionText, [ref]$nodeVersion) -or $nodeVersion -lt [Version]'22.13.0') {
    throw "Node.js >= 22.13.0 is required; found $nodeVersionText."
}

try {
    if ($databaseWasAbsent -or $UpdateAccountCredential) {
        if (-not $AccountPassword) { $AccountPassword = Read-ConfirmedPassword }
        $plainPassword = Convert-SecureStringToPlainText $AccountPassword
        try {
            Set-ProcessEnvironment @{
                SQLITE_PATH = $databasePath
                DUO_ACCOUNT_ID = $AccountId
                DUO_ACCOUNT_USERNAME = $AccountUsername
                DUO_ACCOUNT_PASSWORD = $plainPassword
                DUO_ACCOUNT_NAME = $AccountName.Trim()
                DUO_ACCOUNT_ROLE = $AccountRole
            }
            & $nodeExecutable (Join-Path $apiDirectory 'provision.mjs')
            if ($LASTEXITCODE -ne 0) { throw "Account provisioning failed with exit code $LASTEXITCODE." }
        } finally {
            [Environment]::SetEnvironmentVariable('DUO_ACCOUNT_PASSWORD', $null, 'Process')
            $plainPassword = $null
        }
    }

    $ollamaExecutable = Resolve-Program -ExplicitPath $OllamaPath -CommandName 'ollama' -Candidates @($portableOllama)
    if (-not $OllamaModelsDirectory -and (Test-Path -LiteralPath $portableModels -PathType Container)) {
        $OllamaModelsDirectory = $portableModels
    }
    if ($OllamaModelsDirectory) {
        New-Item -ItemType Directory -Force -Path $OllamaModelsDirectory | Out-Null
        Set-ProcessEnvironment @{ OLLAMA_MODELS = (Resolve-Path -LiteralPath $OllamaModelsDirectory).Path }
    }

    $ollamaUri = 'http://127.0.0.1:11434'
    $ollamaProcess = $null
    if (-not (Test-JsonEndpoint "$ollamaUri/api/tags")) {
        $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
        $ollamaProcess = Start-Process -FilePath $ollamaExecutable -ArgumentList @('serve') `
            -WorkingDirectory (Split-Path $ollamaExecutable -Parent) -WindowStyle Hidden -PassThru `
            -RedirectStandardOutput (Join-Path $logDirectory "ollama-$stamp.out.log") `
            -RedirectStandardError (Join-Path $logDirectory "ollama-$stamp.err.log")
        Wait-JsonEndpoint -Uri "$ollamaUri/api/tags" -Seconds 60 -Process $ollamaProcess
    }

    $tags = Invoke-RestMethod -Uri "$ollamaUri/api/tags" -Method Get -TimeoutSec 5
    $installedModels = @($tags.models | ForEach-Object { $_.name })
    if ($Model -notin $installedModels) {
        if ($SkipModelPull) {
            throw "Ollama model '$Model' is not installed. Run 'ollama pull $Model' or omit -SkipModelPull."
        }
        Write-Host "Downloading Ollama model $Model ..."
        & $ollamaExecutable pull $Model
        if ($LASTEXITCODE -ne 0) { throw "Ollama model download failed with exit code $LASTEXITCODE." }
    }

    $apiUri = "http://127.0.0.1:$ApiPort"
    $backendProcess = $null
    if (-not (Test-JsonEndpoint "$apiUri/v1/health/ready")) {
        Set-ProcessEnvironment @{
            SQLITE_PATH = $databasePath
            HOST = $ApiListenAddress
            PORT = [string]$ApiPort
            DEEPSEEK_BASE_URL = $ollamaUri
            DEEPSEEK_API_MODE = 'ollama'
            DEEPSEEK_MODEL = $Model
            DEEPSEEK_TIMEOUT_MS = '120000'
            DEEPSEEK_MAX_CONCURRENCY = '1'
            DEEPSEEK_MAX_QUEUE = '8'
            DEEPSEEK_QUEUE_TIMEOUT_MS = '120000'
        }
        $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
        $backendProcess = Start-Process -FilePath $nodeExecutable -ArgumentList @('server.mjs') `
            -WorkingDirectory $apiDirectory -WindowStyle Hidden -PassThru `
            -RedirectStandardOutput (Join-Path $logDirectory "api-$stamp.out.log") `
            -RedirectStandardError (Join-Path $logDirectory "api-$stamp.err.log")
        Wait-JsonEndpoint -Uri "$apiUri/v1/health/ready" -Seconds 30 -Process $backendProcess
    }

    $ready = Invoke-RestMethod -Uri "$apiUri/v1/health/ready" -Method Get -TimeoutSec 5
    $status = [ordered]@{
        updated_at = [DateTime]::UtcNow.ToString('o')
        api_url = $apiUri
        emulator_api_url = "http://10.0.2.2:$ApiPort"
        database = $databasePath
        model = $Model
        account_id = $AccountId
        account_username = $AccountUsername
        ollama_pid = if ($ollamaProcess) { $ollamaProcess.Id } else { $null }
        api_pid = if ($backendProcess) { $backendProcess.Id } else { $null }
        health = $ready.status
    }
    $status | ConvertTo-Json | Set-Content -LiteralPath $statusPath -Encoding UTF8

    Write-Host ''
    Write-Host '竞衡本地服务已就绪。'
    Write-Host "API：$apiUri"
    Write-Host "Android 模拟器服务地址：http://10.0.2.2:$ApiPort"
    Write-Host "登录用户名：$AccountUsername"
    Write-Host "运行状态：$statusPath"
    Write-Host "日志目录：$logDirectory"
    if (-not $databaseWasAbsent -and -not $UpdateAccountCredential) {
        Write-Host '已保留现有账号密码；如需更新，使用 -UpdateAccountCredential 重新运行。'
    }
} finally {
    Restore-ProcessEnvironment
}
