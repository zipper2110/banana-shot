"""Alias of heavy_lock.py, the heavy work lock (the user, 2026-12-17: gpu_lock becomes the heavy work lock).

Running jobs and old stream scripts call this file by path, so it stays until the manager says to remove it.
As a script it runs heavy_lock with the same arguments and gives its exit code. As a module it gives the names of
heavy_lock (the same functions, constants and hold state). New code imports heavy_lock.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import heavy_lock  # noqa: E402
from heavy_lock import *  # noqa: E402,F401,F403
from heavy_lock import _DEPTH, _NESTED, _acquire  # noqa: E402,F401

if __name__ == "__main__":
    sys.exit(heavy_lock.main())
