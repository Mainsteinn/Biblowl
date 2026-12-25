#!/usr/bin/env python3
"""Checks that R8 kept the classes Android and the libraries create by reflection, with the constructor they call.

A class that R8 strips or whose constructor it removes only fails on a phone, at start-up or when sync first runs,
so the release APK is checked here. Usage: check-apk.py APK
"""
import glob, os, re, subprocess, sys, tempfile, zipfile

NEEDED = {
    "dev.mainstein.biblowl.App": "()V",
    "dev.mainstein.biblowl.MainActivity": "()V",
    "dev.mainstein.biblowl.CrashActivity": "()V",
    "dev.mainstein.biblowl.reader.ReaderActivity": "()V",
    "dev.mainstein.biblowl.sandbox.SandboxService": "()V",
    "dev.mainstein.biblowl.sync.SyncWorker": "(Landroid/content/Context;Landroidx/work/WorkerParameters;)V",
    "androidx.startup.InitializationProvider": "()V",
    "androidx.work.WorkManagerInitializer": "()V",
    "androidx.work.impl.WorkDatabase_Impl": "()V",
    "androidx.core.content.FileProvider": "()V",
}

sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "/opt/android-sdk"
dexdump = sorted(glob.glob(f"{sdk}/build-tools/*/dexdump"))[-1]
found = {}
with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(sys.argv[1]) as apk:
    for name in apk.namelist():
        if not re.fullmatch(r"classes\d*\.dex", name):
            continue
        path = apk.extract(name, tmp)
        out = subprocess.run([dexdump, "-l", "plain", path], capture_output=True, check=True).stdout.decode("latin-1")
        cls = None
        for line in out.splitlines():
            m = re.match(r"\s*Class descriptor\s*:\s*'L([^;]+);'", line)
            if m:
                cls = m.group(1).replace("/", ".")
                found.setdefault(cls, set())
                continue
            m = re.match(r"\s*name\s*:\s*'<init>'", line)
            if m and cls:
                found[cls].add(None)
                continue
            m = re.match(r"\s*type\s*:\s*'(\([^']*\)V)'", line)
            if m and cls and None in found[cls]:
                found[cls].discard(None)
                found[cls].add(m.group(1))

missing = [f"{c}{sig}" for c, sig in NEEDED.items() if sig not in found.get(c, set())]
if missing:
    print("::error::R8 removed classes or constructors that are created by reflection:\n  " + "\n  ".join(missing))
    sys.exit(1)
print(f"All {len(NEEDED)} reflectively created classes are in the APK with their constructors.")
