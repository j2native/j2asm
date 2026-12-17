@echo off
rem Regenerates Win.java from win.symbols against the real headers, then has clang check every width and value.
rem Set LLVM_MINGW (the folder of llvm-mingw), here or in local.cmd beside this file. JEXTRACT_TEAVM defaults to a checkout of jarrunner/jextract beside the org.
setlocal
if exist "%~dp0local.cmd" call "%~dp0local.cmd"
if "%JEXTRACT_TEAVM%"=="" set "JEXTRACT_TEAVM=%~dp0..\..\..\..\..\jarrunner\jextract\build\jextract-teavm\bin\jextract-teavm.bat"
if not defined LLVM_MINGW (echo gen-win: set LLVM_MINGW first & exit /b 1)
pushd "%~dp0"
call "%JEXTRACT_TEAVM%" trial-win.h --symbols win.symbols --include trial-win.h -I "%LLVM_MINGW%\include" --package luvasm.trial.nat --api-class Win --structs-class WinOffsets --ctype-annotation CType --fails-annotation Fails --acquires-annotation Acquires -o ..\src\main\java --verify-c verify-win.c
if errorlevel 1 (echo gen-win: FAILED & popd & exit /b 1)
"%LLVM_MINGW%\bin\x86_64-w64-mingw32-clang" -fsyntax-only -w verify-win.c
if errorlevel 1 (echo gen-win: clang DISAGREES with the generated bindings & popd & exit /b 1)
del verify-win.c
popd
echo gen-win: OK
