# Builds a MIDlet suite: javac (JDK 8) -> preverify -> jar -> JAD -> sign.
#   .\build.ps1                    build and sign the app (dist\Arena.jad)
#   .\build.ps1 -Target probe      the device probe
#   .\build.ps1 -Target camprobe   looks for the inner camera
#   .\build.ps1 -Target emutest    the emulator checks (see tools\emulator-test.ps1)
#   .\build.ps1 -NoSign            build without signing
param(
    [ValidateSet('app', 'probe', 'camprobe', 'emutest', 'showcase')][string]$Target = 'app',
    [switch]$NoSign,
    # Keys to sign with, and where the result goes (see tools\make-release.ps1).
    [string]$SigningDir = 'signing',
    [string]$DistDir = 'dist'
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
# Where the tools are. Set JAVA8_HOME (a JDK 8) and WTK2_HOME (the WTK2 folder of the
# Sony Ericsson SDK) if yours are elsewhere.
$jdkHome = if ($env:JAVA8_HOME) { $env:JAVA8_HOME } else { 'C:\Program Files (x86)\Eclipse Adoptium\jdk-8.0.462.8-hotspot' }
$jdk  = Join-Path $jdkHome 'bin'
$wtk  = if ($env:WTK2_HOME) { $env:WTK2_HOME } else { 'C:\SonyEricsson\JavaME_SDK_CLDC\WTK2' }
if (-not (Test-Path "$jdk\javac.exe")) { throw "No JDK 8 at $jdkHome. Install one, or set JAVA8_HOME to it." }
if (-not (Test-Path "$wtk\bin\preverify.exe")) { throw "No Sony Ericsson SDK (WTK2) at $wtk. Install it, or set WTK2_HOME to its WTK2 folder." }

$socket = 'javax.microedition.io.Connector.socket'
$files  = 'javax.microedition.io.Connector.file.read, javax.microedition.io.Connector.file.write'
$camera = 'javax.microedition.media.control.VideoControl.getSnapshot'
$record = 'javax.microedition.media.control.RecordControl'
# Raise Version for every update that goes onto the phone.
# One MIDlet per suite: with more, the phone asks which to start every time.
$targets = @{
    app = @{
        File = 'Arena'; Name = 'Are.na'; Version = '0.11.1'
        Class = 'arena.midlet.ArenaMidlet'
        Sources = @('src')
        Resources = 'res'
        Libraries = 'cldcapi11', 'midpapi20', 'jsr75', 'mmapi'
        Permissions = "$socket, $files, $camera, $record"
    }
    probe = @{
        File = 'ArenaProbe'; Name = 'Arena Probe'; Version = '0.5.1'
        Class = 'arena.probe.ProbeMIDlet'
        Sources = 'probe\src', 'src\arena\tls', 'src\arena\store\Entropy.java',
            'src\arena\store\SeedStore.java', 'src\arena\store\Records.java', 'src\arena\net\MidpSocketTransport.java',
            'src\arena\media\Wav.java'
        Libraries = 'cldcapi11', 'midpapi20', 'jsr75', 'mmapi'
        Permissions = "$socket, $files, $record"
    }
    camprobe = @{
        File = 'ArenaCamProbe'; Name = 'Camera Probe'; Version = '1.0.0'
        Class = 'arena.probe.CameraProbe'
        Sources = @('probe\src\arena\probe\CameraProbe.java')
        Libraries = 'cldcapi11', 'midpapi20', 'mmapi'
        Permissions = $camera
    }
    emutest = @{
        File = 'ArenaEmuTest'; Name = 'Arena Emulator Test'; Version = '1.0.0'
        Class = 'arena.emutest.EmuTestMIDlet'
        Sources = 'src', 'emutest\src'
        Resources = 'res'
        Libraries = 'cldcapi11', 'midpapi20', 'jsr75', 'mmapi'
        Permissions = "$socket, $files, $camera, $record"
    }
}
$targets.showcase = @{
    File = 'ArenaShowcase'; Name = 'Arena Showcase'; Version = '1.0.0'
    Class = 'arena.emutest.ShowcaseMIDlet'
    Sources = 'src', 'emutest\src'
    Resources = 'build\showcase-res'
    Libraries = 'cldcapi11', 'midpapi20', 'jsr75', 'mmapi'
    Permissions = "$socket, $files, $camera, $record"
}
$t = $targets[$Target]

$build = Join-Path $root "build\$Target"
$dist  = if ([IO.Path]::IsPathRooted($DistDir)) { $DistDir } else { Join-Path $root $DistDir }
$jar   = Join-Path $dist "$($t.File).jar"
$jad   = Join-Path $dist "$($t.File).jad"
$boot  = ($t.Libraries | ForEach-Object { "$wtk\lib\$_.jar" }) -join ';'

function Invoke-Tool([string]$exe, [string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE -ne 0) { throw "$(Split-Path $exe -Leaf) failed with exit code $LASTEXITCODE" }
}

if (Test-Path $build) { Remove-Item -Recurse -Force $build }
New-Item -ItemType Directory -Force "$build\classes", "$build\verified", $dist | Out-Null

$sources = @($t.Sources | ForEach-Object { Get-ChildItem (Join-Path $root $_) -Recurse -Filter *.java } |
    ForEach-Object FullName)
Invoke-Tool "$jdk\javac.exe" (@('-nowarn', '-Xlint:-options', '-source', '1.3', '-target', '1.3',
    '-encoding', 'UTF-8', '-bootclasspath', $boot, '-d', "$build\classes") + $sources)
Invoke-Tool "$wtk\bin\preverify.exe" @('-classpath', $boot, '-d', "$build\verified", "$build\classes")

# Attributes present in both the manifest and the JAD must match for a signed suite.
$attributes = @(
    "MIDlet-Name: $($t.Name)"
    "MIDlet-Version: $($t.Version)"
    'MIDlet-Vendor: Arena J2ME'
    "MIDlet-1: $($t.Name), , $($t.Class)"
    'MicroEdition-Configuration: CLDC-1.1'
    'MicroEdition-Profile: MIDP-2.0'
    "MIDlet-Permissions: $($t.Permissions)"
)
# Over-the-air updates of your own builds (tools\publish.ps1). update.txt, not in git, says where:
#   url http://your.host/some/folder
# Only for builds signed with your own keys: a release must not look for updates there.
$updates = Join-Path $root 'update.txt'
if ($Target -eq 'app' -and $SigningDir -eq 'signing' -and (Test-Path $updates)) {
    $where = (Get-Content $updates | Where-Object { $_ -match '^url\s+http://' }) -replace '^url\s+', ''
    if (-not $where) { throw 'update.txt needs a line "url http://host/folder".' }
    $attributes += "Arena-Update: $($where.Trim().TrimEnd('/'))/Arena.jad"
}
$manifest = "$build\manifest.mf"
# Manifest lines are limited to 72 bytes; the rest goes on lines starting with a space.
$wrapped = $attributes | ForEach-Object {
    $line = $_
    while ($line.Length -gt 70) {
        $line.Substring(0, 70)
        $line = ' ' + $line.Substring(70)
    }
    $line
}
[IO.File]::WriteAllText($manifest, (($wrapped -join "`n") + "`n"))
if (Test-Path $jar) { Remove-Item $jar }
$content = @('-C', "$build\verified", '.')
# Files the app reads from its own JAR, such as the emoji pictures.
if ($t.Resources) { $content += '-C', (Join-Path $root $t.Resources), '.' }
Invoke-Tool "$jdk\jar.exe" (@('cfm', $jar, $manifest) + $content)

$jadLines = $attributes + "MIDlet-Jar-URL: $($t.File).jar" + "MIDlet-Jar-Size: $((Get-Item $jar).Length)"
[IO.File]::WriteAllText($jad, (($jadLines -join "`r`n") + "`r`n"))

if (-not $NoSign) {
    $keys  = if ([IO.Path]::IsPathRooted($SigningDir)) { $SigningDir } else { Join-Path $root $SigningDir }
    $store = Join-Path $keys 'arena.jks'
    $pass  = (Get-Content -Raw (Join-Path $keys 'keystore.pass')).Trim()
    if (-not (Test-Path $store)) { throw "No keys in $keys. Run tools\make-signing.ps1 first, or build with -NoSign." }
    $tool  = @('-jar', "$wtk\bin\JadTool.jar")
    Invoke-Tool "$jdk\java.exe" ($tool + @('-addcert', '-alias', 'arena-sign', '-keystore', $store,
        '-storepass', $pass, '-inputjad', $jad, '-outputjad', $jad))
    Invoke-Tool "$jdk\java.exe" ($tool + @('-addjarsig', '-alias', 'arena-sign', '-keystore', $store,
        '-storepass', $pass, '-keypass', $pass, '-jarfile', $jar, '-inputjad', $jad, '-outputjad', $jad))
}

Get-Item $jar, $jad | Select-Object Name, Length
