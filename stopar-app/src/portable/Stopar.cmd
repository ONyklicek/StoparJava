@echo off
rem Starts the portable Stopar. Settings are kept beside this file because Stopar.portable is here.
cd /d "%~dp0"
start "" javaw -Dfile.encoding=UTF-8 -jar "%~dp0Stopar.jar" %*
