@echo off
rem Starts Refio with the Java runtime shipped in this folder, so no Java has to be installed.
setlocal
set "JAVA_HOME=%~dp0..\runtime"
call "%~dp0..\libexec\refio.bat" %*
exit /b %ERRORLEVEL%
