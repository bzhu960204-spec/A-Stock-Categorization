param(
  # Backup zip to restore: a path, or a file name inside backend/data/backups. Omit to list the available backups.
  [Parameter(Position = 0)]
  [string]$Backup = '',
  # Data folder holding stockdb.mv.db and files/ (default backend/data).
  [string]$DataDir = '',
  # Do not ask for confirmation.
  [switch]$Force
)

# Restores a backup made by backup-db.cmd or by the app (backend/data/backups/stockdb-*.zip):
#  - stockdb.mv.db        -> <DataDir>/stockdb.mv.db
#  - files/** (if any)    -> <DataDir>/files/**   (Idea attachments, see app.files.dir)
# The current database and files are first moved to <DataDir>/pre-restore-<time>/, nothing is deleted.
# The app must be stopped. Backups made before attachments moved to files (D3) contain no files/; the next start
# moves the attachments out of the restored database by itself (Flyway V11).

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem

$scriptRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$dataDir = if ($DataDir) { $DataDir } else { Join-Path $scriptRoot 'backend\data' }
$backupDir = Join-Path $dataDir 'backups'

if (-not $Backup) {
  Write-Host 'Usage: restore-db.cmd <backup zip> [-DataDir <dir>] [-Force]'
  if (Test-Path $backupDir) {
    Write-Host "Newest backups in ${backupDir}:"
    Get-ChildItem $backupDir -Filter 'stockdb-*.zip' | Sort-Object Name -Descending | Select-Object -First 10 |
      ForEach-Object { Write-Host ("  {0}  ({1:N0} KB)" -f $_.Name, ($_.Length / 1KB)) }
  }
  exit 1
}

$zipPath = if (Test-Path -LiteralPath $Backup) { $Backup } else { Join-Path $backupDir $Backup }
if (-not (Test-Path -LiteralPath $zipPath)) { throw "Backup not found: $Backup" }
$zipPath = (Resolve-Path -LiteralPath $zipPath).ProviderPath

$dbFile = Join-Path $dataDir 'stockdb.mv.db'
$filesDir = Join-Path $dataDir 'files'

# The app keeps the database file open; refuse to touch it while that is the case.
if (Test-Path -LiteralPath $dbFile) {
  try {
    $probe = [System.IO.File]::Open($dbFile, 'Open', 'ReadWrite', 'None')
    $probe.Dispose()
  } catch {
    throw "The database is in use ($dbFile). Stop the app first."
  }
}

$zip = [System.IO.Compression.ZipFile]::OpenRead($zipPath)
try {
  $dbEntry = $zip.Entries | Where-Object { $_.FullName -eq 'stockdb.mv.db' }
  if (-not $dbEntry) { throw "$zipPath does not contain stockdb.mv.db" }
  # Older offline backups made with Compress-Archive may use "\" separators.
  $fileEntries = @($zip.Entries | Where-Object {
      ($_.FullName -replace '\\', '/') -like 'files/*' -and $_.Name -ne '' })

  Write-Host "Restore $zipPath"
  Write-Host "  database      -> $dbFile"
  Write-Host "  files/ ($($fileEntries.Count)) -> $filesDir"
  if (-not $Force) {
    $answer = Read-Host 'Current database and files will be moved aside. Continue? (y/N)'
    if ($answer -notmatch '^(y|yes)$') { Write-Host 'Cancelled.'; exit 1 }
  }

  $aside = Join-Path $dataDir ('pre-restore-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
  New-Item -ItemType Directory -Path $aside | Out-Null
  if (Test-Path -LiteralPath $dbFile) { Move-Item -LiteralPath $dbFile -Destination $aside }
  if (Test-Path -LiteralPath $filesDir) { Move-Item -LiteralPath $filesDir -Destination $aside }

  [System.IO.Compression.ZipFileExtensions]::ExtractToFile($dbEntry, $dbFile)
  $filesRoot = [System.IO.Path]::GetFullPath($filesDir).TrimEnd('\') + '\'
  foreach ($e in $fileEntries) {
    $rel = ($e.FullName -replace '\\', '/').Substring('files/'.Length)
    $dest = [System.IO.Path]::GetFullPath((Join-Path $filesDir $rel))
    if (-not $dest.StartsWith($filesRoot, [System.StringComparison]::OrdinalIgnoreCase)) {
      throw "Unsafe entry in backup: $($e.FullName)"
    }
    New-Item -ItemType Directory -Path (Split-Path -Parent $dest) -Force | Out-Null
    [System.IO.Compression.ZipFileExtensions]::ExtractToFile($e, $dest)
  }
} finally {
  $zip.Dispose()
}

Write-Host "Restored. The previous database and files are in $aside"
if ($fileEntries.Count -eq 0) {
  Write-Host 'This backup has no files/: if it predates D3, the next start moves the attachments out of the database (V11).'
}
