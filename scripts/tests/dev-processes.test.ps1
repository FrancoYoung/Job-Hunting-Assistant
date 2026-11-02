$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '../dev-processes.ps1')

function Assert-True([bool]$Condition, [string]$Message) {
    if (-not $Condition) { throw "FAILED: $Message" }
    Write-Host "PASS: $Message"
}

# Isolate state files, never read or overwrite a real running session.
$devRuntime = Join-Path $devRepoRoot ('.cache/dev-script-tests/' + [guid]::NewGuid().ToString('N'))
$devStatePath = Join-Path $devRuntime 'processes.json'
$lock = Enter-DevLock
try {
    $blocked = $false
    try { $anotherLock = Enter-DevLock; $anotherLock.Dispose() } catch { $blocked = $true }
    Assert-True $blocked 'Concurrent operations are rejected'
    Assert-True ($null -eq (Read-DevState)) 'Missing state is safe'
    Save-DevState ([pscustomobject]@{ Schema = 1; RepositoryRoot = $devRepoRoot; Profile = 'local'; Processes = @() })
    Assert-True ((Read-DevState).Profile -eq 'local') 'State round trip preserves the checkout'
    Save-DevState ([pscustomobject]@{ Schema = 1; RepositoryRoot = 'C:\another-project'; Processes = @() })
    $blocked = $false
    try { Read-DevState | Out-Null } catch { $blocked = $true }
    Assert-True $blocked 'A different checkout state is rejected'
} finally { $lock.Dispose() }

$nativeLog = Join-Path $devRuntime 'native-command.log'
$nativeExit = Invoke-DevCommand 'powershell.exe' @('-NoProfile', '-Command', "[Console]::Error.WriteLine('notice'); exit 0") $nativeLog
Assert-True ($nativeExit -eq 0) 'Native stderr notices do not turn a successful command into failure'
$nativeExit = Invoke-DevCommand 'powershell.exe' @('-NoProfile', '-Command', 'exit 7') $nativeLog
Assert-True ($nativeExit -eq 7) 'Native command failures preserve the actual exit code'

# Process mocks exercise guard conditions without terminating any real process.
$script:mockTime = [DateTime]::UtcNow
$script:mockProcess = [pscustomobject]@{ Id = 12345; StartTime = $script:mockTime; Path = 'C:\jdk\bin\java.exe' }
$script:mockCommand = 'java "-Djobassistant.managedRoot=' + $devRepoRoot + '" -jar app.jar'
function Get-Process { param($Id, $ErrorAction) return $script:mockProcess }
function Get-CimInstance { param($ClassName, $Filter) return [pscustomobject]@{ CommandLine = $script:mockCommand } }
$script:killCalled = $false
function taskkill.exe { $script:killCalled = $true; throw 'No actual taskkill is allowed in this test' }
$record = [pscustomobject]@{
    Name = 'Backend'; ProcessId = 12345; StartTimeTicks = [string]$script:mockTime.ToUniversalTime().Ticks
    ExecutablePath = 'C:\jdk\bin\java.exe'; CommandLine = $script:mockCommand
}
Assert-True ($null -ne (Get-OwnedDevProcess $record)) 'Matching PID time executable and checkout are recognized'
$script:mockProcess.StartTime = $null
Assert-True ($null -eq (Get-OwnedDevProcess $record)) 'An exiting process with missing metadata is safely treated as stopped'
$script:mockProcess.StartTime = $script:mockTime
$record.StartTimeTicks = '1'
Stop-OwnedDevProcesses @($record)
Assert-True (-not $script:killCalled) 'Reused PID is never killed'
$record.StartTimeTicks = [string]$script:mockTime.ToUniversalTime().Ticks
$record.ExecutablePath = 'C:\other\java.exe'
Assert-True ($null -eq (Get-OwnedDevProcess $record)) 'Executable mismatch is not owned'
$record.ExecutablePath = 'C:\jdk\bin\java.exe'
$record.CommandLine = 'different command'
Assert-True ($null -eq (Get-OwnedDevProcess $record)) 'Command mismatch is not owned'
$script:mockCommand = 'java -jar unrelated.jar'
$record.CommandLine = $script:mockCommand
$blocked = $false
try { Get-OwnedDevProcess $record | Out-Null } catch { $blocked = $true }
Assert-True $blocked 'A matching record without the checkout marker is still rejected'
Write-Host 'All process lifecycle guard tests passed.'
# The exit-code preservation case intentionally runs a native command that exits 7.
# Report the suite verdict instead of leaking that expected code to the CI shell.
exit 0
