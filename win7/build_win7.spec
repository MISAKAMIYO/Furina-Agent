# -*- mode: python ; coding: utf-8 -*-
"""
build_win7.spec — Windows 7 / 32 位专用打包（Python 3.8.10 x86 + PyInstaller onedir）

与主 spec 的区别：
- 入口是 win7/launch.py（只跑 Agent 精简后端，不开 pywebview）；
- 排除 PyQt5 / pandas / OCR / playwright 等 Win7 用不到的重依赖，体积小得多；
- 产物名 "Furina Agent Win7"，可与主程序共存。

构建（必须在 32 位 Python 3.8.10 环境里）：
    python -m PyInstaller win7/build_win7.spec --noconfirm --clean
产物：dist/Furina Agent Win7/
"""
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(SPEC)))
BACKEND = os.path.join(ROOT, "backend")

datas = []
frontend = os.path.join(ROOT, "frontend")
if os.path.isdir(frontend):
    datas.append((frontend, "frontend"))
templates = os.path.join(ROOT, "data", "bettergi", "templates")
if os.path.isdir(templates):
    datas.append((templates, os.path.join("data", "bettergi", "templates")))
config_example = os.path.join(ROOT, "config.example")
if os.path.isdir(config_example):
    datas.append((config_example, "config.example"))
for doc in ("README.md", "LICENSE"):
    p = os.path.join(ROOT, doc)
    if os.path.isfile(p):
        datas.append((p, "."))

hiddenimports = [
    "win7.agent_app",
    "uvicorn.loops.auto",
    "uvicorn.protocols.http.auto",
    "uvicorn.protocols.websockets.auto",
    "uvicorn.lifespan.on",
    "uvicorn.lifespan.off",
    "uvicorn.logging",
    "anyio._backends._asyncio",
    "email.mime.text",
    "sqlite3",
    "zoneinfo",
    "backports.zoneinfo",
    "tomli",
]

excludes = [
    # 桌面壳 / 图像 / 数据科学 / 浏览器自动化：Win7 版不需要
    "PyQt5", "PyQt6", "PySide2", "PySide6", "webview", "clr", "pythonnet",
    "numpy", "pandas", "matplotlib", "scipy", "openpyxl", "PIL", "cv2",
    "onnxruntime", "torch", "tensorflow", "playwright", "pyautogui",
    "pydirectinput", "pywinauto", "comtypes", "pythoncom", "win32com",
    "pyttsx3", "edge_tts", "lark", "faiss", "sqlalchemy", "fitz", "pymupdf",
    "lxml", "bs4", "requests_toolbelt", "websockets", "sklearn",
    # 测试与开发依赖
    "pytest", "test", "tests",
]

a = Analysis(
    [os.path.join(ROOT, "win7", "launch.py")],
    pathex=[ROOT, BACKEND],
    binaries=[],
    datas=datas,
    hiddenimports=hiddenimports,
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=excludes,
    noarchive=False,
)

pyz = PYZ(a.pure)

exe = EXE(
    pyz,
    a.scripts,
    [],
    exclude_binaries=True,
    name="Furina Agent Win7",
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=False,
    console=True,
    disable_windowed_traceback=False,
    icon=os.path.join(ROOT, "furina.ico"),
)

coll = COLLECT(
    exe,
    a.binaries,
    a.datas,
    strip=False,
    upx=False,
    upx_exclude=[],
    name="Furina Agent Win7",
    contents_directory=".",
)
