@echo off
rem Starts the portable Stopar. Settings are kept beside this file because Stopar.portable is here.
cd /d "%~dp0"
rem The parallel collector is what Java 8 already uses; newer Java defaults to G1, which costs a search
rem 5-20 % more. Every Java from 8 on knows the option.
start "" javaw -XX:+UseParallelGC -Dfile.encoding=UTF-8 -jar "%~dp0Stopar.jar" %*
