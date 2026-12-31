#!/usr/bin/env python3
"""
Simulador de Telemetria Torque Pro (OBD2) para AutoMetrics
Gera dados realistas de sensores de um veículo (ex: Sandero 2012)
e envia via requisições HTTP GET /OBDLog/upload para o servidor.
"""

import sys
import time
import math
import random
import argparse
import requests

# Fix Windows console UTF-8 output
if sys.platform == "win32":
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

def gerar_telemetria_pids(t: float, base_temp: float = 88.0):
    ciclo = math.sin(t * 0.05)
    acelerando = ciclo > 0

    if acelerando:
        rpm = 1800 + ciclo * 2200 + random.uniform(-50, 80)
        speed = 40 + ciclo * 65 + random.uniform(-2, 3)
        engine_load = 45 + ciclo * 40 + random.uniform(-5, 5)
        throttle_pos = 25 + ciclo * 50 + random.uniform(-3, 3)
        fuel_rate = 6.0 + ciclo * 12.0 + random.uniform(-0.5, 0.8)
    else:
        rpm = 800 + random.uniform(-20, 30)
        speed = max(0, 40 + ciclo * 40 + random.uniform(-3, 2))
        engine_load = 18 + random.uniform(-2, 4)
        throttle_pos = 12 + random.uniform(-1, 2)
        fuel_rate = 1.2 + random.uniform(-0.1, 0.2)

    coolant_temp = min(96.0, base_temp + min(8.0, t * 0.01) + random.uniform(-0.5, 0.5))
    intake_temp = 32.0 + random.uniform(-1.0, 2.0)
    voltage = 14.1 + random.uniform(-0.15, 0.15) if rpm > 500 else 12.4
    fuel_level = max(10.0, 75.0 - (t * 0.002))
    ambient_temp = 28.0

    lat_base = -23.55052
    lon_base = -46.633308
    lat = lat_base + math.sin(t * 0.01) * 0.01
    lon = lon_base + math.cos(t * 0.01) * 0.01

    pids = {
        "time": str(int(time.time() * 1000)),
        "kff100c": f"{rpm:.1f}",
        "kff1001": f"{speed:.1f}",
        "kff1005": f"{coolant_temp:.1f}",
        "kff1006": f"{intake_temp:.1f}",
        "kff1238": f"{voltage:.2f}",
        "kff1239": f"{fuel_level:.1f}",
        "kff1203": f"{fuel_rate:.2f}",
        "kff1204": f"{engine_load:.1f}",
        "kff1007": f"{throttle_pos:.1f}",
        "kff1008": f"{ambient_temp:.1f}",
        "lat": f"{lat:.6f}",
        "lon": f"{lon:.6f}",
    }
    return pids

def main():
    parser = argparse.ArgumentParser(description="Simulador de Envio Torque Pro para AutoMetrics")
    parser.add_argument("--url", default="https://db.jerffmar.com/OBDLog/upload", help="URL do endpoint de ingestão")
    parser.add_argument("--email", default="teste@autometrics.com", help="Email do usuário configurado no Torque Pro")
    parser.add_argument("--device", default="SANDERO_2012_TEST", help="ID do dispositivo/veículo")
    parser.add_argument("--session", default=f"sess_{int(time.time())}", help="ID da sessão/viagem")
    parser.add_argument("--interval", type=float, default=1.0, help="Intervalo entre envios (segundos)")
    parser.add_argument("--count", type=int, default=0, help="Quantidade de amostras (0 = infinito)")
    args = parser.parse_args()

    print(f"[*] Iniciando Simulador Torque Pro -> {args.url}")
    print(f"[*] Usuario: {args.email} | Dispositivo: {args.device} | Intervalo: {args.interval}s")
    print("[*] Pressione Ctrl+C para encerrar.\n")

    t = 0.0
    sent = 0

    try:
        while True:
            pids = gerar_telemetria_pids(t)
            params = {
                "eml": args.email,
                "id": args.device,
                "session": args.session,
                **pids
            }

            try:
                resp = requests.get(args.url, params=params, timeout=5)
                if resp.status_code == 200 and resp.text.strip() == "OK!":
                    print(f"[{time.strftime('%H:%M:%S')}] #{sent+1:04d} -> RPM: {float(pids['kff100c']):4.0f} | Vel: {float(pids['kff1001']):5.1f} km/h | Temp: {float(pids['kff1005']):4.1f}C | Bat: {float(pids['kff1238']):4.2f}V -> HTTP 200 (OK!)")
                else:
                    print(f"[{time.strftime('%H:%M:%S')}] Erro: {resp.status_code} - {resp.text}")
            except Exception as e:
                print(f"[{time.strftime('%H:%M:%S')}] Falha na requisicao: {e}")

            sent += 1
            if args.count > 0 and sent >= args.count:
                break

            t += args.interval
            time.sleep(args.interval)

    except KeyboardInterrupt:
        print(f"\n[*] Simulacao finalizada. Total de amostras enviadas: {sent}")

if __name__ == "__main__":
    main()
