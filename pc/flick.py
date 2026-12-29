"""Flick VPN for Windows: a local web interface that drives sing-box and Aether."""
import base64, ctypes, json, os, secrets, socket, subprocess, sys, threading, time
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, unquote, urlsplit
from urllib.request import urlopen
import extra, sysproxy
from urllib.request import ProxyHandler, build_opener

ROOT = getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(os.environ.get("APPDATA", os.path.expanduser("~")), "FlickVPN")
SOURCE = "https://raw.githubusercontent.com/barry-far/V2ray-config/main/Sub1.txt"
TOKEN = secrets.token_urlsafe(24)
HIDDEN = getattr(subprocess, "CREATE_NO_WINDOW", 0)
state = {"status": "off", "message": "", "index": -1}
procs, servers, lock = [], [], threading.Lock()
fox, ws = extra.Firefox(), None
ENGINES = ["aether.exe", "opera-proxy.exe", "tor.exe", "lyrebird.exe", "flickfox.exe"]

def unb64(s):
    s = s.strip().replace("-", "+").replace("_", "/")
    return base64.b64decode(s + "=" * (-len(s) % 4)).decode("utf-8", "replace")

def parse(link):
    kind = link.split("://")[0]
    if kind == "vmess":
        j = json.loads(unb64(link[8:]))
        out = {"type": "vmess", "server": j["add"], "server_port": int(j["port"]), "uuid": j["id"],
               "security": "auto", "alter_id": int(j.get("aid") or 0)}
        q = {"type": j.get("net"), "security": j.get("tls"), "sni": j.get("sni"), "host": j.get("host"),
             "path": j.get("path"), "serviceName": j.get("path"), "alpn": j.get("alpn"), "fp": j.get("fp")}
        name = j.get("ps", "VMess")
    elif kind in ("vless", "trojan"):
        u = urlsplit(link)
        q = {k: v[0] for k, v in parse_qs(u.query).items()}
        out = {"type": kind, "server": u.hostname, "server_port": u.port}
        out["password" if kind == "trojan" else "uuid"] = unquote(u.username)
        if kind == "trojan": q.setdefault("security", "tls")
        if q.get("flow"):
            if q["flow"] != "xtls-rprx-vision": return None
            out["flow"] = q["flow"]
        name = unquote(u.fragment) or kind
    else:
        return None
    if q.get("security") in ("tls", "reality"):
        tls = {"enabled": True, "server_name": q.get("sni") or q.get("host") or out["server"]}
        if q.get("allowInsecure") == "1": tls["insecure"] = True
        if q.get("alpn"): tls["alpn"] = q["alpn"].split(",")
        fp = q.get("fp") or ("chrome" if q["security"] == "reality" else "")
        if fp in ("chrome", "firefox", "safari", "edge", "ios", "android", "random"):
            tls["utls"] = {"enabled": True, "fingerprint": fp}
        if q["security"] == "reality":
            if len(q.get("pbk", "")) != 43: return None
            tls["reality"] = {"enabled": True, "public_key": q["pbk"], "short_id": q.get("sid", "")}
        out["tls"] = tls
    net, path, host = q.get("type") or "tcp", q.get("path") or "/", q.get("host") or ""
    if net == "ws":
        out["transport"] = {"type": "ws", "path": path.split("?ed=")[0]}
        if host: out["transport"]["headers"] = {"Host": host}
    elif net == "grpc":
        out["transport"] = {"type": "grpc", "service_name": q.get("serviceName") or ""}
    elif net == "httpupgrade":
        out["transport"] = {"type": "httpupgrade", "path": path, "host": host}
    elif net not in ("tcp", "raw") or q.get("headerType") == "http":
        return None
    out["tag"] = "proxy"
    return {"name": name[:48], "out": out, "ping": -1}

def ping(s):
    try:
        start = time.monotonic()
        socket.create_connection((s["out"]["server"], s["out"]["server_port"]), 2.5).close()
        s["ping"] = int((time.monotonic() - start) * 1000)
    except (OSError, ValueError):
        pass
    return s

def fetch(url):
    text = urlopen(url or SOURCE, timeout=20).read().decode("utf-8", "replace")
    if "://" not in text: text = unb64(text)
    found = []
    for line in text.splitlines():
        try:
            s = parse(line.strip())
            if s: found.append(s)
        except Exception:
            pass  # a broken public link is skipped
    with ThreadPoolExecutor(32) as pool:
        tested = list(pool.map(ping, found[:250]))
    servers[:] = sorted((s for s in tested if s["ping"] >= 0), key=lambda s: s["ping"])
    return [{"name": s["name"], "ping": s["ping"]} for s in servers]

def config(proxy):
    c = {
        "log": {"level": "warn"},
        "dns": {"servers": [{"type": "https", "tag": "remote", "server": "1.1.1.1", "detour": "proxy"},
                            {"type": "local", "tag": "local"}], "final": "remote"},
        "inbounds": [{"type": "tun", "tag": "tun", "address": ["172.19.0.1/30", "fdfe:dcba:9876::1/126"],
                      "auto_route": True, "strict_route": True, "stack": "mixed"}],
        "outbounds": (proxy if isinstance(proxy, list) else [proxy]) + [{"type": "direct", "tag": "direct"}],
        "route": {"auto_detect_interface": True, "default_domain_resolver": "local", "final": "proxy",
                  "rules": [{"process_name": ENGINES, "outbound": "direct"}, {"action": "sniff"},
                            {"protocol": "dns", "action": "hijack-dns"},
                            {"ip_is_private": True, "outbound": "direct"}]},
    }
    if not TUN[0]:
        host, port = sysproxy.OURS.split(":")
        c["inbounds"] = [{"type": "mixed", "tag": "in", "listen": host, "listen_port": int(port)}]
        c["route"]["rules"] = [{"action": "sniff"}, {"ip_is_private": True, "outbound": "direct"}]
    return c

def binary(name):
    path = os.path.join(ROOT, "bin", name)
    if not os.path.exists(path): raise RuntimeError(name + " is missing from this build")
    return path

def spawn(args, log, **kw):
    with open(os.path.join(DATA, log), "wb") as f:
        p = subprocess.Popen(args, stdout=f, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL,
                             creationflags=HIDDEN, cwd=os.path.join(ROOT, "bin"), **kw)
    procs.append(p)
    return p

def tail(log):
    with open(os.path.join(DATA, log), "rb") as f:
        return f.read()[-300:].decode("utf-8", "replace")

def stop():
    state.update(status="off", message="", ip="", ping=0)
    sysproxy.restore(DATA)
    while procs:
        p = procs.pop()
        p.kill()
        p.wait()
    try: fox.power(False)
    except Exception: pass

TUN = [False]  # full-device mode; off means the Windows system proxy

def online():
    """True only if a real page loads through the tunnel; also measures ping and finds the exit IP."""
    web = build_opener(ProxyHandler({} if TUN[0] else {"http": sysproxy.OURS, "https": sysproxy.OURS}))
    for _ in range(3):
        try:
            start = time.monotonic()
            if web.open("https://www.gstatic.com/generate_204", timeout=12).status != 204: continue
            state["ping"] = int((time.monotonic() - start) * 1000)
            try:
                d = json.loads(web.open("https://ipwho.is/", timeout=8).read())
                state["ip"] = "%s  %s" % (d.get("ip", ""), d.get("country_code", ""))
            except Exception:
                state["ip"] = ""
            if not TUN[0]: sysproxy.enable(DATA)
            return True
        except Exception:
            time.sleep(1)
    return False

def core(proxy):
    path = os.path.join(DATA, "config.json")
    with open(path, "w") as f:
        json.dump(config(proxy), f)
    p = spawn([binary("sing-box.exe"), "run", "-c", path], "core.log")
    time.sleep(3)
    if p.poll() is not None: raise RuntimeError(tail("core.log"))
    return online()

def warp_plus():
    """Aether MASQUE as X-VPN runs it: HTTP/3 first, then HTTP/2, with its own identity file."""
    for h2 in ("0", "1"):
        env = dict(os.environ, NO_COLOR="1", AETHER_PROTOCOL="masque", AETHER_MASQUE_HTTP2=h2, AETHER_IP="4",
                   AETHER_SCAN="balanced", AETHER_LOG_LEVEL="info", AETHER_QUICK_RECONNECT="1", AETHER_SOCKS="127.0.0.1:1822",
                   AETHER_CONFIG=os.path.join(DATA, "warpplus.toml"))
        p = spawn([binary("aether.exe"), "--masque", "--bind", "127.0.0.1:1822"] + (["--h2"] if h2 == "1" else []),
                  "warpplus.log", env=env)
        try:
            extra.wait(p, lambda: "socks5 server listening" in open(os.path.join(DATA, "warpplus.log"), errors="replace").read(), 90, "WARP Plus")
            if core({"type": "socks", "tag": "proxy", "server": "127.0.0.1", "server_port": 1822}):
                return
        except RuntimeError:
            pass
        stop()
        state["status"] = "busy"
    raise RuntimeError("WARP Plus could not connect. " + tail("warpplus.log"))

def auto():
    """Tries the protocols that need no account, one after another."""
    for kind in ("warp", "warpplus", "opera"):
        state["message"] = "Auto: " + kind
        _connect(kind, 0, "")
        if state["status"] == "on": return
        state["status"] = "busy"
    raise RuntimeError("Auto: no protocol connected.")

def connect(kind, index, option=""):
    with lock:
        if kind != "auto": return _connect(kind, index, option)
        stop()
        state["status"] = "busy"
        try:
            auto()
        except Exception as e:
            stop()
            state["message"] = str(e)

def _connect(kind, index, option):
        stop()
        state["status"] = "busy"
        try:
            if kind == "warpplus":
                warp_plus()
            elif kind == "warp":
                env = dict(os.environ, NO_COLOR="1", AETHER_SCAN="turbo", AETHER_QUICK_RECONNECT="1",
                           AETHER_MASQUE_SNI="openai.com", AETHER_PEER="162.159.198.2:443",
                           AETHER_MASQUE_MTU="1280")
                p = spawn([binary("aether.exe"), "--masque", "--h2", "--bind", "127.0.0.1:1819"], "warp.log", env=env)
                until = time.time() + 120
                while "socks5 server listening" not in open(os.path.join(DATA, "warp.log"), errors="replace").read():
                    if p.poll() is not None or time.time() > until: raise RuntimeError("WARP: " + tail("warp.log"))
                    time.sleep(.5)
                proxy = {"type": "socks", "tag": "proxy", "server": "127.0.0.1", "server_port": 1819}
                if not core(proxy): raise RuntimeError("WARP connected, but no traffic passed.")
            elif kind == "windscribe":
                if not core(ws.outbounds(index)): raise RuntimeError("Windscribe connected, but no traffic passed.")
            elif kind in ("firefox", "opera", "tor"):
                if kind == "firefox":
                    fox.start(binary, DATA)
                    fox.power(True)
                    port = 10810
                elif kind == "opera":
                    port = 1820
                    p = spawn([binary("opera-proxy.exe"), "-bind-address", "127.0.0.1:1820", "-socks-mode",
                               "-country", option or "EU"], "opera.log")
                    extra.wait(p, lambda: extra.listening(port), 45, "Opera")
                else:
                    port = 1821
                    state["message"] = "Tor: this can take a few minutes"
                    p = spawn([binary("tor.exe"), "-f", extra.torrc(binary, DATA, option or "snowflake")], "tor.log",
                              env=dict(os.environ, PATH=os.path.join(ROOT, "bin") + os.pathsep + os.environ["PATH"]))
                    extra.wait(p, lambda: "Bootstrapped 100%" in open(os.path.join(DATA, "tor.log"), errors="replace").read(), 240, "Tor")
                    state["message"] = ""
                if not core({"type": "socks", "tag": "proxy", "server": "127.0.0.1", "server_port": port}):
                    raise RuntimeError("Connected, but no traffic passed.")
            else:
                # A public server that answers a ping may still be dead: try the next ones.
                for i in range(index, min(index + 8, len(servers))):
                    state["message"] = servers[i]["name"]
                    if core(servers[i]["out"]):
                        state.update(index=i, message="")
                        break
                    stop()
                    state["status"] = "busy"
                else:
                    raise RuntimeError("None of these servers passed traffic. Get the list again.")
            state["status"] = "on"
        except Exception as e:
            stop()
            state["message"] = str(e)

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args): pass

    def reply(self, body, kind="application/json"):
        if kind == "application/json": body = json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def local(self):
        return self.headers.get("Host") == "127.0.0.1:%d" % self.server.server_port

    def do_GET(self):
        if not self.local(): return self.send_error(403)
        name = urlsplit(self.path).path.strip("/") or "index.html"
        if name == "state":
            if state["status"] == "on" and any(p.poll() is not None for p in procs):
                stop()
                state["message"] = "The connection engine stopped."
            return self.reply(state)
        types = {"index.html": "text/html; charset=utf-8", "connect.png": "image/png",
                 "p_warp.png": "image/png", "p_v2ray.png": "image/png", "art.png": "image/png",
                 **{"p_%s.png" % n: "image/png" for n in ("windscribe", "firefox", "opera", "tor")}}
        if name not in types: return self.send_error(404)
        with open(os.path.join(ROOT, "ui", name), "rb") as f:
            self.reply(f.read(), types[name])

    def do_POST(self):
        # Only the page this program opened knows the token.
        if not self.local() or self.headers.get("X-Token") != TOKEN: return self.send_error(403)
        data = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
        if self.path.startswith(("/ws/", "/panel")):
            try:
                if self.path == "/ws/login": return self.reply(ws.login(data["user"], data["password"], data.get("code")))
                if self.path == "/ws/solve": return self.reply(ws.finish(data["solution"], data["trail"]))
                if self.path == "/ws/servers": return self.reply(ws.servers())
                if self.path == "/ws/logout":
                    stop(); ws.logout()
                else:
                    import webview
                    fox.start(binary, DATA)
                    webview.create_window("Firefox VPN", "http://127.0.0.1:10820/app/", width=1000, height=700)
                return self.reply({})
            except Exception as e:
                return self.reply({"error": str(e)})
        if self.path == "/custom":
            try:
                found = parse(data["link"].strip())
                if not found: raise ValueError("This link type is not supported.")
                servers[:] = [found]
                return self.reply({"servers": [{"name": found["name"], "ping": 0}]})
            except Exception as e:
                return self.reply({"servers": [], "error": str(e)})
        if self.path == "/fetch":
            try: return self.reply({"servers": fetch(data.get("url"))})
            except Exception as e: return self.reply({"servers": [], "error": str(e)})
        if self.path == "/connect":
            TUN[0] = bool(data.get("tun"))
            threading.Thread(target=connect, args=(data["kind"], data.get("index", 0), data.get("option", "")), daemon=True).start()
        elif self.path == "/disconnect":
            stop()
        self.reply({})

def main():
    global ws
    os.makedirs(DATA, exist_ok=True)
    ws = extra.Windscribe(DATA)
    sysproxy.restore(DATA)
    web = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=web.serve_forever, daemon=True).start()
    url = "http://127.0.0.1:%d/#%s" % (web.server_port, TOKEN)
    try:
        import webview  # its own window, drawn by the WebView2 runtime that ships with Windows
        ctypes.windll.kernel32.SetDllDirectoryW(None)
        os.environ["PATH"] = os.pathsep.join(p for p in os.environ["PATH"].split(os.pathsep) if not p.startswith(ROOT))
        webview.create_window("Flick VPN", url, width=1100, height=720, min_size=(420, 640), background_color="#161616")
        webview.start()
    finally:
        stop()

if __name__ == "__main__":
    main()
