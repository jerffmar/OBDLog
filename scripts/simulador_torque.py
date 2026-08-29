import argparse
import math
import random
import time
import requests

def main():
    parser = argparse.ArgumentParser(description="Simulador de Envio Torque Pro OBD2")
    parser.add_argument("--url", default="http://localhost:8000/upload", help="URL do endpoint de upload")
    parser.add_argument("--email", default="teste@autometrics.com", help="Email do cliente")
    parser.add_argument("--device", default="SANDERO_2012_TEST", help="ID do dispositivo")
    parser.add_argument("--interval", type=float, default=1.0, help="Intervalo de envio em segundos")
    parser.add_argument("--duration", type=int, default=300, help="Duração da simulação em segundos (0 = infinito)")
    args = parser.parse_args()

    print(f"=== Iniciando Simulador Torque Pro ===")
    print(f"Destino: {args.url}")
    print(f"Cliente: {args.email}")
    print(f"Dispositivo: {args.device}")
    print(f"Intervalo: {args.interval}s")
    print("Pressione Ctrl+C para interromper.\n")

    session_id = f"sess_{int(time.time())}"
    start_time = time.time()
    count = 0

    # Ponto inicial GPS (São Paulo)
    base_lat = -23.550520
    base_lon = -46.633308

    coolant_temp = 45.0  # Motor aquecendo
    fuel_level = 68.0

    try:
        while True:
            elapsed = time.time() - start_time
            if args.duration > 0 and elapsed >= args.duration:
                print("\nDuração limite atingida. Encerrando simulação.")
                break

            # Simular rotação (RPM) e velocidade com padrão realista
            cycle = (elapsed % 60) / 60.0  # ciclo de 1 minuto
            if cycle < 0.2:
                # Marcha lenta
                rpm = 850 + random.uniform(-30, 30)
                speed = 0.0
                throttle = 0.0
                load = 18.0 + random.uniform(-2, 2)
            elif cycle < 0.5:
                # Aceleração
                rpm = 1500 + (cycle - 0.2) * 10000 + random.uniform(-100, 100)
                speed = (cycle - 0.2) * 200 + random.uniform(-2, 2)
                throttle = 45.0 + random.uniform(-5, 10)
                load = 65.0 + random.uniform(-5, 10)
            else:
                # Velocidade de cruzeiro
                rpm = 2400 + random.uniform(-150, 150)
                speed = 75.0 + random.uniform(-5, 5)
                throttle = 22.0 + random.uniform(-3, 3)
                load = 35.0 + random.uniform(-4, 4)

            # Aquecimento progressivo do motor até estabilizar em ~90°C
            if coolant_temp < 90.0:
                coolant_temp += 0.2
            else:
                coolant_temp = 90.0 + math.sin(elapsed / 10.0) * 2.0

            voltage = 14.1 + random.uniform(-0.2, 0.2)
            intake_temp = 32.0 + random.uniform(-1.0, 1.0)
            fuel_rate = (rpm / 1000.0) * (load / 100.0) * 2.5  # L/h aproximado

            # Deslocamento GPS suave
            lat = base_lat + (elapsed * 0.0001 * (speed / 50.0))
            lon = base_lon + (elapsed * 0.00015 * (speed / 50.0))

            params = {
                "eml": args.email,
                "id": args.device,
                "session": session_id,
                "time": int(time.time() * 1000),
                "kff100c": round(rpm, 1),
                "kff1001": round(speed, 1),
                "kff1005": round(coolant_temp, 1),
                "kff1006": round(intake_temp, 1),
                "kff1238": round(voltage, 2),
                "kff1239": round(fuel_level, 1),
                "kff1203": round(fuel_rate, 2),
                "kff1204": round(load, 1),
                "kff1007": round(throttle, 1),
                "lat": round(lat, 6),
                "lon": round(lon, 6)
            }

            try:
                t0 = time.time()
                resp = requests.get(args.url, params=params, timeout=3.0)
                lat_ms = (time.time() - t0) * 1000
                count += 1
                status = "OK" if resp.text.strip() == "OK!" else f"RESP: {resp.text}"
                print(f"[{count:04d}] Envio: RPM={rpm:4.0f} | Vel={speed:4.1f}km/h | Temp={coolant_temp:4.1f}°C | Lat={lat_ms:4.0f}ms | {status}")
            except Exception as e:
                print(f"[{count:04d}] Erro de envio: {e}")

            time.sleep(args.interval)

    except KeyboardInterrupt:
        print(f"\nSimulação interrompida pelo usuário. Total de envios: {count}")

if __name__ == "__main__":
    main()
