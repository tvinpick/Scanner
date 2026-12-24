"""Проверка на эмуляторе: запуск, раскрытие раздела, сохранение txt, отправка. Снимки кладёт в out/."""
import os, re, subprocess, sys, time

def adb(*a, binary=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=120)
    return r.stdout if binary else r.stdout.decode("utf-8", "replace")

def shot(name):
    open(f"out/{name}.png", "wb").write(adb("exec-out", "screencap", "-p", binary=True))

def find(label):
    for _ in range(10):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        ui = adb("shell", "cat", "/sdcard/ui.xml")
        m = re.search(r'text="' + re.escape(label) + r'[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', ui)
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            return (x1 + x2) // 2, (y1 + y2) // 2
        time.sleep(2)
    shot("fail"); sys.exit(f"На экране нет «{label}»")

def tap(label):
    x, y = find(label); adb("shell", "input", "tap", str(x), str(y)); time.sleep(2)

os.makedirs("out", exist_ok=True)
adb("shell", "wm", "size", "1220x2712"); adb("shell", "wm", "density", "480")
print(adb("install", "-r", sys.argv[1]))
adb("logcat", "-c")
adb("shell", "am", "start", "-W", "-n", "com.tvinpick.phoneinfo/.MainActivity")
find("Отчёт готов"); shot("1_main")
tap("Сохранить TXT"); find("Сохранено"); shot("2_saved")
name = adb("shell", "ls", "/sdcard/Download").split()
txt = [n for n in name if n.startswith("phone_info_")]
assert txt, f"Файла нет в Download: {name}"
report = adb("shell", "cat", "/sdcard/Download/" + txt[0])
open("out/report.txt", "w").write(report)
assert "=== Конец отчёта ===" in report and report.count("\n=== ") == 22, report.count("\n=== ")
adb("shell", "input", "swipe", "600", "2000", "600", "900", "600"); time.sleep(1)
tap("Батарея и нагрев"); shot("3_section")
tap("Отправить"); time.sleep(2); shot("4_share")
adb("shell", "input", "keyevent", "BACK"); time.sleep(1)
adb("shell", "settings", "put", "system", "font_scale", "1.3"); adb("shell", "am", "force-stop", "com.tvinpick.phoneinfo")
adb("shell", "am", "start", "-W", "-n", "com.tvinpick.phoneinfo/.MainActivity"); find("Отчёт готов"); shot("5_big_font")
crash = adb("logcat", "-d", "-b", "crash")
assert "com.tvinpick.phoneinfo" not in crash, crash
print("Не прочитано:", [l for l in report.splitlines() if "Не удалось прочитать" in l or "нет данных" in l])
