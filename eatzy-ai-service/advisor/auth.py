"""Xác thực JWT bằng JWKS của auth-service; quán luôn lấy từ token (không nhận restaurantId từ client)."""
from functools import lru_cache

import jwt
from fastapi import Header, HTTPException
from jwt import PyJWKClient

from . import config, db


@lru_cache(maxsize=1)
def _jwks():
    return PyJWKClient(config.JWKS_URI, cache_keys=True)


def current_user(authorization: str = Header(default=None)) -> dict:
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(401, "Thiếu token")
    token = authorization.split(None, 1)[1]
    try:
        key = _jwks().get_signing_key_from_jwt(token)
        payload = jwt.decode(token, key.key, algorithms=["RS256"], options={"verify_aud": False})
    except Exception as e:  # noqa
        raise HTTPException(401, f"Token không hợp lệ: {e}")
    return payload


def current_restaurant(authorization: str = Header(default=None)) -> dict:
    user = current_user(authorization)
    uid = (user.get("user") or {}).get("id")
    df = db.q("select id, name from eatzy_restaurant_db.restaurants where owner_id=:u", u=uid)
    if df.empty:
        raise HTTPException(403, "Tài khoản này không sở hữu quán nào")
    return dict(restaurant_id=int(df.iloc[0]["id"]), restaurant_name=df.iloc[0]["name"], user_id=uid)
