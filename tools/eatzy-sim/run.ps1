# Chạy bộ mô phỏng trong Docker (máy chủ không cần cài Python).  Ví dụ:  ./run.ps1 backfill
param([Parameter(ValueFromRemainingArguments = $true)][string[]]$Args)
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
docker run --rm -v "${here}:/app" -v eatzy-sim-cache:/cache -v eatzy-sim-pip:/root/.cache/pip -w /app `
  -e DB_HOST=host.docker.internal python:3.12-slim sh -c "pip install -q -r requirements.txt && python -m eatzy_sim.cli $($Args -join ' ')"
