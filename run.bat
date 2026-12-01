@echo off
REM Windows: run.bat [test|scenarios|bench|batch <file>]
if not exist out mkdir out
javac -d out src\airport\*.java || exit /b 1
if "%1"=="test" ( java -cp out airport.Main --test & goto :eof )
if "%1"=="scenarios" (
  for %%f in (scenarios\scenario_*.txt) do ( echo ################ %%f & java -cp out airport.Main --batch %%f )
  goto :eof )
if "%1"=="bench" ( java -cp out airport.Main --bench %2 & goto :eof )
if "%1"=="batch" ( java -cp out airport.Main --batch %2 & goto :eof )
java -cp out airport.Main
