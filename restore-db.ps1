param(
  # Backup zip to restore: a path, or a file name inside backend/data/backups. Omit to list the available backups.
  [Parameter(Position = 0)]
  [string]$Backup = '',
  # Data folder holding stockdb.mv.db and files/ (default backend/data).
  [string]$DataDir = '',
  # Do not ask for confirmation.
  [switch]$Force
)

# Restores a backup made by backup-db.cmd or by the app (backend/data/backups/stockdb-*.zip). Two formats:
#  - online backups (the app's automatic ones, backup-db.cmd while the app runs): stockdb.sql, a consistent SQL script.
#    The database is rebuilt from it with H2 RunScript, using the H2 version recorded in backup-info.properties
#    (found in ~/.m2 or inside backend/target/*.jar). Needs java on PATH or JAVA_HOME.
#  - offline backups (backup-db.cmd while the app is stopped) and backups from before D2b: stockdb.mv.db, copied as is.
# files/** (Idea attachments and editor images, see app.files.dir) -> <DataDir>/files/**
# The current database and files are first moved to <DataDir>/pre-restore-<time>/ (put back if the restore fails).
# The app must be stopped. Backups made before attachments moved to files (D3) contain no files/; the next start
# moves the attachments and images out of the restored database by itself (Flyway V11 / V12).
# A database rebuilt from a script uses DB_USERNAME / DB_PASSWORD (environment or the repo-root .env, default sa / empty).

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

function Get-Setting([string]$name, [string]$default) {
  $value = [Environment]::GetEnvironmentVariable($name)
  if ($value) { return $value }
  $envFile = Join-Path $scriptRoot '.env'
  if (Test-Path $envFile) {
    foreach ($line in Get-Content $envFile) {
      if ($line -match "^\s*$name\s*=\s*(.*?)\s*$") { return $Matches[1] }
    }
  }
  return $default
}

# The H2 jar of exactly the version that wrote the script, so the rebuilt file matches the app's storage format.
function Find-H2Jar([string]$version) {
  $m2 = Join-Path $env:USERPROFILE ".m2\repository\com\h2database\h2\$version\h2-$version.jar"
  if (Test-Path $m2) { return $m2 }
  $entryName = "BOOT-INF/lib/h2-$version.jar"
  foreach ($appJar in Get-ChildItem (Join-Path $scriptRoot 'backend\target') -Filter '*.jar' -ErrorAction SilentlyContinue) {
    $archive = [System.IO.Compression.ZipFile]::OpenRead($appJar.FullName)
    try {
      $entry = $archive.Entries | Where-Object { $_.FullName -eq $entryName }
      if ($entry) {
        $copy = Join-Path ([System.IO.Path]::GetTempPath()) "restore-h2-$version.jar"
        [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $copy, $true)
        return $copy
      }
    } finally {
      $archive.Dispose()
    }
  }
  throw "H2 $version not found (looked in ~/.m2 and backend/target/*.jar). Build the backend once (mvn package) and retry."
}

function Find-Java {
  if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) { return (Join-Path $env:JAVA_HOME 'bin\java.exe') }
  $cmd = Get-Command java -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  throw 'java not found: set JAVA_HOME or put java on PATH.'
}

$zip = [System.IO.Compression.ZipFile]::OpenRead($zipPath)
$aside = $null
$tempSql = $null
try {
  $dbEntry = $zip.Entries | Where-Object { $_.FullName -eq 'stockdb.mv.db' }
  $sqlEntry = $zip.Entries | Where-Object { $_.FullName -eq 'stockdb.sql' }
  if (-not $dbEntry -and -not $sqlEntry) { throw "$zipPath contains neither stockdb.mv.db nor stockdb.sql" }
  $h2Version = $null
  if ($sqlEntry) {
    $infoEntry = $zip.Entries | Where-Object { $_.FullName -eq 'backup-info.properties' }
    if ($infoEntry) {
      $reader = New-Object System.IO.StreamReader($infoEntry.Open())
      try { $info = $reader.ReadToEnd() } finally { $reader.Dispose() }
      if ($info -match '(?m)^h2Version=(.+?)\s*$') { $h2Version = $Matches[1] }
    }
    if (-not $h2Version) { throw "$zipPath has no h2Version in backup-info.properties" }
    # Resolve the tools before anything is moved, so a missing jar or java leaves the current data untouched.
    $java = Find-Java
    $h2Jar = Find-H2Jar $h2Version
  }
  # Older offline backups made with Compress-Archive may use "\" separators.
  $fileEntries = @($zip.Entries | Where-Object {
      ($_.FullName -replace '\\', '/') -like 'files/*' -and $_.Name -ne '' })

  Write-Host "Restore $zipPath"
  if ($sqlEntry) { Write-Host "  database (SQL script, H2 $h2Version) -> $dbFile" } else { Write-Host "  database      -> $dbFile" }
  Write-Host "  files/ ($($fileEntries.Count)) -> $filesDir"
  if (-not $Force) {
    $answer = Read-Host 'Current database and files will be moved aside. Continue? (y/N)'
    if ($answer -notmatch '^(y|yes)$') { Write-Host 'Cancelled.'; exit 1 }
  }

  $aside = Join-Path $dataDir ('pre-restore-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
  New-Item -ItemType Directory -Path $aside | Out-Null
  if (Test-Path -LiteralPath $dbFile) { Move-Item -LiteralPath $dbFile -Destination $aside }
  if (Test-Path -LiteralPath $filesDir) { Move-Item -LiteralPath $filesDir -Destination $aside }

  try {
    if ($sqlEntry) {
      $tempSql = Join-Path ([System.IO.Path]::GetTempPath()) ('restore-' + [guid]::NewGuid() + '.sql')
      [System.IO.Compression.ZipFileExtensions]::ExtractToFile($sqlEntry, $tempSql)
      $dbUrl = 'jdbc:h2:file:' + ((Join-Path $dataDir 'stockdb') -replace '\\', '/')
      $runArgs = @('-cp', $h2Jar, 'org.h2.tools.RunScript', '-url', $dbUrl, '-user', (Get-Setting 'DB_USERNAME' 'sa'), '-script', $tempSql)
      $password = Get-Setting 'DB_PASSWORD' ''
      if ($password) { $runArgs += @('-password', $password) }
      & $java @runArgs
      if ($LASTEXITCODE -ne 0) { throw "H2 RunScript failed (exit code $LASTEXITCODE)" }
      if (-not (Test-Path -LiteralPath $dbFile)) { throw "RunScript did not create $dbFile" }
    } else {
      [System.IO.Compression.ZipFileExtensions]::ExtractToFile($dbEntry, $dbFile)
    }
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
  } catch {
    # Put the previous database and files back so a failed restore changes nothing.
    Remove-Item -LiteralPath $dbFile -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath (Join-Path $dataDir 'stockdb.trace.db') -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $filesDir -Recurse -Force -ErrorAction SilentlyContinue
    Get-ChildItem -LiteralPath $aside | Move-Item -Destination $dataDir
    Remove-Item -LiteralPath $aside -Force
    throw "Restore failed, the previous database and files were put back: $($_.Exception.Message)"
  }
} finally {
  $zip.Dispose()
  if ($tempSql) { Remove-Item -LiteralPath $tempSql -Force -ErrorAction SilentlyContinue }
}

Write-Host "Restored. The previous database and files are in $aside"
if ($fileEntries.Count -eq 0) {
  Write-Host 'This backup has no files/: if it predates D3, the next start moves the attachments out of the database (V11).'
}
