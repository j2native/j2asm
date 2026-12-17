@echo off
rem Regenerates luvasm.os.win.Kernel32 and luvasm.os.linux.Mman from the real system headers with jextract.
rem Never edit those classes or type a native signature or constant by hand: add the name here and run this.
rem Set JEXTRACT (jextract.bat), LLVM_MINGW (the folder of llvm-mingw) and ZIG_LIBC (lib\libc\include of zig, which ships glibc's headers),
rem or put the three "set" lines in local.cmd beside this file.
setlocal
if exist "%~dp0local.cmd" call "%~dp0local.cmd"
for %%v in (JEXTRACT LLVM_MINGW ZIG_LIBC) do if not defined %%v (echo gen-bindings: set %%v first, see the top of this file & exit /b 1)
set "OUT=%~dp0..\src\main\java"

pushd "%~dp0windows"
(echo --target=x86_64-w64-mingw32& echo -I%LLVM_MINGW:\=/%/include)> compile_flags.txt
call "%JEXTRACT%" --output "%OUT%" -t luvasm.os.win --header-class-name Kernel32 -l kernel32 ^
  --include-function VirtualAlloc --include-function VirtualProtect --include-function VirtualFree ^
  --include-function FlushInstructionCache --include-function GetCurrentProcess ^
  --include-constant MEM_COMMIT --include-constant MEM_RESERVE --include-constant MEM_RELEASE ^
  --include-constant PAGE_READWRITE --include-constant PAGE_EXECUTE_READ win.h > "%TEMP%\luvasm-win.log" 2>&1
if errorlevel 1 (echo gen-bindings: windows FAILED & findstr /c:"error" "%TEMP%\luvasm-win.log" & popd & exit /b 1)
del compile_flags.txt
popd

pushd "%~dp0linux"
set "Z=%ZIG_LIBC:\=/%"
(echo --target=x86_64-unknown-linux-gnu& echo -I%Z%/x86-linux-gnu& echo -I%Z%/generic-glibc& echo -I%Z%/x86-linux-any& echo -I%Z%/any-linux-any)> compile_flags.txt
call "%JEXTRACT%" --output "%OUT%" -t luvasm.os.linux --header-class-name Mman ^
  --include-function mmap --include-function mprotect --include-function munmap ^
  --include-constant PROT_READ --include-constant PROT_WRITE --include-constant PROT_EXEC ^
  --include-constant MAP_PRIVATE --include-constant MAP_ANONYMOUS --include-constant MAP_FAILED posix.h > "%TEMP%\luvasm-linux.log" 2>&1
if errorlevel 1 (echo gen-bindings: linux FAILED & findstr /c:"error" "%TEMP%\luvasm-linux.log" & popd & exit /b 1)
del compile_flags.txt
popd
rem jextract declares C_LONG at the width of the machine it runs on, wrong for Linux. Dropping it means any binding that uses it does not compile.
set "SH=%OUT%\luvasm\os\linux\Mman$shared.java"
findstr /v /c:" C_LONG = " "%SH%" > "%TEMP%\luvasm-shared.java" && move /y "%TEMP%\luvasm-shared.java" "%SH%" >nul
echo gen-bindings: OK
