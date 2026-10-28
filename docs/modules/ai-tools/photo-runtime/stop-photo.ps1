$ErrorActionPreference = 'Stop'
$photoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../..'))
$runtime = Join-Path $photoRoot '.cache/photo-runtime'
$statePath = Join-Path $runtime 'process.json'
if (-not (Test-Path -LiteralPath $statePath)) { Write-Host 'Photo engine is not recorded as running.'; return }
$operationLock = [IO.File]::Open((Join-Path $runtime 'operation.lock'), 'OpenOrCreate', 'ReadWrite', 'None')
try {
    $state = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
    if ($state.RepositoryRoot -ne $photoRoot) { throw 'Photo engine record belongs to another checkout.' }
    $process = Get-Process -Id $state.ProcessId -ErrorAction SilentlyContinue
    if ($process) {
        $details = Get-CimInstance Win32_Process -Filter "ProcessId = $($state.ProcessId)"
        $expectedPython = Join-Path $photoRoot '.tools/photo-venv/Scripts/python.exe'
        if ($process.Path -ne $expectedPython -or [string]$process.StartTime.ToUniversalTime().Ticks -ne $state.StartTimeTicks -or
            $details.CommandLine -ne $state.CommandLine) { throw 'Process identity mismatch. No process has been stopped.' }
        $process.Kill(); $process.WaitForExit()
    }
    Remove-Item -LiteralPath $statePath
    Write-Host 'Photo engine stopped. Photos and dependencies retained.'
} finally { $operationLock.Dispose() }
