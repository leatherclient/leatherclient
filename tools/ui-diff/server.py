#!/usr/bin/env python3
"""Leather Client UI Visual Diff Studio — local web server + Pillow pixel-diff engine.

Run:
    python3 tools/ui-diff/server.py [port]
Then open http://127.0.0.1:8787
"""

import io
import json
import os
import shutil
import sys
import threading
import time
import urllib.parse
import zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from PIL import Image, ImageChops, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent
BASELINES_DIR = ROOT / "baselines"
CURRENT_DIR = ROOT / "current"
REVIEW_FILE = ROOT / "review.json"
BASELINES_DIR.mkdir(parents=True, exist_ok=True)
CURRENT_DIR.mkdir(parents=True, exist_ok=True)

# Thread-safe in-memory cache of decoded RGB sheet images keyed by (path_str, mtime_ns)
_IMG_CACHE_LOCK = threading.Lock()
_IMG_CACHE: dict[tuple[str, int], Image.Image] = {}
_MAX_CACHE_ENTRIES = 32


def get_sheet_image(path: Path) -> Image.Image:
    st = path.stat()
    key = (str(path), st.st_mtime_ns)
    with _IMG_CACHE_LOCK:
        cached = _IMG_CACHE.get(key)
        if cached is not None:
            return cached
    with Image.open(path) as im:
        rgb = im.convert("RGB")
        rgb.load()
    with _IMG_CACHE_LOCK:
        # Evict stale entries for same path or if cache is full
        stale = [k for k in _IMG_CACHE if k[0] == str(path)]
        for k in stale:
            _IMG_CACHE.pop(k, None)
        if len(_IMG_CACHE) >= _MAX_CACHE_ENTRIES:
            _IMG_CACHE.pop(next(iter(_IMG_CACHE)))
        _IMG_CACHE[key] = rgb
    return rgb


def find_launcher_ui_zip() -> Path | None:
    """Locate the launcher's exported ui.zip across Linux, Windows, and macOS."""
    candidates = []
    home = Path.home()
    if sys.platform.startswith("win"):
        appdata = os.environ.get("APPDATA")
        if appdata:
            candidates.append(Path(appdata) / "LeatherClient" / "logs" / "ui.zip")
    elif sys.platform == "darwin":
        candidates.append(home / "Library" / "Application Support" / "LeatherClient" / "logs" / "ui.zip")
    else:
        xdg = os.environ.get("XDG_DATA_HOME")
        if xdg:
            candidates.append(Path(xdg) / "LeatherClient" / "logs" / "ui.zip")
        candidates.append(home / ".local" / "share" / "LeatherClient" / "logs" / "ui.zip")
    for p in candidates:
        if p.is_file():
            return p
    return candidates[0] if candidates else None


def safe_profile(name: str) -> str:
    clean = "".join(c for c in (name or "linux").lower() if c.isalnum() or c in "-_")
    return clean or "linux"


def list_profiles() -> list[str]:
    profiles = sorted(
        p.name for p in BASELINES_DIR.iterdir()
        if p.is_dir() and (p / "manifest.json").is_file()
    )
    for default_p in ("linux", "windows"):
        if default_p not in profiles:
            profiles.append(default_p)
    return profiles


def load_bundle(folder: Path):
    """Returns (manifest_dict, {tile_id: (sheet_path, tile_meta)}) or (None, {})."""
    mpath = folder / "manifest.json"
    if not mpath.is_file():
        return None, {}
    try:
        manifest = json.loads(mpath.read_text(encoding="utf-8"))
    except Exception:
        return None, {}
    tiles = {}
    for sheet in manifest.get("sheets", []):
        spath = folder / sheet["file"]
        for t in sheet.get("tiles", []):
            tiles[t["id"]] = (
                spath,
                {
                    **t,
                    "sheet_file": sheet["file"],
                    "group": sheet.get("group", ""),
                    "sheet_title": sheet.get("title", ""),
                },
            )
    return manifest, tiles


def resolve_source(source: str) -> Path:
    """Resolve 'current' or 'base:<profile>' to a folder path."""
    if source == "current":
        return CURRENT_DIR
    if source.startswith("base:"):
        return BASELINES_DIR / safe_profile(source[5:])
    return BASELINES_DIR / safe_profile(source)


def crop_tile(sheet_path: Path, meta: dict) -> Image.Image:
    im = get_sheet_image(sheet_path)
    x, y, w, h = int(meta["x"]), int(meta["y"]), int(meta["w"]), int(meta["h"])
    return im.crop((x, y, min(im.width, x + w), min(im.height, y + h)))


# Precomputed heatmap LUT (256 RGB entries: dark -> deep blue -> cyan -> yellow -> bright red)
def _build_heat_lut():
    r_lut, g_lut, b_lut = [], [], []
    for i in range(256):
        if i == 0:
            r_lut.append(10); g_lut.append(10); b_lut.append(14)
        elif i < 64:
            t = i / 63.0
            r_lut.append(int(12 + 10 * t))
            g_lut.append(int(24 + 90 * t))
            b_lut.append(int(60 + 170 * t))
        elif i < 128:
            t = (i - 64) / 63.0
            r_lut.append(int(22 + 210 * t))
            g_lut.append(int(114 + 120 * t))
            b_lut.append(int(230 - 170 * t))
        elif i < 192:
            t = (i - 128) / 63.0
            r_lut.append(int(232 + 23 * t))
            g_lut.append(int(234 - 114 * t))
            b_lut.append(int(60 - 45 * t))
        else:
            t = (i - 192) / 63.0
            r_lut.append(255)
            g_lut.append(int(120 - 95 * t))
            b_lut.append(int(15 + 35 * t))
    return r_lut, g_lut, b_lut


_HEAT_R, _HEAT_G, _HEAT_B = _build_heat_lut()


def compute_diff(
    base_img: Image.Image,
    cur_img: Image.Image,
    threshold: int,
    render_mode: str = "none",
    ignore_aa: bool = True,
):
    """Compute pixel diff stats + optional visualization image.

    When ignore_aa=True, uses a 1px (3x3) min/max neighborhood envelope so sub-pixel /
    1px font anti-aliasing and 0.4px layout rounding do not trigger false positives.
    """
    size_mismatch = base_img.size != cur_img.size
    if size_mismatch:
        cur_aligned = cur_img.resize(base_img.size, Image.Resampling.BILINEAR)
    else:
        cur_aligned = cur_img

    if ignore_aa:
        # A pixel only counts as different if its RGB value doesn't exist within a 1px radius
        # in the other image (symmetric check catches both additions and removals).
        lo_c = cur_aligned.filter(ImageFilter.MinFilter(3))
        hi_c = cur_aligned.filter(ImageFilter.MaxFilter(3))
        d_b2c = ImageChops.lighter(ImageChops.subtract(lo_c, base_img), ImageChops.subtract(base_img, hi_c))

        lo_b = base_img.filter(ImageFilter.MinFilter(3))
        hi_b = base_img.filter(ImageFilter.MaxFilter(3))
        d_c2b = ImageChops.lighter(ImageChops.subtract(lo_b, cur_aligned), ImageChops.subtract(cur_aligned, hi_b))

        diff = ImageChops.lighter(d_b2c, d_c2b)
    else:
        diff = ImageChops.difference(base_img, cur_aligned)

    w, h = diff.size
    total = max(1, w * h)

    r, g, b = diff.split()
    max_ch = ImageChops.lighter(ImageChops.lighter(r, g), b)
    hist = max_ch.histogram()

    # Max delta and changed pixel count from 256-bin histogram (C-speed!)
    max_delta = 0
    for v in range(255, -1, -1):
        if hist[v]:
            max_delta = v
            break
    diff_pixels = sum(hist[threshold + 1 :]) if threshold < 255 else 0
    diff_pct = round((diff_pixels / total) * 100.0, 3)

    mask = max_ch.point(lambda v: 255 if v > threshold else 0, mode="L")
    bbox = mask.getbbox()  # (x0, y0, x1, y1) or None

    out_img = None
    if render_mode == "diff":
        dim = cur_aligned.point(lambda v: int(v * 0.34))
        red = Image.new("RGB", (w, h), (255, 52, 72))
        out_img = Image.composite(red, dim, mask)
        if bbox:
            draw = ImageDraw.Draw(out_img)
            x0, y0, x1, y1 = bbox
            pad = 2
            draw.rectangle(
                [max(0, x0 - pad), max(0, y0 - pad), min(w - 1, x1 + pad), min(h - 1, y1 + pad)],
                outline=(250, 204, 21),
                width=1,
            )
    elif render_mode == "heat":
        boosted = max_ch.point(lambda v: 0 if v <= threshold else min(255, int(24 + (v - threshold) * 3.0)))
        hr = boosted.point(_HEAT_R)
        hg = boosted.point(_HEAT_G)
        hb = boosted.point(_HEAT_B)
        heat_rgb = Image.merge("RGB", (hr, hg, hb))
        dim = cur_aligned.point(lambda v: int(v * 0.28))
        out_img = Image.composite(heat_rgb, dim, mask)
    elif render_mode == "raw":
        out_img = diff.point(lambda v: 0 if v <= threshold else min(255, v * 4))

    return {
        "diff_pct": diff_pct,
        "diff_pixels": diff_pixels,
        "total_pixels": total,
        "max_delta": max_delta,
        "bbox": list(bbox) if bbox else None,
        "size_mismatch": size_mismatch,
        "base_size": list(base_img.size),
        "cur_size": list(cur_img.size),
        "image": out_img,
    }


def load_reviews() -> dict:
    if not REVIEW_FILE.is_file():
        return {}
    try:
        return json.loads(REVIEW_FILE.read_text(encoding="utf-8"))
    except Exception:
        return {}


def save_reviews(data: dict):
    REVIEW_FILE.write_text(json.dumps(data, indent=2), encoding="utf-8")


def import_zip_to(dest: Path, raw: bytes) -> dict:
    if dest.exists():
        shutil.rmtree(dest)
    dest.mkdir(parents=True, exist_ok=True)

    with zipfile.ZipFile(io.BytesIO(raw)) as zf:
        count = 0
        for info in zf.infolist():
            if info.is_dir():
                continue
            name = Path(info.filename).name
            if not name or name.startswith(".") or "/" in name or "\\" in name:
                continue
            if not (name == "manifest.json" or name.lower().endswith(".png")):
                continue
            (dest / name).write_bytes(zf.read(info))
            count += 1

    if not (dest / "manifest.json").is_file():
        pngs = sorted(p.name for p in dest.glob("*.png"))
        if not pngs:
            raise ValueError("Zip contains no PNGs or manifest.json")
        sheets = []
        for fn in pngs:
            with Image.open(dest / fn) as im:
                w, h = im.size
            tid = Path(fn).stem
            sheets.append({
                "file": fn,
                "group": "imported",
                "title": tid.upper(),
                "width": w,
                "height": h,
                "tiles": [{"id": tid, "label": tid, "x": 0, "y": 0, "w": w, "h": h, "src_w": w, "src_h": h}],
            })
        manifest = {"schema": 1, "os": "unknown", "arch": "", "version": "manual", "sheets": sheets}
        (dest / "manifest.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")

    manifest, tiles = load_bundle(dest)
    return {"files": count, "tiles": len(tiles), "manifest": manifest}


def import_single_png_to(dest: Path, raw: bytes, name: str) -> dict:
    with Image.open(io.BytesIO(raw)) as im:
        im = im.convert("RGB")
        w, h = im.size
        buf = io.BytesIO()
        im.save(buf, format="PNG")
        png_bytes = buf.getvalue()

    if dest.exists():
        shutil.rmtree(dest)
    dest.mkdir(parents=True, exist_ok=True)
    clean = "".join(c for c in (name or "pasted").lower() if c.isalnum() or c in "-_") or "pasted"
    fn = f"{clean}.png"
    (dest / fn).write_bytes(png_bytes)
    manifest = {
        "schema": 1,
        "os": "pasted",
        "arch": "",
        "version": "manual",
        "sheets": [{
            "file": fn,
            "group": "pasted",
            "title": "PASTED IMAGE",
            "width": w,
            "height": h,
            "tiles": [{"id": "pasted", "label": clean.upper(), "x": 0, "y": 0, "w": w, "h": h, "src_w": w, "src_h": h}],
        }],
    }
    (dest / "manifest.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    return {"files": 1, "tiles": 1, "manifest": manifest}


def promote_single_tile(profile: str, tid: str) -> dict:
    """Copy a single sector's pixels from CURRENT into BASELINES_DIR/<profile>."""
    base_dir = BASELINES_DIR / profile
    base_m, base_t = load_bundle(base_dir)
    cur_m, cur_t = load_bundle(CURRENT_DIR)
    if tid not in cur_t:
        raise ValueError(f"Tile '{tid}' not found in current bundle.")
    if tid not in base_t:
        raise ValueError(f"Tile '{tid}' does not exist in base '{profile}' — use full Update Base to add new sectors.")

    b_path, b_meta = base_t[tid]
    c_path, c_meta = cur_t[tid]
    cur_tile = crop_tile(c_path, c_meta)
    bx, by, bw, bh = int(b_meta["x"]), int(b_meta["y"]), int(b_meta["w"]), int(b_meta["h"])
    if cur_tile.size != (bw, bh):
        cur_tile = cur_tile.resize((bw, bh), Image.Resampling.LANCZOS)

    with Image.open(b_path) as base_sheet:
        base_rgba = base_sheet.convert("RGBA")
        base_rgba.paste(cur_tile.convert("RGBA"), (bx, by))
        base_rgba.save(b_path, format="PNG")

    return {"ok": True, "id": tid, "profile": profile}


class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        pass

    def send_json(self, obj, code=200):
        data = json.dumps(obj).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def send_png(self, img: Image.Image):
        buf = io.BytesIO()
        img.save(buf, format="PNG", compress_level=3)
        data = buf.getvalue()
        self.send_response(200)
        self.send_header("Content-Type", "image/png")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        qs = urllib.parse.parse_qs(parsed.query)

        if parsed.path in ("/", "/index.html"):
            html = (ROOT / "index.html").read_bytes()
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Length", str(len(html)))
            self.end_headers()
            self.wfile.write(html)
            return

        if parsed.path == "/api/state":
            profiles = list_profiles()
            profile = safe_profile(qs.get("profile", [profiles[0]])[0])
            target = qs.get("target", ["current"])[0]
            base_dir = BASELINES_DIR / profile
            target_dir = resolve_source(target)

            base_m, base_t = load_bundle(base_dir)
            cur_m, cur_t = load_bundle(target_dir)

            launcher_zip = find_launcher_ui_zip()
            lzip_info = None
            if launcher_zip and launcher_zip.is_file():
                st = launcher_zip.stat()
                lzip_info = {
                    "path": str(launcher_zip),
                    "mtime": st.st_mtime,
                    "size": st.st_size,
                }

            self.send_json({
                "profiles": profiles,
                "profile": profile,
                "target": target,
                "base_path": str(base_dir),
                "base": {"manifest": base_m, "count": len(base_t)} if base_m else None,
                "current": {"manifest": cur_m, "count": len(cur_t)} if cur_m else None,
                "launcher_zip": lzip_info,
            })
            return

        if parsed.path == "/api/compare":
            t0 = time.perf_counter()
            profile = safe_profile(qs.get("profile", ["linux"])[0])
            target = qs.get("target", ["current"])[0]
            threshold = max(0, min(255, int(qs.get("threshold", ["24"])[0])))
            min_pct = max(0.0, min(100.0, float(qs.get("min_pct", ["0.35"])[0])))
            ignore_aa = qs.get("ignore_aa", ["1"])[0] not in ("0", "false", "no")

            base_m, base_t = load_bundle(BASELINES_DIR / profile)
            cur_m, cur_t = load_bundle(resolve_source(target))
            reviews = load_reviews().get(profile, {})

            all_ids = []
            seen = set()
            for d in (cur_t, base_t):
                for k in d:
                    if k not in seen:
                        seen.add(k)
                        all_ids.append(k)

            results = []
            changed_count = 0
            new_count = 0
            missing_count = 0
            approved_count = 0
            flagged_count = 0
            groups_summary: dict[str, dict] = {}

            for tid in all_ids:
                b = base_t.get(tid)
                c = cur_t.get(tid)
                meta = (c or b)[1]
                grp = meta["group"] or "other"
                gs = groups_summary.setdefault(grp, {"total": 0, "changed": 0, "title": meta["sheet_title"]})
                gs["total"] += 1

                rev = reviews.get(tid, "")
                if rev == "approved":
                    approved_count += 1
                elif rev == "flagged":
                    flagged_count += 1

                if b and c:
                    bi = crop_tile(b[0], b[1])
                    ci = crop_tile(c[0], c[1])
                    d = compute_diff(bi, ci, threshold, render_mode="none", ignore_aa=ignore_aa)
                    is_changed = (d["diff_pixels"] > 0) and (d["diff_pct"] >= min_pct if min_pct > 0 else True)
                    status = "changed" if is_changed else "unchanged"
                    if status == "changed":
                        changed_count += 1
                        gs["changed"] += 1
                    results.append({
                        "id": tid,
                        "label": meta["label"],
                        "group": grp,
                        "sheet_title": meta["sheet_title"],
                        "status": status,
                        "review": rev,
                        "diff_pct": d["diff_pct"],
                        "diff_pixels": d["diff_pixels"],
                        "total_pixels": d["total_pixels"],
                        "max_delta": d["max_delta"],
                        "bbox": d["bbox"],
                        "size_mismatch": d["size_mismatch"],
                        "base_size": d["base_size"],
                        "cur_size": d["cur_size"],
                    })
                elif c:
                    new_count += 1
                    changed_count += 1
                    gs["changed"] += 1
                    results.append({
                        "id": tid,
                        "label": meta["label"],
                        "group": grp,
                        "sheet_title": meta["sheet_title"],
                        "status": "new",
                        "review": rev,
                        "diff_pct": 100.0,
                        "diff_pixels": 0,
                        "total_pixels": 0,
                        "max_delta": 255,
                        "bbox": None,
                        "size_mismatch": False,
                        "base_size": None,
                        "cur_size": [int(meta["w"]), int(meta["h"])],
                    })
                else:
                    missing_count += 1
                    changed_count += 1
                    gs["changed"] += 1
                    results.append({
                        "id": tid,
                        "label": meta["label"],
                        "group": grp,
                        "sheet_title": meta["sheet_title"],
                        "status": "missing",
                        "review": rev,
                        "diff_pct": 100.0,
                        "diff_pixels": 0,
                        "total_pixels": 0,
                        "max_delta": 255,
                        "bbox": None,
                        "size_mismatch": False,
                        "base_size": [int(meta["w"]), int(meta["h"])],
                        "cur_size": None,
                    })

            elapsed_ms = round((time.perf_counter() - t0) * 1000, 1)
            self.send_json({
                "profile": profile,
                "target": target,
                "threshold": threshold,
                "elapsed_ms": elapsed_ms,
                "total": len(results),
                "changed": changed_count,
                "unchanged": len(results) - changed_count,
                "new": new_count,
                "missing": missing_count,
                "approved": approved_count,
                "flagged": flagged_count,
                "groups": groups_summary,
                "base_meta": base_m,
                "current_meta": cur_m,
                "sectors": results,
            })
            return

        if parsed.path == "/api/tile":
            which = qs.get("which", ["current"])[0]
            profile = safe_profile(qs.get("profile", ["linux"])[0])
            target = qs.get("target", ["current"])[0]
            tid = qs.get("id", [""])[0]
            threshold = max(0, min(255, int(qs.get("threshold", ["24"])[0])))
            ignore_aa = qs.get("ignore_aa", ["1"])[0] not in ("0", "false", "no")

            _, base_t = load_bundle(BASELINES_DIR / profile)
            _, cur_t = load_bundle(resolve_source(target))

            if which == "base" and tid in base_t:
                self.send_png(crop_tile(*base_t[tid]))
                return
            if which == "current" and tid in cur_t:
                self.send_png(crop_tile(*cur_t[tid]))
                return
            if which in ("diff", "heat", "raw") and tid in base_t and tid in cur_t:
                res = compute_diff(
                    crop_tile(*base_t[tid]),
                    crop_tile(*cur_t[tid]),
                    threshold,
                    render_mode=which,
                    ignore_aa=ignore_aa,
                )
                self.send_png(res["image"])
                return
            self.send_response(404)
            self.end_headers()
            return

        self.send_response(404)
        self.end_headers()

    def do_POST(self):
        parsed = urllib.parse.urlparse(self.path)
        qs = urllib.parse.parse_qs(parsed.query)
        length = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(length) if length > 0 else b""

        try:
            if parsed.path == "/api/import":
                slot = qs.get("slot", ["current"])[0]
                profile = safe_profile(qs.get("profile", ["linux"])[0])
                dest = (BASELINES_DIR / profile) if slot == "base" else CURRENT_DIR
                res = import_zip_to(dest, body)
                self.send_json({"ok": True, **res})
                return

            if parsed.path == "/api/import-png":
                slot = qs.get("slot", ["current"])[0]
                profile = safe_profile(qs.get("profile", ["linux"])[0])
                name = qs.get("name", ["pasted"])[0]
                dest = (BASELINES_DIR / profile) if slot == "base" else CURRENT_DIR
                res = import_single_png_to(dest, body, name)
                self.send_json({"ok": True, **res})
                return

            if parsed.path == "/api/load-launcher":
                slot = qs.get("slot", ["current"])[0]
                profile = safe_profile(qs.get("profile", ["linux"])[0])
                lzip = find_launcher_ui_zip()
                if not lzip or not lzip.is_file():
                    self.send_json({"ok": False, "error": f"Launcher ui.zip not found at {lzip}"}, 404)
                    return
                dest = (BASELINES_DIR / profile) if slot == "base" else CURRENT_DIR
                res = import_zip_to(dest, lzip.read_bytes())
                self.send_json({"ok": True, "path": str(lzip), "mtime": lzip.stat().st_mtime, **res})
                return

            if parsed.path == "/api/promote":
                profile = safe_profile(qs.get("profile", ["linux"])[0])
                if not (CURRENT_DIR / "manifest.json").is_file():
                    self.send_json({"ok": False, "error": "No current bundle loaded to promote."}, 400)
                    return
                dest = BASELINES_DIR / profile
                if dest.exists():
                    shutil.rmtree(dest)
                shutil.copytree(CURRENT_DIR, dest)
                # Clear reviews for this profile since base was updated
                revs = load_reviews()
                revs.pop(profile, None)
                save_reviews(revs)
                self.send_json({"ok": True, "profile": profile})
                return

            if parsed.path == "/api/promote-tile":
                profile = safe_profile(qs.get("profile", ["linux"])[0])
                tid = qs.get("id", [""])[0]
                res = promote_single_tile(profile, tid)
                revs = load_reviews()
                revs.setdefault(profile, {}).pop(tid, None)
                save_reviews(revs)
                self.send_json(res)
                return

            if parsed.path == "/api/review":
                profile = safe_profile(qs.get("profile", ["linux"])[0])
                tid = qs.get("id", [""])[0]
                status = qs.get("status", [""])[0]  # "", "approved", "flagged"
                revs = load_reviews()
                prof_revs = revs.setdefault(profile, {})
                if status in ("approved", "flagged"):
                    prof_revs[tid] = status
                else:
                    prof_revs.pop(tid, None)
                save_reviews(revs)
                self.send_json({"ok": True, "id": tid, "review": status})
                return

            if parsed.path == "/api/clear-reviews":
                profile = safe_profile(qs.get("profile", ["linux"])[0])
                revs = load_reviews()
                revs.pop(profile, None)
                save_reviews(revs)
                self.send_json({"ok": True})
                return

            self.send_json({"ok": False, "error": "Unknown endpoint"}, 404)
        except Exception as e:
            self.send_json({"ok": False, "error": str(e)}, 400)


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8787
    server = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    print(f"Leather Client UI Visual Diff Studio running at http://127.0.0.1:{port}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
