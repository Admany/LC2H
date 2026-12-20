param([string]$JdkBin = "C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot\bin")
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path "$PSScriptRoot\..\..").Path
$fg = "$env:USERPROFILE\.gradle\caches\minecraftforge\forgegradle\mavenizer\caches\maven\forge\org"
$asm = "$fg\ow2\asm\asm\9.9.1\asm-9.9.1.jar;$fg\ow2\asm\asm-commons\9.9.1\asm-commons-9.9.1.jar;$fg\ow2\asm\asm-tree\9.9.1\asm-tree-9.9.1.jar"
$mix = "$fg\spongepowered\mixin\0.8.7\mixin-0.8.7.jar"
$b = "$repo\build\omni-tool"
Remove-Item $b -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory "$b\rt", "$b\bld" -Force | Out-Null
$rt = Get-ChildItem "$repo\tools\omni\runtime" -Recurse -Filter *.java | ForEach-Object FullName
& "$JdkBin\javac.exe" -proc:none --release 21 -nowarn -cp "$asm;$mix" -d "$b\rt" $rt
if ($LASTEXITCODE -ne 0) { throw "runtime compile failed" }
& "$JdkBin\javac.exe" -proc:none --release 21 -nowarn -cp $asm -d "$b\bld" "$repo\tools\omni\builder\OmniBuilder.java"
if ($LASTEXITCODE -ne 0) { throw "builder compile failed" }
$ver = (Select-String "$repo\gradle.properties" -Pattern '^mod_version=(.*)').Matches[0].Groups[1].Value
$mods = @()
foreach ($p in @(@('v1211', '1.21.1'), @('v12111', '1.21.11'), @('v2612', '26.1.2'), @('v262', '26.2'), @('v263', '26.3'), @('v264', '26.4'))) {
    $mods += "$($p[0])=$repo\platforms\neoforge\$($p[1])\build-neo-gradle9\libs\lc2h-neoforge-$($p[1])-$ver.jar"
}
$forge = "$repo\platforms\forge\1.20.1\build\libs\lc2h-forge-1.20.1-$ver.jar"
$out = "$repo\build\libs\lc2h-omni-$ver.jar"
& "$JdkBin\java.exe" -cp "$b\bld;$asm" OmniBuilder $out $forge "$b\rt" 1.21.1 @mods
if ($LASTEXITCODE -ne 0) { throw "omni build failed" }
Write-Output $out
