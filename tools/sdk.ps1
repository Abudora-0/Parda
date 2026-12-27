# Finds the Android build tools for the build scripts. Dot-source it, then use $Sdk.
# A normal Android SDK (ANDROID_HOME) is found by itself. Anything unusual goes in tools\local.ps1,
# which is not committed: set any of $Sdk.BuildTools, .AndroidJar, .PlatformTools, .Ecj there.
$Sdk = @{}
$local = Join-Path $PSScriptRoot "local.ps1"
if (Test-Path $local) { . $local }

$home_ = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk") |
    Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
if ($home_) {
    if (-not $Sdk.BuildTools) {
        $Sdk.BuildTools = Get-ChildItem "$home_\build-tools" -Directory -ErrorAction SilentlyContinue |
            Sort-Object Name | Select-Object -Last 1 -ExpandProperty FullName
    }
    if (-not $Sdk.AndroidJar) {
        $Sdk.AndroidJar = Get-ChildItem "$home_\platforms\*\android.jar" -ErrorAction SilentlyContinue |
            Sort-Object FullName | Select-Object -Last 1 -ExpandProperty FullName
    }
    if (-not $Sdk.PlatformTools) { $Sdk.PlatformTools = "$home_\platform-tools" }
}
foreach ($name in "BuildTools", "AndroidJar") {
    if (-not $Sdk[$name]) { throw "Android SDK not found: set ANDROID_HOME or `$Sdk.$name in tools\local.ps1" }
}

# javac from a JDK, or the Eclipse compiler on machines that only have a Java runtime.
function Invoke-JavaCompile([string]$Classes, [string[]]$Sources, [string]$Classpath) {
    $options = @("-nowarn", "-bootclasspath", $Sdk.AndroidJar, "-d", $Classes)
    if ($Classpath) { $options += "-classpath", $Classpath }
    if ($Sdk.Ecj) {
        & java -jar $Sdk.Ecj -1.7 @options $Sources
    } else {
        & javac -source 1.7 -target 1.7 -encoding UTF-8 @options $Sources
    }
    if ($LASTEXITCODE) { throw "compile failed" }
}

function Invoke-Dex([string]$Classes, [string]$OutDir, [int]$MinSdk) {
    $dx = Join-Path $Sdk.BuildTools "lib\dx.jar"
    if (Test-Path $dx) {
        & java -cp $dx com.android.dx.command.Main --dex --min-sdk-version=$MinSdk "--output=$OutDir\classes.dex" $Classes
    } else {
        $files = Get-ChildItem $Classes -Recurse -Filter *.class | ForEach-Object FullName
        & java -cp (Join-Path $Sdk.BuildTools "lib\d8.jar") com.android.tools.r8.D8 --min-api $MinSdk --lib $Sdk.AndroidJar --output $OutDir $files
    }
    if ($LASTEXITCODE) { throw "dex failed" }
}
