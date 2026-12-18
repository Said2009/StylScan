$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Force -Path 'build/classes' | Out-Null
$sources = Get-ChildItem 'src/main/java/stylscan/*.java' | ForEach-Object FullName
& javac -encoding UTF-8 -d build/classes $sources
if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed.' }
& jar --create --file build/stylscan.jar --main-class stylscan.Main -C build/classes . -C src/main/resources .
if ($LASTEXITCODE -ne 0) { throw 'Jar creation failed.' }
Write-Host 'Build complete: build/stylscan.jar'
