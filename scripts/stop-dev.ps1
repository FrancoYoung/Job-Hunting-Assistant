$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'dev-processes.ps1')
$operationLock = $null
try {
    $operationLock = Enter-DevLock
    $state = Read-DevState
    if (-not $state) {
        Write-Host 'No managed frontend/backend processes. Manually started services are not affected.'
        exit 0
    }
    Stop-OwnedDevProcesses $state.Processes
    Remove-Item -LiteralPath $devStatePath
    Write-Host 'Frontend and backend stopped. Logs and database data are preserved.'
} catch {
    Write-Error $_.Exception.Message -ErrorAction Continue
    exit 1
} finally {
    if ($operationLock) { $operationLock.Dispose() }
}
