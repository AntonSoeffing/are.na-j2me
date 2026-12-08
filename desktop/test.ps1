# Compiles the phone code that needs no MIDP for the PC and runs the checks.
#   .\desktop\test.ps1            offline checks, then live TLS to Are.na and S3
#   .\desktop\test.ps1 -Offline   offline checks only
#   .\desktop\test.ps1 -Account   also read the channel list of the account in arena-token.txt
#   .\desktop\test.ps1 -Upload    also create a note, photo, recording and picture block,
#                                 in the private channel are.na-j2me-test only
#   .\desktop\test.ps1 -Browse    also browse that channel, load its pictures and search,
#                                 changing nothing
param([switch]$Offline, [switch]$Account, [switch]$Upload, [switch]$Browse)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
# Set JAVA8_HOME if your JDK 8 is not here.
$jdkHome = if ($env:JAVA8_HOME) { $env:JAVA8_HOME } else { 'C:\Program Files (x86)\Eclipse Adoptium\jdk-8.0.462.8-hotspot' }
$jdk  = Join-Path $jdkHome 'bin'
if (-not (Test-Path "$jdk\javac.exe")) { throw "No JDK at $jdkHome. Install one, or set JAVA8_HOME to it." }
$out  = Join-Path $root 'build\desktop'

if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory -Force $out | Out-Null

# Left out: arena.app, arena.ui, arena.capture, arena.midlet and the classes that use
# MIDP or JSR-75.
$dirs = "$root\src\arena\tls", "$root\src\arena\net", "$root\src\arena\json",
    "$root\src\arena\api", "$root\src\arena\sync", "$root\src\arena\media",
    "$PSScriptRoot\src"
$sources = @(Get-ChildItem $dirs -Recurse -Filter *.java |
    Where-Object Name -ne 'MidpSocketTransport.java' | ForEach-Object FullName)
$sources += 'Entropy', 'ChannelList', 'Account', 'BlobStore', 'Item', 'Outbox', 'Recents',
    'Keypad', 'ChannelPick', 'DiskCache' | ForEach-Object { "$root\src\arena\store\$_.java" }
& "$jdk\javac.exe" -nowarn -encoding UTF-8 -d $out @sources
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

function Invoke-Check([string]$what, [string[]]$arguments) {
    & "$jdk\java.exe" -cp $out @arguments
    if ($LASTEXITCODE -ne 0) { throw "$what failed" }
}

Invoke-Check 'crypto checks' 'arena.desktop.CryptoCheck'
$pki = Join-Path $out 'testpki'
New-Item -ItemType Directory -Force $pki | Out-Null
Invoke-Check 'server check tests' 'arena.desktop.ServerCheckTest', $pki
Invoke-Check 'network tests' 'arena.desktop.NetTest'
Invoke-Check 'data tests' 'arena.desktop.DataTest'
Invoke-Check 'media tests' 'arena.desktop.MediaTest'
Invoke-Check 'upload tests' 'arena.desktop.UploadTest'
Invoke-Check 'browse tests' 'arena.desktop.BrowseTest'
Invoke-Check 'update tests' 'arena.desktop.UpdateTest'
if (-not $Offline) {
    Invoke-Check 'TLS smoke test' 'arena.desktop.TlsSmoke'
}
if ($Account) {
    Invoke-Check 'account smoke test' 'arena.desktop.AccountSmoke', (Join-Path $root 'arena-token.txt')
}
if ($Upload) {
    Invoke-Check 'upload smoke test' 'arena.desktop.UploadSmoke', (Join-Path $root 'arena-token.txt')
}
if ($Browse) {
    Invoke-Check 'browse smoke test' 'arena.desktop.BrowseSmoke', (Join-Path $root 'arena-token.txt')
}
