[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateNotNullOrEmpty()]
    [string]$BackupPath
)

$ErrorActionPreference = 'Stop'
$backup = (Resolve-Path -LiteralPath $BackupPath).Path
if (-not (Test-Path -LiteralPath $backup -PathType Leaf)) {
    throw "Backup file not found: $BackupPath"
}

$docker = Get-Command docker.exe -ErrorAction Stop
$containerName = 'noron-restore-' + [Guid]::NewGuid().ToString('N')
$temporaryPassword = [Guid]::NewGuid().ToString('N')
$containerStarted = $false

try {
    & $docker.Source run --detach --rm --network none --name $containerName `
        -e "POSTGRES_PASSWORD=$temporaryPassword" postgres:18-alpine | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw 'Could not start the isolated PostgreSQL restore container.'
    }
    $containerStarted = $true

    $ready = $false
    for ($attempt = 0; $attempt -lt 60; $attempt++) {
        & $docker.Source exec $containerName pg_isready -U postgres -d postgres *> $null
        if ($LASTEXITCODE -eq 0) {
            $ready = $true
            break
        }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) {
        throw 'The isolated PostgreSQL restore container did not become ready.'
    }

    $restoreInfo = New-Object System.Diagnostics.ProcessStartInfo
    $restoreInfo.FileName = $docker.Source
    $restoreInfo.Arguments = "exec -i $containerName pg_restore -U postgres -d postgres --no-owner --no-acl --exit-on-error"
    $restoreInfo.UseShellExecute = $false
    $restoreInfo.RedirectStandardInput = $true
    $restoreInfo.RedirectStandardError = $true

    $restoreProcess = New-Object System.Diagnostics.Process
    $restoreProcess.StartInfo = $restoreInfo
    try {
        if (-not $restoreProcess.Start()) {
            throw 'Could not start pg_restore in the isolated container.'
        }
        $errorOutput = $restoreProcess.StandardError.ReadToEndAsync()
        $fileStream = [System.IO.File]::OpenRead($backup)
        try {
            $fileStream.CopyTo($restoreProcess.StandardInput.BaseStream)
        }
        finally {
            $fileStream.Dispose()
            $restoreProcess.StandardInput.Close()
        }
        $restoreProcess.WaitForExit()
        $restoreError = $errorOutput.GetAwaiter().GetResult()
        if ($restoreProcess.ExitCode -ne 0) {
            throw ("Restore verification failed (exit code {0}). {1}" -f $restoreProcess.ExitCode, $restoreError.Trim())
        }
    }
    finally {
        $restoreProcess.Dispose()
    }

    $tableCount = & $docker.Source exec $containerName psql -U postgres -d postgres -Atc `
        "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name IN ('users', 'metric_samples', 'log_entries')"
    if ($LASTEXITCODE -ne 0 -or [int]$tableCount -ne 3) {
        throw 'Restore completed but expected Noron tables were not found in the isolated database.'
    }

    Write-Output 'Restore verification passed: users, metric_samples, and log_entries were restored.'
}
finally {
    if ($containerStarted) {
        $running = & $docker.Source inspect --format '{{.State.Running}}' $containerName 2>$null
        if ($LASTEXITCODE -eq 0 -and $running -eq 'true') {
            & $docker.Source stop --time 5 $containerName | Out-Null
        }
    }
}
