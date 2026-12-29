"""Windows system proxy: the way X-VPN connects by default."""
import ctypes, json, os, winreg

KEY = r"Software\Microsoft\Windows\CurrentVersion\Internet Settings"
OURS = "127.0.0.1:2080"

def _write(values):
    with winreg.OpenKey(winreg.HKEY_CURRENT_USER, KEY, 0, winreg.KEY_SET_VALUE) as k:
        for name, (value, kind) in values.items():
            winreg.SetValueEx(k, name, 0, kind, value)
    for option in (39, 37):  # tell running programs the settings changed
        ctypes.windll.wininet.InternetSetOptionW(0, option, 0, 0)

def _read(name, default):
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, KEY) as k:
            return winreg.QueryValueEx(k, name)[0]
    except OSError:
        return default

def enable(data):
    with open(os.path.join(data, "proxy-before.json"), "w") as f:
        json.dump([_read("ProxyEnable", 0), _read("ProxyServer", "")], f)
    _write({"ProxyEnable": (1, winreg.REG_DWORD), "ProxyServer": (OURS, winreg.REG_SZ)})

def restore(data):
    """Puts the earlier setting back, also after a crash; does nothing if the proxy isn't ours."""
    if _read("ProxyServer", "") != OURS: return
    try:
        with open(os.path.join(data, "proxy-before.json")) as f: enabled, server = json.load(f)
    except (OSError, ValueError):
        enabled, server = 0, ""
    if server == OURS: enabled, server = 0, ""
    _write({"ProxyEnable": (enabled, winreg.REG_DWORD), "ProxyServer": (server, winreg.REG_SZ)})
