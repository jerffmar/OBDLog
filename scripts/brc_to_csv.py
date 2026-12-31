#!/usr/bin/env python3
"""Convert Car Scanner .BRC v2 binary logs to wide UTF-8 CSV files."""

import argparse
import csv
import datetime
import math
import os
import struct
from pathlib import Path

BRC_MAGIC = "CARSCANNERRECORD"
MARKER_SENSOR_DEF = 0x00D56190
MARKER_DATA_POINT = 0x01274350
MARKER_GPS_DATA = 0x1F76FB5C
DOTNET_TICKS_UNIX_EPOCH = 621_355_968_000_000_000


def read_7bit_string(data: bytes, pos: int):
    n = len(data)
    length = 0
    shift = 0
    while pos < n:
        b = data[pos]
        pos += 1
        length |= (b & 0x7F) << shift
        if (b & 0x80) == 0:
            break
        shift += 7
        if shift >= 28:
            return None, pos
    if length < 0 or pos + length > n:
        return None, pos
    try:
        text = data[pos : pos + length].decode("utf-8", errors="replace")
    except Exception:
        return None, pos
    return text, pos + length


def parse_brc_to_csv(brc_path: Path, csv_path: Path, bucket_sec: float = 1.0) -> tuple[int, int]:
    """Parse one .BRC v2 file and write a wide CSV. Returns (rows, sensors)."""
    data = brc_path.read_bytes()
    total_len = len(data)
    if total_len < 24:
        return 0, 0

    pos = 0
    magic, pos = read_7bit_string(data, pos)
    if not magic or BRC_MAGIC not in magic or pos + 4 > total_len:
        return 0, 0

    _version = struct.unpack_from("<i", data, pos)[0]
    pos += 4
    _vin, pos = read_7bit_string(data, pos)
    _car_name, pos = read_7bit_string(data, pos)
    _profile, pos = read_7bit_string(data, pos)
    _adapter, pos = read_7bit_string(data, pos)
    if pos + 8 > total_len:
        return 0, 0

    start_ticks = struct.unpack_from("<q", data, pos)[0]
    pos += 8
    start_unix_ms = (start_ticks - DOTNET_TICKS_UNIX_EPOCH) // 10_000

    sid_to_col: dict[int, str] = {}
    col_order: list[str] = []
    used_cols: set[str] = set()
    # bucket_idx -> [lat, lon, dict[col_name, value]]
    buckets: dict[int, list] = {}

    unpack_i32 = struct.Struct("<i").unpack_from
    unpack_dp = struct.Struct("<did").unpack_from  # rel_time, sid, value
    unpack_gps = struct.Struct("<ddd").unpack_from  # rel_time, lat, lon

    while pos + 4 <= total_len:
        marker = unpack_i32(data, pos)[0]
        if marker == MARKER_SENSOR_DEF:
            cur = pos + 4
            if cur + 4 > total_len:
                break
            sid = unpack_i32(data, cur)[0]
            cur += 4
            full_name, cur = read_7bit_string(data, cur)
            short_name, cur = read_7bit_string(data, cur) if full_name is not None else (None, cur)
            if full_name is None or short_name is None or cur + 4 > total_len:
                pos += 1
                continue
            cur += 4  # unit_id
            col = (full_name or short_name).strip() or f"sensor_{sid}"
            if col in used_cols and sid_to_col.get(sid) != col:
                col = f"{col}_{sid}"
            sid_to_col[sid] = col
            if col not in used_cols:
                used_cols.add(col)
                col_order.append(col)
            pos = cur
        elif marker == MARKER_DATA_POINT:
            if pos + 24 > total_len:
                break
            rel_time, sid, value = unpack_dp(data, pos + 4)
            pos += 24
            col = sid_to_col.get(sid)
            if col is None:
                continue
            if not (math.isfinite(rel_time) and rel_time >= 0.0 and math.isfinite(value)):
                continue
            idx = int(rel_time // bucket_sec)
            entry = buckets.get(idx)
            if entry is None:
                entry = [None, None, {}]
                buckets[idx] = entry
            entry[2][col] = value
        elif marker == MARKER_GPS_DATA:
            if pos + 28 > total_len:
                break
            rel_time, lat, lon = unpack_gps(data, pos + 4)
            pos += 28
            if not (math.isfinite(rel_time) and rel_time >= 0.0 and math.isfinite(lat) and math.isfinite(lon)):
                continue
            if lat == 0.0 and lon == 0.0:
                continue
            idx = int(rel_time // bucket_sec)
            entry = buckets.get(idx)
            if entry is None:
                entry = [lat, lon, {}]
                buckets[idx] = entry
            else:
                entry[0] = lat
                entry[1] = lon
        else:
            pos += 1

    if not buckets:
        return 0, len(col_order)

    csv_path.parent.mkdir(parents=True, exist_ok=True)
    header = ["timestamp_iso", "rel_time_s", "lat", "lon"] + col_order
    rows_written = 0

    with csv_path.open("w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow(header)
        for idx in sorted(buckets.keys()):
            lat, lon, vals = buckets[idx]
            rel_s = idx * bucket_sec
            ts_ms = start_unix_ms + int(round(rel_s * 1000.0))
            dt = datetime.datetime.fromtimestamp(ts_ms / 1000.0, tz=datetime.timezone.utc)
            ts_iso = dt.strftime("%Y-%m-%dT%H:%M:%S.") + f"{dt.microsecond // 1000:03d}Z"
            row = [
                ts_iso,
                f"{rel_s:.1f}",
                f"{lat:.6f}" if lat is not None else "",
                f"{lon:.6f}" if lon is not None else "",
            ]
            for col in col_order:
                v = vals.get(col)
                row.append(f"{v:.6g}" if v is not None else "")
            writer.writerow(row)
            rows_written += 1

    return rows_written, len(col_order)


def main():
    parser = argparse.ArgumentParser(description="Convert newest Car Scanner .BRC logs to CSV.")
    parser.add_argument(
        "--input-dir",
        type=Path,
        default=Path(r"c:\Users\jerff\Documents\OBDLog\carscanner-logs"),
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        default=Path(r"c:\Users\jerff\Documents\OBDLog\carscanner-csv"),
    )
    parser.add_argument("--max-mb", type=float, default=100.0)
    parser.add_argument("--bucket-sec", type=float, default=1.0)
    args = parser.parse_args()

    max_bytes = int(args.max_mb * 1024 * 1024)
    brc_files = sorted(
        [p for p in args.input_dir.glob("*.brc") if p.is_file() and p.stat().st_size > 0],
        key=lambda p: p.name,
        reverse=True,
    )

    selected: list[Path] = []
    accum_bytes = 0
    for p in brc_files:
        sz = p.stat().st_size
        if selected and accum_bytes + sz > max_bytes:
            break
        selected.append(p)
        accum_bytes += sz

    args.output_dir.mkdir(parents=True, exist_ok=True)
    total_rows = 0
    total_out_bytes = 0
    converted = 0

    for p in selected:
        out_csv = args.output_dir / f"{p.stem}.csv"
        rows, sensors = parse_brc_to_csv(p, out_csv, bucket_sec=args.bucket_sec)
        in_mb = p.stat().st_size / (1024 * 1024)
        if rows > 0 and out_csv.exists():
            out_bytes = out_csv.stat().st_size
            total_out_bytes += out_bytes
            total_rows += rows
            converted += 1
            print(f"[OK] {p.name} ({in_mb:.2f} MB) -> {out_csv.name} ({rows} linhas, {sensors} sensores, {out_bytes/1024:.1f} KB)")
        else:
            print(f"[SKIP] {p.name} ({in_mb:.2f} MB) -> 0 linhas")

    print(
        f"\nResumo: {converted}/{len(selected)} arquivos convertidos | "
        f"Entrada: {accum_bytes / (1024 * 1024):.2f} MB | "
        f"Saída: {total_out_bytes / (1024 * 1024):.2f} MB | "
        f"Linhas: {total_rows} | "
        f"Pasta: {args.output_dir}"
    )


if __name__ == "__main__":
    main()
