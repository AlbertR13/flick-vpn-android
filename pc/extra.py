"""Windscribe, Firefox, Opera and Tor."""
import base64, hashlib, json, os, socket, subprocess, time
from urllib.error import HTTPError
from urllib.request import ProxyHandler, Request, build_opener

CLIENT_SALT = "952b4412f002315aa50751032fcaab03"
TOKEN_SALT = "if_you_copy_this_you_might_die_a_painful_death"
direct = build_opener(ProxyHandler({}))

def request(url, method="GET", body=None, headers={}):
    req = Request(url, json.dumps(body).encode() if body is not None else None, headers, method=method)
    try:
        return json.loads(direct.open(req, timeout=20).read())
    except HTTPError as e:
        return json.loads(e.read())

class Windscribe:
    def __init__(self, data):
        self.file = os.path.join(data, "windscribe.json")
        self.pending, self.centers, self.auth = None, [], ""
        if os.path.exists(self.file):
            with open(self.file) as f: self.auth = json.load(f).get("hash", "")

    def call(self, path, method="GET", body=None, signed=True, assets=False):
        if not assets:
            now = int(time.time())
            path += "?platform=chrome&time=%d" % now
            if not signed: path += "&client_auth_hash=" + hashlib.md5((CLIENT_SALT + str(now)).encode()).hexdigest()
        headers = {"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0.0.0",
                   "Content-Type": "text/plain;charset=UTF-8"}
        if signed and self.auth and not assets: headers["Authorization"] = "Bearer " + self.auth
        last = None
        for domain in ("windscribe.com", "totallyacdn.com"):
            try:
                d = request("https://%s.%s/%s" % ("assets" if assets else "api", domain, path), method, body, headers)
            except (OSError, ValueError) as e:
                last = e
                continue
            if isinstance(d, dict) and "errorCode" in d: raise RuntimeError(d.get("errorMessage", "Windscribe error"))
            return d["data"] if isinstance(d, dict) and "data" in d else d
        raise RuntimeError("Can't reach the Windscribe API: %s" % last)

    def login(self, user, password, code):
        d = self.call("AuthToken/login", "POST", {"username": user, "password": password}, signed=False)
        self.pending = {"username": user, "password": password, "token": d.get("token"), "code": code}
        if d.get("captcha"): return {"captcha": d["captcha"]}
        return self.finish()

    def finish(self, solution=None, trail=None):
        p = self.pending
        body = {"username": p["username"], "password": p["password"], "session_type_id": 2}
        if p["token"] is not None:
            token = str(p["token"])
            body.update(secure_token=token, secure_token_sig=hashlib.sha256((token + TOKEN_SALT).encode()).hexdigest())
        if solution is not None: body["captcha_solution"] = solution
        if trail: body["captcha_trail"] = trail
        if p["code"]: body["2fa_code"] = p["code"]
        self.auth = self.call("Session", "POST", body, signed=False)["session_auth_hash"]
        self.pending = None
        with open(self.file, "w") as f: json.dump({"hash": self.auth}, f)
        return {"ok": True}

    def logout(self):
        self.auth = ""
        if os.path.exists(self.file): os.remove(self.file)

    def servers(self):
        if not self.auth: return {"login": True}
        s = self.call("Session")
        path = "serverlist/chrome/%d/%s" % (1 if s.get("is_premium") else 0, s.get("loc_hash", ""))
        if s.get("alc"): path += "?alc=" + ",".join(s["alc"])
        self.centers = []
        for loc in self.call(path, assets=True):
            for g in loc.get("groups") or []:
                hosts = sorted(g.get("hosts") or [], key=lambda h: -h.get("weight", 1))
                names = [h["hostname"] for h in hosts if h.get("hostname")][:4]
                if names and (s.get("is_premium") or not g.get("pro")):
                    self.centers.append({"name": "%s · %s %s" % (loc.get("name"), g.get("city"), g.get("nick")), "hosts": names})
        used, limit = s.get("traffic_used", 0) / 2**30, s.get("traffic_max", -1) / 2**30
        usage = "%.2f GB" % used + (" / %.0f GB" % limit if limit > 0 else "")
        return {"servers": [{"name": c["name"]} for c in self.centers], "usage": usage}

    def outbounds(self, index):
        d = self.call("ServerCredentials")
        user, password = (base64.b64decode(d[k]).decode() for k in ("username", "password"))
        outs = []
        for host in self.centers[index]["hosts"]:
            try: ip = socket.gethostbyname(host)
            except OSError: continue
            outs.append({"type": "http", "tag": "ws-%d" % len(outs), "server": ip, "server_port": 443,
                         "username": user, "password": password, "tls": {"enabled": True, "server_name": host},
                         "connect_timeout": "8s"})
        if not outs: raise RuntimeError("Could not look up any server for this location.")
        return outs + [{"type": "urltest", "tag": "proxy", "outbounds": [o["tag"] for o in outs],
                        "url": "https://www.gstatic.com/generate_204", "interval": "1m"}]

def listening(port):
    try:
        socket.create_connection(("127.0.0.1", port), 1).close()
        return True
    except OSError:
        return False

def wait(p, ready, seconds, what):
    until = time.time() + seconds
    while not ready():
        if p.poll() is not None or time.time() > until: raise RuntimeError(what + " did not start or connect.")
        time.sleep(.5)

class Firefox:
    process = None

    def start(self, binary, data):
        if not self.process or self.process.poll() is not None:
            home = os.path.join(data, "firefox")
            os.makedirs(home, exist_ok=True)
            # Its input stays open: the core stops when it closes.
            self.process = subprocess.Popen([binary("flickfox.exe"), "-app", "-data-dir", home], stdin=subprocess.PIPE,
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        wait(self.process, lambda: listening(10820), 30, "Firefox VPN")

    def api(self, path, body=None):
        return request("http://127.0.0.1:10820" + path, "POST" if body is not None else "GET", body,
                       {"Content-Type": "application/json"})

    def power(self, on):
        if self.process and self.process.poll() is None:
            if on and not self.api("/api/locations").get("locations"):
                raise RuntimeError("Sign in to your Firefox account first (server button).")
            self.api("/api/power", {"on": on})

def torrc(binary, data, bridge):
    home = os.path.join(data, "tor")
    os.makedirs(home, exist_ok=True)
    lines = ["SocksPort 127.0.0.1:1821", 'DataDirectory "%s"' % home.replace("\\", "/"), "Log notice stdout", "ClientOnly 1",
             "AvoidDiskWrites 1", "ConnectionPadding 0", "CircuitPadding 0",
             "MaxClientCircuitsPending 128", "PathsNeededToBuildCircuits 0.25"]
    if bridge != "none":
        with open(binary("pt_config.json"), encoding="utf-8") as f: bridges = json.load(f)["bridges"][bridge]
        # A relative path, found next to tor.exe, so spaces in folder names don't matter.
        lines += ["UseBridges 1", "ClientTransportPlugin meek_lite,obfs4,snowflake,webtunnel exec lyrebird.exe"]
        lines += ["Bridge " + b for b in bridges]
    path = os.path.join(home, "torrc")
    with open(path, "w") as f: f.write("\n".join(lines) + "\n")
    return path
