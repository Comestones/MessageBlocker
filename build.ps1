param(
    [string] $Jdk = $env:JAVA_HOME,
    [string] $Sdk = $env:ANDROID_HOME,
    [switch] $TestOnly
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

function Invoke-AndroidBuildStep {
    param([string] $Program, [string[]] $Parameters)
    & $Program @Parameters
    if ($LASTEXITCODE -ne 0) { throw "Build command failed ($LASTEXITCODE) $Program" }
}

Push-Location -LiteralPath $PSScriptRoot
try {
    if (!$Jdk) {
        $Jdk = (Get-ChildItem -Path '.tools/jdk-17*' -Directory | Select-Object -First 1).FullName
    }
    if (!$Sdk) { $Sdk = Join-Path $PSScriptRoot '.tools/sdk' }
    $java = Join-Path $Jdk 'bin/java.exe'
    $javac = Join-Path $Jdk 'bin/javac.exe'
    $jar = Join-Path $Jdk 'bin/jar.exe'
    $project = 'app/src/main'
    $source = "$project/java/local/smsfilter"
    $temp = "build/$([guid]::NewGuid().ToString('N'))"
    New-Item -ItemType Directory -Path "$temp/test","$temp/gen","$temp/classes","$temp/dex" -Force | Out-Null
    Invoke-AndroidBuildStep $javac @('-encoding','UTF-8','-d',"$temp/test","$source/SmsClassifier.java",
        "$source/MessageBatch.java","$source/FilterRules.java",'tests/ClassifierTest.java')
    Invoke-AndroidBuildStep $java @('-cp',"$temp/test",'ClassifierTest')
    if ($TestOnly) { return }

    $tools = Join-Path $Sdk 'build-tools/36.0.0'
    if (!(Test-Path -LiteralPath $tools)) { $tools = Join-Path $Sdk 'build-tools/android-16' }
    $platform = Join-Path $Sdk 'platforms/android-36/android.jar'
    $aapt = Join-Path $tools 'aapt2.exe'
    Invoke-AndroidBuildStep $aapt @('compile','--dir',"$project/res",'-o',"$temp/res.zip")
    Invoke-AndroidBuildStep $aapt @('link','--manifest',"$project/AndroidManifest.xml",'-I',$platform,
        '--custom-package','local.smsfilter','--java',"$temp/gen",'-o',"$temp/base.apk","$temp/res.zip")
    $sources = (Get-ChildItem "$project/java","$temp/gen" -File -Filter '*.java' -Recurse).FullName
    Invoke-AndroidBuildStep $javac (@('-encoding','UTF-8','-source','8','-target','8','-bootclasspath',
        "$platform;$tools/core-lambda-stubs.jar",'-d',"$temp/classes") + $sources)
    Invoke-AndroidBuildStep $jar @('cf',"$temp/app.jar",'-C',"$temp/classes",'.')
    Invoke-AndroidBuildStep $java @('-cp',"$tools/lib/d8.jar",'com.android.tools.r8.D8','--release',
        '--min-api','31','--lib',$platform,'--output',"$temp/dex","$temp/app.jar")
    Invoke-AndroidBuildStep $jar @('uf',"$temp/base.apk",'-C',"$temp/dex",'classes.dex')
    Invoke-AndroidBuildStep "$tools/zipalign.exe" @('-f','4',"$temp/base.apk","$temp/aligned.apk")

    # A separate persistent key for the personal distribution. The password is
    # protected by Windows DPAPI for this user, and is never a command argument.
    $key = '.tools/smsfilter-release.p12'
    $lock = '.tools/smsfilter-release.dpapi'
    $file = 'dist/SmsFilter-1.0.0.apk'
    New-Item -ItemType Directory -Path '.tools','dist' -Force | Out-Null
    if (!(Test-Path -LiteralPath $lock)) {
        if (Test-Path -LiteralPath $key) { throw 'Signing password is missing. Restore the original DPAPI file.' }
        $random = New-Object byte[] 32
        $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
        try { $rng.GetBytes($random) } finally { $rng.Dispose() }
        ConvertTo-SecureString ([Convert]::ToBase64String($random)) -AsPlainText -Force |
            ConvertFrom-SecureString | Set-Content -LiteralPath $lock -Encoding ASCII
    }
    $signer = Join-Path $tools 'lib/apksigner.jar'
    $secret = Get-Content -LiteralPath $lock | ConvertTo-SecureString
    try {
        $env:SMSFILTER_LOCAL_PASS = [System.Net.NetworkCredential]::new('', $secret).Password
        if (!(Test-Path -LiteralPath $key)) {
            Invoke-AndroidBuildStep "$Jdk/bin/keytool.exe" @('-genkeypair','-keystore',$key,'-storetype',
                'PKCS12','-storepass:env','SMSFILTER_LOCAL_PASS','-alias','smsfilter','-keyalg','EC',
                '-groupname','secp256r1','-validity','10000','-dname','CN=Local SMS Filter')
        }
        Invoke-AndroidBuildStep $java @('-jar',$signer,'sign','--ks',$key,'--ks-pass','env:SMSFILTER_LOCAL_PASS',
            '--v4-signing-enabled','false','--out',"$temp/signed.apk","$temp/aligned.apk")
    } finally {
        $env:SMSFILTER_LOCAL_PASS = $null
        $secret.Dispose()
    }
    Invoke-AndroidBuildStep $java @('-jar',$signer,'verify','--verbose','--print-certs',"$temp/signed.apk")
    Invoke-AndroidBuildStep "$tools/zipalign.exe" @('-c','4',"$temp/signed.apk")
    $permissions = & $aapt dump permissions "$temp/signed.apk"
    $uses = @($permissions | Where-Object { $_ -match 'uses-permission' })
    if ($LASTEXITCODE -ne 0 -or $uses.Count -ne 1 -or $uses[0] -notmatch "'android\.permission\.READ_SMS'") {
        throw "Unexpected permissions: $permissions"
    }
    $permissions
    Copy-Item -LiteralPath "$temp/signed.apk" -Destination $file
    Set-Content -LiteralPath 'build/last-success.txt' -Value $temp -Encoding ASCII
    $hash = Get-FileHash -Path $file -Algorithm SHA256
    ($hash.Hash.ToLowerInvariant() + '  ' + [IO.Path]::GetFileName($file)) |
        Set-Content -LiteralPath "$file.sha256" -Encoding ASCII
    $hash | Format-List
} finally {
    Pop-Location
}
