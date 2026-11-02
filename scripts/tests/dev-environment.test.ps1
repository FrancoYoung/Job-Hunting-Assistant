$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '../dev-processes.ps1')
function Assert-Setting([bool]$Condition, [string]$Message) { if (-not $Condition) { throw "FAILED: $Message" }; Write-Host "PASS: $Message" }
$testDirectory = Join-Path $devRepoRoot ('.cache/dev-env-tests/' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $testDirectory | Out-Null
$testFile = Join-Path $testDirectory '.env'
$keys = @('DB_URL', 'DB_USER', 'DB_PASSWORD', 'SPRING_PROFILES_ACTIVE')
$before = @{}
foreach ($key in $keys) { $before[$key] = [Environment]::GetEnvironmentVariable($key, 'Process'); [Environment]::SetEnvironmentVariable($key, $null, 'Process') }
try {
    Assert-Setting ((Resolve-DevProfile '') -eq 'local') 'No settings preserves local scaffold mode'
    @('SPRING_PROFILES_ACTIVE=mysql', 'DB_URL="jdbc:mysql://127.0.0.1:3306/test"', "DB_PASSWORD='literal`$(not-a-command)#value'", 'PATH=must-not-change', 'DB_USER=from-file') | Set-Content -LiteralPath $testFile -Encoding UTF8
    $originalPath = $env:PATH
    $env:DB_USER = 'explicit-user'
    $loaded = Import-DevEnvironment $testFile
    Assert-Setting ((Resolve-DevProfile '') -eq 'mysql') '.env selects persistent account mode'
    Assert-Setting ((Resolve-DevProfile 'local') -eq 'local') 'Explicit profile overrides .env'
    Assert-Setting ($env:DB_USER -eq 'explicit-user') 'Existing process environment wins'
    Assert-Setting ($env:DB_PASSWORD -eq 'literal$(not-a-command)#value') 'Quoted credentials are literal data'
    Assert-Setting ($env:PATH -eq $originalPath) 'System environment is never imported'
    Restore-DevEnvironment $loaded
    Assert-Setting ([string]::IsNullOrEmpty($env:DB_PASSWORD) -and $env:DB_USER -eq 'explicit-user') 'Loaded values are restored without removing explicit values'
    $env:SPRING_PROFILES_ACTIVE = ''
    $loaded = Import-DevEnvironment $testFile
    Assert-Setting ((Resolve-DevProfile '') -eq 'mysql') 'An empty inherited profile does not hide .env settings'
    Restore-DevEnvironment $loaded
    'DB_PASSWORD="do-not-echo-this' | Set-Content -LiteralPath $testFile -Encoding UTF8
    $rejected = $false
    try { Import-DevEnvironment $testFile | Out-Null } catch { $rejected = $_.Exception.Message -like '*line 1*' -and $_.Exception.Message -notlike '*do-not-echo-this*' }
    Assert-Setting $rejected 'Malformed settings report a line number without echoing the value'
} finally { foreach ($key in $keys) { [Environment]::SetEnvironmentVariable($key, $before[$key], 'Process') } }
Write-Host 'All development environment tests passed.'
exit 0
