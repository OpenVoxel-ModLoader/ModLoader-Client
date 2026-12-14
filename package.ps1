# Builds the ready-to-use client bundle: dist\ModLoader-Client-v1.2.0-pre1-vgame-0.0.8.zip
# Contents: dist\<loader jar>, launch.bat/.ps1/.sh, instance\ skeleton, README, LICENSE.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root
$jar = 'dist\ModLoader-v1.2.0-pre1-vgame-0.0.8-client.jar'
if (!(Test-Path $jar)) { & cmd /c build.bat; if ($LASTEXITCODE -ne 0) { throw 'Build failed' } }
$stage = Join-Path $env:TEMP 'ModLoader-Client-bundle'
if (Test-Path $stage) { Remove-Item -Recurse -Force $stage }
$bundle = Join-Path $stage 'ModLoader-Client'
New-Item -ItemType Directory -Force (Join-Path $bundle 'dist') | Out-Null
Copy-Item $jar (Join-Path $bundle 'dist')
foreach ($f in 'launch.bat','launch.ps1','launch.sh','README.md','LICENSE') { Copy-Item $f $bundle }
foreach ($d in 'mods','config','lang','resourcepacks','sounds','music','logs','plugins','server') { New-Item -ItemType Directory -Force (Join-Path $bundle "instance\$d") | Out-Null }
Copy-Item 'instance\README.md' (Join-Path $bundle 'instance')
Copy-Item 'instance\sounds\README.md' (Join-Path $bundle 'instance\sounds')
Copy-Item 'instance\music\README.md' (Join-Path $bundle 'instance\music')
# Singleplayer runs the ModLoader server core in the integrated server: ship it (from ModLoader-Server next to this repo).
$core = Get-ChildItem -Path @('..\ModLoader-Server\dist', 'instance\server') -Filter 'ModLoader-v1.2.0-pre1-*-server.jar' -ErrorAction SilentlyContinue | Where-Object { $_.Name -notlike '*javadoc*' } | Select-Object -First 1
if ($core) { Copy-Item $core.FullName (Join-Path $bundle 'instance\server') } else { Write-Warning 'ModLoader server jar not found: singleplayer will run without server mods' }
$zip = Join-Path $root 'dist\ModLoader-Client-v1.2.0-pre1-vgame-0.0.8.zip'
if (Test-Path $zip) { Remove-Item $zip }
# Windows PowerShell 5 Compress-Archive writes '\' in entry names: Linux unzip then makes files called
# "ModLoader-X\logs\" instead of folders. The bundled tar (bsdtar) writes standard zips with '/'.
& tar.exe -a -c -f $zip -C $stage (Split-Path -Leaf $bundle)
if ($LASTEXITCODE -ne 0) { throw 'zip failed' }
Remove-Item -Recurse -Force $stage
Write-Host "Built $zip"
