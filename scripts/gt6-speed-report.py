"""Measure GT6 A1/19 speed changes from a saved 'logcat -v epoch' log."""
import argparse
from collections import Counter
from decimal import Decimal, InvalidOperation
from pathlib import Path
from statistics import median


def packets(path):
    with path.open(errors="replace") as log:
        for line in log:
            prefix, sep, body = line.partition("SerialPortData: receiveData:")
            if not sep or not body.lower().startswith(" 0xf2 0x00 0xa1 0x13 0x19 "):
                continue
            try:
                frame = bytes(int(x, 16) for x in body.split())
                timestamp = int(Decimal(prefix.split()[0]) * 1000)
            except (IndexError, InvalidOperation, ValueError, OverflowError):
                continue
            if len(frame) != 24 or sum(frame[1:]) % 256 != 255:
                continue
            speed = int.from_bytes(frame[11:13], "big")
            yield timestamp, speed


def report(samples):
    gaps, changes, steps = [], [], Counter()
    previous = changed = None
    for now, speed in samples:
        # Split at stops (including GT6's residual 1 km/h), clock resets and gaps.
        if speed <= 1 or previous is None or not 0 <= now - previous <= 3000:
            changed, last = now, speed
        else:
            gaps.append(now - previous)
            if speed != last:
                steps[abs(speed - last)] += 1
                changes.append(now - changed)
                changed, last = now, speed
        previous = now if speed > 1 else None
    print("Valid frames:", len(samples))
    for name, intervals in [("Moving packets", gaps), ("Speed changes", changes)]:
        if intervals:
            print(name, "intervals:", len(intervals), "median (ms):", median(intervals))
    print("Speed steps (km/h, count):", steps.most_common())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", type=Path)
    report(list(packets(parser.parse_args().log)))
