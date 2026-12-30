import json
from datetime import datetime

import numpy as np
import pandas as pd
from fastapi import APIRouter, Body, Depends, HTTPException

from . import auth, briefing, chat, config, data, db, english, forecast, hours, inventory, menu, pricing, reviews, trends
from .english import Lang

router = APIRouter(prefix="/api/v1/ai/advisor", tags=["advisor"])
_cache: dict = {}
_narrations: dict = {}  # (quán, ngày, ngôn ngữ) -> lời mở đầu


def _clean(o):
    if isinstance(o, pd.DataFrame):
        o = o.to_dict("records")
    return json.loads(json.dumps(o, default=lambda x: None if (isinstance(x, float) and np.isnan(x)) else (x.isoformat() if hasattr(x, "isoformat") else (float(x) if isinstance(x, (np.floating,)) else (int(x) if isinstance(x, np.integer) else str(x)))), ensure_ascii=False).replace("NaN", "null"))



def init_advisor():
    """Tạo bảng AI nếu chưa có; gọi từ lifespan của main.py."""
    try:
        db.ensure_ai_schema()
    except Exception as e:  # noqa
        print("Advisor: chưa tạo được schema AI:", e)


@router.get("/briefing")
def get_briefing(refresh: bool = False, lang: Lang = "vi", me=Depends(auth.current_restaurant)):
    key = (me["restaurant_id"], str(data.today()))
    if refresh or key not in _cache:
        b = briefing.build(me["restaurant_id"], me["restaurant_name"], narrated=lang == "vi")
        _cache[key] = _clean(b)
        _narrations.pop((*key, "en"), None)
        briefing.persist(b)
    else:  # nháp phản hồi luôn đọc lại: đánh giá vừa được trả lời không hiện thành nháp nữa
        _cache[key]["reviews"]["drafts"] = _clean(reviews.draft_replies(me["restaurant_id"], 5))
    b = _cache[key] if lang == "vi" else english.briefing(_cache[key])
    if (*key, lang) not in _narrations or refresh:
        _narrations[(*key, lang)] = (lang == "vi" and b["narration"]) or briefing.narrate(b, lang=lang)
    return dict(b, narration=_narrations[(*key, lang)])


@router.get("/forecast")
def get_forecast(horizon: int = 3, me=Depends(auth.current_restaurant)):
    return _clean(forecast.predict(me["restaurant_id"], horizon=min(max(horizon, 1), 7)))


@router.get("/forecast/evaluation")
def eval_forecast(me=Depends(auth.current_restaurant)):
    return _clean(forecast.evaluate(me["restaurant_id"]))


@router.get("/inventory/plan")
def inv_plan(me=Depends(auth.current_restaurant)):
    return _clean(inventory.purchasing(me["restaurant_id"]))


@router.get("/inventory/variance")
def inv_var(me=Depends(auth.current_restaurant)):
    return _clean(inventory.variance(me["restaurant_id"]))


@router.get("/reviews/summary")
def rev_summary(me=Depends(auth.current_restaurant)):
    return _clean(dict(summary=reviews.summary(me["restaurant_id"]), alerts=reviews.alerts(me["restaurant_id"])))


@router.get("/reviews/drafts")
def rev_drafts(limit: int = 8, me=Depends(auth.current_restaurant)):
    return _clean(reviews.draft_replies(me["restaurant_id"], limit))


@router.get("/pricing/elasticity")
def price_el(me=Depends(auth.current_restaurant)):
    return _clean(pricing.elasticities(me["restaurant_id"]))


@router.get("/pricing/ideas")
def price_ideas(me=Depends(auth.current_restaurant)):
    return _clean(pricing.promo_ideas(me["restaurant_id"]))


@router.get("/menu")
def get_menu(me=Depends(auth.current_restaurant)):
    # xu hướng cả khu: chỉ trả loại món có từ 3 quán bán trở lên để không lộ doanh số của một quán cho quán khác
    area = [t for t in trends.area_trends() if t["label"] in ("RISING", "DECLINING") and t["restaurants"] >= 3]
    return _clean(dict(matrix=menu.matrix(me["restaurant_id"]), combos=menu.combos(me["restaurant_id"]), area_trends=area))


@router.get("/hours")
def get_hours(me=Depends(auth.current_restaurant)):
    return _clean(hours.analyze(me["restaurant_id"]))


@router.get("/actions")
def get_actions(status: str | None = None, me=Depends(auth.current_restaurant)):
    sql = f"select id, action_key, category, title, payload, status, created_at, decided_at from {config.AI_SCHEMA}.action_audit where restaurant_id=:r"
    df = db.q(sql + (" and status=:s" if status else "") + " order by id desc limit 100", r=me["restaurant_id"], s=status)
    df["payload"] = df["payload"].apply(lambda p: json.loads(p) if p else None)
    return _clean(df)


@router.post("/actions/{action_id}/decision")
def decide(action_id: int, body: dict = Body(...), me=Depends(auth.current_restaurant)):
    st = body.get("status")
    if st not in ("ACCEPTED", "REJECTED", "APPLIED"):
        raise HTTPException(400, "status must be ACCEPTED, REJECTED or APPLIED")
    row = db.q(f"select id from {config.AI_SCHEMA}.action_audit where id=:i and restaurant_id=:r", i=action_id, r=me["restaurant_id"])
    if row.empty:
        raise HTTPException(404, "This advice does not exist")
    db.run(f"update {config.AI_SCHEMA}.action_audit set status=:s, decided_at=now(), decided_by=:u, note=:n where id=:i", s=st, u=me["user_id"], n=body.get("note"), i=action_id)
    return dict(id=action_id, status=st)


@router.post("/chat")
def post_chat(body: dict = Body(...), lang: Lang = "vi", me=Depends(auth.current_restaurant)):
    msg = (body.get("message") or "").strip()
    if not msg:
        raise HTTPException(400, "Write a question")
    return _clean(chat.answer(me["restaurant_id"], me["restaurant_name"], msg, lang))


@router.get("/status")
def status():
    return dict(ok=True, today=str(data.today()), llm=bool(config.GEMINI_KEY), as_of=datetime.utcnow().isoformat() + "Z")
