"""Read local GT6 mlog CANBus_Log files. E-series decoding is provisional for E71.

Reference: https://github.com/veikkos/e90-can-cluster/blob/main/e90-can-cluster.ino
Only temperature and oil level frames are included in the report.
"""
import argparse
from collections import Counter
from pathlib import Path


def decode(line):
    fields = line.split()
    if len(fields) < 4 or fields[1:3] != ["数据帧", "标准帧"]:
        return None
    try:
        message = int(fields[0], 16)
        size = int(fields[3], 16)
        if size != {0x1D0: 8, 0x381: 2}.get(message) or len(fields) != size + 4:
            return None
        data = bytes(int(value, 16) for value in fields[4:])
    except ValueError:
        return None
    return message, data


def describe(counter):
    if not counter:
        return "—"
    lo, hi = min(counter), max(counter)
    return (str(lo) if lo == hi else f"{lo}–{hi}") + " °C"


def report(path):
    coolant, oil, levels = Counter(), Counter(), Counter()
    with path.open(encoding="utf-8-sig", errors="replace") as stream:
        for line in stream:
            result = decode(line)
            if result is None:
                continue
            message, data = result
            if message == 0x381:
                levels[data] += 1
            else:
                for raw, counter in zip(data[:2], (coolant, oil)):
                    if raw < 0xFE:  # Skip unavailable and invalid values.
                        counter[raw - 48] += 1
    print(path.name)
    print(f"  Масло {describe(oil)} ({sum(oil.values())}), "
          f"антифриз {describe(coolant)} ({sum(coolant.values())})")
    for data, n in levels.items():
        # Report raw values for all unmapped combinations, never infer litres.
        level = "MAX / OK" if data == bytes.fromhex("55 f0") else "не подтверждено"
        print(f"  Уровень масла {data.hex(' ')} ({n}) — {level}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("logs", nargs="+", type=Path)
    print("Предварительная расшифровка по BMW E90. Для E71 нужна сверка с приборкой.")
    for log in parser.parse_args().logs:
        report(log)
