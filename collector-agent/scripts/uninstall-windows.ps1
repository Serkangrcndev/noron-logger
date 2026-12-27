$ErrorActionPreference = 'Stop'
$brandName = 'N' + [char]0x00F6 + 'ron'
$taskNames = @("$brandName Collector", 'NEXMON Collector')
foreach ($taskName in $taskNames) {
    $task = Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue
    if ($null -ne $task) {
        Stop-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue
        Unregister-ScheduledTask -TaskName $taskName -Confirm:$false
        Write-Output "Removed scheduled task: $taskName"
    }
}

Write-Output 'Installed files, logs, and per-user agent tokens were left untouched.'
