param(
    [string]$Platform = "$env:ANDROID_HOME/platforms/android-35",
    [string]$Tools = "$env:ANDROID_HOME/build-tools/35.0.0",
    [string]$Output = "$PSScriptRoot/build/Sonora-Android-debug.apk"
)
$ErrorActionPreference = 'Stop'
if ($env:JAVA_HOME) { $env:Path = "$env:JAVA_HOME/bin;$env:Path" }
if (!(Get-Command jar -ErrorAction Ignore)) {
    $jdk = (java -XshowSettings:properties -version 2>&1 | Select-String 'java.home =').ToString().Split('=',2)[1].Trim()
    $env:Path = "$jdk/bin;$env:Path"
}
function RunTool($exe, [string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE) { throw "$exe failed ($LASTEXITCODE)" }
}
$jar = "$Platform/android.jar"
$build = "$PSScriptRoot/build"
$classes = "$build/classes"
New-Item -ItemType Directory -Force $classes, (Split-Path $Output) | Out-Null
RunTool "$Tools/aapt2.exe" @('compile','--dir',"$PSScriptRoot/res",'-o',"$build/res.zip")
RunTool "$Tools/aapt2.exe" @('link','-I',$jar,'--manifest',"$PSScriptRoot/AndroidManifest.xml",'-o',"$build/app.apk","$build/res.zip")
RunTool javac @('--release','11','-encoding','UTF-8','-cp',$jar,'-d',$classes,"$PSScriptRoot/SongQueue.java","$PSScriptRoot/MainActivity.java")
RunTool jar @('cf',"$build/code.jar",'-C',$classes,'.')
RunTool java @('-cp',"$Tools/lib/d8.jar",'com.android.tools.r8.D8','--min-api','30','--lib',$jar,'--output',$build,"$build/code.jar")
RunTool jar @('uf',"$build/app.apk",'-C',$build,'classes.dex')
RunTool "$Tools/zipalign.exe" @('-f','4',"$build/app.apk","$build/aligned.apk")
$key = "$PSScriptRoot/.debug.keystore"
if (!(Test-Path $key)) {
    RunTool keytool @('-genkeypair','-keyalg','RSA','-keystore',$key,'-alias','androiddebugkey','-storepass','android','-keypass','android','-dname','CN=Android Debug','-validity','10000')
}
RunTool java @('-jar',"$Tools/lib/apksigner.jar",'sign','--ks',$key,'--ks-pass','pass:android','--out',$Output,"$build/aligned.apk")
RunTool java @('-jar',"$Tools/lib/apksigner.jar",'verify','--verbose',$Output)
