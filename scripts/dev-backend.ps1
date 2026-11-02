param(
    [ValidateSet('local', 'mysql')]
    [string]$Profile
)
$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'dev-processes.ps1')
$loadedEnvironment = @{}
$changedLocation = $false
$socketDirectory = Join-Path $repoRoot '.cache/java-sockets'
New-Item -ItemType Directory -Force -Path $socketDirectory | Out-Null
# Windows JDKs can fail to create selector pipes under the system temp path.
# Keep socket files within this checkout; do not change system Java settings.
$jvmArguments = '-Djdk.net.unixdomain.tmpdir="' + $socketDirectory + '"'
try {
    $loadedEnvironment = Import-DevEnvironment (Join-Path $repoRoot '.env')
    $Profile = Resolve-DevProfile $Profile
    Push-Location (Join-Path $repoRoot 'backend')
    $changedLocation = $true
    & '.\mvnw.cmd' 'spring-boot:run' "-Dspring-boot.run.profiles=$Profile" "-Dspring-boot.run.jvmArguments=$jvmArguments"
    $exitCode = $LASTEXITCODE
} finally {
    Restore-DevEnvironment $loadedEnvironment
    if ($changedLocation) { Pop-Location }
}
exit $exitCode
