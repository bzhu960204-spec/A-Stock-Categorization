param(
  [int]$BackendPort = 8085,
  [int]$FrontendPort = 5173,
  # How long to wait for the backend to shut down cleanly before it is killed.
  [int]$TimeoutSec = 30
)

# Stops the dev services started by start-dev.ps1.
#  - Backend: asks it to shut down (POST /api/admin/shutdown) so H2 closes the database cleanly; killing the process
#    can lose the last seconds of committed writes (D2c). Only killed if it has not exited after -TimeoutSec.
#    A process on the port that does not answer that request is not this app and is left alone.
#  - Frontend: the Vite (node) process on the port is stopped; anything else on that port is left alone.
# Also works for the prod app: .\stop-dev.ps1 -BackendPort 8080 -FrontendPort 0

$ErrorActionPreference = 'Continue'

function Get-ListeningPids([int]$Port) {
  if ($Port -le 0) { return @() }
  @(Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue |
      Select-Object -ExpandProperty OwningProcess -Unique)
}

function Stop-Backend([int]$Port) {
  if ((Get-ListeningPids $Port).Count -eq 0) {
    Write-Host "No backend listening on port $Port"
    return
  }
  try {
    $reply = Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:$Port/api/admin/shutdown" -TimeoutSec 10
  } catch {
    Write-Host "Port $Port did not accept /api/admin/shutdown ($($_.Exception.Message))."
    Write-Host "  It is probably not this app (or an old version without that endpoint); left running."
    return
  }
  $backendPid = [int]$reply.pid
  Write-Host "Backend (pid $backendPid) is shutting down cleanly..."
  $deadline = (Get-Date).AddSeconds($TimeoutSec)
  while ((Get-Date) -lt $deadline) {
    if (-not (Get-Process -Id $backendPid -ErrorAction SilentlyContinue)) {
      Write-Host "Backend stopped."
      return
    }
    Start-Sleep -Milliseconds 500
  }
  Write-Host "WARNING: backend still running after $TimeoutSec s; killing pid $backendPid (recent writes may be lost)."
  Stop-Process -Id $backendPid -Force -ErrorAction SilentlyContinue
}

function Stop-Frontend([int]$Port) {
  $pids = Get-ListeningPids $Port
  if ($pids.Count -eq 0) {
    if ($Port -gt 0) { Write-Host "No frontend listening on port $Port" }
    return
  }
  foreach ($id in $pids) {
    $proc = Get-Process -Id $id -ErrorAction SilentlyContinue
    if (-not $proc) { continue }
    if ($proc.ProcessName -ne 'node') {
      Write-Host "Port $Port is used by $($proc.ProcessName) (pid $id), not Vite; left running."
      continue
    }
    Stop-Process -Id $id -Force -ErrorAction SilentlyContinue
    Write-Host "Stopped frontend (pid $id) on port $Port"
  }
}

Stop-Backend $BackendPort
Stop-Frontend $FrontendPort
