# Yeni sürüm yayınlar:
#   1) app/build.gradle içinde versionCode ve versionName'i artırın
#   2) .\release.ps1 -Notes "Neler değişti"           (zorunlu güncelleme)
#      .\release.ps1 -Notes "..." -Optional            (isteğe bağlı güncelleme)
param([string]$Notes = "", [switch]$Optional)
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$gradle = Get-Content app/build.gradle -Raw
$code = [int]([regex]::Match($gradle, 'versionCode\s*=\s*(\d+)').Groups[1].Value)
$name = [regex]::Match($gradle, "versionName\s*=\s*'([^']+)'").Groups[1].Value
$current = Get-Content version.json -Raw | ConvertFrom-Json
if ($code -le $current.versionCode) { throw "versionCode ($code) yayındaki sürümden ($($current.versionCode)) büyük olmalı. app/build.gradle'ı güncelleyin." }

.\gradlew.bat assembleRelease --console=plain -q
if ($LASTEXITCODE -ne 0) { throw "Derleme başarısız" }
$apk = "app/build/outputs/apk/release/HotspotMonitor.apk"
Copy-Item app/build/outputs/apk/release/app-release.apk $apk -Force

# Önce APK'yı yayınla, sonra version.json'u: telefonlar APK hazır olmadan güncelleme görmesin.
gh release create "v$name" $apk --title "v$name" --notes $(if ($Notes) { $Notes } else { "Sürüm $name" })
if ($LASTEXITCODE -ne 0) { throw "GitHub release oluşturulamadı" }

$current.versionCode = $code
$current.versionName = $name
$current.force = -not $Optional
$current.notes = $Notes
[IO.File]::WriteAllText("$PSScriptRoot\version.json", ($current | ConvertTo-Json), (New-Object Text.UTF8Encoding $false))
git add -A
git commit -m "Sürüm $name"
git push
Write-Host "Yayınlandı: v$name (zorunlu: $(-not $Optional))"
