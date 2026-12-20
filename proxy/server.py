"""Private, single-user search adapter. Bind behind a trusted TLS reverse proxy."""
import base64
import hmac
import json
import os
import time
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import urlencode
from urllib.request import build_opener, HTTPRedirectHandler, Request


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


http = build_opener(NoRedirect)
tokens = {}


def fetch(url, auth, body=None):
    req = Request(url, data=body, headers={"Authorization": auth, "Accept": "application/json"})
    with http.open(req, timeout=7) as response:
        data = json.loads(response.read(1024 * 1024))
        if "error" in data:
            raise ValueError("provider rejected request")
        return data


def access(scope="basic"):
    token, expires = tokens.get(scope, (None, 0))
    if not token or time.monotonic() >= expires:
        credentials = os.environ["FS_CLIENT_ID"] + ":" + os.environ["FS_CLIENT_SECRET"]
        result = fetch("https://oauth.fatsecret.com/connect/token",
                       "Basic " + base64.b64encode(credentials.encode()).decode(),
                       urlencode(dict(grant_type="client_credentials", scope=scope)).encode())
        token = result["access_token"]
        expires = time.monotonic() + int(result["expires_in"]) - 60
        tokens[scope] = token, expires
    return "Bearer " + token


def barcode_search(code, region):
    if len(code) == 14 and code.startswith("0"):
        code = code[1:]
    if len(code) not in (8, 12, 13) or not code.isascii() or not code.isdigit():
        raise ValueError("unsupported GTIN")
    params = {"barcode": code.zfill(13), "format": "json"}
    scope = "premier barcode"
    if region != "US":
        params["region"] = region
        scope += " localization"
    result = fetch("https://platform.fatsecret.com/rest/food/barcode/find-by-id/v3?" +
                   urlencode(params), access(scope))
    food = result.get("food")
    if not food:
        return []
    servings = food["servings"]["serving"]
    if isinstance(servings, dict):
        servings = [servings]
    if not servings:
        return []
    portion = next((s for s in servings if str(s.get("is_default")) == "1"), servings[0])
    row = {k: portion[k] for k in ("calories", "fat", "protein", "carbohydrate", "serving_description")
           if k in portion}
    row.update(food_name=food["food_name"], brand_name=food.get("brand_name"))
    if portion.get("metric_serving_unit") == "g":
        row["gramsperportion"] = portion.get("metric_serving_amount")
    return [row]


def search(query):
    params = urlencode(dict(search_expression=query, max_results=15, format="json"))
    result = fetch("https://platform.fatsecret.com/rest/foods/search/v1?" + params, access())
    rows = result["foods"].get("food") or []
    if isinstance(rows, dict):
        rows = [rows]
    return [" · ".join(filter(None, (row["food_name"], row.get("brand_name"),
                                      row.get("food_description")))) for row in rows]


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, status, result):
        payload = json.dumps(result).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def handle_api(self):
        expected = "Bearer " + os.environ["PROXY_TOKEN"]
        if not hmac.compare_digest(self.headers.get("Authorization", "").encode(), expected.encode()):
            return self.reply(401, {})
        try:
            if self.command == "GET" and self.path == "/health":
                access()
                return self.reply(200, {"ok": True})
            if self.command != "POST" or self.path != "/search":
                return self.reply(404, {})
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= 2048:
                return self.reply(400, {})
            body = json.loads(self.rfile.read(size))
            if "barcode" in body:
                region = body.get("region", "US")
                if not isinstance(region, str) or len(region) != 2 or not region.isascii() or not region.isalpha():
                    return self.reply(400, {})
                return self.reply(200, barcode_search(body["barcode"], region.upper()))
            query = body.get("query")
            if not isinstance(query, str) or not 1 <= len(query.strip()) <= 120:
                return self.reply(400, {})
            return self.reply(200, search(query.strip()))
        except Exception:
            return self.reply(502, {})

    do_GET = do_POST = handle_api


if __name__ == "__main__":
    if len(os.environ.get("PROXY_TOKEN", "")) < 32 or not all(
            os.environ.get(k) for k in ("FS_CLIENT_ID", "FS_CLIENT_SECRET")):
        raise SystemExit("Set FS_CLIENT_ID, FS_CLIENT_SECRET and a random PROXY_TOKEN (32+ characters)")
    HTTPServer(("127.0.0.1", 8787), Handler).serve_forever()
