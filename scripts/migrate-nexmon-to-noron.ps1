[CmdletBinding()]
param(
    [string]$SourceContainer = 'java-postgres-1',
    [string]$SourceVolume = 'java_nexmon-postgres',
    [string]$SourceComposeProject = 'java',
    [string]$TargetVolume = 'noron-postgres',
    [switch]$CompanyDeployment,
    [switch]$ConfirmLiveMigration
)

$ErrorActionPreference = 'Stop'
if (-not $ConfirmLiveMigration) {
    throw 'This operation stops the live stack. Rerun with -ConfirmLiveMigration after reviewing the migration steps.'
}
if ($SourceVolume -eq $TargetVolume) {
    throw 'Source and target PostgreSQL volumes must be different.'
}

$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$docker = Get-Command docker.exe -ErrorAction Stop
$legacyInitiallyRunning = @()
$legacyStopped = $false
$migrationContainer = 'noron-migration-' + [Guid]::NewGuid().ToString('N')
$migrationContainerStarted = $false
$composeArguments = @('compose', '-p', 'noron', '-f', 'compose.yaml')
if ($CompanyDeployment) {
    $composeArguments += @('-f', 'compose.company.yaml')
}

function Invoke-DockerSql {
    param(
        [Parameter(Mandatory = $true)][string]$Container,
        [Parameter(Mandatory = $true)][string]$User,
        [Parameter(Mandatory = $true)][string]$Database,
        [Parameter(Mandatory = $true)][string]$Sql
    )

    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $docker.Source
    $startInfo.Arguments = "exec -i $Container psql -X -v ON_ERROR_STOP=1 -U $User -d $Database"
    $startInfo.UseShellExecute = $false
    $startInfo.RedirectStandardInput = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true

    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = $startInfo
    try {
        if (-not $process.Start()) {
            throw 'Could not start psql in the temporary PostgreSQL container.'
        }
        $standardOutput = $process.StandardOutput.ReadToEndAsync()
        $standardError = $process.StandardError.ReadToEndAsync()
        $inputBytes = [System.Text.Encoding]::UTF8.GetBytes($Sql)
        $process.StandardInput.BaseStream.Write($inputBytes, 0, $inputBytes.Length)
        $process.StandardInput.Close()
        $process.WaitForExit()
        $output = $standardOutput.GetAwaiter().GetResult()
        $errorOutput = $standardError.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0) {
            throw ("PostgreSQL migration SQL failed (exit code {0}). {1}" -f $process.ExitCode, $errorOutput.Trim())
        }
        if (-not [string]::IsNullOrWhiteSpace($output)) {
            Write-Verbose $output.Trim()
        }
    }
    finally {
        $process.Dispose()
    }
}

function Get-TableCounts {
    param(
        [Parameter(Mandatory = $true)][string]$Container,
        [Parameter(Mandatory = $true)][string]$User,
        [Parameter(Mandatory = $true)][string]$Database
    )

    $tableOutput = & $docker.Source exec $Container psql -X -U $User -d $Database -Atc `
        "SELECT tablename FROM pg_tables WHERE schemaname = 'public' ORDER BY tablename"
    if ($LASTEXITCODE -ne 0) {
        throw "Could not list tables in database '$Database'."
    }

    $counts = [ordered]@{}
    foreach ($line in $tableOutput) {
        $table = $line.Trim()
        if ([string]::IsNullOrWhiteSpace($table)) {
            continue
        }
        if ($table -notmatch '^[a-z][a-z0-9_]*$') {
            throw "Unexpected PostgreSQL table name '$table'; refusing to interpolate it into a count query."
        }
        $countOutput = & $docker.Source exec $Container psql -X -U $User -d $Database -Atc `
            "SELECT count(*) FROM public.$table"
        if ($LASTEXITCODE -ne 0) {
            throw "Could not count rows in table '$table'."
        }
        $counts[$table] = $countOutput.Trim()
    }
    return [pscustomobject]@{
        Tables = @($counts.Keys)
        Counts = $counts
    }
}

function Assert-CountsMatch {
    param(
        [Parameter(Mandatory = $true)]$Expected,
        [Parameter(Mandatory = $true)]$Actual
    )

    if (($Expected.Tables -join '|') -ne ($Actual.Tables -join '|')) {
        throw 'The target database table list does not match the live source database.'
    }
    foreach ($table in $Expected.Tables) {
        if ($Expected.Counts[$table] -ne $Actual.Counts[$table]) {
            throw "The row count in table '$table' changed during migration."
        }
    }
}

function Stop-MigrationContainer {
    if ($script:migrationContainerStarted) {
        $containerIds = & $script:docker.Source ps -aq --filter "name=^$script:migrationContainer$"
        if ($LASTEXITCODE -eq 0 -and -not [string]::IsNullOrWhiteSpace(($containerIds -join '').Trim())) {
            $running = & $script:docker.Source inspect --format '{{.State.Running}}' $script:migrationContainer
            if ($LASTEXITCODE -eq 0 -and $running -eq 'true') {
                & $script:docker.Source stop --time 10 $script:migrationContainer | Out-Null
                if ($LASTEXITCODE -ne 0) {
                    Write-Warning 'The temporary PostgreSQL container did not stop cleanly.'
                }
            }
        }
        $script:migrationContainerStarted = $false
    }
}

Push-Location $projectRoot
try {
    $sourceLabelsJson = & $docker.Source inspect --format '{{json .Config.Labels}}' $SourceContainer
    if ($LASTEXITCODE -ne 0) {
        throw "Could not inspect Compose labels on source container '$SourceContainer'."
    }
    $sourceLabels = $sourceLabelsJson | ConvertFrom-Json
    if ($sourceLabels.'com.docker.compose.project' -ne $SourceComposeProject) {
        throw "Source container '$SourceContainer' is not part of Compose project '$SourceComposeProject'."
    }
    $mountInformation = & $docker.Source inspect --format `
        '{{range .Mounts}}{{.Name}}|{{.Destination}}{{println}}{{end}}' $SourceContainer
    if ($LASTEXITCODE -ne 0) {
        throw "Could not inspect mounts on source container '$SourceContainer'."
    }
    $databaseMount = $mountInformation | Where-Object { $_ -like '*|/var/lib/postgresql*' } | Select-Object -First 1
    $mountedVolume = if ($databaseMount) { ($databaseMount -split '\|', 2)[0] } else { '' }
    if ($mountedVolume.Trim() -ne $SourceVolume) {
        throw "Source container '$SourceContainer' is not using the expected volume '$SourceVolume'."
    }
    $targetContainers = & $docker.Source ps -a --filter 'label=com.docker.compose.project=noron' --format '{{.Names}}'
    if ($LASTEXITCODE -ne 0) {
        throw 'Could not inspect containers before migration.'
    }
    if (@($targetContainers | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }).Count -gt 0) {
        throw 'A Noron Compose project already exists; refusing to overwrite or mix it with this migration.'
    }

    $sourceMajorOutput = & $docker.Source exec $SourceContainer psql -X -U nexmon -d nexmon -Atc `
        'SELECT current_setting(''server_version_num'')'
    if ($LASTEXITCODE -ne 0 -or [int]$sourceMajorOutput.Trim() -lt 180000 -or [int]$sourceMajorOutput.Trim() -ge 190000) {
        throw 'The live database is not a reachable PostgreSQL 18 cluster; physical volume copying is unsafe.'
    }
    $composeConfigArguments = $composeArguments + @('config', '--quiet')
    & $docker.Source @composeConfigArguments
    if ($LASTEXITCODE -ne 0) {
        throw 'The Noron Compose configuration is invalid.'
    }
    $environmentArguments = $composeArguments + @('config', '--environment')
    $composeEnvironment = & $docker.Source @environmentArguments
    if ($LASTEXITCODE -ne 0) {
        throw 'Could not resolve the effective Compose environment for the new database.'
    }
    $resolvedEnvironment = @{}
    foreach ($line in $composeEnvironment) {
        $separator = $line.IndexOf('=')
        if ($separator -gt 0) {
            $resolvedEnvironment[$line.Substring(0, $separator)] = $line.Substring($separator + 1)
        }
    }
    $postgresPassword = $resolvedEnvironment['NORON_POSTGRES_PASSWORD']
    if ([string]::IsNullOrWhiteSpace($postgresPassword)) {
        $postgresPassword = $resolvedEnvironment['POSTGRES_PASSWORD']
    }
    if ([string]::IsNullOrWhiteSpace($postgresPassword)) {
        $postgresPassword = 'noron_local'
    }
    if ($postgresPassword.Contains("`r") -or $postgresPassword.Contains("`n")) {
        throw 'The resolved PostgreSQL password contains a newline; refusing to pass it to PostgreSQL.'
    }

    $brandDirectory = 'N' + [char]0x00F6 + 'ron'
    $backupDirectory = Join-Path (Join-Path $env:LOCALAPPDATA $brandDirectory) 'MigrationBackups'
    New-Item -ItemType Directory -Path $backupDirectory -Force | Out-Null
    $backupPath = Join-Path $backupDirectory ('nexmon-before-noron-{0}.dump' -f (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
    $temporaryBackupPath = '/tmp/' + [Guid]::NewGuid().ToString('N') + '.dump'
    & $docker.Source exec $SourceContainer pg_dump -U nexmon -d nexmon -Fc -f $temporaryBackupPath
    if ($LASTEXITCODE -ne 0) {
        throw 'Could not create a fresh backup of the live NEXMON database.'
    }
    try {
        & $docker.Source cp ($SourceContainer + ':' + $temporaryBackupPath) $backupPath | Out-Null
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $backupPath -PathType Leaf)) {
            throw 'Could not copy the fresh database backup to the migration backup folder.'
        }
    }
    finally {
        & $docker.Source exec $SourceContainer rm -f $temporaryBackupPath | Out-Null
    }
    if ((Get-Item -LiteralPath $backupPath).Length -eq 0) {
        throw 'The fresh database backup is empty.'
    }
    $restoreVerifier = Join-Path $projectRoot 'scripts\verify-postgres-restore.ps1'
    & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $restoreVerifier -BackupPath $backupPath
    if ($LASTEXITCODE -ne 0) {
        throw 'The fresh database backup failed isolated restore verification.'
    }

    $legacyInitiallyRunning = @(& $docker.Source ps --filter ("label=com.docker.compose.project={0}" -f $SourceComposeProject) --format '{{.Names}}')
    if ($LASTEXITCODE -ne 0 -or $legacyInitiallyRunning -notcontains $SourceContainer) {
        throw 'The source PostgreSQL container is not running as expected; refusing the live migration.'
    }

    $volumeNames = & $docker.Source volume ls --format '{{.Name}}'
    if ($LASTEXITCODE -ne 0) {
        throw 'Could not list Docker volumes before migration.'
    }
    $targetVolumeExists = @($volumeNames | Where-Object { $_ -eq $TargetVolume }).Count -gt 0
    if ($targetVolumeExists) {
        $targetVolumeContents = & $docker.Source run --rm --network none `
            --mount "type=volume,source=$TargetVolume,target=/target" alpine:3.20 `
            sh -ec 'find /target -mindepth 1 -maxdepth 1 -print -quit'
        if ($LASTEXITCODE -ne 0) {
            throw "Could not inspect target volume '$TargetVolume'."
        }
        if (-not [string]::IsNullOrWhiteSpace(($targetVolumeContents -join '').Trim())) {
            throw "Target volume '$TargetVolume' is not empty; refusing to overwrite it."
        }
    }

    $legacyStopped = $true
    $legacyApplicationContainers = @($legacyInitiallyRunning | Where-Object { $_ -ne $SourceContainer })
    if ($legacyApplicationContainers.Count -gt 0) {
        & $docker.Source stop --time 20 @legacyApplicationContainers | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw 'Could not stop every legacy application container cleanly.'
        }
    }
    $sourceCounts = Get-TableCounts -Container $SourceContainer -User 'nexmon' -Database 'nexmon'
    if ($sourceCounts.Tables.Count -eq 0) {
        throw 'The source database has no public tables; refusing to migrate an unexpected empty database.'
    }
    Write-Output "Verified backup: $backupPath"
    Write-Output ("Source database contains {0} public tables." -f $sourceCounts.Tables.Count)

    & $docker.Source stop --time 20 $SourceContainer | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw 'Could not stop the source PostgreSQL container cleanly.'
    }

    if (-not $targetVolumeExists) {
        & $docker.Source volume create `
            --label 'com.docker.compose.project=noron' `
            --label 'com.docker.compose.volume=noron-postgres' `
            $TargetVolume | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw "Could not create target volume '$TargetVolume'."
        }
    }
    $copyScript = 'set -eu; find /target -mindepth 1 -maxdepth 1 -exec false {} +; find /source -name PG_VERSION -type f -print -quit | grep -q .; cp -a /source/. /target/; find /target -name PG_VERSION -type f -print -quit | grep -q .'
    & $docker.Source run --rm --network none `
        --mount "type=volume,source=$SourceVolume,target=/source,readonly" `
        --mount "type=volume,source=$TargetVolume,target=/target" `
        alpine:3.20 sh -ec $copyScript
    if ($LASTEXITCODE -ne 0) {
        throw 'PostgreSQL volume copy failed; the untouched legacy volume remains available for rollback.'
    }

    & $docker.Source run --detach --rm --network none --name $migrationContainer `
        --mount "type=volume,source=$TargetVolume,target=/var/lib/postgresql" postgres:18-alpine | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw 'Could not start PostgreSQL against the copied Noron volume.'
    }
    $migrationContainerStarted = $true
    try {
        $databaseReady = $false
        for ($attempt = 0; $attempt -lt 60; $attempt++) {
            & $docker.Source exec $migrationContainer pg_isready -q *> $null
            if ($LASTEXITCODE -eq 0) {
                $databaseReady = $true
                break
            }
            Start-Sleep -Seconds 1
        }
        if (-not $databaseReady) {
            throw 'PostgreSQL did not become ready on the copied volume.'
        }

        $escapedPassword = $postgresPassword.Replace("'", "''")
        Invoke-DockerSql -Container $migrationContainer -User 'nexmon' -Database 'postgres' `
            -Sql 'CREATE ROLE noron_migration_admin WITH SUPERUSER LOGIN;'
        try {
            $migrationSql = "ALTER DATABASE nexmon RENAME TO noron;`nALTER ROLE nexmon RENAME TO noron;`nALTER ROLE noron PASSWORD '$escapedPassword';`n"
            Invoke-DockerSql -Container $migrationContainer -User 'noron_migration_admin' -Database 'postgres' -Sql $migrationSql
            Invoke-DockerSql -Container $migrationContainer -User 'noron' -Database 'noron' `
                -Sql 'DROP ROLE noron_migration_admin;'
        }
        catch {
            $targetRole = & $docker.Source exec $migrationContainer psql -X -U noron_migration_admin -d postgres -Atc `
                "SELECT rolname FROM pg_roles WHERE rolname = 'noron'"
            if ($LASTEXITCODE -eq 0 -and $targetRole -contains 'noron') {
                Invoke-DockerSql -Container $migrationContainer -User 'noron' -Database 'postgres' `
                    -Sql 'DROP ROLE IF EXISTS noron_migration_admin;'
            }
            else {
                Invoke-DockerSql -Container $migrationContainer -User 'nexmon' -Database 'postgres' `
                    -Sql 'DROP ROLE IF EXISTS noron_migration_admin;'
            }
            throw
        }

        $targetCounts = Get-TableCounts -Container $migrationContainer -User 'noron' -Database 'noron'
        Assert-CountsMatch -Expected $sourceCounts -Actual $targetCounts
    }
    finally {
        Stop-MigrationContainer
    }

    $upArguments = $composeArguments + @('up', '-d', '--build', '--wait', '--wait-timeout', '180')
    & $docker.Source @upArguments
    if ($LASTEXITCODE -ne 0) {
        throw 'The Noron Compose stack did not start healthy; the original containers and volume will be restored.'
    }

    $databaseArguments = $composeArguments + @('ps', '-q', 'postgres')
    $backendArguments = $composeArguments + @('ps', '-q', 'backend')
    $frontendArguments = $composeArguments + @('ps', '-q', 'frontend')
    $databaseContainer = (& $docker.Source @databaseArguments).Trim()
    $backendContainer = (& $docker.Source @backendArguments).Trim()
    $frontendContainer = (& $docker.Source @frontendArguments).Trim()
    if ([string]::IsNullOrWhiteSpace($databaseContainer) -or
        [string]::IsNullOrWhiteSpace($backendContainer) -or
        [string]::IsNullOrWhiteSpace($frontendContainer)) {
        throw 'One or more Noron service containers were not created.'
    }

    $databaseIdentity = & $docker.Source exec $databaseContainer psql -X -U noron -d noron -Atc `
        "SELECT current_database() || '|' || current_user"
    if ($LASTEXITCODE -ne 0 -or $databaseIdentity.Trim() -ne 'noron|noron') {
        throw 'The running Noron database identity did not verify.'
    }
    & $docker.Source exec $backendContainer curl --fail --silent --show-error --output /dev/null `
        http://127.0.0.1:8080/actuator/health/readiness
    if ($LASTEXITCODE -ne 0) {
        throw 'The Noron backend readiness endpoint did not pass.'
    }
    Write-Output 'Migration succeeded: all table row counts matched before startup, and Noron services are healthy.'
    Write-Output "Legacy containers and volume '$SourceVolume' were retained, stopped, for rollback."
}
catch {
    Stop-MigrationContainer
    if ($legacyStopped) {
        $newProjectContainers = @(& $docker.Source ps --filter 'label=com.docker.compose.project=noron' --format '{{.Names}}')
        if ($LASTEXITCODE -eq 0 -and $newProjectContainers.Count -gt 0) {
            & $docker.Source stop --time 20 @newProjectContainers | Out-Null
        }
        foreach ($container in $legacyInitiallyRunning) {
            $running = & $docker.Source inspect --format '{{.State.Running}}' $container 2>$null
            if ($LASTEXITCODE -eq 0 -and $running -eq 'true') {
                continue
            }
            & $docker.Source start $container | Out-Null
            if ($LASTEXITCODE -ne 0) {
                Write-Warning "Could not restart legacy container '$container'; the original volume remains intact."
            }
        }
    }
    throw
}
finally {
    Stop-MigrationContainer
    Pop-Location
}
