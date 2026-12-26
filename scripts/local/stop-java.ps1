$logs = Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) '.local\logs'
Get-ChildItem $logs -Filter '*.pid' -ErrorAction SilentlyContinue | ForEach-Object {
  Stop-Process -Id ([int](Get-Content $_.FullName)) -Force -ErrorAction SilentlyContinue; Remove-Item $_.FullName }
