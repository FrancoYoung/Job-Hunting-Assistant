$ErrorActionPreference = 'Stop'
$photoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../..'))
$toolRoot = Join-Path $photoRoot '.tools'
$engine = Join-Path $toolRoot 'HivisionIDPhotos'
$uv = Join-Path $toolRoot 'uv/bin/uv.exe'
$python = Join-Path $toolRoot 'photo-venv/Scripts/python.exe'
$revision = '5c191e2577f14755a69d9df6db415fab23aca484'
New-Item -ItemType Directory -Force -Path $toolRoot | Out-Null
if (-not (Test-Path -LiteralPath $uv)) {
    & python -m pip install --target (Join-Path $toolRoot 'uv') 'uv==0.13.1' --disable-pip-version-check
    if ($LASTEXITCODE -ne 0) { throw 'Could not install local uv.' }
}
if (-not (Test-Path -LiteralPath $engine)) {
    & git clone https://github.com/Zeyi-Lin/HivisionIDPhotos.git $engine
    if ($LASTEXITCODE -ne 0) { throw 'Could not clone HivisionIDPhotos.' }
    & git -C $engine checkout --detach $revision
    if ($LASTEXITCODE -ne 0) { throw 'Could not select the tested Hivision revision.' }
}
if ((& git -C $engine rev-parse HEAD) -ne $revision) { throw 'Existing engine is a different revision; preserve it and review before changing.' }
$oldInstall = $env:UV_PYTHON_INSTALL_DIR; $oldCache = $env:UV_CACHE_DIR; $oldCertificates = $env:UV_SYSTEM_CERTS
try {
    $env:UV_PYTHON_INSTALL_DIR = Join-Path $toolRoot 'python'
    $env:UV_CACHE_DIR = Join-Path $photoRoot '.cache/uv'
    $env:UV_SYSTEM_CERTS = 'true'
    & $uv python install 3.10.22 --no-bin
    if ($LASTEXITCODE -ne 0) { throw 'Could not install local Python.' }
    if (-not (Test-Path -LiteralPath $python)) {
        & $uv venv --python 3.10.22 (Join-Path $toolRoot 'photo-venv')
        if ($LASTEXITCODE -ne 0) { throw 'Could not create photo environment.' }
    }
    & $uv pip sync --python $python (Join-Path $PSScriptRoot 'requirements.lock.txt')
    if ($LASTEXITCODE -ne 0) { throw 'Could not install photo dependencies.' }
} finally {
    $env:UV_PYTHON_INSTALL_DIR = $oldInstall; $env:UV_CACHE_DIR = $oldCache; $env:UV_SYSTEM_CERTS = $oldCertificates
}
$model = Join-Path $engine 'hivision/creator/weights/modnet_photographic_portrait_matting.onnx'
$modelHash = '07C308CF0FC7E6E8B2065A12ED7FC07E1DE8FEBB7DC7839D7B7F15DD66584DF9'
if (-not (Test-Path -LiteralPath $model)) {
    & curl.exe -fL --retry 2 --connect-timeout 15 --max-time 180 -o ($model + '.download') 'https://github.com/Zeyi-Lin/HivisionIDPhotos/releases/download/pretrained-model/modnet_photographic_portrait_matting.onnx'
    if ($LASTEXITCODE -ne 0) { throw 'Could not download MODNet.' }
    if ((Get-FileHash -LiteralPath ($model + '.download') -Algorithm SHA256).Hash -ne $modelHash) { throw 'Downloaded model checksum mismatch.' }
    Move-Item -LiteralPath ($model + '.download') -Destination $model
}
if ((Get-FileHash -LiteralPath $model -Algorithm SHA256).Hash -ne $modelHash) { throw 'Model checksum mismatch.' }
& (Join-Path $PSScriptRoot 'setup-outfit.ps1')
Write-Host 'Photo dependencies, outfits and models are ready. Run start-photo.ps1.'
