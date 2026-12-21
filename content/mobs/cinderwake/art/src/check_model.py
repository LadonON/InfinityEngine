"""Offline checks for the Cinderwake 3Dixel draft: bounds, mixels, ground contact and per-clip extents."""
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import anims  # noqa: E402
import model as M  # noqa: E402
import render  # noqa: E402
from kit import mixels  # noqa: E402


def bounds(parts):
    pts = render.points(parts)
    lo, hi = pts.min(0), pts.max(0)
    size = (hi - lo) / 16.0
    return lo, hi, size


def main():
    rest = M.build_parts()
    lo, hi, size = bounds(rest)
    print(f"REST parts={len(rest)} bounds=({lo[0]:.1f},{lo[1]:.1f},{lo[2]:.1f})..({hi[0]:.1f},{hi[1]:.1f},{hi[2]:.1f})")
    print(f"REST blocks: width={size[0]:.2f} height={size[1]:.2f} length={size[2]:.2f}")
    print(f"REST min_y={lo[1]:.2f} max_y={hi[1]:.2f}")
    bad = mixels(rest)
    print(f"mixels={len(bad)}")
    for item in bad[:10]:
        print("  ", item)
    for name in anims.CLIPS:
        mins, maxs, bad_count = [], [], 0
        for pose in anims.poses(name):
            parts = M.build_parts(pose)
            mm = mixels(parts)
            if mm:
                bad_count = len(mm)
                if len(mins) == 0:
                    print(f"{name}: mixels {len(mm)} first={mm[0]}")
            pts = render.points(parts)
            mins.append(float(pts[:, 1].min()))
            maxs.append(float(pts[:, 1].max()))
        print(f"{name:14s} lowest_y={min(mins):6.2f} highest_y={max(maxs):6.2f} frames={len(mins)} mixels={bad_count}")


if __name__ == "__main__":
    main()
