# -*- mode: python ; coding: utf-8 -*-
import os
import sys

from PyInstaller.utils.hooks import collect_data_files

# The Windows release keeps its historical name; the Linux build script sets
# HBV_APP_NAME so both can use this spec.
APP_NAME = os.environ.get("HBV_APP_NAME", "Hotspot_Bypass_VPN_Windows")

datas = []
datas += collect_data_files('customtkinter')
# The how-to page and its videos, opened by the "How to use" button.
datas.append(('../website/public/howto', 'howto'))
if sys.platform.startswith('linux'):
    # LinuxNet calls the helper through pkexec; the build script also installs
    # it next to the executable as hotspot-bypass-net.
    datas.append(('linux_helper.py', '.'))

block_cipher = None

a = Analysis(
    ['main.py'],
    pathex=[],
    binaries=[],
    datas=datas,
    hiddenimports=['darkdetect', 'customtkinter'],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[],
    win_no_prefer_redirects=False,
    win_private_assemblies=False,
    cipher=block_cipher,
    noarchive=False,
)
pyz = PYZ(a.pure, a.zipped_data, cipher=block_cipher)

exe = EXE(
    pyz,
    a.scripts,
    [],
    exclude_binaries=True,
    name=APP_NAME,
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=False,
    console=False,
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    uac_admin=sys.platform == 'win32',
)

coll = COLLECT(
    exe,
    a.binaries,
    a.zipfiles,
    a.datas,
    strip=False,
    upx=False,
    upx_exclude=[],
    name=APP_NAME,
)
