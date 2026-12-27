[CmdletBinding()]
param(
    [string]$OutputDirectory = (Join-Path $PSScriptRoot '..\backups')
)

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$backupDirectory = [System.IO.Path]::GetFullPath($OutputDirectory)
New-Item -ItemType Directory -Path $backupDirectory -Force | Out-Null

$timestamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
$backupPath = Join-Path $backupDirectory "noron-$timestamp.dump"
$partialPath = "$backupPath.partial"
$docker = Get-Command docker.exe -ErrorAction Stop

$startInfo = New-Object System.Diagnostics.ProcessStartInfo
$startInfo.FileName = $docker.Source
$startInfo.Arguments = 'compose exec -T postgres pg_dump -U noron -d noron -Fc'
$startInfo.WorkingDirectory = $projectRoot
$startInfo.UseShellExecute = $false
$startInfo.RedirectStandardOutput = $true
$startInfo.RedirectStandardError = $true

$process = New-Object System.Diagnostics.Process
$process.StartInfo = $startInfo
$processStarted = $false

try {
    if (-not $process.Start()) {
        throw 'Could not start Docker for the PostgreSQL backup.'
    }
    $processStarted = $true

    $standardError = $process.StandardError.ReadToEndAsync()
    $fileStream = [System.IO.File]::Create($partialPath)
    try {
        $process.StandardOutput.BaseStream.CopyTo($fileStream)
    }
    finally {
        $fileStream.Dispose()
    }

    $process.WaitForExit()
    $errorOutput = $standardError.GetAwaiter().GetResult()
    if ($process.ExitCode -ne 0) {
        throw ("PostgreSQL backup failed (exit code {0}). {1}" -f $process.ExitCode, $errorOutput.Trim())
    }
    if ((Get-Item -LiteralPath $partialPath).Length -eq 0) {
        throw 'PostgreSQL produced an empty backup.'
    }

    [System.IO.File]::Move($partialPath, $backupPath)
    Write-Output "Backup created: $backupPath"
}
catch {
    if ($processStarted -and -not $process.HasExited) {
        $process.Kill()
        $process.WaitForExit()
    }
    if (Test-Path -LiteralPath $partialPath) {
        Remove-Item -LiteralPath $partialPath -Force
    }
    throw
}
finally {
    $process.Dispose()
}
