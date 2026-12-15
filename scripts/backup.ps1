# Local Backup Script for Campus Lost & Found (gitignored output in ./backups)
$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$dest = Join-Path $root "backups\$timestamp"
New-Item -ItemType Directory -Force -Path $dest | Out-Null

# 1. Backup uploaded item/claim media
$uploadsDir = Join-Path $root "backend\uploads"
if (Test-Path $uploadsDir) {
    Copy-Item -Path $uploadsDir -Destination (Join-Path $dest "uploads") -Recurse -Force
    Write-Output ("Backed up uploads -> " + (Join-Path $dest "uploads"))
}

# 2. Backup MySQL database if mysqldump and DB credentials are available via env or local overrides
$dbUser = if ($env:DB_USERNAME) { $env:DB_USERNAME } else { "root" }
$dbPass = $env:DB_PASSWORD
$localProps = Join-Path $root "backend\src\main\resources\application-local.properties"
if (-not $dbPass -and (Test-Path $localProps)) {
    foreach ($line in Get-Content $localProps) {
        if ($line -match '^spring\.datasource\.username=(.+)$') { $dbUser = $Matches[1].Trim() }
        if ($line -match '^spring\.datasource\.password=(.*)$') { $dbPass = $Matches[1].Trim() }
    }
}

$mysqldump = Get-Command mysqldump -ErrorAction SilentlyContinue
if ($mysqldump) {
    $sqlOut = Join-Path $dest "campus_lost_and_found.sql"
    if ($dbPass) {
        $env:MYSQL_PWD = $dbPass
    }
    try {
        & mysqldump --single-transaction --routines --triggers -u $dbUser campus_lost_and_found --result-file="$sqlOut"
        if ($LASTEXITCODE -eq 0) {
            Write-Output ("Backed up MySQL database -> " + $sqlOut)
        } else {
            Write-Warning "mysqldump exited with code $LASTEXITCODE"
        }
    } finally {
        Remove-Item Env:\MYSQL_PWD -ErrorAction SilentlyContinue
    }
} else {
    Write-Warning "mysqldump not found in PATH; uploads backed up without SQL dump."
}
