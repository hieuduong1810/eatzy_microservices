"""Read-only deployment smoke against the local gateway; never creates orders or payments."""
import json
from urllib.error import HTTPError
from urllib.request import urlopen

origin = "http://127.0.0.1:8080"


def read(path, base=origin):
    with urlopen(base + path, timeout=10) as response:
        body = response.read(1024 * 1024 + 1)
        if len(body) > 1024 * 1024:
            raise RuntimeError("Smoke response exceeds expected bounds")
        return json.loads(body)


if read("/actuator/health").get("status") != "UP":
    raise SystemExit("Gateway health failed")
catalog = read("/api/v1/restaurants?page=1&size=1")
if catalog.get("statusCode") != 200 or not isinstance(catalog.get("data", {}).get("result"), list):
    raise SystemExit("Catalog route or response contract failed")
keys = read("/.well-known/jwks.json", "http://127.0.0.1:8081").get("keys", [])
if not any(key.get("kty") == "RSA" for key in keys):
    raise SystemExit("Auth public-key route failed")
try:
    read("/api/v1/auth/account")
except HTTPError as error:
    if error.code not in (401, 403):
        raise SystemExit("Unauthenticated account probe returned an unexpected status")
else:
    raise SystemExit("Account endpoint accepted an unauthenticated request")
print("Gateway/catalog/JWKS/auth-boundary smoke passed; this is not an order/payment E2E test.")
