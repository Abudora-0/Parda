# Builds out\parda.apk, with the TV helper from ..\tv\src and the TV app inside it (build tv-app first). Needs what tools\sdk.ps1 finds.
# The APK is signed with parda-phone.keystore, made on first use. Keep that file: Android only
# updates an app signed with the same key. -Debuggable lets "adb shell run-as" into the app for testing.
param([switch]$Debuggable)
$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "..\tools\sdk.ps1")
$bt = $Sdk.BuildTools
$keytool = if ($Sdk.Keytool) { $Sdk.Keytool } else { "keytool" }
$out = Join-Path $PSScriptRoot "out"
$work = Join-Path $out "work"
$classes = Join-Path $work "classes"
$helper = Join-Path $work "helper"
$assets = Join-Path $work "assets"
$gen = Join-Path $work "gen"
$manifest = Join-Path $PSScriptRoot "AndroidManifest.xml"
$res = Join-Path $PSScriptRoot "res"
$keystore = Join-Path $PSScriptRoot "parda-phone.keystore"

Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $classes, $helper, $assets, $gen | Out-Null

function Get-Sources([string[]]$Folders) {
    Get-ChildItem $Folders -Recurse -Filter *.java | ForEach-Object FullName
}

# The TV helper, sent to ADB TVs.
Invoke-JavaCompile $helper (Get-Sources (Join-Path $PSScriptRoot "..\tv\src"))
& java -cp (Join-Path $bt "lib\dx.jar") com.android.dx.command.Main --dex --min-sdk-version=26 `
    "--output=$assets\parda.jar" $helper
if ($LASTEXITCODE) { throw "dex failed" }

Copy-Item (Join-Path $PSScriptRoot "..\out\parda-tv.apk") $assets

& "$bt\aapt.exe" package -f -m -J $gen -M $manifest -S $res -I $Sdk.AndroidJar
if ($LASTEXITCODE) { throw "aapt resources failed" }
Invoke-JavaCompile $classes (Get-Sources (Join-Path $PSScriptRoot "src"), $gen)
Invoke-Dex $classes $work 26

$unsigned = Join-Path $work "unsigned.apk"
$aligned = Join-Path $work "aligned.apk"
$apk = Join-Path $out "parda.apk"
$debug = if ($Debuggable) { "--debug-mode" }
& "$bt\aapt.exe" package -f -M $manifest -S $res -A $assets -I $Sdk.AndroidJar -F $unsigned $debug
if ($LASTEXITCODE) { throw "aapt package failed" }
# aapt stores entries by the path given, so add classes.dex from the folder that holds it.
Push-Location $work
try { & "$bt\aapt.exe" add $unsigned "classes.dex" | Out-Null } finally { Pop-Location }
if ($LASTEXITCODE) { throw "aapt add failed" }
& "$bt\zipalign.exe" -f 4 $unsigned $aligned
if ($LASTEXITCODE) { throw "zipalign failed" }

if (-not (Test-Path $keystore)) {
    & $keytool -genkeypair -keystore $keystore -alias parda -keyalg RSA -keysize 2048 -validity 10000 `
        -storepass parda-phone -keypass parda-phone -dname "CN=Parda" | Out-Null
}
& java -jar "$bt\lib\apksigner.jar" sign --ks $keystore --ks-pass pass:parda-phone --key-pass pass:parda-phone `
    --out $apk $aligned
if ($LASTEXITCODE) { throw "apksigner failed" }
Remove-Item $work -Recurse -Force
"Built {0} ({1:N1} KB)" -f $apk, ((Get-Item $apk).Length / 1KB)
