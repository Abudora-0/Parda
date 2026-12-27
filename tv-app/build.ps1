# Builds the TV app to ..\out\parda-tv.apk. It is signed with tools\parda.keystore, made on first
# use. Keep that file: Android only updates an app signed with the same key.
$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "..\tools\sdk.ps1")
$bt = $Sdk.BuildTools
$keytool = if ($Sdk.Keytool) { $Sdk.Keytool } else { "keytool" }
$out = Join-Path $PSScriptRoot "..\out"
$work = Join-Path $out "tv-app"
$classes = Join-Path $work "classes"
$keystore = Join-Path $PSScriptRoot "..\tools\parda.keystore"

Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $classes | Out-Null

$shared = "Proto", "Link", "Video", "Audio" | ForEach-Object { Join-Path $PSScriptRoot "..\tv\src\tvcast\$_.java" }
$sources = @($shared) + @(Get-ChildItem (Join-Path $PSScriptRoot "src") -Recurse -Filter *.java | ForEach-Object FullName)
Invoke-JavaCompile $classes $sources
Invoke-Dex $classes $work 23

$unsigned = Join-Path $work "unsigned.apk"
$aligned = Join-Path $work "aligned.apk"
$apk = Join-Path $out "parda-tv.apk"
& "$bt\aapt.exe" package -f -M (Join-Path $PSScriptRoot "AndroidManifest.xml") `
    -S (Join-Path $PSScriptRoot "res") -I $Sdk.AndroidJar -F $unsigned
if ($LASTEXITCODE) { throw "aapt package failed" }
# aapt stores entries by the path given, so add classes.dex from the folder that holds it.
Push-Location $work
try { & "$bt\aapt.exe" add $unsigned "classes.dex" | Out-Null } finally { Pop-Location }
if ($LASTEXITCODE) { throw "aapt add failed" }
& "$bt\zipalign.exe" -f 4 $unsigned $aligned
if ($LASTEXITCODE) { throw "zipalign failed" }

if (-not (Test-Path $keystore)) {
    & $keytool -genkeypair -keystore $keystore -alias parda -keyalg RSA -keysize 2048 -validity 10000 `
        -storepass parda-tv -keypass parda-tv -dname "CN=Parda" | Out-Null
}
& java -jar "$bt\lib\apksigner.jar" sign --ks $keystore --ks-pass pass:parda-tv --key-pass pass:parda-tv `
    --out $apk $aligned
if ($LASTEXITCODE) { throw "apksigner failed" }
Remove-Item $work -Recurse -Force
"Built {0} ({1:N1} KB)" -f $apk, ((Get-Item $apk).Length / 1KB)
