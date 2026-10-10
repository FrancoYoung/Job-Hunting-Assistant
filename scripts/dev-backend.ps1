param(
    [ValidateSet('local', 'mysql')]
    [string]$Profile = 'local'
)
$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$socketDirectory = Join-Path $repoRoot '.cache/java-sockets'
New-Item -ItemType Directory -Force -Path $socketDirectory | Out-Null
# Windows JDKs can fail to create selector pipes under the system temp path.
# Keep socket files within this checkout; do not change system Java settings.
$jvmArguments = '-Djdk.net.unixdomain.tmpdir="' + $socketDirectory + '"'
Push-Location (Join-Path $repoRoot 'backend')
try {
    & '.\mvnw.cmd' 'spring-boot:run' "-Dspring-boot.run.profiles=$Profile" "-Dspring-boot.run.jvmArguments=$jvmArguments"
    $exitCode = $LASTEXITCODE
} finally {
    Pop-Location
}
exit $exitCode
