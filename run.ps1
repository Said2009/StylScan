$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
& ./build.ps1
& java -Djava.awt.headless=true -jar build/stylscan.jar
