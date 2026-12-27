# Builds ..\out\Parda.exe and a copy named PardaSetup.exe with the MSYS2 UCRT64 g++. The exe needs
# no runtime DLLs and carries the TV files and adb, so run tv\build.ps1 and tv-app\build.ps1 first.
param([string]$Mingw = "C:\msys64\ucrt64\bin")
$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "..\tools\sdk.ps1")
$env:Path = "$Mingw;$env:Path"
$out = Join-Path $PSScriptRoot "..\out"
$exe = Join-Path $out "Parda.exe"
$resources = Join-Path $out "app.res.o"

foreach ($name in "parda.jar", "parda-tv.apk") {
    if (-not (Test-Path (Join-Path $out $name))) { throw "Missing out\$name. Build the TV parts first." }
}
New-Item -ItemType Directory -Force (Join-Path $out "adb") | Out-Null
foreach ($name in "adb.exe", "AdbWinApi.dll", "AdbWinUsbApi.dll") {
    Copy-Item (Join-Path $Sdk.PlatformTools $name) (Join-Path $out "adb") -Force
}

Push-Location $PSScriptRoot
try {
    & windres app.rc -o $resources
    if ($LASTEXITCODE) { throw "windres failed" }
    $sources = Get-ChildItem src -Filter *.cpp | ForEach-Object FullName
    & g++ -std=c++17 -Os -s -static -municode -mwindows -Wall -Wno-unknown-pragmas -DUNICODE -D_UNICODE `
        -D_WIN32_WINNT=0x0A00 -ffunction-sections -fdata-sections "-Wl,--gc-sections" `
        $sources $resources -o $exe `
        -lws2_32 -ld3d11 -ldxgi -lmfplat -lmfuuid -lmf -lstrmiids -lwmcodecdspuuid -ldwmapi `
        -lwinmm -lole32 -loleaut32 -luuid -ld2d1 -ldwrite -lwindowscodecs -liphlpapi -lshell32 `
        -lwinhttp -lbcrypt -lcomdlg32 -ladvapi32
    if ($LASTEXITCODE) { throw "g++ failed" }
} finally {
    Pop-Location
}
Remove-Item $resources
Copy-Item $exe (Join-Path $out "PardaSetup.exe") -Force
"Built {0} ({1:N1} MB)" -f $exe, ((Get-Item $exe).Length / 1MB)
