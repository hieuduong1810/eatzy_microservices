"""Bản tiếng Anh của những gì chủ quán đọc (`?lang=en`, app di động dùng). Phần tính toán, sổ tay và prompt đã đánh giá vẫn là bản tiếng Việt;
ở đây chỉ dựng lại câu chữ từ chính các con số đó. Nháp trả lời khách không dịch: khách đọc tiếng Việt."""
import re
from typing import Literal

from .reviews import norm

Lang = Literal["vi", "en"]
DAYS = ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"]

ISSUES = {  # cùng mã và cùng thứ tự gợi ý với playbook.ISSUES
    "SAUCE_SPILL": dict(label="Spilled sauce, leaking boxes", causes=["The lid is loose, or the boxes come from a new supplier", "The box is too full and has no liner"],
                        actions=["Check the new batch of boxes: do the lids fit?", "Pack the sauce in a small box of its own", "Add a seal when you pack"],
                        check=["Did the boxes come from a new supplier lately?", "Are drivers told to keep the box upright?"]),
    "BOX_DAMAGED": dict(label="Dented or torn boxes", causes=["Too many layers in one bag", "The box is thin"],
                        actions=["Use a stronger box for heavy dishes", "Stack no more than 2 layers in a bag"], check=[]),
    "BLAND": dict(label="Bland taste", causes=["A new cook or a new recipe", "The seasoning is not measured"],
                  actions=["Taste the first broth of every shift", "Measure the seasoning as the recipe says"], check=["Is there a new cook?"]),
    "TOO_SALTY": dict(label="Too salty", causes=["A new supplier of fish sauce or ribs", "Too much marinade"],
                      actions=["Use about 10% less salt or fish sauce in the marinade", "Check the new batch of fish sauce or ribs", "Taste the first batch of the day before you sell it"],
                      check=["Did a delivery from a new supplier come in at that time?"]),
    "TOO_SPICY": dict(label="Too spicy", causes=["The sauce is strong"], actions=["Let customers choose how spicy it is"], check=[]),
    "LATE": dict(label="Late delivery", causes=["The kitchen is overloaded at rush hour", "Few drivers when it rains"],
                 actions=["Prepare the best sellers before rush hour", "Have one more person pack at rush hour", "Take fewer orders while the kitchen is overloaded"],
                 check=["How long does a dish take at rush hour, and how long on a usual day?"]),
    "COLD_FOOD": dict(label="Cold food", causes=["The food waits long for the driver"], actions=["Finish the dish only when the driver is close", "Use insulated bags"], check=[]),
    "SMALL": dict(label="Small portions", causes=["The portion is small for its price"], actions=["Weigh the standard portion again", "Offer a large size"], check=[]),
    "EXPENSIVE": dict(label="High prices", causes=["A recent price increase"], actions=["Check how sales of the dish react to its price", "Think about a good-value combo"], check=[]),
    "RUDE": dict(label="Unfriendly service", causes=["The staff is overloaded at rush hour"], actions=["Remind the staff how to talk to customers", "Put one person in charge of the phone"], check=[]),
    "NOT_FRESH": dict(label="Ingredients are not fresh", causes=["Stock past its date"], actions=["Check the dates every morning", "Buy less, more often"], check=[]),
    "MISSING_ITEM": dict(label="Missing or wrong dishes", causes=["Orders are not checked well"], actions=["Read the order again while you pack", "Stick the order slip on the bag"], check=[]),
    "DIRTY": dict(label="Hygiene", causes=[], actions=["Check how clean the kitchen and the packing area are"], check=[]),
}
TIPS = {"Star": "Keep the quality, and give it a prominent place", "Plowhorse": "Sells well but earns little: lower its cost, or raise the price a little if customers do not mind",
        "Puzzle": "Earns well but few order it: move it to the top of the menu, or put it in a combo", "Dog": "Earns little and few order it: think about dropping or replacing it"}


def _n(v) -> str:
    return f"{float(v):,.0f}"


def _dong(v) -> str:
    return _n(v) + "đ"


def alert(a: dict) -> dict:
    return dict(a, **ISSUES[a["code"]]) if a.get("code") in ISSUES else a


def action(a: dict) -> dict:
    """Một việc cần làm, dựng lại từ số liệu đi kèm (`facts`, còn không thì `evidence`)."""
    kind, _, code = a["key"].partition(":")
    f = a.get("facts") or a.get("evidence") or {}
    if kind == "review" and code in ISSUES:
        w = ISSUES[code]
        return dict(a, title=f"More reviews mention: {w['label'].lower()}", suggestions=w["actions"], checks=w["check"],
                    detail=f"{f['n_mentions']} of {f['n_recent']} reviews of the last 14 days mention it ({f['recent_rate']:.0%}, {f['baseline_rate']:.0%} before), since {f['first_seen']}.")
    if kind == "variance":
        return dict(a, title=f"Unusual loss: {f['name']}", suggestions=["Weigh the portions of one batch again", "Compare the deliveries with their invoices", "Count the stock at the end of a shift, unannounced"],
                    detail=f"The last 2 weekly counts are about {f['avg_rate_last2']:.0%} of the usage below what should be there (usually {f['baseline_rate']:.0%}). Check the recipes, the losses in the kitchen, and the deliveries.")
    if kind == "order":
        cutoff = f", order before {f['order_cutoff']}" if f["order_cutoff"] else ""
        amount = f"{_n(f['suggest_order_qty'])} {f['unit']}"
        return dict(a, title=f"Order more {f['name']}", suggestions=[f"Order {amount}" + (f" from {f['supplier']}" if f.get("supplier") else "")],
                    detail=f"{_n(f['on_hand'])} {f['unit']} are left, enough for about {f['days_left']} days. A delivery takes {f['lead_time_days']} days{cutoff}. Suggested order: {amount} (~{_dong(f['est_cost'])}).")
    if kind == "promo":
        return dict(a, title=f"{f['discount_pct']}% off {f['name']}", suggestions=[f"Run {f['discount_pct']}% off {f['name']} on {f['date']}"],
                    detail=f"Estimated price elasticity {f['epsilon']} (90% interval: {f['ci'][0]} to {f['ci'][1]}). Expected profit +{_dong(f['delta_profit'])} a day, and still +{_dong(f['delta_profit_worst'])} in the worst case.")
    if kind == "hours":
        return dict(a, title=f"Think about opening at {f['hour']}:00 on {DAYS[f['dow']]}", suggestions=["Open at this time for 2 weeks, then measure again"],
                    detail=f"About {f['views_per_week']} visits a week come while you are closed, an estimated {f['est_orders_per_week']} missed orders (~{_dong(f['est_profit_per_week'])} gross profit a week). This is an estimate, so try it for 2 weeks.")
    if kind == "menu":
        return dict(a, title=f"{f['name']}: sells well but earns little", suggestions=["Lower its cost, or raise the price a little if customers do not mind"],
                    detail=f"{_n(f['qty'])} portions sold in 28 days, with a gross profit of {_dong(f['contribution_margin'])} each (menu average {_dong(f['avg_cm'])}).")
    return a


def headline(actions: list[dict]) -> str:
    n = len(actions)
    return f"{n} {'thing' if n == 1 else 'things'} to look at" + (f", first: {actions[0]['title']}" if n else "")


def briefing(b: dict) -> dict:
    """Bản tin tiếng Anh từ bản tin đã dựng; bản gốc giữ nguyên."""
    actions = [action(a) for a in b["actions"]]
    w = b.get("weather_facts")
    return dict(b, headline=headline(actions), actions=actions, weather=f"Forecast for today: up to {w['tmax']:.0f}°C, {w['rain_mm']:.1f} mm of rain." if w else None,
                reviews=dict(b["reviews"], alerts=[alert(a) for a in b["reviews"]["alerts"]]), menu=menu(b["menu"]), hours=hours(b["hours"]),
                data_notes=["The data is simulated, with real weather (Open-Meteo); the reviews are generated.", "Issues are found in reviews with a dictionary, which was not measured on text of real people.",
                            "Forecasts of several days use the figures of today."])


def menu(m: dict) -> dict:
    return dict(m, items=[dict(i, tip=TIPS.get(i["cls"], i["tip"])) for i in m["items"]])


def hours(h: dict) -> dict:
    return dict(h, assumptions="Missed demand = visits while closed × the share of visits that order at that time when open; cancellations and extra buying are not counted.")


# --- hỏi đáp ---
QUESTIONS = [  # ý định của câu hỏi tiếng Anh -> từ khóa mà chat.answer và agents.keyword_tools nhận ra, cùng thứ tự xét
    (r"ingredient|stock|run(s|ning)? (out|low)|inventory|supplier|buy", "nguyen lieu"),
    (r"review|complain|rating|feedback|customers? (say|think|like)", "danh gia"),
    (r"tomorrow|forecast|prepare|portion|cook", "chuan bi"),
    (r"discount|promotion|offer|price", "khuyen mai"),
    (r"menu|dish|best.?sell|combo", "menu"),
    (r"hours|open|close|shift", "mo cua"),
    (r"revenue|sales|sell|sold|orders?|earn|profit|income", "doanh thu"),
]
TIMES = [(r"tomorrow", "ngay mai"), (r"month|30 days", "thang"), (r"week|7 days", "tuan"), (r"yesterday|today", "hom qua")]


def question(message: str) -> str:
    """Câu hỏi tiếng Anh đổi thành từ khóa của bộ quy tắc; câu không nhận ra (kể cả câu tiếng Việt) thì để nguyên."""
    t = norm(message)
    has = lambda rx: re.search(rf"\b({rx})", t)
    intent = next((vi for rx, vi in QUESTIONS if has(rx)), None)
    if intent is None:
        return message
    words = [intent] + [vi for rx, vi in TIMES if has(rx)][:1]
    return " ".join(words + ([t] if intent == "nguyen lieu" else []))  # giữ câu gốc để dò tên nguyên liệu


def answer(r: dict) -> dict:
    """Câu trả lời theo quy tắc của chat.answer, viết lại bằng tiếng Anh từ `data` của nó."""
    kind, d = r["intent"], r["data"]
    if kind == "inventory":
        text = "\n".join(f"- {i['name']}: {_n(i['on_hand'])} {i['unit']} left" + ("" if i["days_left"] is None else f", about {i['days_left']} days") + (f", order {_n(i['suggest_order_qty'])} {i['unit']}" if i["suggest_order_qty"] else "") for i in d) or "There is nothing to order now."
    elif kind == "reviews":
        s, al = d["summary"], [alert(a) for a in d["alerts"]]
        d = dict(d, alerts=al)
        if not s["n"]:
            text = "There are no reviews of the last 28 days."
        else:
            text = f"{s['n']} reviews in the last 28 days, {s['avg_rating']} stars on average, {s['reply_rate']:.0%} answered.\n" + (
                "\n".join(f"- {a['label']} is mentioned more ({a['recent_rate']:.0%}, {a['baseline_rate']:.0%} before). Suggestion: {a['actions'][0]}" for a in al) or "No issue is growing unusually.")
    elif kind == "forecast":
        rows = [f"- {i['name']}: ~{i['q50']:.0f} portions ({i['q10']:.0f}-{i['q90']:.0f})" + (f", prepare {int(i['recommended_qty'])}" if i["recommended_qty"] is not None and i["recommended_qty"] == i["recommended_qty"] else "") for i in d]
        text = "\n".join([f"Forecast for {str(d[0]['date'])[:10]} (80% range):"] + rows) if d else "There is no forecast yet."
    elif kind == "pricing":
        text = "\n".join(f"- {i['discount_pct']}% off {i['name']}: +{_dong(i['delta_profit'])} a day expected (ε={i['epsilon']})" for i in d) or "There is no offer we are sure enough about."
    elif kind == "menu":
        d = dict(d, menu=menu(d["menu"]))
        text = "\n".join(f"- {i['name']}: {i['cls']} ({i['qty']} portions)" for i in d["menu"]["items"][:6]) + (
            "\nCombo ideas: " + "; ".join(" + ".join(c["items"]) + f" (lift {c['lift']})" for c in d["combos"][:3]) if d["combos"] else "")
    elif kind == "hours":
        d = hours(d)
        m = d["missed"][0] if d["missed"] else None
        text = f"The closed hour with the most missed demand: {DAYS[m['dow']]}, {m['hour']}:00 (~{m['est_orders_per_week']} orders a week)." if m else "No hour with much missed demand."
    elif kind == "metrics":
        a, b = d["period"]
        text = f"{a} to {b}: {_dong(d['revenue']['v'])} of revenue from {_n(d['revenue']['n'])} delivered orders; {_n(d['orders']['v'])} orders in all, {_n(d['orders']['rejected'] or 0)} declined or cancelled."
    else:
        acts = [action(a) for a in d["actions"]]
        d = dict(d, actions=acts)
        text = "\n".join([headline(acts) + "."] + [f"- {a['title']}: {a['detail']}" for a in acts[:3]])
    return dict(r, answer=text, data=d)


WRITER = ("\nNGÔN NGỮ (thay cho yêu cầu tiếng Việt ở trên): viết toàn bộ câu trả lời BẰNG TIẾNG ANH đơn giản, thân thiện; chỉ giữ nguyên tên món, nguyên liệu và nhà cung cấp. "
          "Viết số đúng như trong kết quả, dấu phẩy ngăn hàng nghìn (1,234,567đ); ngày dạng 2026-12-09; giờ dạng 21:00.")
REDACTED = "(Some points were left out: their figures could not be checked.)"
NARRATOR = ("You advise the owner of a food store on running it. Write 3-5 sentences in simple, friendly English and call the owner 'you'. Use only the figures in the JSON, invent nothing and calculate nothing. "
            "Say what to do first. Write plain sentences, no lists and no markdown.")
