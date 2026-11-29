param(
  [int]$BackendPort = 8085,
  [int]$FrontendPort = 5173,
  [switch]$StopExisting = $false,
  # Expose the dev UI to other devices on the network (no auth — use with care).
  [switch]$Lan = $false
)

$ErrorActionPreference = 'Stop'

function Test-PortListening {
  param([int]$Port)

  $connections = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
  return $null -ne $connections
}

function Get-NextAvailablePort {
  param(
    [int]$StartPort,
    [int[]]$ReservedPorts = @(),
    [int]$MaxSteps = 100
  )

  $candidate = $StartPort
  for ($i = 0; $i -le $MaxSteps; $i++) {
    if (($ReservedPorts -contains $candidate) -or (Test-PortListening -Port $candidate)) {
      $candidate++
      continue
    }

    return $candidate
  }

  throw "Could not find an available port after checking $MaxSteps ports from $StartPort"
}

$scriptRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$backendDir = Join-Path $scriptRoot 'backend'
$frontendDir = Join-Path $scriptRoot 'frontend'

if (-not (Test-Path $backendDir)) {
  throw "Backend directory not found: $backendDir"
}

if (-not (Test-Path $frontendDir)) {
  throw "Frontend directory not found: $frontendDir"
}

$stopScript = Join-Path $scriptRoot 'stop-dev.ps1'

if ($StopExisting) {
  # Clean shutdown of the backend (H2 closes the database); see stop-dev.ps1.
  & $stopScript -BackendPort $BackendPort -FrontendPort $FrontendPort
}

$requestedBackendPort = $BackendPort
$requestedFrontendPort = $FrontendPort

$BackendPort = Get-NextAvailablePort -StartPort $BackendPort
$FrontendPort = Get-NextAvailablePort -StartPort $FrontendPort -ReservedPorts @($BackendPort)

if ($BackendPort -ne $requestedBackendPort) {
  Write-Host "Backend port $requestedBackendPort is occupied. Switched to $BackendPort"
}

if ($FrontendPort -ne $requestedFrontendPort) {
  Write-Host "Frontend port $requestedFrontendPort is occupied. Switched to $FrontendPort"
}

Write-Host "Starting backend and frontend in this single window..."

$backendJob = Start-Job -Name 'backend-dev' -ScriptBlock {
  param([string]$Dir, [int]$Port, [int]$UiPort)

  Set-Location $Dir
  $env:SERVER_PORT = "$Port"
  $env:SPRING_PROFILES_ACTIVE = 'dev'

  & mvn spring-boot:run 2>&1 | ForEach-Object { $_.ToString() }
} -ArgumentList $backendDir, $BackendPort, $FrontendPort

Write-Host "Waiting for backend to be ready on port $BackendPort..."
$maxWait = 120
$waited = 0
$ready = $false
while ($waited -lt $maxWait) {
  Receive-Job -Job $backendJob -ErrorAction SilentlyContinue | ForEach-Object {
    Write-Host "[backend] $_"
  }

  $conn = Get-NetTCPConnection -LocalPort $BackendPort -State Listen -ErrorAction SilentlyContinue
  if ($conn) { $ready = $true; break }
  Start-Sleep -Seconds 1
  $waited++
  if ($waited % 10 -eq 0) { Write-Host "  still waiting... ($waited s)" }
}

if (-not $ready) {
  Write-Host "Backend did not start within $maxWait seconds. Starting frontend anyway."
} else {
  Write-Host "Backend is ready after ${waited}s."
}

if (-not $ready -and $backendJob.State -in @('Completed', 'Failed', 'Stopped')) {
  Write-Host "Backend process exited before it became ready."
}

$frontendJob = Start-Job -Name 'frontend-dev' -ScriptBlock {
  param([string]$Dir, [int]$ApiPort, [int]$Port, [string]$BindHost)

  Set-Location $Dir
  $env:BACKEND_PORT = "$ApiPort"

  & npm run dev -- --host $BindHost --port $Port 2>&1 | ForEach-Object { $_.ToString() }
} -ArgumentList $frontendDir, $BackendPort, $FrontendPort, $(if ($Lan) { '0.0.0.0' } else { '127.0.0.1' })

if ($Lan) { Write-Host "WARNING: -Lan set, the frontend (and /api via proxy) is reachable from other devices on the network." }

Write-Host "Started backend on http://localhost:$BackendPort"
Write-Host "Started frontend on http://localhost:$FrontendPort"
Write-Host 'Press Ctrl+C to stop both services (the backend shuts down cleanly). Or run .\stop-dev.ps1 from another window.'

try {
  while ($true) {
    $hadOutput = $false

    Receive-Job -Job $backendJob -ErrorAction SilentlyContinue | ForEach-Object {
      $hadOutput = $true
      Write-Host "[backend] $_"
    }

    Receive-Job -Job $frontendJob -ErrorAction SilentlyContinue | ForEach-Object {
      $hadOutput = $true
      Write-Host "[frontend] $_"
    }

    $backendDone = $backendJob.State -in @('Completed', 'Failed', 'Stopped')
    $frontendDone = $frontendJob.State -in @('Completed', 'Failed', 'Stopped')

    if ($backendDone -and $frontendDone) {
      break
    }

    if (-not $hadOutput) {
      Start-Sleep -Milliseconds 250
    }
  }
}
finally {
  Write-Host "`nProcess states: backend=$($backendJob.State), frontend=$($frontendJob.State)"

  # Stop-Job alone kills the job's process tree (and may leave the forked JVM running): ask the backend to shut down
  # cleanly first so H2 closes the database (D2c).
  if ($backendJob.State -notin @('Completed', 'Failed', 'Stopped') -or $frontendJob.State -notin @('Completed', 'Failed', 'Stopped')) {
    & $stopScript -BackendPort $BackendPort -FrontendPort $FrontendPort
  }

  if ($backendJob.State -notin @('Completed', 'Failed', 'Stopped')) {
    Stop-Job -Job $backendJob -Force -ErrorAction SilentlyContinue
  }

  if ($frontendJob.State -notin @('Completed', 'Failed', 'Stopped')) {
    Stop-Job -Job $frontendJob -Force -ErrorAction SilentlyContinue
  }

  Remove-Job -Job $backendJob, $frontendJob -Force -ErrorAction SilentlyContinue
}
