[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$ConfigPath
)

$ErrorActionPreference = 'Stop'
$logPath = Join-Path (Split-Path -Parent $ConfigPath) 'collector.log'

function Write-AgentLogLine {
    param([string]$Line)

    if ((Test-Path -LiteralPath $logPath -PathType Leaf) -and
        (Get-Item -LiteralPath $logPath).Length -ge 5MB) {
        $previousLog = "$logPath.1"
        if (Test-Path -LiteralPath $previousLog -PathType Leaf) {
            Remove-Item -LiteralPath $previousLog -Force
        }
        Move-Item -LiteralPath $logPath -Destination $previousLog
    }

    Add-Content -LiteralPath $logPath -Value ('{0} {1}' -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'), $Line) -Encoding UTF8
}

try {
    $configuration = Get-Content -LiteralPath $ConfigPath -Raw | ConvertFrom-Json
    $env:NORON_API_URL = [string]$configuration.apiUrl
    $env:NORON_HOSTNAME = [string]$configuration.hostname
    $env:NORON_COLLECTION_INTERVAL_SECONDS = [string]$configuration.collectionIntervalSeconds
    $env:NORON_AGENT_TOKEN_FILE = [string]$configuration.tokenPath
    Remove-Item Env:\NORON_ENROLLMENT_TOKEN -ErrorAction SilentlyContinue
    Remove-Item Env:\NEXMON_ENROLLMENT_TOKEN -ErrorAction SilentlyContinue

    $previousErrorActionPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        & ([string]$configuration.javaPath) -jar ([string]$configuration.jarPath) 2>&1 |
            ForEach-Object { Write-AgentLogLine ([string]$_) }
        $collectorExitCode = $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    exit $collectorExitCode
}
catch {
    Write-AgentLogLine "Collector launcher failed: $($_.Exception.Message)"
    exit 1
}
