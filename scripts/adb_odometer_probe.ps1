param(
    [string]$Target = "RXCY7037EBK",
    [string]$Mac = "00:10:CC:4F:36:03",
    [int]$Port = 35000,
    [string]$OutFile = "c:\Users\jerff\Documents\OBDLog\scratch\odometer_probe.txt"
)

$ErrorActionPreference = "Continue"
$outDir = Split-Path -Parent $OutFile
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir -Force | Out-Null }
$log = New-Object System.Collections.Generic.List[string]

function Log-Line([string]$s, [string]$color = "Gray") {
    $log.Add($s)
    Write-Host $s -ForegroundColor $color
}

Log-Line "=== Renault Odometer Probe (READ-ONLY) ===" "Cyan"
Log-Line "Target: $Target | Date: $(Get-Date -Format 's')"

if ($Target -match ':') { adb connect $Target | Out-Null }
adb -s $Target shell am force-stop com.autometrics.ferrumobd | Out-Null
adb -s $Target shell am start -n com.autometrics.ferrumobd/.MainActivity --ez diag_bridge true --es diag_mac $Mac | Out-Null
Start-Sleep -Seconds 6
adb -s $Target forward "tcp:$Port" "tcp:$Port" | Out-Null

$tcp = $null
try {
    $tcp = New-Object System.Net.Sockets.TcpClient
    $tcp.ReceiveTimeout = 2500
    $tcp.SendTimeout = 2500
    $tcp.NoDelay = $true
    $tcp.Connect("127.0.0.1", $Port)
    $stream = $tcp.GetStream()

    function Send-Elm([string]$Cmd, [int]$TimeoutMs = 1200) {
        $bytes = [System.Text.Encoding]::ASCII.GetBytes("$Cmd`r")
        $stream.Write($bytes, 0, $bytes.Length)
        $stream.Flush()
        $buf = New-Object byte[] 1
        $sb = New-Object System.Text.StringBuilder
        $deadline = [Environment]::TickCount + $TimeoutMs
        while ([Environment]::TickCount -lt $deadline) {
            if ($stream.DataAvailable) {
                $n = $stream.Read($buf, 0, 1)
                if ($n -le 0) { break }
                $ch = [char]$buf[0]
                if ($ch -eq '>') { break }
                if ($buf[0] -ne 0) { [void]$sb.Append($ch) }
            } else {
                Start-Sleep -Milliseconds 10
            }
        }
        return ($sb.ToString() -replace "`r|`n", " ").Trim()
    }

    function Set-Target([string]$Tx, [string]$Rx) {
        Send-Elm "ATSH$Tx" 700 | Out-Null
        Send-Elm "ATCRA$Rx" 700 | Out-Null
        Send-Elm "ATFCSH$Tx" 700 | Out-Null
        Send-Elm "ATFCSD300000" 700 | Out-Null
        Send-Elm "ATFCSM1" 700 | Out-Null
    }

    Log-Line "`n[0] ELM327 Setup" "Yellow"
    foreach ($c in @("ATZ","ATE0","ATL0","ATS0","ATH1","ATCAF1","ATCFC1","ATSP6")) {
        $t = if ($c -eq "ATZ") { 2000 } else { 800 }
        Log-Line ("  {0,-10} -> {1}" -f $c, (Send-Elm $c $t))
    }

    Log-Line "`n[1] Engine ECU (7E0 -> 7E8)" "Yellow"
    Set-Target "7E0" "7E8"
    foreach ($c in @("0131","0121","0130","10C0","2182","222003","222102","222107","222108","222402","222403","222404")) {
        Log-Line ("  {0,-8} -> {1}" -f $c, (Send-Elm $c 1500))
    }

    Log-Line "`n[2] Instrument Cluster / Painel (743 -> 763)" "Yellow"
    Set-Target "743" "763"
    foreach ($c in @("10C0","2180","2101","2102","2103","2104","220101","220201","222001","22F190")) {
        Log-Line ("  {0,-8} -> {1}" -f $c, (Send-Elm $c 1300))
    }

    Log-Line "`n[3] ABS (740 -> 760)" "Yellow"
    Set-Target "740" "760"
    foreach ($c in @("10C0","2180","2101","2102","222001","222101","224B01")) {
        Log-Line ("  {0,-8} -> {1}" -f $c, (Send-Elm $c 1300))
    }

    Log-Line "`n[4] UCH / BCM (745 -> 765)" "Yellow"
    Set-Target "745" "765"
    foreach ($c in @("10C0","2180","2101","2102","222001")) {
        Log-Line ("  {0,-8} -> {1}" -f $c, (Send-Elm $c 1300))
    }
} catch {
    Log-Line "ERRO: $($_.Exception.Message)" "Red"
} finally {
    if ($tcp) { $tcp.Close() }
    adb -s $Target forward --remove "tcp:$Port" | Out-Null
    $log | Set-Content -Path $OutFile -Encoding UTF8
    Write-Host "`nSaved dump -> $OutFile" -ForegroundColor Cyan
}
