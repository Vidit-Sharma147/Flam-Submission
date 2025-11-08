@echo off
REM Simple wrapper to run queuectl jar from repo root (Windows cmd)
if not exist "target\queuectl-1.0-SNAPSHOT.jar" (
  echo Build artifact not found. Run: mvn -DskipTests package
  exit /b 1
)
java -jar "target\queuectl-1.0-SNAPSHOT.jar" %*
