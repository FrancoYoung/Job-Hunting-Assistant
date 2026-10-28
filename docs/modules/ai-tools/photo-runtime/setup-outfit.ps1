$ErrorActionPreference = 'Stop'
$photoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../..'))
$tools = Join-Path $photoRoot '.tools'
$parserSource = Join-Path $tools 'face-parsing'
$parserRevision = '8a4729d95118d0e97c44185f9bdef3d6bfeaaf99'
$assetRevision = '8d9499f74f13764182634b02a2b390579491bd21'
New-Item -ItemType Directory -Force -Path (Join-Path $tools 'photo-models'), (Join-Path $tools 'photo-outfits') | Out-Null
if (-not (Test-Path -LiteralPath $parserSource)) {
    & git clone https://github.com/yakhyo/face-parsing.git $parserSource
    if ($LASTEXITCODE -ne 0) { throw 'Could not clone face-parsing.' }
    & git -C $parserSource checkout --detach $parserRevision
    if ($LASTEXITCODE -ne 0) { throw 'Could not select tested face-parsing revision.' }
}
if ((& git -C $parserSource rev-parse HEAD) -ne $parserRevision) { throw 'Existing face-parsing is a different revision. Preserve and review before changing.' }
function Get-PinnedOutfitFile([string]$Url, [string]$Destination, [string]$Hash) {
    if (-not (Test-Path -LiteralPath $Destination)) {
        & curl.exe -fL --retry 2 --connect-timeout 15 --max-time 180 -o ($Destination + '.download') $Url
        if ($LASTEXITCODE -ne 0) { throw "Could not download $Url" }
        if ($Hash -and (Get-FileHash -LiteralPath ($Destination + '.download') -Algorithm SHA256).Hash -ne $Hash) { throw 'Outfit asset checksum mismatch.' }
        Move-Item -LiteralPath ($Destination + '.download') -Destination $Destination
    }
    if ($Hash -and (Get-FileHash -LiteralPath $Destination -Algorithm SHA256).Hash -ne $Hash) { throw "Existing outfit asset checksum mismatch: $Destination" }
}
Get-PinnedOutfitFile 'https://github.com/yakhyo/face-parsing/releases/download/weights/resnet18.onnx' `
    (Join-Path $tools 'photo-models/face-parsing-resnet18.onnx') '0D9BD318E46987C3BDBFACAE9E2C0F461CAE1C6AC6EA6D43BBE541A91727E33F'
$assetBase = "https://raw.githubusercontent.com/goohai/Goohaitools-comfyui/$assetRevision"
Get-PinnedOutfitFile "$assetBase/image/marriage%20registration/74.jpg" (Join-Path $tools 'photo-outfits/dark-suit.jpg') 'DB1D827BAEDCC6858031E8F68210C1EB7CBCB2750318D58C971FC8F0B23564C7'
Get-PinnedOutfitFile "$assetBase/image/marriage%20registration/72.jpg" (Join-Path $tools 'photo-outfits/gray-suit.jpg') '8BAE43CBA58E388C6C67C9A2C99C352C0B13CD2E53A16489730EC92BEF510682'
Get-PinnedOutfitFile "$assetBase/LICENSE" (Join-Path $tools 'photo-outfits/LICENSE.goohai') ''
Write-Host 'Formal outfit model and reference assets are ready (CPU, original face preserved).'
