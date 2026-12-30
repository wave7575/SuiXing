#requires -Version 7.2
param([string]$JavaHome=$env:JAVA_HOME)
$ErrorActionPreference='Stop'
if (!$JavaHome) {throw 'Set JAVA_HOME to JDK 17'}
$j="$JavaHome/bin"
Set-Location "$PSScriptRoot/native"
$env:TEMP=$env:TMP="$PSScriptRoot/temp"
$env:CODEX_SERVER_NO_START='1'
$env:CODEX_HOME=$env:CODEX_DATA_DIR="$PSScriptRoot/temp/mock-state"
$env:CODEX_BIN="$PSScriptRoot/temp/no-such-cli"
$env:WORKDIRS='[]'
$env:CODEX_ALLOWED_ORIGINS=$env:CODEX_TRUSTED_PROXY_IPS=''
[void](New-Item -Force -ItemType Directory $env:CODEX_DATA_DIR)
# A generated 1x1 test image, not a device QR code.
[IO.File]::WriteAllBytes("$env:TEMP/pixel.png", [Convert]::FromBase64String('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII='))
New-Item -ItemType Directory -Force tests\classes |out-null
& "$j\javac.exe" -encoding UTF-8 -cp 'tests/*;lib/*' -d tests\classes tests\QrTest.java tests\Test.java tests\ControlsTest.java src\Controls.java tests\DeliveryTest.java tests\Integration.java src\Model.java src\Delivery.java src\Wire.java tests\StoreTest.java src\Store.java src\PhotoQueue.java tests\ReadingTest.java src\Reading.java
if($LASTEXITCODE){throw 'test compile failed'}
& "$j\java.exe" -ea -cp 'tests/classes;tests/*;lib/*' org.suixing.pocket.Test
if($LASTEXITCODE){throw 'test failed'}

$math=(Get-ChildItem tests\math\*.java).FullName
& "$j\javac.exe" -encoding UTF-8 -cp 'tests/classes;lib/*' -d tests\classes @math
if($LASTEXITCODE){throw 'math test compile failed'}
& "$j\java.exe" -ea -cp 'tests/classes;lib/*' org.suixing.pocket.LayoutTest
if($LASTEXITCODE){throw 'math layout failed'}

node tests\mock.mjs "$j\java.exe"
if($LASTEXITCODE){throw 'mock test failed'}

node tests\bridge.mjs
if($LASTEXITCODE){throw 'bridge tests failed'}

node tests\loader.mjs
if($LASTEXITCODE){throw 'gateway import failed'}

node tests\handoff.mjs
if($LASTEXITCODE){throw 'handoff checks failed'}

node tests\queue.mjs
if($LASTEXITCODE){throw 'desktop queue checks failed'}
node tests\setup.mjs "$j\java.exe"
if($LASTEXITCODE){throw 'local startup checks failed'}
