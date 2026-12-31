param(
    [string]$Target = "RXCY7037EBK",
    [string]$Mac = "00:10:CC:4F:36:03",
    [int]$Port = 35000,
    [string]$OutFile = "c:\Users\jerff\Documents\OBDLog\scratch\ecu_learning_dump.txt"
)

$ErrorActionPreference = "Continue"
$outDir = Split-Path -Parent $OutFile
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir -Force | Out-Null }
$log = New-Object System.Collections.Generic.List[string]

function Log-Line([string]$s, [string]$color = "Gray") {
    $log.Add($s)
    Write-Host $s -ForegroundColor $color
}

Log-Line "=== Renault ECU Learning Probe (READ-ONLY) ===" "Cyan"
Log-Line "Target: $Target | MAC: $Mac | Date: $(Get-Date -Format 's')"

if ($Target -match ':') {
    adb connect $Target | Out-Null
}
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

    function Send-Elm([string]$Cmd, [int]$TimeoutMs = 1000) {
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

    Log-Line "`n[0] ELM327 CAN 11-bit Setup" "Yellow"
    foreach ($c in @("ATZ","ATE0","ATL0","ATS0","ATH1","ATCAF1","ATSP6","ATSH7E0","ATCRA7E8","ATFCSH7E0","ATFCSD300000","ATFCSM1")) {
        $t = if ($c -eq "ATZ") { 2000 } else { 800 }
        $r = Send-Elm $c $t
        Log-Line ("  {0,-14} -> {1}" -f $c, $r)
    }

    Log-Line "`n[0b] Live OBD-II Ground Truth" "Yellow"
    foreach ($c in @("ATRV","010C","010B","0105","010F","0111","0106","0107")) {
        $r = Send-Elm $c 1000
        Log-Line ("  {0,-8} -> {1}" -f $c, $r)
    }

    Log-Line "`n[1] ECU Identification (KWP2000 + UDS)" "Yellow"
    $udsOk = $false
    foreach ($c in @("2180","2181","22F187","22F18A","22F18C","22F190","22F191","22F194","22F195")) {
        $r = Send-Elm $c 1200
        Log-Line ("  {0,-8} -> {1}" -f $c, $r)
        if ($c -like "22*" -and $r -match "62F1") { $udsOk = $true }
    }

    Log-Line "`n[2] KWP2000-over-CAN (10C0) + Service 21 scan" "Yellow"
    $s10 = Send-Elm "10C0" 1200
    Log-Line "  10C0     -> $s10"
    $ids = @()
    $ids += 0x01..0x3F
    $ids += 0x80..0x85
    $ids += 0xA0..0xAF
    $ids += 0xC0..0xCF
    $ids += 0xD0..0xDF
    $ids += 0xF0..0xFF
    $hits21 = 0
    foreach ($id in $ids) {
        $cmd = "21{0:X2}" -f $id
        $r = Send-Elm $cmd 900
        if ($r -match "7E8.*(61{0:X2})" -f $id -or ($r -match "^7E8" -and $r -notmatch "7F21" -and $r -notmatch "NODATA")) {
            Log-Line ("  [HIT] {0} -> {1}" -f $cmd, $r) "Green"
            $hits21++
        }
    }
    Log-Line "  Total positive 21XX hits: $hits21" "Cyan"

    if ($udsOk) {
        Log-Line "`n[3] UDS (1003) + common Renault DIDs" "Yellow"
        $s03 = Send-Elm "1003" 1200
        Log-Line "  1003     -> $s03"
        $dids = @()
        $dids += 0x2001..0x2020
        $dids += 0x2101..0x2120
        $dids += 0x2201..0x2220
        $dids += 0x2401..0x2450
        $dids += @(0xF40C, 0xF40B, 0xF452)
        $hits22 = 0
        foreach ($did in $dids) {
            $cmd = "22{0:X4}" -f $did
            $r = Send-Elm $cmd 800
            if ($r -match "62{0:X4}" -f $did) {
                Log-Line ("  [HIT] {0} -> {1}" -f $cmd, $r) "Green"
                $hits22++
            }
        }
        Log-Line "  Total positive 22XXXX hits: $hits22" "Cyan"
    } else {
        Log-Line "`n[3] UDS skipped (no 62F1xx reply in Phase 1)" "DarkGray"
    }
} catch {
    Log-Line "ERRO: $($_.Exception.Message)" "Red"
} finally {
    if ($tcp) { $tcp.Close() }
    adb -s $Target forward --remove "tcp:$Port" | Out-Null
    $log | Set-Content -Path $OutFile -Encoding UTF8
    Write-Host "`nSaved dump -> $OutFile" -ForegroundColor Cyan
}
