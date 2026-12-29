@echo off
setlocal DisableDelayedExpansion
set "JAR=%~dp0jquant-service\target\jquant-service-1.0-SNAPSHOT-cli.jar"
if not exist "%JAR%" (
  >&2 echo {"error":{"code":"NOT_BUILT","exitCode":4,"message":"Run mvn -pl jquant-service -am package -DskipTests in the repository root"}}
  exit /b 4
)
set "JAVA=java"
if defined JAVA_HOME set "JAVA=%JAVA_HOME%\bin\java.exe"
"%JAVA%" -jar "%JAR%" %*
exit /b %ERRORLEVEL%
