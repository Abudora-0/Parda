# Builds the TV helper to ..\out\parda.jar.
$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "..\tools\sdk.ps1")
$out = Join-Path $PSScriptRoot "..\out"
$classes = Join-Path $out "tv-classes"
$dex = Join-Path $out "tv-dex"

Remove-Item $classes, $dex -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $classes, $dex | Out-Null

$sources = Get-ChildItem (Join-Path $PSScriptRoot "src") -Recurse -Filter *.java | ForEach-Object FullName
Invoke-JavaCompile $classes $sources
Invoke-Dex $classes $dex 26

# app_process loads a jar holding classes.dex.
$jar = Join-Path $out "parda.jar"
Add-Type -AssemblyName System.IO.Compression.FileSystem
Remove-Item $jar -ErrorAction SilentlyContinue
[System.IO.Compression.ZipFile]::CreateFromDirectory($dex, $jar)
Remove-Item $classes, $dex -Recurse -Force
"Built {0} ({1:N1} KB)" -f $jar, ((Get-Item $jar).Length / 1KB)
