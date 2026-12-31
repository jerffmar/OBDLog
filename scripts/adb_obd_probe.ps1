param(
    [string]$Target = "10.172.91.126:5555",
    [string]$Mac = "00:10:CC:4F:36:03",
    [int]$Port = 35000
)

$ErrorActionPreference = "Continue"

Write-Host "=== OBDLog Direct ADB Protocol Probe ===" -ForegroundColor Cyan
Write-Host "Target: $Target | Scanner MAC: $Mac | Port: $Port"

if ($Target -match ':') {
    adb connect $Target | Out-Null
}
adb -s $Target shell am force-stop com.autometrics.ferrumobd | Out-Null
adb -s $Target shell am start -n com.autometrics.ferrumobd/.MainActivity --ez diag_bridge true --es diag_mac $Mac | Out-Null
Write-Host "Aguardando ponte RFCOMM na porta $Port (6s)..."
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

    function Send-Elm {
        param([string]$Cmd, [int]$TimeoutMs = 1500)
        $sw = [System.Diagnostics.Stopwatch]::StartNew()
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
                Start-Sleep -Milliseconds 15
            }
        }
        $sw.Stop()
        $clean = ($sb.ToString() -replace "`r|`n", " ").Trim()
        Write-Host ("  {0,-16} ({1,4} ms) -> {2}" -f $Cmd, $sw.ElapsedMilliseconds, $clean)
        return $clean
    }

    Write-Host "`n[1] Handshake ELM327" -ForegroundColor Yellow
    Send-Elm "ATZ" 2500 | Out-Null
    Send-Elm "ATE0" 1000 | Out-Null
    Send-Elm "ATL0" 1000 | Out-Null
    Send-Elm "ATS0" 1000 | Out-Null
    Send-Elm "ATH1" 1000 | Out-Null
    Send-Elm "ATRV" 1000 | Out-Null

    Write-Host "`n[2] CAN 11-bit 500k (ATSP6 / 7E0->7E8)" -ForegroundColor Yellow
    Send-Elm "ATSP6" 1000 | Out-Null
    Send-Elm "ATSH7E0" 800 | Out-Null
    Send-Elm "ATCRA7E8" 800 | Out-Null
    foreach ($p in @("0100","0120","0140","010C","010B","0105","010F","0111","0106","0107","0110","0142","0152","0902")) {
        Send-Elm $p 1500 | Out-Null
    }

    Write-Host "`n[3] KWP2000 Fast Init (ATSP5 / Renault D4D)" -ForegroundColor Yellow
    Send-Elm "ATSP5" 1000 | Out-Null
    Send-Elm "ATSH817AF1" 800 | Out-Null
    Send-Elm "ATSW96" 800 | Out-Null
    Send-Elm "ATWM817AF13E" 800 | Out-Null
    Send-Elm "ATIB10" 800 | Out-Null
    Send-Elm "ATIIA7A" 800 | Out-Null
    Send-Elm "ATFI" 2500 | Out-Null
    foreach ($cmd in @("81","10C0","21A0","0100","010C","010B")) {
        Send-Elm $cmd 1800 | Out-Null
    }

    Write-Host "`n[4] Auto Protocol (ATSP0 + ATDPN/ATDP)" -ForegroundColor Yellow
    Send-Elm "ATSP0" 1000 | Out-Null
    Send-Elm "0100" 4000 | Out-Null
    Send-Elm "ATDPN" 800 | Out-Null
    Send-Elm "ATDP" 800 | Out-Null
    Send-Elm "010C" 1500 | Out-Null
    Send-Elm "010B" 1500 | Out-Null
} catch {
    Write-Host "ERRO: $($_.Exception.Message)" -ForegroundColor Red
} finally {
    if ($tcp) { $tcp.Close() }
    adb -s $Target forward --remove "tcp:$Port" | Out-Null
}
