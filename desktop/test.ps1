# Compiles the shared TLS code for the PC and runs the checks.
#   .\desktop\test.ps1            offline checks, then live TLS to Are.na and S3
#   .\desktop\test.ps1 -Offline   offline checks only
param([switch]$Offline)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$jdk  = 'C:\Program Files (x86)\Eclipse Adoptium\jdk-8.0.462.8-hotspot\bin'
$out  = Join-Path $root 'build\desktop'

if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory -Force $out | Out-Null

# MIDP-only code (arena.net, SeedStore) is left out.
$dirs = "$root\src\arena\tls", "$PSScriptRoot\src"
$sources = @(Get-ChildItem $dirs -Recurse -Filter *.java | ForEach-Object FullName)
$sources += "$root\src\arena\store\Entropy.java"
& "$jdk\javac.exe" -nowarn -d $out @sources
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

& "$jdk\java.exe" -cp $out arena.desktop.CryptoCheck
if ($LASTEXITCODE -ne 0) { throw 'crypto checks failed' }
$pki = Join-Path $out 'testpki'
New-Item -ItemType Directory -Force $pki | Out-Null
& "$jdk\java.exe" -cp $out arena.desktop.ServerCheckTest $pki
if ($LASTEXITCODE -ne 0) { throw 'server check tests failed' }
if (-not $Offline) {
    & "$jdk\java.exe" -cp $out arena.desktop.TlsSmoke
    if ($LASTEXITCODE -ne 0) { throw 'TLS smoke test failed' }
}
