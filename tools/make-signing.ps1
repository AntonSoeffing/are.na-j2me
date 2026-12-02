# Makes a new root certificate and code-signing key in signing\ (not in git).
#   .\tools\make-signing.ps1 -Name 'Arena J2ME Root 2'
# The phone must be given the new root before it accepts anything signed with this key:
# copy both files in signing\phone to /tpa/preset/default and reboot (docs\device-notes.md).
# Use a name that is not on the phone yet.
#   -Dir signing-release   makes them in another folder (the keys for public releases are kept
#                          apart from the ones that sign your own builds).
param([Parameter(Mandatory)][string]$Name, [string]$Dir = 'signing')

$ErrorActionPreference = 'Stop'
$root    = Split-Path $PSScriptRoot -Parent
# Set JAVA8_HOME if your JDK 8 is not here.
$jdkHome = if ($env:JAVA8_HOME) { $env:JAVA8_HOME } else { 'C:\Program Files (x86)\Eclipse Adoptium\jdk-8.0.462.8-hotspot' }
$keytool = Join-Path $jdkHome 'bin\keytool.exe'
if (-not (Test-Path $keytool)) { throw "No keytool at $keytool. Install a JDK 8, or set JAVA8_HOME to it." }
$signing = if ([IO.Path]::IsPathRooted($Dir)) { $Dir } else { Join-Path $root $Dir }
$phone   = Join-Path $signing 'phone'
$store   = Join-Path $signing 'arena.jks'
$pass    = Join-Path $signing 'keystore.pass'

if (Test-Path $store) { throw "$store exists. Move signing\ away first; its keys cannot be made again." }
New-Item -ItemType Directory -Force $phone | Out-Null

$bytes = New-Object byte[] 24
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
[IO.File]::WriteAllText($pass, [Convert]::ToBase64String($bytes))

function Invoke-Keytool([string[]]$arguments) {
    & $keytool @arguments -keystore $store -storepass:file $pass
    if ($LASTEXITCODE -ne 0) { throw "keytool $($arguments[0]) failed" }
}

# SHA-1 with RSA is what the phone accepts. The early start date survives a reset clock.
$key = '-keyalg', 'RSA', '-keysize', '2048', '-sigalg', 'SHA1withRSA',
    '-startdate', '2007/01/01 00:00:00', '-validity', '11322', '-keypass:file', $pass

Invoke-Keytool (@('-genkeypair', '-alias', 'arena-ca', '-dname', "CN=$Name, O=Arena J2ME",
    '-ext', 'bc:c=ca:true,pathlen:0', '-ext', 'ku:c=keyCertSign,cRLSign') + $key)
Invoke-Keytool (@('-genkeypair', '-alias', 'arena-sign',
    '-dname', "CN=$Name signer, O=Arena J2ME") + $key)

$request = Join-Path $signing 'arena-sign.csr'
$signed  = Join-Path $signing 'arena-sign.cer'
$ca      = Join-Path $phone 'arena-ca2.cer'
Invoke-Keytool '-exportcert', '-alias', 'arena-ca', '-file', $ca
Invoke-Keytool '-certreq', '-alias', 'arena-sign', '-file', $request, '-keypass:file', $pass
Invoke-Keytool '-gencert', '-alias', 'arena-ca', '-infile', $request, '-outfile', $signed,
    '-sigalg', 'SHA1withRSA', '-startdate', '2007/01/01 00:00:00', '-validity', '11322',
    '-ext', 'ku:c=digitalSignature', '-ext', 'eku=codeSigning', '-keypass:file', $pass
# The reply goes in on top of the root, so the keystore holds the whole chain.
Invoke-Keytool '-importcert', '-alias', 'arena-sign', '-file', $signed, '-noprompt',
    '-keypass:file', $pass
Remove-Item $request, $signed

$xml = @"
<?xml version="1.0" encoding="utf-8"?>
<customization>
   <security>
      <certificate>
         <name>$([Security.SecurityElement]::Escape($Name))</name>
         <type>x509</type>
         <storage>java-3p</storage>
         <datafile>arena-ca2.cer</datafile>
         <modifiable>true</modifiable>
         <activated>true</activated>
      </certificate>
   </security>
</customization>
"@
[IO.File]::WriteAllText((Join-Path $phone 'default_upgrade.xml'), $xml)

"Made $store"
"Back up $signing somewhere outside this computer."
Get-ChildItem $phone | Select-Object FullName, Length
