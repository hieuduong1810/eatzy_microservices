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
        raise HTTPException(401, "Please log in again")
    token = authorization.split(None, 1)[1]
    try:
        key = _jwks().get_signing_key_from_jwt(token)
        payload = jwt.decode(token, key.key, algorithms=["RS256"], options={"verify_aud": False})
    except Exception as e:  # noqa
        raise HTTPException(401, f"This session is not valid: {type(e).__name__}")
    return payload


def current_restaurant(authorization: str = Header(default=None)) -> dict:
    user = current_user(authorization)
    uid = (user.get("user") or {}).get("id")
    df = db.q("select id, name from eatzy_restaurant_db.restaurants where owner_id=:u", u=uid)
    if df.empty:
        # Nhân viên: chỉ quản lý được xem báo cáo, đánh giá và cố vấn (StoreRight.VIEW_INSIGHTS bên Java)
        df = db.q("select r.id, r.name from eatzy_restaurant_db.restaurants r "
                  "join eatzy_restaurant_db.restaurant_staff s on s.restaurant_id=r.id "
                  "where s.user_id=:u and s.active=1 and s.role='MANAGER'", u=uid)
    if df.empty:
        raise HTTPException(403, "This account cannot use the advisor of a store")
    return dict(restaurant_id=int(df.iloc[0]["id"]), restaurant_name=df.iloc[0]["name"], user_id=uid)
