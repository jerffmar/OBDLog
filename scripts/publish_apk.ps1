param(
    [string]$HostAlias = "node0",
    [string]$RemoteDir = "/var/www/obdlog/downloads",
    [string]$PublicUrl = "https://node0.jerffmar.com/downloads/version.json"
)

$ErrorActionPreference = "Stop"
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$ApkPath = Join-Path $RepoRoot "OBDLog-debug.apk"
$GradlePath = Join-Path $RepoRoot "android-app\app\build.gradle.kts"

if (-not (Test-Path $ApkPath)) {
    throw "APK nao encontrado em $ApkPath"
}

$GradleText = Get-Content $GradlePath -Raw
$VCode = if ($GradleText -match 'versionCode\s*=\s*(\d+)') { $Matches[1] } else { "1" }
$VName = if ($GradleText -match 'versionName\s*=\s*"([^"]+)"') { $Matches[1] } else { "0.1.0" }
$ShortSha = (git -C $RepoRoot rev-parse --short HEAD 2>$null)
if (-not $ShortSha) { $ShortSha = "dev" } else { $ShortSha = $ShortSha.Trim() }
$BuiltAt = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")

$VerFile = Join-Path $env:TEMP "obdlog-version.json"
"{`"versionCode`":$VCode,`"versionName`":`"$VName`",`"builtAt`":`"$BuiltAt`",`"sha`":`"$ShortSha`"}" |
    Set-Content -Path $VerFile -Encoding ASCII -NoNewline

Write-Host "==> Publicando OBDLog v$VName (#$VCode, $ShortSha) em ${HostAlias}:$RemoteDir" -ForegroundColor Cyan
ssh $HostAlias "mkdir -p $RemoteDir"
scp $ApkPath "${HostAlias}:$RemoteDir/obdlog.apk.new"
scp $VerFile "${HostAlias}:$RemoteDir/version.json.new"
Remove-Item -Force $VerFile -ErrorAction SilentlyContinue
ssh $HostAlias "mv -f $RemoteDir/obdlog.apk.new $RemoteDir/obdlog.apk && mv -f $RemoteDir/version.json.new $RemoteDir/version.json && ls -lh $RemoteDir/"

Write-Host "==> Validando $PublicUrl" -ForegroundColor Cyan
$resp = Invoke-WebRequest -Uri "${PublicUrl}?t=$([DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds())" -UseBasicParsing -TimeoutSec 10
Write-Host "HTTP $($resp.StatusCode) -> $($resp.Content)" -ForegroundColor Green
