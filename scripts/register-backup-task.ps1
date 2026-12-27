[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateNotNullOrEmpty()]
    [string]$OutputDirectory,
    [ValidateRange(0, 23)]
    [int]$Hour = 2,
    [ValidateRange(0, 59)]
    [int]$Minute = 0
)

$ErrorActionPreference = 'Stop'
$backupDirectory = [System.IO.Path]::GetFullPath($OutputDirectory)
if (-not $backupDirectory.StartsWith('\\')) {
    throw 'The scheduled backup destination must be a UNC network path (\\server\share\folder).'
}
if (-not (Test-Path -LiteralPath $backupDirectory -PathType Container)) {
    throw "The backup destination is not available to this user: $backupDirectory"
}

$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$backupScript = Join-Path $PSScriptRoot 'backup-postgres.ps1'
$powershellPath = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
$currentUser = [Security.Principal.WindowsIdentity]::GetCurrent().Name
$brandName = 'N' + [char]0x00F6 + 'ron'
$taskName = "$brandName PostgreSQL Backup"
$arguments = '-NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "{0}" -OutputDirectory "{1}"' -f `
    $backupScript, $backupDirectory
$action = New-ScheduledTaskAction `
    -Execute $powershellPath `
    -Argument $arguments `
    -WorkingDirectory $projectRoot
$runAt = (Get-Date).Date.AddHours($Hour).AddMinutes($Minute)
$trigger = New-ScheduledTaskTrigger -Daily -At $runAt
$principal = New-ScheduledTaskPrincipal `
    -UserId $currentUser `
    -LogonType Interactive `
    -RunLevel Limited
$settings = New-ScheduledTaskSettingsSet `
    -StartWhenAvailable `
    -RestartCount 3 `
    -RestartInterval (New-TimeSpan -Minutes 5) `
    -ExecutionTimeLimit ([TimeSpan]::Zero) `
    -MultipleInstances IgnoreNew

Register-ScheduledTask `
    -TaskName $taskName `
    -Action $action `
    -Trigger $trigger `
    -Principal $principal `
    -Settings $settings `
    -Description ("Creates a daily {0} PostgreSQL backup on the configured network share." -f $brandName) `
    -Force | Out-Null

Write-Output "Registered daily backup task '$taskName' for $currentUser at $($runAt.ToString('HH:mm'))."
Write-Output 'The current user must be signed in and Docker Desktop must be running; missed runs start at the next sign-in.'
Write-Output "Destination: $backupDirectory"
