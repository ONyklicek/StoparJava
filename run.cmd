@echo off
rem Starts Stopar from the source tree with an installed Java 8 or newer (no installer, no packaging).
setlocal
cd /d "%~dp0"
call :find
if defined APP_JAR goto run
call mvnw.cmd -B -q -DskipTests package || exit /b 1
call :find
:run
rem The parallel collector is what Java 8 already uses; newer Java defaults to G1, which costs a search
rem 5-20 % more. Every Java from 8 on knows the option.
start "" javaw -XX:+UseParallelGC -Dfile.encoding=UTF-8 -jar "%APP_JAR%" %*
exit /b
:find
set "APP_JAR="
for %%f in ("stopar-app\target\stopar-app-*-standalone.jar") do set "APP_JAR=%%f"
exit /b 0
