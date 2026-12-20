param(
    [ValidateSet("forge-1.20.1", "neoforge-1.21.1", "neoforge-1.21.11", "neoforge-26.1.2", "neoforge-26.2", "neoforge-26.3", "neoforge-26.4")][string]$Mc = "forge-1.20.1",
    [string[]]$Lanes = @("base", "lc2h"),
    [ValidateSet("parity", "throughput", "commands")][string]$Mode = "parity",
    [int]$Radius = 12,
    [string]$Seed = "1234",
    [int]$CenterX = 600,
    [int]$CenterZ = 600,
    [int]$Window = 512,
    [string]$Profile = "default",
    [string]$Lc2hJar = "",
    [string]$LostCitiesJar = "",
    [string]$QuantifiedJar = "",
    [string[]]$ExtraMods = @(),
    [switch]$QapiDashboard,
    [string[]]$JvmArgs = @(),
    [string[]]$Lc2hSet = @(),
    [string]$JavaHome = "C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot",
    [string]$ForgeServerTemplate = "C:\Users\vapsv\Desktop\_LC2H_V4_zip_staging\build\release-4330\forge-cpu-work",
    [int]$Warmup = 0,
    [switch]$NoCompare,
    [int]$PortOffset = 0,
    [switch]$Jfr,
    [string]$Commands = ""
)
$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$laneRoot = Join-Path $repo "build\v5-lanes\$Mc"
New-Item -ItemType Directory -Force $laneRoot | Out-Null
$py = "C:\Users\vapsv\.cache\codex-runtimes\codex-primary-runtime\dependencies\python\python.exe"

$neoVer = $Mc -replace '^neoforge-',''
$modVersion = (Select-String -Path "$repo\gradle.properties" -Pattern '^mod_version=(.+)$').Matches[0].Groups[1].Value.Trim()
if ($Mc -eq "forge-1.20.1") {
    $driverJar = Join-Path $repo "tools\parity-driver\forge-1.20.1\build\reobfJar\output.jar"
    if (-not (Test-Path $driverJar)) { $driverJar = (Get-ChildItem (Join-Path $repo "tools\parity-driver\forge-1.20.1\build\libs") -Filter *.jar | Select-Object -First 1).FullName }
    if (-not $LostCitiesJar) { $LostCitiesJar = Join-Path $repo "libs\lostcities-$((Select-String -Path "$repo\platforms\forge\1.20.1\gradle.properties" -Pattern '^lostcities_version=(.+)$').Matches[0].Groups[1].Value).jar" }
    if (-not $Lc2hJar) { $Lc2hJar = "$repo\platforms\forge\1.20.1\build\libs\lc2h-forge-1.20.1-$modVersion.jar" }
} else {
    $driverJar = $null
    if (-not $LostCitiesJar) { $LostCitiesJar = Join-Path $repo "libs\lostcities-$((Select-String -Path "$repo\platforms\neoforge\$neoVer\gradle.properties" -Pattern '^lostcities_version=(.+)$').Matches[0].Groups[1].Value).jar" }
    if (-not $Lc2hJar) { $Lc2hJar = "$repo\platforms\neoforge\$neoVer\build-neo-gradle9\libs\lc2h-neoforge-$neoVer-$modVersion.jar" }
}
if (-not $QuantifiedJar) { $QuantifiedJar = Join-Path $repo "libs\quantified-api-omni-$((Select-String -Path "$repo\gradle.properties" -Pattern '^quantified_version=(.+)$').Matches[0].Groups[1].Value).jar" }
"MC=$Mc mode=$Mode radius=$Radius seed=$Seed centre=$CenterX,$CenterZ"
"LostCities=$LostCitiesJar"
"LC2H=$Lc2hJar"
"QAPI=$QuantifiedJar"

foreach ($l in $Lanes) {
    $n = $l.TrimStart('@')
    if (-not ($n -like "base*" -or $n -like "lc2h*")) { throw "lane '$n' must start with 'base' or 'lc2h' (that prefix decides whether LC2H is loaded)" }
}
$results = @()
$port = $(if ($Mc -eq "forge-1.20.1") { 25611 } else { 25711 }) + $PortOffset
foreach ($lane in $Lanes) {
    if ($lane.StartsWith("@")) {
        $lane = $lane.Substring(1)
        $dir = Join-Path $laneRoot "$Mode-$lane"
        if (-not (Test-Path "$dir\world")) { throw "no earlier lane $dir" }
        "{0,-10} (reused {1})" -f $lane, $dir
        $results += [pscustomobject]@{ lane = $lane; dir = $dir; result = "reused" }
        continue
    }
    $dir = Join-Path $laneRoot "$Mode-$lane"
    if (Test-Path $dir) { Remove-Item -LiteralPath $dir -Recurse -Force }
    New-Item -ItemType Directory -Force "$dir\mods", "$dir\config\lostcities" | Out-Null
    "eula=true" | Set-Content "$dir\eula.txt" -Encoding ascii
    @("level-seed=$Seed", "level-name=world", "online-mode=false", "server-port=$port", "view-distance=4",
      "simulation-distance=4", "spawn-protection=0", "sync-chunk-writes=false", "max-tick-time=-1", "level-type=minecraft:normal") |
        Set-Content "$dir\server.properties" -Encoding ascii
    $port++
    @("[profiles]", "dimensionsWithProfiles = [`"minecraft:overworld=$Profile`"]") | Set-Content "$dir\config\lostcities\common.toml" -Encoding ascii
    Copy-Item $LostCitiesJar "$dir\mods\"
    if ($lane -like "lc2h*") {
        if (-not (Test-Path $Lc2hJar)) { throw "LC2H jar not found: $Lc2hJar (build the platform first)" }
        Copy-Item $Lc2hJar, $QuantifiedJar "$dir\mods\"
        if ($Lc2hSet.Count -gt 0) {
            New-Item -ItemType Directory -Force "$dir\config\lc2h" | Out-Null
            $cfg = Get-Content "$repo\tools\parity\lc2h_config.template.json" -Raw
            foreach ($kv in $Lc2hSet) {
                $k, $v = $kv.Split('=', 2)
                $new = [regex]::Replace($cfg, "(`"$([regex]::Escape($k))`"\s*:\s*)([^,\r\n]+)", { param($m) $m.Groups[1].Value + $v })
                if ($new -eq $cfg) { throw "LC2H config key not found or unchanged: $k" }
                $cfg = $new
            }
            [IO.File]::WriteAllText("$dir\config\lc2h\lc2h_config.json", $cfg, [Text.UTF8Encoding]::new($false))
        }
    }
    if ($QapiDashboard) {
        New-Item -ItemType Directory -Force "$dir\config\QuantifiedAPI" | Out-Null
        [IO.File]::WriteAllText("$dir\config\QuantifiedAPI\quantified_config.json", '{"developerDashboard": true, "developerDashboardPort": 8765, "developerDashboardHost": "127.0.0.1"}', [Text.UTF8Encoding]::new($false))
    }
    foreach ($m in $ExtraMods) { Copy-Item $m "$dir\mods\" }
    "{0,-10} mods: {1}" -f $lane, ((Get-ChildItem "$dir\mods").Name -join ', ')
    $result = Join-Path $dir "throughput-result.txt"
    $props = @("-Dlc2hparity.radius=$Radius", "-Dlc2hparity.mode=$Mode", "-Dlc2hparity.centerX=$CenterX",
               "-Dlc2hparity.centerZ=$CenterZ", "-Dlc2hparity.window=$Window", "-Dlc2hparity.resultFile=$result",
               "-Dlc2hparity.warmupRadius=$Warmup")
    if ($Commands) { $props += "-Dlc2hparity.commands=$Commands" }
    if ($Jfr) {
        $props += @("-XX:StartFlightRecording=settings=profile", "-Dlc2hparity.jfrDump=$dir\run.jfr")
    }
    $log = Join-Path $dir "server-run.log"
    $sw = [Diagnostics.Stopwatch]::StartNew()
    if ($Mc -eq "forge-1.20.1") {
        Copy-Item $driverJar "$dir\mods\lc2hparity-forge-1.20.1.jar"
        cmd /c mklink /J "$dir\libraries" "$ForgeServerTemplate\libraries" | Out-Null
        $winArgs = (Get-ChildItem "$ForgeServerTemplate\libraries\net\minecraftforge\forge" -Directory | Select-Object -Last 1).Name
        $argList = (@("-Xms2G", "-Xmx8G") + $JvmArgs + $props) | % { if ($_ -match '\s') { '"' + $_ + '"' } else { $_ } }
        $argList += @("@libraries/net/minecraftforge/forge/$winArgs/win_args.txt", "nogui")
        $p = Start-Process -FilePath "$JavaHome\bin\java.exe" -ArgumentList $argList -WorkingDirectory $dir -NoNewWindow -PassThru `
            -RedirectStandardOutput $log -RedirectStandardError "$dir\server-err.log"
        $p.WaitForExit()
    } else {
        $env:JAVA_HOME = $JavaHome
        $gp = @("-Plc2hparity.runDir=$dir") + ($props | % { "-P" + $_.Substring(2) })
        if ($JvmArgs.Count -gt 0) { $gp += "-Plc2hparity.jvmArgs=$(($JvmArgs + @('-Xmx8G')) -join ' ')" } else { $gp += "-Plc2hparity.jvmArgs=-Xmx8G" }
        $ErrorActionPreference = "Continue"
        & cmd /c "`"$repo\gradlew.bat`" -p `"$repo\tools\parity-driver\neoforge-$neoVer`" runServer --no-daemon --console=plain `"-Dorg.gradle.java.home=$JavaHome`" $(($gp | % { '"' + $_ + '"' }) -join ' ') > `"$log`" 2>&1"
        $ErrorActionPreference = "Stop"
    }
    $sw.Stop()
    $all = @(Get-ChildItem $dir -Filter *.log | % { Get-Content $_.FullName }) + @(Get-ChildItem "$dir\logs" -Filter latest.log -ErrorAction SilentlyContinue | % { Get-Content $_.FullName })
    $done = ($all | Select-String "LC2H_PARITY_RUN_DONE|LC2H_PARITY_RUN_FAILED" | Select-Object -Last 1)
    $line = if ($done) { $done.Line.Substring($done.Line.IndexOf("LC2H_PARITY")) } else { "no result line (see $log)" }
    "{0,-10} {1}  (wall {2:N0}s)" -f $lane, $line, $sw.Elapsed.TotalSeconds
    $bad = $all | Select-String "Caused by|InvalidMixin|MixinApplyError|Mixin apply failed|NoSuchFieldError|NoSuchMethodError|AbstractMethodError|Exception in server tick loop" | Select-Object -First 5
    if ($bad) { $bad | % { "   ! " + $_.Line.Substring(0, [Math]::Min(220, $_.Line.Length)) } }
    $results += [pscustomobject]@{ lane = $lane; dir = $dir; result = $line }
}

if ($Mode -eq "parity" -and -not $NoCompare -and $Lanes.Count -ge 2) {
    $ref = $results[0].dir
    foreach ($r in $results | Select-Object -Skip 1) {
        "=== compare $($results[0].lane) (A) vs $($r.lane) (B)"
        & $py -I "$repo\tools\parity\compare_worlds.py" "$ref\world" "$($r.dir)\world" --center "$CenterX,$CenterZ" --radius $Radius `
            --ignore "minecraft:bee_nest" --block-entities --json (Join-Path $laneRoot "compare-$($results[0].lane)-vs-$($r.lane).json")
    }
}
"LANES $Mc $Mode DONE"
