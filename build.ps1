#requires -Version 7.2
param(
  [string]$JavaHome=$env:JAVA_HOME,
  [string]$Sdk=$env:ANDROID_HOME,
  [string]$BuildTools="$Sdk/build-tools/35.0.0",
  [string]$PlatformJar="$Sdk/platforms/android-35/android.jar"
)
$ErrorActionPreference='Stop'
$root="$PSScriptRoot/native"
$j="$JavaHome/bin"; $bt=$BuildTools; $lib=$PlatformJar
foreach ($tool in "$j/javac.exe","$bt/aapt2.exe",$lib) {
  if (!(Test-Path $tool -PathType Leaf)) {throw "Missing tool: $tool"}
}
function Run($program){& $program @args; if($LASTEXITCODE){throw "Build failed: $program ($LASTEXITCODE)"}}
Set-Location $root
$env:TEMP=$env:TMP="$PSScriptRoot/temp"
$build="$root/build/$([guid]::NewGuid().ToString('N'))"
$out="$root/build/Suixing-debug.apk"
$ks="$PSScriptRoot/.local/debug.p12"
[void](New-Item -ItemType Directory -Force "$PSScriptRoot/.local",$env:TEMP)
# Never sweep unrelated local JARs or personal files into an APK.
$lock=Get-Content maven-lock.json -Raw | ConvertFrom-Json -AsHashtable
$assets=@('GPL-2.0.txt','LICENSE-ZXing.txt','LICENSE-commonmark-tables.txt','LICENSE-commonmark.txt',
  'LICENSE-engine.io-client-java.txt','LICENSE-jlatexmath.txt','LICENSE-socket.io-client-java.txt','NOTICE.txt') |
  ForEach-Object { Get-Item -LiteralPath "assets/$_" }
$libs=@()
# Keep third-party resources out of the source tree. Only use the pinned AAR.
$mathXml="$build\math\values\values.xml"
[void](New-Item -ItemType Directory -Force "$build/math/values")
foreach ($path in $lock.Keys) {
  $name=Split-Path $path -Leaf
  if ($name -like 'json-*.jar') {continue}
  if ($name -like '*-sources.jar') {
    $src=Get-Item -LiteralPath "assets/$([IO.Path]::ChangeExtension($name,'zip'))"
    if ((Get-FileHash $src.FullName).Hash -ne $lock[$path]) {throw 'Re-run setup.ps1'}
    $assets+=$src
    continue
  }
  $jar=Get-Item -LiteralPath "lib/$([IO.Path]::ChangeExtension($name,'jar'))"
  $libs+=$jar.FullName
  if ($name -like '*.aar') {
    $file="$PSScriptRoot/temp/downloads/$name"
    if ((Get-FileHash $file).Hash -ne $lock[$path]) {throw 'Re-run setup.ps1'}
    $aar=[IO.Compression.ZipFile]::OpenRead($file)
    try {
      foreach ($entry in $aar.Entries) {
        if (!$entry.Name) {continue}
        if ($entry.FullName -eq 'res/values/values.xml') {
          [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$mathXml)
          continue
        }
        if ($entry.FullName -eq 'classes.jar') { $local=$jar }
        elseif ($entry.FullName.StartsWith('assets/org/')) {
          $local=Get-Item -LiteralPath $entry.FullName
          $assets+=$local
        } else {continue}
        $stream=$entry.Open()
        try { $hash=(Get-FileHash -InputStream $stream).Hash } finally { $stream.Dispose() }
        if ((Get-FileHash $local.FullName).Hash -ne $hash) {throw 'AAR content changed. Re-run setup.ps1'}
      }
    } finally { $aar.Dispose() }
  } elseif ((Get-FileHash $jar.FullName).Hash -ne $lock[$path]) {throw 'JAR changed. Re-run setup.ps1'}
}
$cp=$libs -join ';'
New-Item -ItemType Directory -Path "$build\gen","$build\classes","$build\dex" | Out-Null
Run "$bt\aapt2.exe" compile --dir res -o "$build\res.zip"
# aapt2 on Windows cannot always enumerate absolute paths with non-ASCII parents.
Push-Location $build
try { Run "$bt\aapt2.exe" compile --dir math -o math.zip } finally { Pop-Location }
Run "$bt\aapt2.exe" link -I $lib --manifest AndroidManifest.xml --java "$build\gen" --extra-packages ru.noties.jlatexmath.android -o "$build\raw.apk" "$build\res.zip" "$build\math.zip"
$sources=@((Get-ChildItem -Recurse src,"$build\gen" -Filter '*.java').FullName)
Run "$j\javac.exe" "-J-Djava.io.tmpdir=$env:TEMP" "-J-Duser.language=en" -encoding UTF-8 -source 8 -target 8 -bootclasspath "$bt\core-lambda-stubs.jar;$lib" -classpath $cp -d "$build\classes" @sources
[IO.Compression.ZipFile]::CreateFromDirectory("$build\classes","$build\app.jar")
Run "$j\java.exe" "-Djava.io.tmpdir=$env:TEMP" -cp "$bt\lib\d8.jar" com.android.tools.r8.D8 --release --lib $lib --min-api 26 --output "$build\dex" "$build\app.jar" @libs
$license=Get-Item -LiteralPath "$PSScriptRoot/LICENSE"
$zip=[IO.Compression.ZipFile]::Open("$build\raw.apk",'Update');try{
 [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$license.FullName,'assets/LICENSE-Suixing.txt')
 [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,"$build\dex\classes.dex",'classes.dex')
 # Windows aapt2 can store nested -A paths using backslashes. Emit canonical ZIP names.
 foreach($asset in $assets){
   $name=$asset.FullName.Substring($root.Length+1).Replace('\','/')
   [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$asset.FullName,$name)
 }
 # Java resource lookups must see the entity table at the APK root, not under assets/.
 $cm=[IO.Compression.ZipFile]::OpenRead("$root\lib\commonmark-0.22.0.jar")
 try {
   $entry='org/commonmark/internal/util/entities.properties'
   $src=$cm.GetEntry($entry).Open();$dst=$zip.CreateEntry($entry).Open()
   try{$src.CopyTo($dst)}finally{$dst.Dispose();$src.Dispose()}
 }finally{$cm.Dispose()}
}finally{$zip.Dispose()}
Run "$bt\zipalign.exe" -f 4 "$build\raw.apk" "$build\aligned.apk"

# Debug keys never leave this checkout. The standard debug password is NOT for releases.
if (!(Test-Path $ks)) {
  Run "$j/keytool.exe" "-J-Duser.language=en" -genkeypair -storetype PKCS12 -keystore $ks -alias androiddebugkey -storepass android -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Android Debug,O=Android,C=US'
}
Run "$j/java.exe" -jar "$bt/lib/apksigner.jar" sign --ks $ks --ks-pass pass:android --v4-signing-enabled false --out "$build/signed.apk" "$build/aligned.apk"
Run "$j\java.exe" -jar "$bt\lib\apksigner.jar" verify --verbose "$build\signed.apk"
Run "$bt\zipalign.exe" -c 4 "$build\signed.apk"
Push-Location $build
try { $info=Run "$bt\aapt.exe" dump badging signed.apk } finally { Pop-Location }
if ($info[0] -notmatch "package: name='org[.]suixing[.]pocket'"){throw 'Unexpected package'}
$info[0]
$package=[IO.Compression.ZipFile]::OpenRead("$build\signed.apk")
try {
 foreach($asset in $assets){
   $name=$asset.FullName.Substring($root.Length+1).Replace('\','/')
   $entry=$package.GetEntry($name)
   if(!$entry -or $entry.Length -ne $asset.Length){throw "Bad packaged asset: $name"}
 }
 if($package.GetEntry('assets/LICENSE-Suixing.txt').Length -ne $license.Length){throw 'Missing Suixing license'}
 if(!$package.GetEntry('org/commonmark/internal/util/entities.properties')){throw 'Missing CommonMark entity table'}
}finally{$package.Dispose()}
Copy-Item -LiteralPath "$build\signed.apk" -Destination $out -Force
Get-FileHash $out | Format-List Hash
Write-Host "Debug APK: $out"
