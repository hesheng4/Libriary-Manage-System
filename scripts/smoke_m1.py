#!/usr/bin/env python3
import json
import re
import time
import urllib.request
import urllib.error
import http.cookiejar

V1 = "http://127.0.0.1:8080/library/api/v1"
OLD = "http://127.0.0.1:8080/library/api"

class Client:
    def __init__(self):
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))
    def request(self, method, path, body=None, base=V1):
        data = None
        headers = {}
        if body is not None:
            data = json.dumps(body).encode("utf-8")
            headers["Content-Type"] = "application/json"
        req = urllib.request.Request(base + path, data=data, headers=headers, method=method)
        try:
            with self.opener.open(req) as r:
                raw = r.read().decode("utf-8")
                return r.status, (json.loads(raw) if raw else None)
        except urllib.error.HTTPError as e:
            raw = e.read().decode("utf-8")
            try:
                return e.code, json.loads(raw)
            except Exception:
                return e.code, raw

def solve(question):
    m = re.search(r"(\d+)\s*([+\-×x*])\s*(\d+)", question)
    if not m:
        raise RuntimeError("cannot parse captcha: " + question)
    a, op, b = int(m.group(1)), m.group(2), int(m.group(3))
    return a + b if op == "+" else a - b if op == "-" else a * b

def captcha(c):
    st, data = c.request("GET", "/auth/captcha")
    if st != 200:
        raise RuntimeError("captcha failed: %s %s" % (st, data))
    item = data["data"]
    return item["captchaId"], solve(item["question"])

def login(c, account, password):
    cid, ans = captcha(c)
    return c.request("POST", "/auth/login", {
        "accountId": account, "password": password,
        "captchaId": cid, "captchaAnswer": ans
    })

def brief(label, st, body):
    if isinstance(body, dict):
        err = (body.get("error") or {}).get("code")
        data = body.get("data")
        extra = ""
        if isinstance(data, dict):
            user = data.get("user") or {}
            if user:
                extra = " role=%s status=%s" % (user.get("role"), user.get("status"))
        print("%-24s %s%s%s" % (label, st, (" code=" + err) if err else "", extra))
    else:
        print("%-24s %s" % (label, st))

def main():
    admin = Client()
    st, body = login(admin, "100000000000", "admin123")
    brief("admin login", st, body)
    assert st == 200, body

    ts = str(int(time.time() * 1000))[-11:]
    account = "9" + ts
    username = "读者" + ts[-4:]
    phone = "139" + ts[-8:]
    password = "reader1234"
    reader = Client()
    st, body = reader.request("POST", "/auth/register", {
        "accountId": account, "username": username, "password": password, "phone": phone
    })
    brief("reader register", st, body)
    assert st == 201, body
    assert body["data"]["user"]["status"] == "PENDING"

    st, body = login(reader, account, password)
    brief("pending login", st, body)
    assert st == 403 and body["error"]["code"] == "ACCOUNT_PENDING"

    st, body = admin.request("POST", "/authorization/authorize", {"targetId": int(account)}, OLD)
    brief("admin authorize", st, body)
    print("  authorize body:", json.dumps(body, ensure_ascii=True))
    assert st == 200 and body.get("success") is True

    st, body = login(reader, account, password)
    brief("active login", st, body)
    assert st == 200 and body["data"]["user"]["status"] == "ACTIVE"

    st, body = reader.request("GET", "/auth/me")
    brief("reader me", st, body)
    assert st == 200

    st, body = reader.request("GET", "/users?page=1&size=10")
    brief("reader list users", st, body)
    assert st == 403 and body["error"]["code"] == "FORBIDDEN"

    st, body = admin.request("PATCH", "/users/%s/role" % account, {"role": "ADMIN"})
    brief("root grant admin", st, body)
    assert st == 200 and body["data"]["role"] == "ADMIN"

    st, body = admin.request("PATCH", "/users/%s/role" % account, {"role": "READER"})
    brief("root revoke admin", st, body)
    assert st == 200 and body["data"]["role"] == "READER"

    st, body = admin.request("POST", "/users/%s/blacklist" % account, {"reason": "M1 冒烟测试"})
    brief("admin blacklist", st, body)
    assert st == 200 and body["data"]["isBlacklisted"] is True

    st, body = admin.request("DELETE", "/users/%s/blacklist" % account)
    brief("admin unblacklist", st, body)
    assert st == 200 and body["data"]["isBlacklisted"] is False

    st, body = reader.request("PATCH", "/users/me", {"email": "reader@example.com", "address": "阅览室 A 区"})
    brief("reader patch profile", st, body)
    assert st == 200 and body["data"]["email"] == "reader@example.com"

    st, body = reader.request("PUT", "/users/me/password", {"oldPassword": password, "newPassword": "reader5678"})
    brief("reader change password", st, body)
    assert st == 204

    st, body = login(reader, account, password)
    brief("old password login", st, body)
    assert st == 401

    fresh = Client()
    st, body = login(fresh, account, "reader5678")
    brief("new password login", st, body)
    assert st == 200

    st, body = fresh.request("POST", "/auth/password/verify", {"accountId": account, "username": username, "phone": phone})
    brief("reset verify", st, body)
    assert st == 200
    ticket = body["data"]["resetTicket"]

    st, body = fresh.request("POST", "/auth/password/reset", {"resetTicket": ticket, "newPassword": "reader9012"})
    brief("reset submit", st, body)
    assert st == 204

    st, body = login(Client(), account, "reader9012")
    brief("reset password login", st, body)
    assert st == 200

    print("ACCOUNT %s / reader9012" % account)

if __name__ == "__main__":
    main()
