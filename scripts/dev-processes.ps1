# Shared Windows process lifecycle helpers. Owned by A; not a standalone command.
$ErrorActionPreference = 'Stop'
$devRepoRoot = [IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
$devRuntime = Join-Path $devRepoRoot '.cache/dev-runtime'
$devStatePath = Join-Path $devRuntime 'processes.json'

function Import-DevEnvironment([string]$Path) {
    # Parse data only: no Invoke-Expression, substitutions, or output of credentials.
    $loaded = @{}
    if (-not (Test-Path -LiteralPath $Path)) { return $loaded }
    $allowed = @('DB_URL', 'DB_USER', 'DB_PASSWORD', 'SPRING_PROFILES_ACTIVE',
        'DEEPSEEK_API_KEY', 'DEEPSEEK_MODEL', 'DEEPSEEK_BASE_URL', 'RESUME_PDF_FONT',
        'JOBS_AI_ENDPOINT', 'JOBS_AI_MODEL', 'JOBS_AI_KEY', 'JOBS_RECRUITMENT_SOURCE', 'JOBS_RECRUITMENT_ENDPOINT',
        'JOBS_CAMPUS_BOOTSTRAP', 'SESSION_COOKIE_SECURE')
    $values = @{}
    $lineNumber = 0
    foreach ($line in Get-Content -LiteralPath $Path -Encoding UTF8) {
        $lineNumber++
        if ([string]::IsNullOrWhiteSpace($line) -or $line.TrimStart().StartsWith('#')) { continue }
        if ($line -notmatch '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$') { throw "Invalid .env assignment on line $lineNumber. Use KEY=value." }
        $key = $Matches[1]
        if ($key -notin $allowed) { continue }
        $value = $Matches[2]
        if ($value.StartsWith('"') -or $value.StartsWith("'")) {
            if ($value.Length -lt 2 -or $value[$value.Length - 1] -ne $value[0]) { throw "Unclosed .env quote on line $lineNumber." }
            $value = $value.Substring(1, $value.Length - 2)
        }
        $values[$key] = $value
    }
    foreach ($key in $values.Keys) {
        $existing = [Environment]::GetEnvironmentVariable($key, 'Process')
        if ([string]::IsNullOrEmpty($existing)) {
            $loaded[$key] = $existing
            [Environment]::SetEnvironmentVariable($key, $values[$key], 'Process')
        }
    }
    return $loaded
}

function Restore-DevEnvironment([hashtable]$Loaded) {
    foreach ($key in $Loaded.Keys) { [Environment]::SetEnvironmentVariable($key, $Loaded[$key], 'Process') }
}

function Resolve-DevProfile([string]$ExplicitProfile) {
    if ($ExplicitProfile) { return $ExplicitProfile }
    $configured = [Environment]::GetEnvironmentVariable('SPRING_PROFILES_ACTIVE', 'Process')
    if ([string]::IsNullOrWhiteSpace($configured)) { return 'local' }
    if ($configured -notin @('local', 'mysql')) { throw 'SPRING_PROFILES_ACTIVE must be local or mysql for the development launcher; alternatively pass -Profile explicitly.' }
    return $configured
}

function Invoke-DevCommand([string]$Executable, [string[]]$Arguments, [string]$LogFile) {
    # Windows PowerShell 5 turns native stderr (including npm notices) into errors.
    # Preserve the log, but use the actual exit code to judge command success.
    $savedPreference = $ErrorActionPreference
    try {
        Get-Command $Executable -ErrorAction Stop | Out-Null
        $ErrorActionPreference = 'Continue'
        & $Executable @Arguments *> $LogFile
        return $LASTEXITCODE
    } finally { $ErrorActionPreference = $savedPreference }
}

function Enter-DevLock {
    New-Item -ItemType Directory -Force -Path $devRuntime | Out-Null
    try {
        return [IO.File]::Open((Join-Path $devRuntime 'operation.lock'), 'OpenOrCreate', 'ReadWrite', 'None')
    } catch {
        throw 'Another start/stop operation is running. Wait for it to finish.'
    }
}

function Read-DevState {
    if (-not (Test-Path -LiteralPath $devStatePath)) { return $null }
    try { $state = Get-Content -LiteralPath $devStatePath -Raw | ConvertFrom-Json }
    catch { throw "Cannot read $devStatePath. Check the record before managing processes." }
    if ($state.Schema -ne 1 -or $state.RepositoryRoot -ne $devRepoRoot) {
        throw 'Process record does not belong to this checkout. No process will be stopped.'
    }
    return $state
}

function Save-DevState($State) {
    # Every reader/writer holds the same exclusive lock.
    $State | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $devStatePath -Encoding UTF8
}

function Get-OwnedDevProcess($Record) {
    $process = Get-Process -Id $Record.ProcessId -ErrorAction SilentlyContinue
    if (-not $process) { return $null }
    # A process can exit between discovery and metadata lookup (notably just after taskkill).
    try { $observedStart = $process.StartTime; $observedPath = $process.Path } catch { return $null }
    if ($null -eq $observedStart -or [string]::IsNullOrWhiteSpace($observedPath)) { return $null }
    # A PID can be reused. Never stop a process on the strength of a PID alone.
    if ([string]$observedStart.ToUniversalTime().Ticks -ne [string]$Record.StartTimeTicks -or
        $observedPath -ne $Record.ExecutablePath) { return $null }
    $details = Get-CimInstance Win32_Process -Filter "ProcessId = $($process.Id)"
    if (-not $details -or $details.CommandLine -cne $Record.CommandLine) { return $null }
    $expected = if ($Record.Name -eq 'Backend') {
        '-Djobassistant.managedRoot=' + $devRepoRoot
    } elseif ($Record.Name -eq 'Frontend') {
        Join-Path $devRepoRoot 'frontend/node_modules/vite/bin/vite.js'
    } else { throw 'Unknown component in process record.' }
    if (-not $details.CommandLine.Contains($expected)) {
        throw "Refusing to manage $($Record.Name): command does not identify this checkout."
    }
    return $process
}

function Stop-OwnedDevProcesses($Records) {
    $failures = @()
    # Stop frontend before backend. taskkill targets only the verified process tree.
    foreach ($record in @($Records | Sort-Object Name -Descending)) {
        try {
            $process = Get-OwnedDevProcess $record
            if (-not $process) {
                Write-Host "$($record.Name): already stopped or stale PID; no process killed."
                continue
            }
            & taskkill.exe /PID $process.Id /T /F 2>&1 | Out-Null
            if ((Get-OwnedDevProcess $record)) { throw 'Process is still running after taskkill.' }
            Write-Host "$($record.Name): stopped."
        } catch { $failures += "$($record.Name): $($_.Exception.Message)" }
    }
    if ($failures.Count) { throw ($failures -join "`n") }
}

function Start-OwnedDevProcess([string]$Name, [string]$Executable, [string[]]$Arguments, [string]$Directory) {
    # All arguments are script-owned paths or validated parameters, never shell expressions.
    $quoted = @($Arguments | ForEach-Object { '"' + ($_ -replace '(\\+)$', '$1$1').Replace('"', '\"') + '"' })
    $process = Start-Process -FilePath $Executable -ArgumentList ($quoted -join ' ') -WorkingDirectory $Directory `
        -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $devRuntime "$Name.out.log") `
        -RedirectStandardError (Join-Path $devRuntime "$Name.err.log")
    try {
        $details = Get-CimInstance Win32_Process -Filter "ProcessId = $($process.Id)"
        if (-not $details -or $process.HasExited) { throw "$Name exited during startup. See $devRuntime." }
        return [pscustomobject]@{
            Name = $Name
            ProcessId = $process.Id
            StartTimeTicks = [string]$process.StartTime.ToUniversalTime().Ticks
            ExecutablePath = $process.Path
            CommandLine = $details.CommandLine
        }
    } catch {
        if (-not $process.HasExited) { $process.Kill() }
        throw
    }
}

function Wait-DevReady($Record, [string]$Url, [int]$TimeoutSeconds, [switch]$Backend) {
    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    while ([DateTime]::UtcNow -lt $deadline) {
        if (-not (Get-OwnedDevProcess $Record)) { throw "$($Record.Name) exited. See $devRuntime." }
        try {
            if ($Backend) {
                $body = Invoke-RestMethod -Uri $Url -TimeoutSec 2
                if ($body.code -eq 'OK' -and $body.data.status -eq 'UP') { return }
            } else {
                $response = Invoke-WebRequest -Uri $Url -UseBasicParsing -TimeoutSec 2
                if ($response.StatusCode -eq 200) { return }
            }
        } catch { } # Retry connection failures while the owned process is alive.
        Start-Sleep -Milliseconds 400
    }
    throw "$($Record.Name) was not ready after $TimeoutSeconds seconds. See $devRuntime."
}
