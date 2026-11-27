@echo off
setlocal EnableExtensions DisableDelayedExpansion

pushd "%~dp0" || exit /b 1
call "%~dp0gradlew.bat" :HMCL:run %*
set "launch_exit_code=%ERRORLEVEL%"
popd

if not "%launch_exit_code%"=="0" (
    echo Islands failed to start. See the output above.
    pause
)

endlocal & exit /b %launch_exit_code%
