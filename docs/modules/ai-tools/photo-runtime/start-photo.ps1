param([ValidateRange(5, 180)][int]$TimeoutSeconds = 90)
$ErrorActionPreference = 'Stop'
$photoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../..'))
$runtime = Join-Path $photoRoot '.cache/photo-runtime'
$statePath = Join-Path $runtime 'process.json'
$python = Join-Path $photoRoot '.tools/photo-venv/Scripts/python.exe'
$engineDirectory = Join-Path $photoRoot '.tools/HivisionIDPhotos'
New-Item -ItemType Directory -Force -Path $runtime | Out-Null
$operationLock = [IO.File]::Open((Join-Path $runtime 'operation.lock'), 'OpenOrCreate', 'ReadWrite', 'None')
$started = $null
try {
    if (Test-Path -LiteralPath $statePath) {
        $state = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
        $existing = Get-Process -Id $state.ProcessId -ErrorAction SilentlyContinue
        $details = Get-CimInstance Win32_Process -Filter "ProcessId = $($state.ProcessId)"
        if ($existing -and $existing.Path -eq $python -and $state.RepositoryRoot -eq $photoRoot -and
            [string]$existing.StartTime.ToUniversalTime().Ticks -eq $state.StartTimeTicks -and $details.CommandLine -eq $state.CommandLine) {
            $response = Invoke-WebRequest -Uri 'http://127.0.0.1:8081/openapi.json' -UseBasicParsing -TimeoutSec 5
            if ($response.StatusCode -eq 200) { Write-Host 'Photo engine already running: http://127.0.0.1:8081'; return }
            throw 'Recorded photo engine is alive but not healthy; inspect logs before restarting.'
        }
        Remove-Item -LiteralPath $statePath
    }
    $listeners = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
    if (@($listeners | Where-Object Port -eq 8081).Count) { throw 'Port 8081 is occupied by an unmanaged process. No process has been stopped.' }
    if (-not (Test-Path -LiteralPath $python)) { throw 'Run setup-photo.ps1 first: missing local Python environment.' }
    if (-not (Test-Path -LiteralPath (Join-Path $engineDirectory 'hivision/creator/weights/modnet_photographic_portrait_matting.onnx'))) {
        throw 'Run setup-photo.ps1 first: missing MODNet model.'
    }
    $started = Start-Process -FilePath $python -ArgumentList "-m uvicorn photo_engine:app --app-dir `"$PSScriptRoot`" --host 127.0.0.1 --port 8081 --workers 1 --http h11 --no-access-log" `
        -WorkingDirectory $engineDirectory -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $runtime 'engine.out.log') -RedirectStandardError (Join-Path $runtime 'engine.err.log')
    $details = Get-CimInstance Win32_Process -Filter "ProcessId = $($started.Id)"
    if (-not $details -or $started.HasExited) { throw 'Photo engine exited during startup.' }
    [pscustomobject]@{ RepositoryRoot = $photoRoot; ProcessId = $started.Id; StartTimeTicks = [string]$started.StartTime.ToUniversalTime().Ticks; CommandLine = $details.CommandLine } |
        ConvertTo-Json | Set-Content -LiteralPath $statePath -Encoding UTF8
    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    while ([DateTime]::UtcNow -lt $deadline) {
        if ($started.HasExited) { throw "Photo engine exited. See $runtime/engine.err.log" }
        try {
            $response = Invoke-WebRequest -Uri 'http://127.0.0.1:8081/openapi.json' -UseBasicParsing -TimeoutSec 2
            if ($response.StatusCode -eq 200) { Write-Host 'Photo engine started: http://127.0.0.1:8081 (CPU, local only)'; return }
        } catch { }
        Start-Sleep -Milliseconds 400
    }
    throw "Photo engine was not ready. See $runtime/engine.err.log"
} catch {
    if ($started -and -not $started.HasExited) { $started.Kill(); $started.WaitForExit() }
    if ($started) { Remove-Item -LiteralPath $statePath -ErrorAction SilentlyContinue }
    throw
} finally { $operationLock.Dispose() }
