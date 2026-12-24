#!/usr/bin/env python3
"""把 Paparazzi 输出整理成 screenshots/：动画 PNG 取最后一帧，加圆形遮罩，再拼一张总览图。
用法：python3 scripts/export-screenshots.py app/src/test/snapshots screenshots
"""
import re, sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageSequence

NAMES = {
    "1_home_running": "01-首页-已连接", "2_home_scrolled": "02-首页-往下滑",
    "3_home_stopped": "03-首页-未连接", "4_home_error": "04-首页-启动失败",
    "5_home_first_run": "05-首页-第一次打开", "6_groups": "06-代理组列表",
    "7_group_selector": "07-手动选择组-节点和延迟", "8_group_testing": "08-手动选择组-测速中",
    "9_group_urltest": "09-自动测速组", "10_import_qr": "10-导入-扫码",
    "11_import_done": "11-导入-成功", "12_import_no_wifi": "12-导入-没连Wi-Fi",
    "13_tile_stopped": "13-磁贴-未连接", "14_tile_running": "14-磁贴-已连接",
}

def last_frame(p):
    im = Image.open(p)
    frame = None
    for frame in ImageSequence.Iterator(im):
        pass
    return frame.convert("RGBA")

def round_mask(im):
    m = Image.new("L", im.size, 0)
    ImageDraw.Draw(m).ellipse((0, 0, im.size[0] - 1, im.size[1] - 1), fill=255)
    out = Image.new("RGBA", im.size, (0, 0, 0, 0))
    out.paste(im, (0, 0), m)
    return out

src, dst = Path(sys.argv[1]), Path(sys.argv[2])
dst.mkdir(parents=True, exist_ok=True)
shots = []
for p in sorted(src.rglob("*.png")):
    key = re.sub(r"^.*ScreenshotTest_[a-z_]+?_(\d+_[a-z_]+)\.png$", r"\1", p.name)
    name = NAMES.get(key)
    if not name:
        continue
    im = round_mask(last_frame(p))
    im.save(dst / f"{name}.png")
    shots.append((name, im))
shots.sort()
cols, cell, pad = 4, 384, 24
rows = (len(shots) + cols - 1) // cols
sheet = Image.new("RGBA", (cols * (cell + pad) + pad, rows * (cell + pad) + pad), (238, 238, 238, 255))
for i, (_, im) in enumerate(shots):
    sheet.alpha_composite(im, (pad + (i % cols) * (cell + pad), pad + (i // cols) * (cell + pad)))
sheet.convert("RGB").save(dst / "00-全部界面一览.png")
print(f"{len(shots)} screenshots -> {dst}")
