@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

echo ============================================================
echo   PrivateScreenFixer - Compilador Automatico de APK
echo ============================================================
echo.

powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\build_apk.ps1" %*
set "EXIT_CODE=%ERRORLEVEL%"

echo.
if "%~1"=="--auto" exit /b %EXIT_CODE%

if "%EXIT_CODE%"=="0" (
    echo [SUCESSO] Processo finalizado! Pressione qualquer tecla para sair...
) else (
    echo [ERRO] Falha durante a compilacao ^(codigo %EXIT_CODE%^). Pressione qualquer tecla para sair...
)
pause >nul
exit /b %EXIT_CODE%
