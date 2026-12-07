@echo off
setlocal
set "CF_EXE=cloudflared"
where cloudflared >nul 2>&1
if errorlevel 1 (
    if exist "C:\Program Files (x86)\cloudflared\cloudflared.exe" (
        set "CF_EXE=C:\Program Files (x86)\cloudflared\cloudflared.exe"
    ) else if exist "C:\Program Files\cloudflared\cloudflared.exe" (
        set "CF_EXE=C:\Program Files\cloudflared\cloudflared.exe"
    )
)
echo Starting Cloudflare HTTPS Tunnel for http://localhost:8080 ...
"%CF_EXE%" tunnel --url http://localhost:8080
pause
