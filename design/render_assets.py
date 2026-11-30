#!/usr/bin/env python3
"""
Convenience entrypoint inside /design that delegates directly to tools/render_assets.py.
Usage:
    blender -b -P design/render_assets.py
"""
import runpy
from pathlib import Path

runpy.run_path(str(Path(__file__).resolve().parent.parent / "tools" / "render_assets.py"), run_name="__main__")
