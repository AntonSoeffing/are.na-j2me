# Builds a MIDlet suite: javac (JDK 8) -> preverify -> jar -> JAD -> sign.
#   .\build.ps1              build and sign the probe
#   .\build.ps1 -NoSign      build without signing
param([switch]$NoSign)

$ErrorActionPreference = 'Stop'
$root    = $PSScriptRoot
$jdk     = 'C:\Program Files (x86)\Eclipse Adoptium\jdk-8.0.462.8-hotspot\bin'
$wtk     = 'C:\SonyEricsson\JavaME_SDK_CLDC\WTK2'
$name    = 'ArenaProbe'
$srcDirs = 'probe\src', 'src\arena\tls', 'src\arena\store', 'src\arena\net' |
    ForEach-Object { Join-Path $root $_ }
$build   = Join-Path $root 'build\probe'
$dist    = Join-Path $root 'dist'
$jar     = Join-Path $dist "$name.jar"
$jad     = Join-Path $dist "$name.jad"
$boot    = ('cldcapi11', 'midpapi20' | ForEach-Object { "$wtk\lib\$_.jar" }) -join ';'

function Invoke-Tool([string]$exe, [string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE -ne 0) { throw "$(Split-Path $exe -Leaf) failed with exit code $LASTEXITCODE" }
}

if (Test-Path $build) { Remove-Item -Recurse -Force $build }
New-Item -ItemType Directory -Force "$build\classes", "$build\verified", $dist | Out-Null

$sources = @(Get-ChildItem $srcDirs -Recurse -Filter *.java | ForEach-Object FullName)
Invoke-Tool "$jdk\javac.exe" (@('-nowarn', '-Xlint:-options', '-source', '1.3', '-target', '1.3',
    '-bootclasspath', $boot, '-d', "$build\classes") + $sources)
Invoke-Tool "$wtk\bin\preverify.exe" @('-classpath', $boot, '-d', "$build\verified", "$build\classes")

# Attributes present in both the manifest and the JAD must match for a signed suite.
$attributes = @(
    'MIDlet-Name: Arena Probe'
    'MIDlet-Version: 0.3.0'
    'MIDlet-Vendor: Arena J2ME'
    'MIDlet-1: Arena Probe, , arena.probe.ProbeMIDlet'
    'MicroEdition-Configuration: CLDC-1.1'
    'MicroEdition-Profile: MIDP-2.0'
    'MIDlet-Permissions: javax.microedition.io.Connector.socket'
)
$manifest = "$build\manifest.mf"
[IO.File]::WriteAllText($manifest, (($attributes -join "`n") + "`n"))
if (Test-Path $jar) { Remove-Item $jar }
Invoke-Tool "$jdk\jar.exe" @('cfm', $jar, $manifest, '-C', "$build\verified", '.')

$jadLines = $attributes + "MIDlet-Jar-URL: $name.jar" + "MIDlet-Jar-Size: $((Get-Item $jar).Length)"
[IO.File]::WriteAllText($jad, (($jadLines -join "`r`n") + "`r`n"))

if (-not $NoSign) {
    $store = Join-Path $root 'signing\arena.jks'
    $pass  = (Get-Content -Raw (Join-Path $root 'signing\keystore.pass')).Trim()
    $tool  = @('-jar', "$wtk\bin\JadTool.jar")
    Invoke-Tool "$jdk\java.exe" ($tool + @('-addcert', '-alias', 'arena-sign', '-keystore', $store,
        '-storepass', $pass, '-inputjad', $jad, '-outputjad', $jad))
    Invoke-Tool "$jdk\java.exe" ($tool + @('-addjarsig', '-alias', 'arena-sign', '-keystore', $store,
        '-storepass', $pass, '-keypass', $pass, '-jarfile', $jar, '-inputjad', $jad, '-outputjad', $jad))
}

Get-Item $jar, $jad | Select-Object Name, Length
