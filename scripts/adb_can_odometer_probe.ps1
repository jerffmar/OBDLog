param(
    [string]$Target = "RXCY7037EBK",
    [string]$Mac = "00:10:CC:4F:36:03",
    [int]$Port = 35000,
    [string]$OutFile = "c:\Users\jerff\Documents\OBDLog\scratch\can_odometer_probe.txt"
)

$ErrorActionPreference = "Continue"
$outDir = Split-Path -Parent $OutFile
if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir -Force | Out-Null }
$log = New-Object System.Collections.Generic.List[string]

function Log-Line([string]$s, [string]$color = "Gray") {
    $log.Add($s)
    Write-Host $s -ForegroundColor $color
}

Log-Line "=== Renault CAN Broadcast & UDS Odometer Probe (READ-ONLY) ===" "Cyan"
Log-Line "Target: $Target | Mac: $Mac | Date: $(Get-Date -Format 's')"

if ($Target -match ':') { adb connect $Target | Out-Null }
adb -s $Target shell am force-stop com.autometrics.ferrumobd | Out-Null
adb -s $Target shell am start -n com.autometrics.ferrumobd/.MainActivity --ez diag_bridge true --es diag_mac $Mac | Out-Null
Start-Sleep -Seconds 12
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

    function Sniff-CanId([string]$CanId, [int]$TimeoutMs = 2000) {
        Send-Elm "ATCF$CanId" 700 | Out-Null
        Send-Elm "ATCM7FF" 700 | Out-Null
        Send-Elm "ATCRA$CanId" 700 | Out-Null
        $bytes = [System.Text.Encoding]::ASCII.GetBytes("ATMA`r")
        $stream.Write($bytes, 0, $bytes.Length)
        $stream.Flush()
        $buf = New-Object byte[] 1
        $sb = New-Object System.Text.StringBuilder
        $deadline = [Environment]::TickCount + $TimeoutMs
        $frames = 0
        while ([Environment]::TickCount -lt $deadline -and $frames -lt 2) {
            if ($stream.DataAvailable) {
                $n = $stream.Read($buf, 0, 1)
                if ($n -le 0) { break }
                $ch = [char]$buf[0]
                if ($ch -eq '>') { break }
                if ($ch -eq "`r" -or $ch -eq "`n") {
                    if ($sb.Length -gt 0 -and $sb.ToString().ToUpper().Contains($CanId)) {
                        $frames++
                    }
                    [void]$sb.Append(" ")
                } elseif ($buf[0] -ne 0) {
                    [void]$sb.Append($ch)
                }
            } else {
                Start-Sleep -Milliseconds 10
            }
        }
        # Abort ATMA cleanly back to prompt
        $abort = [System.Text.Encoding]::ASCII.GetBytes(" ")
        $stream.Write($abort, 0, $abort.Length)
        $stream.Flush()
        Start-Sleep -Milliseconds 150
        while ($stream.DataAvailable) {
            $null = $stream.Read($buf, 0, 1)
        }
        return ($sb.ToString() -replace "\s+", " ").Trim()
    }

    Log-Line "`n[1] Engine ECU Baseline (7E0 -> 7E8)" "Yellow"
    foreach ($c in @("ATZ","ATE0","ATL0","ATS0","ATH1","ATCAF1","ATCFC1","ATSP6","ATSH7E0","ATCRA7E8")) {
        $t = if ($c -eq "ATZ") { 2000 } else { 800 }
        Log-Line ("  {0,-10} -> {1}" -f $c, (Send-Elm $c $t))
    }
    foreach ($c in @("0131","0121","10C0","222006")) {
        $resp = Send-Elm $c 1500
        Log-Line ("  {0,-10} -> {1}" -f $c, $resp)
        if ($c -eq "222006" -and $resp -match '622006([0-9A-Fa-f]{6})') {
            $hex = $Matches[1]
            $val = [Convert]::ToInt32($hex, 16)
            Log-Line ("    => 222006 raw=0x$hex | x1=$val km | /2=$([math]::Round($val/2.0,1)) km | /10=$([math]::Round($val/10.0,1)) km") "Green"
        }
    }

    Log-Line "`n[2] Passive CAN Broadcast Sniff (5C5, 715, 5FD)" "Yellow"
    foreach ($c in @("ATCAF0","ATD1","ATH1","ATS1","ATAL","ATSP6")) {
        Log-Line ("  {0,-10} -> {1}" -f $c, (Send-Elm $c 800))
    }
    foreach ($id in @("5C5","715","5FD")) {
        $raw = Sniff-CanId $id 2000
        Log-Line ("  CAN {0} -> {1}" -f $id, ($(if ($raw) { $raw } else { "(no frame)" })))
    }
} catch {
    Log-Line "ERRO: $($_.Exception.Message)" "Red"
} finally {
    if ($tcp) { $tcp.Close() }
    adb -s $Target forward --remove "tcp:$Port" | Out-Null
    $log | Set-Content -Path $OutFile -Encoding UTF8
    Write-Host "`nSaved dump -> $OutFile" -ForegroundColor Cyan
}
