[CmdletBinding()]
param(
    [string]$ApiUrl,
    [string]$Hostname,
    [ValidateRange(5, 3600)]
    [int]$CollectionIntervalSeconds = 5
)

$ErrorActionPreference = 'Stop'
$brandName = 'N' + [char]0x00F6 + 'ron'
$taskName = "$brandName Collector"
$legacyTaskName = 'NEXMON Collector'
$jarSource = Join-Path $PSScriptRoot '..\target\noron-collector-agent-0.1.0.jar'
$installDirectory = Join-Path $env:LOCALAPPDATA "Programs\$brandName\Collector"
$dataDirectory = Join-Path $env:LOCALAPPDATA "$brandName\Collector"
$legacyDataDirectory = Join-Path $env:LOCALAPPDATA 'NEXMON\Collector'
$legacyInstallDirectory = Join-Path $env:LOCALAPPDATA 'Programs\NEXMON\Collector'
$installedJar = Join-Path $installDirectory 'collector-agent.jar'
$runnerSource = Join-Path $PSScriptRoot 'run-agent.ps1'
$runnerPath = Join-Path $installDirectory 'run-agent.ps1'
$configPath = Join-Path $dataDirectory 'config.json'
$tokenPath = Join-Path $dataDirectory 'agent-token'
$logPath = Join-Path $dataDirectory 'collector.log'
$legacyUserTokenPath = Join-Path $env:USERPROFILE '.nexmon\agent-token'
$legacyConfiguration = $null
$legacyConfigPath = Join-Path $legacyDataDirectory 'config.json'
if (Test-Path -LiteralPath $legacyConfigPath -PathType Leaf) {
    try {
        $legacyConfiguration = Get-Content -LiteralPath $legacyConfigPath -Raw | ConvertFrom-Json
    }
    catch {
        throw "The previous NEXMON Collector configuration could not be read: $($_.Exception.Message)"
    }
}
$legacyJarPath = if ($legacyConfiguration -and -not [string]::IsNullOrWhiteSpace([string]$legacyConfiguration.jarPath)) {
    [string]$legacyConfiguration.jarPath
} else {
    Join-Path $legacyInstallDirectory 'collector-agent.jar'
}

if (-not (Test-Path -LiteralPath $jarSource -PathType Leaf)) {
    throw 'Collector JAR not found. Build it first with mvn package from collector-agent.'
}
if (-not (Test-Path -LiteralPath $runnerSource -PathType Leaf)) {
    throw "Task runner script was not found: $runnerSource"
}

if ([string]::IsNullOrWhiteSpace($ApiUrl)) {
    $ApiUrl = $env:NORON_API_URL
}
if ([string]::IsNullOrWhiteSpace($ApiUrl)) {
    $ApiUrl = $env:NEXMON_API_URL
}
if ([string]::IsNullOrWhiteSpace($ApiUrl) -and $legacyConfiguration) {
    $ApiUrl = [string]$legacyConfiguration.apiUrl
}
if ([string]::IsNullOrWhiteSpace($ApiUrl)) {
    $ApiUrl = 'http://127.0.0.1:5173'
}
if ([string]::IsNullOrWhiteSpace($Hostname)) {
    $Hostname = $env:NORON_HOSTNAME
}
if ([string]::IsNullOrWhiteSpace($Hostname)) {
    $Hostname = $env:NEXMON_HOSTNAME
}
if ([string]::IsNullOrWhiteSpace($Hostname) -and $legacyConfiguration) {
    $Hostname = [string]$legacyConfiguration.hostname
}
if (-not $PSBoundParameters.ContainsKey('CollectionIntervalSeconds') -and
    $legacyConfiguration -and $legacyConfiguration.collectionIntervalSeconds) {
    $CollectionIntervalSeconds = [int]$legacyConfiguration.collectionIntervalSeconds
}
$enrollmentToken = $env:NORON_ENROLLMENT_TOKEN
if ([string]::IsNullOrWhiteSpace($enrollmentToken)) {
    $enrollmentToken = $env:NEXMON_ENROLLMENT_TOKEN
}

$javaCommand = Get-Command java.exe -ErrorAction Stop | Select-Object -First 1
$javaPath = $javaCommand.Source
$versionProcessInfo = New-Object System.Diagnostics.ProcessStartInfo
$versionProcessInfo.FileName = $javaPath
$versionProcessInfo.Arguments = '-version'
$versionProcessInfo.UseShellExecute = $false
$versionProcessInfo.RedirectStandardOutput = $true
$versionProcessInfo.RedirectStandardError = $true
$versionProcess = New-Object System.Diagnostics.Process
$versionProcess.StartInfo = $versionProcessInfo
if (-not $versionProcess.Start()) {
    throw 'Could not start the Java runtime.'
}
$javaVersion = $versionProcess.StandardOutput.ReadToEnd() + $versionProcess.StandardError.ReadToEnd()
$versionProcess.WaitForExit()
if ($versionProcess.ExitCode -ne 0 -or $javaVersion -notmatch 'version "(\d+)') {
    throw 'Could not determine the Java runtime version.'
}
if ([int]$Matches[1] -lt 25) {
    throw "$brandName Collector requires Java 25 or newer."
}

New-Item -ItemType Directory -Path $installDirectory -Force | Out-Null
New-Item -ItemType Directory -Path $dataDirectory -Force | Out-Null
if (Test-Path -LiteralPath $legacyDataDirectory -PathType Container) {
    Get-ChildItem -LiteralPath $legacyDataDirectory -File | ForEach-Object {
        $destination = Join-Path $dataDirectory $_.Name
        if (-not (Test-Path -LiteralPath $destination)) {
            Copy-Item -LiteralPath $_.FullName -Destination $destination
        }
    }
}
Copy-Item -LiteralPath $jarSource -Destination $installedJar -Force
Copy-Item -LiteralPath $runnerSource -Destination $runnerPath -Force
if (-not (Test-Path -LiteralPath $tokenPath -PathType Leaf) -and
    (Test-Path -LiteralPath $legacyUserTokenPath -PathType Leaf)) {
    Copy-Item -LiteralPath $legacyUserTokenPath -Destination $tokenPath
}

$configuration = [ordered]@{
    apiUrl = $ApiUrl.Trim()
    hostname = if ([string]::IsNullOrWhiteSpace($Hostname)) { '' } else { $Hostname.Trim() }
    collectionIntervalSeconds = $CollectionIntervalSeconds
    javaPath = $javaPath
    jarPath = $installedJar
    tokenPath = $tokenPath
}
$configuration | ConvertTo-Json | Set-Content -LiteralPath $configPath -Encoding UTF8

$environmentNames = @(
    'NORON_API_URL',
    'NORON_HOSTNAME',
    'NORON_COLLECTION_INTERVAL_SECONDS',
    'NORON_AGENT_TOKEN_FILE',
    'NORON_ENROLLMENT_TOKEN',
    'NEXMON_API_URL',
    'NEXMON_HOSTNAME',
    'NEXMON_COLLECTION_INTERVAL_SECONDS',
    'NEXMON_AGENT_TOKEN_FILE',
    'NEXMON_ENROLLMENT_TOKEN'
)
$previousEnvironment = @{}
foreach ($name in $environmentNames) {
    $previousEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}

try {
    $env:NORON_API_URL = $configuration.apiUrl
    $env:NORON_HOSTNAME = $configuration.hostname
    $env:NORON_COLLECTION_INTERVAL_SECONDS = [string]$CollectionIntervalSeconds
    $env:NORON_AGENT_TOKEN_FILE = $tokenPath
    $env:NORON_ENROLLMENT_TOKEN = $enrollmentToken
    if (-not (Test-Path -LiteralPath $tokenPath -PathType Leaf) -and
        [string]::IsNullOrWhiteSpace($enrollmentToken)) {
        throw 'First registration needs NORON_ENROLLMENT_TOKEN in this PowerShell process. The token is not saved by the installer.'
    }

    & $javaPath -jar $installedJar --register-only
    if ($LASTEXITCODE -ne 0) {
        throw 'Collector registration failed; check the API URL and enrollment token, then retry.'
    }
}
finally {
    foreach ($name in $environmentNames) {
        [Environment]::SetEnvironmentVariable($name, $previousEnvironment[$name], 'Process')
    }
}

$currentUser = [Security.Principal.WindowsIdentity]::GetCurrent().Name
$powershellPath = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
if (-not (Test-Path -LiteralPath $powershellPath -PathType Leaf)) {
    throw "Windows PowerShell was not found: $powershellPath"
}
$taskAction = New-ScheduledTaskAction `
    -Execute $powershellPath `
    -Argument ('-NoProfile -ExecutionPolicy Bypass -File "{0}" -ConfigPath "{1}"' -f $runnerPath, $configPath) `
    -WorkingDirectory $installDirectory
$taskTrigger = New-ScheduledTaskTrigger -AtLogOn -User $currentUser
$taskPrincipal = New-ScheduledTaskPrincipal `
    -UserId $currentUser `
    -LogonType Interactive `
    -RunLevel Limited
$taskSettings = New-ScheduledTaskSettingsSet `
    -StartWhenAvailable `
    -RestartCount 3 `
    -RestartInterval (New-TimeSpan -Minutes 1) `
    -ExecutionTimeLimit ([TimeSpan]::Zero) `
    -MultipleInstances IgnoreNew `
    -AllowStartIfOnBatteries `
    -DontStopIfGoingOnBatteries

Register-ScheduledTask `
    -TaskName $taskName `
    -Action $taskAction `
    -Trigger $taskTrigger `
    -Principal $taskPrincipal `
    -Settings $taskSettings `
    -Description ("Collects {0} metrics and user-level Windows activity at logon." -f $brandName) `
    -Force | Out-Null

$legacyTask = Get-ScheduledTask -TaskName $legacyTaskName -ErrorAction SilentlyContinue
if ($legacyTask) {
    Stop-ScheduledTask -TaskName $legacyTaskName -ErrorAction SilentlyContinue
    Unregister-ScheduledTask -TaskName $legacyTaskName -Confirm:$false
}
$legacyCollectorProcesses = @(Get-CimInstance -ClassName Win32_Process -Filter "Name = 'java.exe' OR Name = 'javaw.exe'" |
    Where-Object { $_.CommandLine -and $_.CommandLine.Contains($legacyJarPath) })
foreach ($process in $legacyCollectorProcesses) {
    Stop-Process -Id ([int]$process.ProcessId) -Force
}
Start-ScheduledTask -TaskName $taskName

Write-Output "$brandName Collector is installed for $currentUser."
Write-Output "Task: $taskName"
Write-Output "Logs: $logPath"
