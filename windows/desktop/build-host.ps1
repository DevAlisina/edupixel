$ErrorActionPreference = 'Stop'
python windows/desktop/fetch-cef.py $env:ARCH build/cef/archive.tar.bz2 build/cef/sdk --extract-verified $env:CEF_ARCHIVE_SHA256
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$cef = (Get-ChildItem build/cef/sdk -Directory | Select-Object -First 1).FullName
cmake -S windows/desktop -B build/cef/cmake -G "Visual Studio 17 2022" -A $env:PLATFORM -T "v142,version=$env:TOOLSET_VERSION" "-DCEF_ROOT=$cef"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
cmake --build build/cef/cmake --config Release --parallel 2
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
New-Item -ItemType Directory -Force build/cef/output | Out-Null
Get-ChildItem build/cef/cmake/Release | Where-Object { $_.PSIsContainer -or $_.Extension -notin @('.pdb','.lib','.exp','.ilk') } | Copy-Item -Destination build/cef/output -Recurse
python scripts/build-cache.py record build/cef/output build/cef/provenance.json $env:BUILD_KEY
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
