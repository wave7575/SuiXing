#requires -Version 7.2
param([switch]$SkipNpm)
$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
  $cache = "$PSScriptRoot/temp/downloads"
  [void](New-Item -Force -ItemType Directory $cache,native/lib)
  if (!$SkipNpm) {
    npm --prefix codex-mobile ci --ignore-scripts --omit=dev --no-fund --no-audit
    if ($LASTEXITCODE) {throw 'npm ci failed'}
  }
  $lock = Get-Content native/maven-lock.json -Raw | ConvertFrom-Json -AsHashtable
  foreach ($path in $lock.Keys) {
    $name = Split-Path $path -Leaf
    $file = "$cache/$name"
    if (!(Test-Path $file) -or (Get-FileHash $file).Hash -ne $lock[$path]) {
      Write-Host "Maven Central: $name"
      curl.exe --fail --silent --show-error --retry 2 --max-time 90 "https://repo.maven.apache.org/maven2/$path" -o $file
      if ($LASTEXITCODE -or (Get-FileHash $file).Hash -ne $lock[$path]) {throw "Download or SHA-256 check failed: $name"}
    }
    switch -Wildcard ($name) {
      '*.aar' {
        [IO.Compression.ZipFile]::ExtractToDirectory($file,"$cache/math",$true)
        Copy-Item "$cache/math/classes.jar" "native/lib/$([IO.Path]::ChangeExtension($name,'jar'))" -Force
        # Only copy the resources listed in this exact, verified AAR.
        $aar=[IO.Compression.ZipFile]::OpenRead($file)
        try {
          foreach ($entry in $aar.Entries) {
            if ($entry.Name -and $entry.FullName.StartsWith('assets/org/')) {
              $dest=Join-Path "$PSScriptRoot/native" $entry.FullName
              [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($dest))
              [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$dest,$true)
            }
          }
        } finally { $aar.Dispose() }
      }
      '*-sources.jar' { Copy-Item $file "native/assets/$([IO.Path]::ChangeExtension($name,'zip'))" -Force }
      'json-*.jar' { Copy-Item $file native/tests -Force }
      default { Copy-Item $file native/lib -Force }
    }
  }
} finally {Pop-Location}
