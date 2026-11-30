# Build the native alarm clock (C# + WPF) with the C# compiler that ships with Windows (.NET Framework 4.8).
# No SDK install needed. Output: native\bin\Clock.exe
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$fw   = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319'
$wpf  = Join-Path $fw 'WPF'
$csc  = Join-Path $fw 'csc.exe'
$out  = Join-Path $root 'bin'
New-Item -ItemType Directory -Force $out | Out-Null

$icon = Join-Path $root '..\build\icon.ico'
$png  = Join-Path $root '..\build\icon.png'

$gac  = Join-Path $env:WINDIR 'Microsoft.NET\assembly\GAC_MSIL'
$refs = @(
  "$wpf\PresentationFramework.dll", "$wpf\PresentationCore.dll", "$wpf\WindowsBase.dll",
  "$fw\System.Xaml.dll", "$fw\System.dll", "$fw\System.Core.dll", "$fw\System.Xml.dll",
  "$fw\System.Windows.Forms.dll", "$fw\System.Drawing.dll", "$fw\System.Runtime.Serialization.dll"
  # WinRT（鎖定畫面上的鬧鐘通知）
  "$gac\System.Runtime\v4.0_4.0.0.0__b03f5f7f11d50a3a\System.Runtime.dll", "$fw\System.Runtime.WindowsRuntime.dll", "$fw\System.Runtime.InteropServices.WindowsRuntime.dll",
  "$env:WINDIR\System32\WinMetadata\Windows.Foundation.winmd", "$env:WINDIR\System32\WinMetadata\Windows.Data.winmd",
  "$env:WINDIR\System32\WinMetadata\Windows.UI.winmd"
) | ForEach-Object { "/r:$_" }

$res = @(
  "/resource:$root\xaml\Styles.xaml,Clock.Styles.xaml",
  "/resource:$root\xaml\Main.xaml,Clock.Main.xaml",
  "/resource:$root\xaml\Editor.xaml,Clock.Editor.xaml",
  "/resource:$root\xaml\Ring.xaml,Clock.Ring.xaml",
  "/resource:$png,Clock.icon.png",
  "/resource:$icon,Clock.icon.ico"
)

$src = Get-ChildItem (Join-Path $root 'src') -Filter *.cs | ForEach-Object { $_.FullName }

& $csc /nologo /target:winexe /platform:anycpu /optimize+ /codepage:65001 /utf8output `
  "/out:$out\Clock.exe" "/win32icon:$icon" @refs @res @src
if ($LASTEXITCODE -ne 0) { throw "Build failed ($LASTEXITCODE)" }
Write-Host "Built $out\Clock.exe"
