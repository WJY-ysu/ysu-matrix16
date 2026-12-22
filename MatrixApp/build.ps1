param([string]$BuildTools=$env:BT,[string]$AndroidJar=$env:ANDROID_JAR)
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
if (!$BuildTools -or !$AndroidJar -or !$env:JAVA_HOME) { throw "Set BT, ANDROID_JAR and JAVA_HOME first." }
$j=Join-Path $env:JAVA_HOME 'bin'
function Invoke-BuildStep($exe,[string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE) { throw "$exe failed with code $LASTEXITCODE" }
}
$w=Join-Path $env:TEMP ("ysu-app-"+[guid]::NewGuid())
New-Item -ItemType Directory "$w\classes","$w\dex" | Out-Null
Invoke-BuildStep "$BuildTools\aapt2.exe" @("compile","--dir","res","-o","$w\res.zip")
Invoke-BuildStep "$BuildTools\aapt2.exe" @("link","-I",$AndroidJar,"-A","assets","--manifest","AndroidManifest.xml","-o","$w\app.apk","$w\res.zip")
$sources=@(Get-ChildItem src -Recurse -Filter *.java | ForEach-Object FullName)
Invoke-BuildStep "$j\javac.exe" (@("--release","8","-encoding","UTF-8","-classpath",$AndroidJar,"-d","$w\classes")+$sources)
Invoke-BuildStep "$j\jar.exe" @("cf","$w\code.jar","-C","$w\classes",".")
Invoke-BuildStep "$j\java.exe" @("-cp","$BuildTools\lib\d8.jar","com.android.tools.r8.D8","--min-api","23","--lib",$AndroidJar,"--output","$w\dex","$w\code.jar")
Invoke-BuildStep "$j\jar.exe" @("uMf","$w\app.apk","-C","$w\dex","classes.dex")
Invoke-BuildStep "$BuildTools\zipalign.exe" @("-p","4","$w\app.apk","$w\aligned.apk")
$keyDir=Join-Path $env:LOCALAPPDATA 'YSUMatrixSigning'
New-Item -ItemType Directory $keyDir -Force | Out-Null
$key=Join-Path $keyDir 'matrix.p12'
$secret=Join-Path $keyDir 'password.dpapi'
if (!(Test-Path $key)) {
    $bytes=New-Object byte[] 32
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    $env:MATRIX_SIGN_PASS=[Convert]::ToBase64String($bytes)
    ConvertTo-SecureString $env:MATRIX_SIGN_PASS -AsPlainText -Force | ConvertFrom-SecureString | Set-Content $secret
    Invoke-BuildStep "$j\keytool.exe" @("-genkeypair","-keystore",$key,"-storetype","PKCS12","-storepass:env","MATRIX_SIGN_PASS","-alias","matrix","-keyalg","RSA","-keysize","3072","-validity","10000","-dname","CN=Matrix16 Local")
} else {
    $env:MATRIX_SIGN_PASS=[Net.NetworkCredential]::new('',(Get-Content $secret | ConvertTo-SecureString)).Password
}
try {
    Invoke-BuildStep "$j\java.exe" @("-jar","$BuildTools\lib\apksigner.jar","sign","--ks",$key,"--ks-pass","env:MATRIX_SIGN_PASS","--out","Matrix16.apk","$w\aligned.apk")
} finally { $env:MATRIX_SIGN_PASS=$null }
Invoke-BuildStep "$j\java.exe" @("-jar","$BuildTools\lib\apksigner.jar","verify","--verbose","Matrix16.apk")
Invoke-BuildStep "$BuildTools\zipalign.exe" @("-c","4","Matrix16.apk")
Get-Item Matrix16.apk | Select-Object Name,Length
