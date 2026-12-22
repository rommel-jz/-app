$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
if ((Test-Path runscore.jks) -or (Test-Path keystore.properties)) {
    throw 'Refusing to overwrite signing files.'
}
$keytool = if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME/bin/keytool.exe")) {
    "$env:JAVA_HOME/bin/keytool.exe"
} else {
    "$HOME/dev-env/jdk/jdk-17.0.21.1+2/bin/keytool.exe"
}
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$env:RUNSCORE_PASS = [Convert]::ToBase64String($bytes)
try {
    & $keytool -genkeypair -alias runscore -keystore runscore.jks -storetype PKCS12 -storepass:env RUNSCORE_PASS -keyalg RSA -keysize 3072 -validity 12000 -dname "CN=RunScore"
    if ($LASTEXITCODE -ne 0) { throw 'Key generation failed' }
    Set-Content -Path keystore.properties -Value "password=$env:RUNSCORE_PASS" -Encoding ascii
} finally {
    Remove-Item Env:RUNSCORE_PASS
}
