param([string] $Jdk, [string] $Maven, [string] $Sdk = $env:ANDROID_HOME)
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath (Join-Path $PSScriptRoot '../..')
try {
    if (!$Jdk) { $Jdk = (Get-ChildItem -Path '.tools/jdk-21*' -Directory | Select-Object -First 1).FullName }
    if (!$Sdk) { $Sdk = Join-Path $PWD '.tools/sdk' }
    if (!$Maven) { $Maven = '.tools/apache-maven-3.9.11/bin/mvn.cmd' }
    $out = Get-Content -LiteralPath build/last-success.txt -TotalCount 1
    if (!(Test-Path -LiteralPath '.tools/robo/robolectric-4.16.1.jar')) {
        $oldHome = $env:JAVA_HOME
        try {
            $env:JAVA_HOME = $Jdk
            & $Maven "-Dmaven.repo.local=$PWD\.tools\m2" -f tests/android/pom.xml --no-transfer-progress -B org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies "-DoutputDirectory=$PWD\.tools\robo"
            if ($LASTEXITCODE) { throw 'Maven failed' }
        } finally { $env:JAVA_HOME = $oldHome }
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    foreach ($aar in Get-ChildItem '.tools/robo/*.aar') {
        $inputArchive = [IO.Compression.ZipFile]::OpenRead($aar.FullName)
        try {
            $file = [IO.Path]::ChangeExtension($aar.FullName, 'jar')
            [IO.Compression.ZipFileExtensions]::ExtractToFile($inputArchive.GetEntry('classes.jar'), $file, $true)
        } finally { $inputArchive.Dispose() }
    }
    $checks = "$out/android-tests"
    New-Item -ItemType Directory -Path "$checks/com/android/tools" -Force | Out-Null
    @("android_resource_apk=$out/signed.apk", "android_merged_manifest=app/src/main/AndroidManifest.xml",
        "android_custom_package=local.smsfilter.pixel") | Set-Content -LiteralPath "$checks/com/android/tools/test_config.properties" -Encoding ASCII
    $cp = "$checks;$out/classes;.tools/robo/*"
    & "$Jdk/bin/javac.exe" '-J-Duser.language=en' -proc:none -encoding UTF-8 -cp "$Sdk/platforms/android-36/android.jar;$cp" -d $checks tests/android/AndroidChecks.java
    if ($LASTEXITCODE) { throw 'Android test compilation failed' }
    & "$Jdk/bin/java.exe" '-Duser.language=en' '-Dfile.encoding=UTF-8' '-DmakeScreenshots=true' '-Drobolectric.offline=true' '-Drobolectric.dependency.dir=.tools/robo' -cp $cp org.junit.runner.JUnitCore local.smsfilter.AndroidChecks
    if ($LASTEXITCODE) { throw 'Android tests failed' }
} finally { Pop-Location }
