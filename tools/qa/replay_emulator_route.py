#!/usr/bin/env python3
"""Replay a GeoJSON route into the debug-only Android emulator GPS provider.

The route itself is supplied by the caller and is not copied into this repository. This tool
refuses non-debug package IDs so it cannot inject locations into a normal/release installation.
"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
import subprocess
import sys
import time


RECEIVER = "com.ug.e87idrive.debug/com.ug.e87idrive.DebugPresentationReceiver"
ACTION = "com.ug.e87idrive.DEBUG_PRESENTATION"


def route_coordinates(document: dict) -> list[list[float]]:
    if isinstance(document.get("coordinates"), list):
        raw = document["coordinates"]
    elif document.get("type") == "FeatureCollection":
        raw = []
        for feature in document.get("features", []):
            geometry = feature.get("geometry") or {}
            if geometry.get("type") == "LineString":
                raw.extend(geometry.get("coordinates", []))
            elif geometry.get("type") == "MultiLineString":
                for line in geometry.get("coordinates", []):
                    raw.extend(line)
    elif document.get("type") == "Feature":
        geometry = document.get("geometry") or {}
        raw = geometry.get("coordinates", [])
    else:
        raise ValueError("GeoJSON debe contener coordinates o una ruta LineString")
    points = [[float(point[0]), float(point[1])] for point in raw
              if isinstance(point, (list, tuple)) and len(point) >= 2]
    if len(points) < 2:
        raise ValueError("La ruta necesita al menos dos coordenadas [longitud, latitud]")
    return points


def distance(a: list[float], b: list[float]) -> float:
    lat = math.radians((a[1] + b[1]) / 2.0)
    dx = math.radians(b[0] - a[0]) * math.cos(lat)
    dy = math.radians(b[1] - a[1])
    return 6_371_000.0 * math.hypot(dx, dy)


def bearing(a: list[float], b: list[float]) -> float:
    lat1, lat2 = math.radians(a[1]), math.radians(b[1])
    delta_lon = math.radians(b[0] - a[0])
    y = math.sin(delta_lon) * math.cos(lat2)
    x = math.cos(lat1) * math.sin(lat2) - math.sin(lat1) * math.cos(lat2) * math.cos(delta_lon)
    return (math.degrees(math.atan2(y, x)) + 360.0) % 360.0


def resample(points: list[list[float]], step_m: float) -> tuple[list[list[float]], float]:
    sampled = [points[0]]
    carry = 0.0
    last = points[0]
    total = 0.0
    for target in points[1:]:
        remaining = distance(last, target)
        total += remaining
        while remaining > 0 and carry + remaining >= step_m:
            needed = step_m - carry
            fraction = needed / remaining
            current = [last[0] + (target[0] - last[0]) * fraction,
                       last[1] + (target[1] - last[1]) * fraction]
            sampled.append(current)
            last = current
            remaining = distance(last, target)
            carry = 0.0
        carry += remaining
        last = target
    if distance(sampled[-1], points[-1]) > 1.0:
        sampled.append(points[-1])
    return sampled, total


def adb_call(adb: str, args: list[str], capture: bool = False) -> str:
    result = subprocess.run([adb, *args], check=True, text=True,
                            encoding="utf-8", errors="replace",
                            stdout=subprocess.PIPE if capture else subprocess.DEVNULL,
                            stderr=subprocess.PIPE if capture else subprocess.DEVNULL)
    return result.stdout.strip() if capture else ""


def inject(adb: str, package: str, point: list[float], speed: float, course: float) -> None:
    output = adb_call(adb, ["shell", "am", "broadcast", "-n",
                            f"{package}/{RECEIVER.split('/', 1)[1]}",
                            "-a", ACTION, "--ez", "active", "true",
                            "--ef", "latitude", str(point[1]), "--ef", "longitude", str(point[0]),
                            "--ef", "speed_kmh", str(speed), "--ef", "bearing", str(course),
                            "--ef", "accuracy", "1"], capture=True)
    if "Broadcast completed" not in output or "No receivers" in output:
        raise RuntimeError("El receptor GPS de depuración no confirmó el broadcast")


def main() -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(errors="replace")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("route", type=Path, help="GeoJSON local de ruta; no se sube ni copia")
    parser.add_argument("--adb", default="adb", help="ADB ejecutable (por defecto: PATH)")
    parser.add_argument("--package", default="com.ug.e87idrive.debug")
    parser.add_argument("--speed", type=float, default=60.0, help="Velocidad simulada en km/h")
    parser.add_argument("--step-m", type=float, default=180.0, help="Separación entre fixes")
    parser.add_argument("--stop-seconds", type=int, default=35,
                        help="Duración de parada con fixes GPS continuos; 0 para omitir")
    parser.add_argument("--route-interval", type=float, default=0.5,
                        help="Pausa entre fixes de ruta para dejar procesar cada posición")
    parser.add_argument("--require-update-overlap", action="store_true",
                        help="Exige una consulta de límite durante la activación del paquete Git")
    parser.add_argument("--fix-interval", type=float, default=1.0,
                        help="Intervalo de posiciones durante la parada")
    args = parser.parse_args()
    if ".debug" not in args.package:
        parser.error("Solo se permite el applicationId de depuración, por ejemplo .debug")
    if (args.speed < 0 or args.step_m <= 0 or args.stop_seconds < 0
            or args.route_interval < 0 or args.fix_interval <= 0):
        parser.error("Velocidad, distancia e intervalo deben ser válidos")
    points, length = resample(route_coordinates(json.loads(args.route.read_text(encoding="utf-8"))),
                              args.step_m)
    log_path = "files/e87_runtime_session_000.log"
    initial_log = adb_call(args.adb, ["shell", "run-as", args.package, "cat", log_path],
                           capture=True)
    initial_starts = initial_log.count("[RUTA GPS] INICIO")
    initial_route_points = initial_log.count("[RUTA GPS] PUNTO")
    initial_driving = initial_log.count("[UI CONDUCCIÓN] Vista ampliada")
    initial_parked = initial_log.count("30 segundos detenido con GPS válido")
    initial_limit_queries = initial_log.count("[LÍMITES GPS] Consulta local")
    print(f"Ruta: {length / 1000:.1f} km · {len(points)} fixes · velocidad {args.speed:.0f} km/h")
    start = time.monotonic()
    for i, point in enumerate(points):
        next_point = points[min(i + 1, len(points) - 1)]
        inject(args.adb, args.package, point, args.speed, bearing(point, next_point))
        if args.route_interval and i + 1 < len(points):
            time.sleep(args.route_interval)
        if i % 20 == 0 or i + 1 == len(points):
            print(f"Ruta {i + 1}/{len(points)} · transcurridos {time.monotonic() - start:.1f} s",
                  flush=True)
    if args.stop_seconds:
        print(f"Parada simulada: {args.stop_seconds} s con GPS continuo", flush=True)
        stop_started = time.monotonic()
        count = max(1, int(args.stop_seconds / args.fix_interval))
        for i in range(count):
            inject(args.adb, args.package, points[-1], 0.0, 0.0)
            if i + 1 < count:
                time.sleep(args.fix_interval)
        print(f"Parada finalizada tras {time.monotonic() - stop_started:.1f} s")
    session_log = adb_call(args.adb, ["shell", "run-as", args.package, "cat", log_path],
                           capture=True)
    missing = []
    # A route can continue the active trip/session ID after a prior stop; in that case the
    # application correctly logs new points without emitting another INICIO marker.
    if (session_log.count("[RUTA GPS] PUNTO") <= initial_route_points
            and session_log.count("[RUTA GPS] INICIO") <= initial_starts):
        missing.append("nuevas posiciones de ruta GPS")
    if args.speed >= 5 and session_log.count("[UI CONDUCCIÓN] Vista ampliada") <= initial_driving:
        missing.append("cambio a modo conducción")
    if args.speed >= 5 and session_log.count("[LÍMITES GPS] Consulta local") <= initial_limit_queries:
        missing.append("resolución local de límite/recomendación durante la ruta")
    if args.speed >= 5 and missing:
        raise RuntimeError("Los fixes no llegaron a la app o no activaron conducción: "
                           + ", ".join(missing))
    if args.stop_seconds >= 30 and session_log.count(
            "30 segundos detenido con GPS válido") <= initial_parked:
        raise RuntimeError("No se confirmó el regreso automático a reposo tras la parada")
    system_log = adb_call(args.adb, ["logcat", "-d", "-s", "ActivityManager:E"], capture=True)
    if f"ANR in {args.package}" in system_log or "Timeout of broadcast" in system_log:
        raise RuntimeError("Android registró un ANR o timeout durante la reproducción")
    if args.require_update_overlap:
        lines = session_log.splitlines()
        activation = max((i for i, line in enumerate(lines)
                          if "Activación por capas" in line), default=-1)
        completion = next((i for i in range(activation + 1, len(lines))
                           if "paquete completo" in lines[i]
                           or "INVIVE sustituido desde paquete" in lines[i]), -1)
        if activation < 0 or completion < 0:
            raise RuntimeError("No se encontró el inicio y fin de la activación Git en los logs")
        if not any("[LÍMITES GPS] Consulta local" in line
                   for line in lines[activation + 1:completion]):
            raise RuntimeError("No se resolvió ningún límite mientras el paquete Git se activaba")
        print("E2E correcto: hubo consultas de límite mientras Git instalaba el paquete.")
    print("E2E correcto: la ruta llegó a la app y se activó conducción.")
    if args.stop_seconds >= 30:
        print("E2E correcto: la parada continua devolvió la app a reposo.")
    for line in session_log.splitlines():
        if any(tag in line for tag in ("[LÍMITES GPS] Consulta local límite",
                                       "[RADARES DGT] Aviso inicial",
                                       "[RADARES DGT] Candidato descartado",
                                       "[INCIDENCIAS DGT]", "[TRÁFICO TOMTOM]")):
            print(line)
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        print(f"Error de reproducción: {error}", file=sys.stderr)
        raise SystemExit(1)
