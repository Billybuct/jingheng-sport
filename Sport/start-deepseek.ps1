[CmdletBinding()]
param(
    [switch]$ConfigureKeyOnly,
    [switch]$OverwriteKey,
    [switch]$NonInteractive,
    [string]$KeyFile = (Join-Path $env:LOCALAPPDATA 'JingHeng/deepseek-api-key.dpapi'),
    [string]$NodePath = '',
    [ValidateRange(1, 65535)][int]$Port = 18765
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$exitCode = 1
$secureKey = $null
$environmentBackup = @{}
try {
    # Normalize traversal/case before checking the boundary; do not follow aliases.
    if ($KeyFile -notmatch '^[A-Za-z]:[\\/]') { throw 'KeyFile must be an absolute local file path outside the project.' }
    $KeyFile = [IO.Path]::GetFullPath($KeyFile)
    $project = [IO.Path]::GetFullPath($PSScriptRoot).TrimEnd('\')
    if ($KeyFile.Equals($project, [StringComparison]::OrdinalIgnoreCase) -or
        $KeyFile.StartsWith($project + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw 'KeyFile must be outside the project.'
    }
    if ($KeyFile.Substring(2).Contains(':')) { throw 'KeyFile must not use an alternate data stream.' }
    $ancestor = $KeyFile
    while ($ancestor) {
        if (Test-Path -LiteralPath $ancestor) {
            $item = Get-Item -LiteralPath $ancestor -Force
            if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) {
                throw 'KeyFile must not use reparse points (junctions or symbolic links).'
            }
        }
        $ancestor = Split-Path -Parent $ancestor
    }
    if (Test-Path -LiteralPath $KeyFile -PathType Container) { throw 'KeyFile must be a file, not a directory.' }
    if ($ConfigureKeyOnly) {
        if ((Test-Path -LiteralPath $KeyFile) -and -not $OverwriteKey) {
            throw 'Key file already exists. Use -ConfigureKeyOnly -OverwriteKey to replace it explicitly.'
        }
        if ($NonInteractive) { throw 'Key setup requires an interactive secure prompt; omit -NonInteractive.' }
        $secureKey = Read-Host 'DeepSeek API key (hidden)' -AsSecureString
        if ($secureKey.Length -eq 0) { throw 'API key must not be empty.' }
        $directory = Split-Path -Parent ([IO.Path]::GetFullPath($KeyFile))
        $null = New-Item -ItemType Directory -Path $directory -Force
        $secureKey | ConvertFrom-SecureString | Set-Content -LiteralPath $KeyFile -Encoding ASCII
        Write-Host 'Encrypted API key configured for this Windows user. No backend was started.'
        $exitCode = 0
    } else {
        if (-not (Test-Path -LiteralPath $KeyFile -PathType Leaf)) {
            throw 'API key is not configured. Run: .\start-deepseek.ps1 -ConfigureKeyOnly (with the same -KeyFile if supplied).'
        }
        $databasePath = Join-Path $PSScriptRoot 'runtime\sport-local.sqlite'
        if (-not (Test-Path -LiteralPath $databasePath -PathType Leaf)) {
            throw 'Existing database is missing: runtime\sport-local.sqlite. No database will be created.'
        }
        $serverPath = Join-Path $PSScriptRoot 'backend\api-service\server.mjs'
        if (-not (Test-Path -LiteralPath $serverPath -PathType Leaf)) { throw 'Backend server.mjs is missing.' }
        if ([Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners() |
            Where-Object { $_.Port -eq $Port }) {
            throw "Port $Port is already occupied. Stop the intended service yourself or choose -Port; no process was killed."
        }
        if ($NodePath) {
            if (-not (Test-Path -LiteralPath $NodePath -PathType Leaf)) { throw 'NodePath executable does not exist.' }
            $nodeExecutable = (Resolve-Path -LiteralPath $NodePath).Path
        } else {
            $nodeExecutable = (Get-Command node -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
        }
        try {
            $secureKey = ConvertTo-SecureString ((Get-Content -LiteralPath $KeyFile -Raw).Trim())
        } catch {
            throw 'Cannot decrypt the API key. Configure it again as this Windows user on this computer.'
        }
        $values = @{
            HOST = '127.0.0.1'; PORT = [string]$Port; SQLITE_PATH = $databasePath
            DEEPSEEK_BASE_URL = 'https://api.deepseek.com'; DEEPSEEK_API_MODE = 'openai'
            DEEPSEEK_MODEL = 'deepseek-flash'; DEEPSEEK_ALLOW_REMOTE = 'true'; DEEPSEEK_DISABLE_THINKING = 'true'
            DEEPSEEK_TIMEOUT_MS = '30000'; DEEPSEEK_QUEUE_TIMEOUT_MS = '5000'; DEEPSEEK_MAX_CONCURRENCY = '1'
            AGENT_MAX_OUTPUT_TOKENS = '1000'
        }
        $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureKey)
        $plainKey = $null
        try {
            $plainKey = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
            if ([string]::IsNullOrWhiteSpace($plainKey) -or $plainKey.Length -gt 4096 -or $plainKey -match '[\x00\r\n]') {
                throw 'Stored API key is empty or invalid. Configure it again.'
            }
            $values['DEEPSEEK_API_KEY'] = $plainKey
            foreach ($name in $values.Keys) {
                $environmentBackup[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
                [Environment]::SetEnvironmentVariable($name, $values[$name], 'Process')
            }
        } finally {
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
            $plainKey = $null
            $values.Clear()
        }
        # Foreground child: no credentials on its command line or in a log file.
        & $nodeExecutable $serverPath
        $exitCode = $LASTEXITCODE
    }
} catch {
    Write-Error $_.Exception.Message -ErrorAction Continue
} finally {
    foreach ($name in $environmentBackup.Keys) {
        [Environment]::SetEnvironmentVariable($name, $environmentBackup[$name], 'Process')
    }
    $environmentBackup.Clear()
    if ($null -ne $secureKey) { $secureKey.Dispose() }
}
exit $exitCode
