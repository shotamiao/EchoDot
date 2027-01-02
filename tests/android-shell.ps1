param([Parameter(Mandatory=$true)][string]$Robolectric, [string]$Sdk=$env:ANDROID_HOME)
$ErrorActionPreference='Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
if (!$Sdk) { $Sdk="$PWD\.build\sdk" }
$api="$Sdk\platforms\android-36\android.jar"
if (!(Test-Path -LiteralPath $api)) { $api="$Sdk\android-36\android.jar" }
$lib=(Resolve-Path -LiteralPath $Robolectric).Path
$work="$PWD\.build\shell-tests"
$build="$PWD\.build\android-trial"
$version=(Get-Content -LiteralPath VERSION -Raw -Encoding utf8).Trim()
$apk=(Resolve-Path -LiteralPath "release\v$version\EchoDot-v$version-Android.apk").Path
$classes=(Get-Content -LiteralPath "$build\classpath.txt" -Raw).Trim()
$dest="$work\classes\com\android\tools"
New-Item -ItemType Directory -Path $dest,"$work\empty","$work\home","$work\tmp" -Force | Out-Null
$config=@(
    "android_merged_manifest=$build\AndroidManifest.xml"
    "android_resource_apk=$apk"
    "android_custom_package=me.echodot.presence"
    "android_merged_resources=$PWD\android\res"
    "android_merged_assets=$work\empty"
) -join [Environment]::NewLine
[IO.File]::WriteAllText("$dest\test_config.properties",$config.Replace('\','/'))
$cp="$work\classes;$classes;$lib\lib\*;$api"
& javac -proc:none -encoding UTF-8 -cp $cp -d "$work\classes" tests\AndroidShellTest.java
if ($LASTEXITCODE) { throw 'Cannot compile Android shell tests' }
& java -Xmx2g '-Dfile.encoding=UTF-8' "-Djava.io.tmpdir=$work\tmp" "-Duser.home=$work\home" "-Dshell.artifacts=$work" '-Drobolectric.offline=true' "-Drobolectric.dependency.dir=$lib" -cp $cp org.junit.runner.JUnitCore me.echodot.presence.AndroidShellTest
if ($LASTEXITCODE) { throw 'Android shell tests failed' }
