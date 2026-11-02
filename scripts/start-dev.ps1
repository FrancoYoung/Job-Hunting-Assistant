param(
    [ValidateSet('local', 'mysql')]
    [string]$Profile,
    [ValidateRange(5, 600)]
    [int]$TimeoutSeconds = 120
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'dev-processes.ps1')
$operationLock = $null
$started = @()
$oldJavaHome = $env:JAVA_HOME
$state = $null
$loadedEnvironment = @{}

try {
    $loadedEnvironment = Import-DevEnvironment (Join-Path $devRepoRoot '.env')
    $Profile = Resolve-DevProfile $Profile
    Write-Host "Starting profile: $Profile"
    $operationLock = Enter-DevLock
    $previous = Read-DevState
    if ($previous) {
        $alive = @($previous.Processes | Where-Object { Get-OwnedDevProcess $_ })
        if ($alive.Count -eq 2) {
            if ($previous.Profile -ne $Profile) { throw 'Already running with another profile. Run stop-dev.ps1 first.' }
            Wait-DevReady ($alive | Where-Object Name -eq 'Backend') 'http://127.0.0.1:8080/api/health' 5 -Backend
            Wait-DevReady ($alive | Where-Object Name -eq 'Frontend') 'http://127.0.0.1:5173' 5
            Write-Host 'Already running. Frontend: http://127.0.0.1:5173  Backend: http://127.0.0.1:8080'
            exit 0
        }
        # Recover a partial previous start, but only for recorded and verified processes.
        Stop-OwnedDevProcesses $previous.Processes
        Remove-Item -LiteralPath $devStatePath
    }
    $occupied = @([Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners() |
        Where-Object { $_.Port -in @(5173, 8080) } | Select-Object -ExpandProperty Port -Unique)
    if ($occupied.Count) { throw "Port(s) $($occupied -join ', ') are occupied by unmanaged processes. Stop them in their original terminal; this script will not kill them." }

    $node = (Get-Command node.exe -ErrorAction Stop).Source
    $npm = (Get-Command npm.cmd -ErrorAction Stop).Source
    $nodeVersion = [version]((& $node --version).TrimStart('v'))
    if ($nodeVersion -lt [version]'22.12.0') { throw 'Node.js 22.12 or newer is required.' }
    if (-not $env:JAVA_HOME) {
        $compiler = (Get-Command javac.exe -ErrorAction Stop).Source
        $env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent $compiler)
    }
    $java = Join-Path $env:JAVA_HOME 'bin/java.exe'
    if (-not (Test-Path -LiteralPath $java) -or -not (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin/javac.exe'))) {
        throw 'JAVA_HOME must point to a JDK installation containing java.exe and javac.exe.'
    }
    $compilerVersion = & (Join-Path $env:JAVA_HOME 'bin/javac.exe') -version 2>&1 | Out-String
    if ($compilerVersion -notmatch 'javac (\d+)' -or [int]$Matches[1] -lt 21) { throw 'JDK 21 or newer is required.' }
    if ($Profile -eq 'mysql' -and -not $env:DB_PASSWORD) { throw 'MySQL mode requires DB_PASSWORD. See README for database setup.' }

    $frontend = Join-Path $devRepoRoot 'frontend'
    $lockFile = Join-Path $frontend 'package-lock.json'
    if (-not (Test-Path -LiteralPath $lockFile)) { throw 'Missing frontend/package-lock.json. Ask A to restore the dependency lock.' }
    $fingerprint = (Get-FileHash -LiteralPath $lockFile -Algorithm SHA256).Hash + ':' +
        (Get-FileHash -LiteralPath (Join-Path $frontend 'package.json') -Algorithm SHA256).Hash
    $stamp = Join-Path $devRuntime 'frontend-dependencies.sha256'
    $install = -not (Test-Path -LiteralPath $stamp)
    if (-not $install) { $install = (Get-Content -LiteralPath $stamp -Raw).Trim() -ne $fingerprint }
    if (-not $install) {
        $dependencyExit = Invoke-DevCommand $npm @('--prefix', $frontend, 'ls', '--all', '--parseable') (Join-Path $devRuntime 'dependency-check.log')
        $install = $dependencyExit -ne 0 -or -not (Test-Path -LiteralPath (Join-Path $frontend 'node_modules/vite/bin/vite.js'))
    }
    if ($install) {
        Write-Host "Installing frontend dependencies with npm ci... Log: $devRuntime/npm-install.log"
        $installExit = Invoke-DevCommand $npm @('--prefix', $frontend, 'ci', '--include=dev', '--no-fund', '--no-audit', '--cache', (Join-Path $devRepoRoot '.cache/npm')) (Join-Path $devRuntime 'npm-install.log')
        if ($installExit -ne 0) { throw "npm ci failed. See $devRuntime/npm-install.log" }
        Set-Content -LiteralPath $stamp -Value $fingerprint -Encoding ASCII
    } else { Write-Host 'Frontend dependencies are up to date.' }

    Write-Host "Preparing backend and downloading missing Maven dependencies... Log: $devRuntime/maven-build.log"
    Push-Location (Join-Path $devRepoRoot 'backend')
    try {
        $buildExit = Invoke-DevCommand '.\mvnw.cmd' @('-B', '-ntp', '-DskipTests', 'package') (Join-Path $devRuntime 'maven-build.log')
        if ($buildExit -ne 0) { throw "Backend build failed. See $devRuntime/maven-build.log" }
    } finally { Pop-Location }
    [xml]$pom = Get-Content -LiteralPath (Join-Path $devRepoRoot 'backend/pom.xml') -Raw
    $jarName = [string]$pom.project.build.finalName
    if (-not $jarName) { $jarName = [string]$pom.project.artifactId + '-' + [string]$pom.project.version }
    $jar = Join-Path $devRepoRoot "backend/target/$jarName.jar"
    if (-not (Test-Path -LiteralPath $jar)) { throw "Built JAR not found: $jar" }

    $state = [pscustomobject]@{ Schema = 1; RepositoryRoot = $devRepoRoot; Profile = $Profile; Processes = @() }
    Save-DevState $state
    $socketDirectory = Join-Path $devRepoRoot '.cache/java-sockets'
    New-Item -ItemType Directory -Force -Path $socketDirectory | Out-Null
    $backend = Start-OwnedDevProcess 'Backend' $java @(
        "-Djdk.net.unixdomain.tmpdir=$socketDirectory", "-Djobassistant.managedRoot=$devRepoRoot",
        '-jar', $jar, "--spring.profiles.active=$Profile", '--server.address=127.0.0.1', '--server.port=8080'
    ) $devRepoRoot
    $started += $backend
    $state.Processes = $started
    Save-DevState $state
    Write-Host 'Waiting for backend...'
    Wait-DevReady $backend 'http://127.0.0.1:8080/api/health' $TimeoutSeconds -Backend

    $front = Start-OwnedDevProcess 'Frontend' $node @(
        (Join-Path $frontend 'node_modules/vite/bin/vite.js'), '--host', '127.0.0.1', '--port', '5173', '--strictPort'
    ) $frontend
    $started += $front
    $state.Processes = $started
    Save-DevState $state
    Write-Host 'Waiting for frontend...'
    Wait-DevReady $front 'http://127.0.0.1:5173' $TimeoutSeconds
    Write-Host "Started successfully.`nFrontend: http://127.0.0.1:5173`nBackend:  http://127.0.0.1:8080`nLogs: $devRuntime`nStop: .\scripts\stop-dev.ps1"
} catch {
    $reason = $_.Exception.Message
    if ($started.Count) {
        try {
            Stop-OwnedDevProcesses $started
            Remove-Item -LiteralPath $devStatePath -ErrorAction SilentlyContinue
        } catch { Write-Warning "Cleanup incomplete; process record retained. $($_.Exception.Message)" }
    }
    Write-Error $reason -ErrorAction Continue
    exit 1
} finally {
    Restore-DevEnvironment $loadedEnvironment
    $env:JAVA_HOME = $oldJavaHome
    if ($operationLock) { $operationLock.Dispose() }
}
