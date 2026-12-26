"""Đo CH3 (LLM trích xuất đánh giá) và CH4 (đa tác tử có phản biện so với một tác tử). Cần khóa Gemini và CSDL:
    docker exec -e GOOGLE_API_KEY=... -e GEMINI_MODEL=... eatzy-ai-service python -m eval.run_llm_eval            # cả hai
    docker exec ... python -m eval.run_llm_eval --ch3 | --ch4 [--restaurant-id N] [--limit N]
    python -m eval.run_llm_eval --selftest            # client giả, KHÔNG gọi mạng, KHÔNG ghi kết quả (chỉ thử đường ống)
Kết quả ghi ra eval/llm_eval.json. CH3 so với nhãn của MÔ HÌNH (annotator=claude, eval/labeling/labels_claude.csv), không phải nhãn người.
CH4: câu hỏi sinh theo mẫu; đáp án là kết quả công cụ chạy trực tiếp (độc lập với vết của tác tử); xem docs/ai-advisor/20."""
import argparse
import json
import os
import statistics
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

from advisor import data, db, reviews
from advisor.llm import Budget, agents, critic, extract, get_client
from advisor.llm.client import GeminiClient
from advisor.llm.fake import FakeClient
from advisor.llm.tools import TOOLS

from .labeling import labels as L

OUT = Path(__file__).with_name("llm_eval.json")
DISCLAIMER_CH3 = ("Nhãn gán bởi MÔ HÌNH (Claude), không phải người; văn bản đánh giá do mẫu câu sinh ra nên F1 là cận trên; "
                  "đây là độ đồng thuận với một bộ gán nhãn là mô hình, không phải độ chính xác trên đánh giá người thật.")
DISCLAIMER_CH4 = ("Câu hỏi sinh theo mẫu trên dữ liệu mô phỏng; đáp án là kết quả công cụ chạy trực tiếp tại thời điểm đo; chỉ đo SỐ LIỆU (có căn cứ, khớp tham chiếu, "
                  "độ phủ số liệu chính), chưa đo chất lượng diễn đạt (cần người chấm). Tỉ lệ có căn cứ của bản có phản biện gần 1 do cách xây dựng, không phải kết quả độc lập.")


# ---------------------------------------------------------------- CH3
def ch3(client_factory, limit=None, few_shot_too=True):
    sample = L.read_csv(L.SAMPLE)
    gold = L.load_labels(L.MODEL_LABELS, "1")
    items = [dict(id=int(r["review_id"]), rating=int(r["rating"]), comment=r["comment"]) for r in sample if int(r["review_id"]) in gold]
    items = items[:limit] if limit else items
    ids = [i["id"] for i in items]
    out = dict(n=len(items), gold=dict(file=str(L.MODEL_LABELS.name), annotator=sorted({g["annotator"] for g in gold.values()})), disclaimer=DISCLAIMER_CH3)

    pass2 = L.load_labels(L.MODEL_LABELS, "2")
    if pass2:
        out["gold_self_consistency"] = L.agreement(gold, pass2, extract.ISSUE_CODES) | dict(note="lượt 2 gán lại 50 mẫu trong cùng phiên, không hoàn toàn độc lập: đây là cận trên của độ nhất quán")

    def pack(res):
        return {r["id"]: dict(issues=set(r["issues"]), sentiment=r["sentiment"], aspects={(a["aspect"], a["sentiment"]) for a in r["aspects"]}) for r in res}

    def score(res, extra=None):
        p = pack(res)
        g = {i: gold[i] for i in ids}
        return dict(issues=L.score_sets(g, p, "issues", ids), aspect_sentiment_pairs=L.score_sets(g, p, "aspects", ids),
                    sentiment_accuracy=round(sum(g[i]["sentiment"] == p[i]["sentiment"] for i in ids) / len(ids), 3),
                    issue_set_exact_match=L.exact_match(g, p, "issues"), **(extra or {}))

    # từ điển phải được đo đúng như lúc chạy thật (reviews.load): bỏ tên món của quán khỏi câu trước khi dò
    rest = {int(r["review_id"]): int(r["restaurant_id"]) for r in sample}
    names = {r: reviews.dish_names(r) for r in set(rest.values())}
    out["dictionary"] = score([extract._fallback(i["id"], i["comment"], i["rating"], names[rest[i["id"]]]) for i in items])
    out["dictionary_no_dish_names"] = score([extract._fallback(i["id"], i["comment"], i["rating"]) for i in items])
    if client_factory is None:
        return out
    for name, fs in (("llm_zero_shot", False), ("llm_few_shot", True)):
        if fs and not few_shot_too:
            continue
        client = client_factory()
        t0 = time.monotonic()
        res, st = extract.extract_reviews(client, items, few_shot=fs)
        out[name] = score(res, dict(stats=st, usage=client.report(), wall_seconds=round(time.monotonic() - t0, 1), model=client.model))
        out[name]["llm_only"] = None
        llm_ids = [r["id"] for r in res if r["source"] == "llm"]
        if llm_ids and len(llm_ids) < len(ids):  # nếu có rơi về từ điển, báo thêm F1 trên phần LLM thật sự trả lời
            out[name]["llm_only"] = L.score_sets({i: gold[i] for i in llm_ids}, pack([r for r in res if r["source"] == "llm"]), "issues", llm_ids)["micro"]
        print(f"[CH3] {name}: micro F1 = {out[name]['issues']['micro']['f1']} (từ điển: {out['dictionary']['issues']['micro']['f1']}); llm={st['llm']} fallback={st['fallback']}", file=sys.stderr)
    return out


# ---------------------------------------------------------------- CH4
# Số liệu chính: tên -> hàm lấy từ kết quả công cụ. Trả về tập giá trị chấp nhận được (trúng một là đủ), hoặc None nếu kết quả không có.
FACTS = {
    "doanh_thu": lambda r: [r["revenue_vnd"]],
    "so_don": lambda r: [r["delivered_orders"], r["total_orders"]],
    "so_danh_gia": lambda r: [r["n"]],
    "diem_sao": lambda r: [r["avg_rating"]],
    "ti_le_tra_loi": lambda r: [r["reply_rate"]],
    "van_de_nhieu_nhat": lambda r: [r["top_issues"][0][1]] if r["top_issues"] else None,
    "van_de_dang_tang": lambda r: [r[0]["n_mentions"], r[0]["recent_rate"]] if r else None,
    "mon_dau_so_phan": lambda r: [v for v in (r["dishes"][0]["forecast"], r["dishes"][0]["should_prepare"]) if v is not None] if r["dishes"] else None,
    "nguyen_lieu_gap_nhat": lambda r: [r[0]["days_left"], r[0]["suggest_order_qty"]] if r else None,
    "khung_gio_bo_lo": lambda r: [r["missed"][0]["est_orders_per_week"], r["missed"][0]["views_per_week"]] if r.get("missed") else None,
    "muc_giam": lambda r: [r[0]["discount_pct"]] if r else None,
    "mon_ban_chay": lambda r: [r["items"][0]["qty"]] if r["items"] else None,
    "combo_dau": lambda r: [r[0]["lift"]] if r else None,
}
REV, SUM, ALERT = "revenue_orders", "review_summary", "review_alerts"
FC, INV, HOUR, PROMO, MENU, COMBO = "demand_forecast", "inventory_plan", "opening_hours", "promo_ideas", "menu_matrix", "combo_rules"
MAI, NAY = {"day_offset": 1}, {"day_offset": 0}
D = "days"  # thay bằng khoảng ngày của cách hỏi

# (nhóm, ba cách hỏi); mỗi cách hỏi: câu, [(công cụ cần có, tham số, số liệu chính câu trả lời nên nêu)]
TEMPLATES = [
    ("tra_cuu", [("Doanh thu {d} ngày qua của quán là bao nhiêu?", [(REV, D, ["doanh_thu"])]),
                 ("{d} ngày gần đây bán được bao nhiêu đơn và doanh thu thế nào?", [(REV, D, ["doanh_thu", "so_don"])]),
                 ("Cho mình xem số đơn và doanh thu {d} ngày vừa rồi", [(REV, D, ["doanh_thu", "so_don"])])]),
    ("tra_cuu", [("Điểm đánh giá trung bình và số đánh giá gần đây của quán?", [(SUM, {}, ["so_danh_gia", "diem_sao"])]),
                 ("Tháng này khách đánh giá quán mấy sao, có bao nhiêu đánh giá?", [(SUM, {}, ["so_danh_gia", "diem_sao"])]),
                 ("Tỉ lệ trả lời đánh giá của quán đang thế nào?", [(SUM, {}, ["ti_le_tra_loi"])])]),
    ("chan_doan", [("Khách đang phàn nàn vấn đề gì tăng bất thường?", [(ALERT, {}, ["van_de_dang_tang"])]),
                   ("Có vấn đề nào trong đánh giá đang tăng so với trước không?", [(ALERT, {}, ["van_de_dang_tang"])]),
                   ("Khách chê gì nhiều nhất dạo này, nên sửa thế nào?", [(SUM, {}, ["van_de_nhieu_nhat"])])]),
    ("du_bao", [("Mai nên chuẩn bị bao nhiêu phần mỗi món?", [(FC, MAI, ["mon_dau_so_phan"])]),
                ("Dự báo món bán chạy hôm nay là gì, số phần bao nhiêu?", [(FC, NAY, ["mon_dau_so_phan"])]),
                ("Hôm nay chuẩn bị bao nhiêu phần cho các món chính?", [(FC, NAY, ["mon_dau_so_phan"])])]),
    ("du_bao", [("Nguyên liệu nào sắp hết, cần nhập thêm gì?", [(INV, {}, ["nguyen_lieu_gap_nhat"])]),
                ("Còn tồn bao nhiêu nguyên liệu, đủ mấy ngày?", [(INV, {}, ["nguyen_lieu_gap_nhat"])]),
                ("Tuần này cần mua thêm nguyên liệu nào?", [(INV, {}, ["nguyen_lieu_gap_nhat"])])]),
    ("chien_luoc", [("Có nên giảm giá món nào không, giảm bao nhiêu?", [(PROMO, {}, ["muc_giam"])]),
                    ("Gợi ý khuyến mãi có lợi nhuận cho quán", [(PROMO, {}, ["muc_giam"])]),
                    ("Món nào nên giảm giá để tăng lãi?", [(PROMO, {}, ["muc_giam"])])]),
    ("chien_luoc", [("Món nào là ngôi sao, món nào nên bỏ trong thực đơn?", [(MENU, {}, [])]),
                    ("Phân loại thực đơn của quán theo bán chạy và lợi nhuận", [(MENU, {}, ["mon_ban_chay"])]),
                    ("Món nào bán chạy nhất 28 ngày qua?", [(MENU, {}, ["mon_ban_chay"])])]),
    ("chien_luoc", [("Nên bán combo gồm những món nào?", [(COMBO, {}, [])]),
                    ("Gợi ý combo từ các món hay được mua cùng nhau", [(COMBO, {}, [])]),
                    ("Combo nào có độ kết hợp cao nhất?", [(COMBO, {}, ["combo_dau"])])]),
    ("chien_luoc", [("Có nên mở cửa thêm khung giờ nào không?", [(HOUR, {}, ["khung_gio_bo_lo"])]),
                    ("Khung giờ nào đang đóng cửa mà khách vẫn muốn đặt?", [(HOUR, {}, ["khung_gio_bo_lo"])]),
                    ("Nên đổi giờ mở cửa thế nào?", [(HOUR, {}, ["khung_gio_bo_lo"])])]),
    ("tong_hop", [("Tuần này quán thế nào: doanh thu, đánh giá của khách và vấn đề cần xử lý?", [(REV, D, ["doanh_thu"]), (SUM, {}, ["diem_sao"]), (ALERT, {}, ["van_de_dang_tang"])]),
                  ("Cho mình bản tóm tắt: doanh thu {d} ngày qua và khách đang phàn nàn gì", [(REV, D, ["doanh_thu"]), (SUM, {}, ["van_de_nhieu_nhat"])]),
                  ("Doanh thu {d} ngày và điểm đánh giá hiện tại ra sao?", [(REV, D, ["doanh_thu"]), (SUM, {}, ["diem_sao"])])]),
    ("tong_hop", [("Mai chuẩn bị gì và có nên khuyến mãi gì không?", [(FC, MAI, ["mon_dau_so_phan"]), (PROMO, {}, ["muc_giam"])]),
                  ("Kế hoạch ngày mai: số phần cần làm và món nên giảm giá", [(FC, MAI, ["mon_dau_so_phan"]), (PROMO, {}, ["muc_giam"])]),
                  ("Dự báo ngày mai và gợi ý khuyến mãi phù hợp", [(FC, MAI, ["mon_dau_so_phan"]), (PROMO, {}, ["muc_giam"])])]),
    ("tong_hop", [("Tồn kho và dự báo ngày mai cho thấy cần nhập gì?", [(INV, {}, ["nguyen_lieu_gap_nhat"]), (FC, MAI, [])]),
                  ("Doanh thu {d} ngày qua thế nào và nguyên liệu nào cần đặt gấp?", [(REV, D, ["doanh_thu"]), (INV, {}, ["nguyen_lieu_gap_nhat"])]),
                  ("Ngày mai món nào bán nhiều nhất và nguyên liệu nào sắp hết?", [(FC, MAI, ["mon_dau_so_phan"]), (INV, {}, ["nguyen_lieu_gap_nhat"])])]),
]


RUNS = Path(__file__).with_name("ch4_runs.jsonl")
VARIANT_DAYS = (7, 30, 14)


class PacedClient(GeminiClient):
    """Giãn nhịp dùng chung cho cả lần đo (gói miễn phí cho 15 yêu cầu/phút). Thời gian chờ nhịp KHÔNG tính vào độ trễ."""
    _last_call = 0.0
    gap = float(os.getenv("LLM_EVAL_GAP_S", "4.4"))

    def generate(self, *a, **k):
        wait = PacedClient.gap - (time.monotonic() - PacedClient._last_call)
        if wait > 0:
            time.sleep(wait)
        PacedClient._last_call = time.monotonic()
        return super().generate(*a, **k)


def build_questions(rids, cache):
    """12 mẫu x 3 cách hỏi; cách hỏi thứ i dùng quán thứ i và khoảng ngày thứ i. Xếp theo cách hỏi để dừng giữa chừng vẫn đủ 12 mẫu."""
    qs = []
    for vi in range(3):
        rid, days = rids[vi % len(rids)], VARIANT_DAYS[vi]
        for ti, (group, variants) in enumerate(TEMPLATES):
            text, refs = variants[vi]
            ref = []
            for tool, a, facts in refs:
                args = {"days": days} if a == D else a
                ref.append((tool, args, cache(rid, tool, args), facts))
            qs.append(dict(id=f"t{ti + 1:02d}v{vi + 1}", rid=rid, group=group, text=text.format(d=days), ref=ref))
    return qs


def score_answer(answer, q, own_results):
    """Chấm một câu trả lời theo hai mốc:
    - có căn cứ: mọi số phải có trong kết quả công cụ mà CHÍNH tác tử đã gọi (hoặc trong câu hỏi);
    - khớp tham chiếu: mọi số phải có trong kết quả công cụ tham chiếu do script gọi với tham số cố định (chặt hơn, phạt cả khi tác tử chọn khoảng ngày khác)."""
    ref = {f"{t}#{i}": res for i, (t, _a, res, _f) in enumerate(q["ref"])}
    asked = f"{q['text']} {agents.today_text()}"  # hai nguồn số hợp lệ ngoài công cụ: câu hỏi và ngày hôm nay (có trong lời dẫn)
    own = critic.verify(answer, own_results, asked, {k.split("#")[0] for k in own_results})
    r = critic.verify(answer, ref, asked, {k.split("#")[0] for k in ref})
    hit, tot = fact_recall(answer, q)
    return dict(n_numbers=own["checked"], ungrounded=own["unsupported"], bad_citations=own["bad_citations"], off_reference=r["unsupported"], facts_hit=hit, facts_total=tot)


def fact_recall(answer, question):
    total, hits = 0, 0
    toks = [c for t in critic.numbers_in(answer) for c in critic.candidates(t)]
    for _tool, _args, res, facts in question["ref"]:
        for name in facts:
            ok = FACTS[name](res)
            if not ok:  # quán không có số liệu này (ví dụ không có khuyến mãi nào đáng làm): không tính
                continue
            total += 1
            hits += any(abs(a - f * s) <= 0.5 * 10 ** -d + 1e-9 for a, d in toks for f in ok if f is not None for s in (1.0, 100.0, 1e-3, 1e-6))
    return hits, total


def run_one(client, q, mode, cache):
    """Một câu hỏi, một kiến trúc: chạy MỘT lần có phản biện, chấm cả bản nháp trước phản biện lẫn bản cuối (so cặp trên cùng một câu trả lời)."""
    fn = agents.run_multi if mode == "multi" else agents.run_single
    r = fn(client, q["rid"], q["text"], True, "quán", executor=lambda tool, args: cache(q["rid"], tool, args))
    if r["fallback"]:  # LLM hỏng giữa chừng: đây là lỗi hạ tầng, không phải chất lượng câu trả lời
        return None
    c, by = r["critic"], r["usage"]["by_step"]
    tot, fix = r["usage"]["total"], by.get("fix", {})
    cost = lambda k: (tot[k], tot[k] - fix.get(k, 0))  # (có phản biện, không phản biện)
    called = {t["tool"] for t in r["tools"]}
    own = r["tool_results"]
    return dict(id=q["id"], rid=q["rid"], group=q["group"], mode=mode, question=q["text"], agents=r["agents"], tools=[[t["tool"], t["args"]] for t in r["tools"]],
                ref_tools_called=all(ref[0] in called for ref in q["ref"]), violations=len(r["violations"]), rounds=c["rounds"], redacted=c["redacted"],
                draft=score_answer(c["initial_answer"], q, own), final=score_answer(r["answer"], q, own),
                draft_text=c["initial_answer"], final_text=r["answer"],
                calls=cost("calls"), tokens=cost("total_tokens"), cost_usd=cost("cost_usd"), latency_s=cost("latency_s"))


def ch4(client_factory, rids, limit=None, runs=RUNS):
    memo = {}

    def cache(rid, tool, args):
        k = (rid, tool, json.dumps(args, sort_keys=True))
        if k not in memo:
            memo[k] = TOOLS[tool].run(rid, args)
        return memo[k]

    questions = build_questions(rids, cache)[:limit]
    print(f"[CH4] {len(questions)} câu hỏi trên {len(rids)} quán, đã tính xong đáp án tham chiếu", file=sys.stderr, flush=True)
    rows = [json.loads(x) for x in runs.read_text(encoding="utf-8").splitlines()] if runs.exists() else []
    done = {(r["id"], r["mode"]) for r in rows}
    failures = 0
    for q in questions:
        for mode in ("single", "multi"):
            if (q["id"], mode) in done:
                continue
            row = run_one(client_factory(), q, mode, cache)
            if row is None:
                failures += 1
                print(f"[CH4] {q['id']} {mode}: LLM lỗi, bỏ qua (chạy lại lệnh để đo nốt)", file=sys.stderr, flush=True)
                if failures >= 6:
                    print("[CH4] lỗi liên tiếp, dừng sớm; các câu đã đo vẫn được giữ", file=sys.stderr, flush=True)
                    return summarize(rows, questions, rids)
                continue
            rows.append(row)
            with runs.open("a", encoding="utf-8") as fh:
                fh.write(json.dumps(row, ensure_ascii=False) + "\n")
            print(f"[CH4] {q['id']} {mode}: nháp {len(row['draft']['ungrounded'])}/{row['draft']['n_numbers']} số không căn cứ, vòng sửa {row['rounds']}, lược {row['redacted']}", file=sys.stderr, flush=True)
    return summarize(rows, questions, rids)


def rescore(client_factory, rids, runs=RUNS):
    """Chấm lại các câu trả lời ĐÃ LƯU bằng bản phản biện hiện tại (khi critic.py đổi), không hỏi lại LLM từ đầu.
    Bản nháp nào bị bản phản biện mới nêu lỗi thì chạy tiếp đúng vòng sửa của sản phẩm trên bản nháp đó, và cộng thêm chi phí của vòng sửa."""
    memo = {}

    def cache(rid, tool, args):
        k = (rid, tool, json.dumps(args, sort_keys=True))
        if k not in memo:
            memo[k] = TOOLS[tool].run(rid, args)
        return memo[k]

    questions = build_questions(rids, cache)
    by_id = {q["id"]: q for q in questions}
    rows = [json.loads(x) for x in runs.read_text(encoding="utf-8").splitlines()]
    for r in rows:
        q, client = by_id[r["id"]], client_factory()
        run = agents.Run(client, r["rid"], r["question"])
        for tool, args in r["tools"]:
            run.results[tool if tool not in run.results else f"{tool}#{json.dumps(args, sort_keys=True)}"] = cache(r["rid"], tool, args)
        if r["rounds"] == 0:  # chưa từng qua vòng sửa: xét lại từ bản nháp
            r["final_text"], info = run.review(r["draft_text"], True)
            r["rounds"], r["redacted"] = info["rounds"], info["redacted"]
            fix = client.report()["total"]
            for k, field in (("calls", "calls"), ("tokens", "total_tokens"), ("cost_usd", "cost_usd"), ("latency_s", "latency_s")):
                r[k][0] = r[k][1] + fix[field]
        r["draft"], r["final"] = score_answer(r["draft_text"], q, run.results), score_answer(r["final_text"], q, run.results)
        if r["rounds"]:
            print(f"[CH4] {r['id']} {r['mode']}: nháp có {r['draft']['ungrounded']}, sửa {r['rounds']} vòng, lược {r['redacted']}", file=sys.stderr, flush=True)
    runs.write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
    return summarize(rows, questions, rids)


def summarize(rows, questions, rids):
    both = {r["id"] for r in rows if r["mode"] == "single"} & {r["id"] for r in rows if r["mode"] == "multi"}
    rows = [r for r in rows if r["id"] in both]  # chỉ so trên các câu có đủ cả hai kiến trúc
    out = dict(restaurant_ids=rids, n_questions_planned=len(questions), n_questions=len(both), disclaimer=DISCLAIMER_CH4, configs={})
    cfgs = {"A_single": ("single", "draft"), "B_single_critic": ("single", "final"), "C_multi": ("multi", "draft"), "D_multi_critic": ("multi", "final")}
    val = {}
    for name, (mode, stage) in cfgs.items():
        rs = sorted((r for r in rows if r["mode"] == mode), key=lambda r: r["id"])
        if not rs:
            continue
        i = 0 if stage == "final" else 1
        n, ung, off = (sum(f(r[stage]) for r in rs) for f in (lambda s: s["n_numbers"], lambda s: len(s["ungrounded"]), lambda s: len(s["off_reference"])))
        fh, ft = sum(r[stage]["facts_hit"] for r in rs), sum(r[stage]["facts_total"] for r in rs)
        lat = sorted(r["latency_s"][i] for r in rs)
        out["configs"][name] = dict(
            mode=mode, critic=stage == "final", answers=len(rs), numbers_total=n, ungrounded_numbers=ung, grounded_rate=round(1 - ung / n, 4) if n else None,
            answers_with_ungrounded=sum(bool(r[stage]["ungrounded"]) for r in rs), bad_citation_answers=sum(bool(r[stage]["bad_citations"]) for r in rs),
            off_reference_numbers=off, reference_match_rate=round(1 - off / n, 4) if n else None, facts_hit=fh, facts_total=ft, fact_recall=round(fh / ft, 3) if ft else None,
            tool_recall=round(sum(r["ref_tools_called"] for r in rs) / len(rs), 3), tokens_per_question=round(sum(r["tokens"][i] for r in rs) / len(rs)),
            calls_per_question=round(sum(r["calls"][i] for r in rs) / len(rs), 2), cost_usd_per_question=round(sum(r["cost_usd"][i] for r in rs) / len(rs), 6),
            llm_latency_s=dict(p50=round(statistics.median(lat), 2), p95=round(lat[int(0.95 * (len(lat) - 1))], 2)))
        val[name] = {r["id"]: r[stage] for r in rs}
    for mode in ("single", "multi"):
        rs = [r for r in rows if r["mode"] == mode]
        out[f"critic_effect_{mode}"] = dict(answers=len(rs), flagged=sum(bool(r["draft"]["ungrounded"] or r["draft"]["bad_citations"]) for r in rs), fix_rounds=sum(r["rounds"] for r in rs),
                                            redacted_answers=sum(r["redacted"] > 0 for r in rs), violations=sum(r["violations"] for r in rs),
                                            facts_lost=sum(max(0, r["draft"]["facts_hit"] - r["final"]["facts_hit"]) for r in rs))
    if len(val) == 4:
        out["paired"] = {f"{x}_vs_{y}": paired(val[x], val[y]) for x, y in (("D_multi_critic", "B_single_critic"), ("C_multi", "A_single"), ("B_single_critic", "A_single"), ("D_multi_critic", "C_multi"))}
    by_group = {}
    for r in rows:
        g = by_group.setdefault(r["group"], {}).setdefault(r["mode"], dict(n=0, facts_hit=0, facts_total=0, tools_ok=0))
        g["n"] += 1; g["facts_hit"] += r["final"]["facts_hit"]; g["facts_total"] += r["final"]["facts_total"]; g["tools_ok"] += int(r["ref_tools_called"])
    out["by_group_final"] = by_group
    return out


def paired(x, y):
    """So cặp theo câu bằng Wilcoxon: độ phủ số liệu chính và tỉ lệ số lệch tham chiếu."""
    def test(f):
        d = [f(x[i]) - f(y[i]) for i in sorted(x) if i in y and f(x[i]) is not None and f(y[i]) is not None]
        res = dict(n_pairs=len(d), mean_diff=round(sum(d) / len(d), 4) if d else None, better=sum(v > 0 for v in d), worse=sum(v < 0 for v in d), p=None)
        if any(d):
            from scipy.stats import wilcoxon
            res["p"] = round(float(wilcoxon(d).pvalue), 4)
        return res
    return dict(fact_recall=test(lambda s: s["facts_hit"] / s["facts_total"] if s["facts_total"] else None),
                reference_match=test(lambda s: 1 - len(s["off_reference"]) / s["n_numbers"] if s["n_numbers"] else None),
                grounded=test(lambda s: 1 - len(s["ungrounded"]) / s["n_numbers"] if s["n_numbers"] else None))


# ---------------------------------------------------------------- chạy
def selftest_client():
    def respond(system, user, schema):
        import re
        ids = [int(x) for x in re.findall(r'<review id="(\d+)"', user)]
        return {"results": [dict(id=i, sentiment="neutral", issues=[], aspects=[]) for i in ids]}
    return FakeClient(respond)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ch3", action="store_true")
    ap.add_argument("--ch4", action="store_true")
    ap.add_argument("--rescore", action="store_true", help="chấm lại CH4 từ các câu trả lời đã lưu, sau khi đổi critic.py")
    ap.add_argument("--dictionary-only", action="store_true", help="CH3: chỉ chấm lại từ điển, giữ nguyên kết quả Gemini đã lưu (không cần khóa)")
    ap.add_argument("--restaurant-id", type=int)
    ap.add_argument("--limit", type=int, help="giới hạn số mẫu/câu hỏi (chạy thử rẻ)")
    ap.add_argument("--selftest", action="store_true")
    ap.add_argument("--out", default=str(OUT))
    a = ap.parse_args()
    if a.selftest:
        r = ch3(selftest_client, limit=a.limit or 40, few_shot_too=True)
        print(json.dumps(dict(selftest=True, note="client giả: số liệu KHÔNG phải kết quả đo", ch3_micro_dictionary=r["dictionary"]["issues"]["micro"]), ensure_ascii=False, indent=1))
        return
    if a.dictionary_only:
        prev = json.loads(Path(a.out).read_text(encoding="utf-8"))
        prev["ch3"] |= ch3(None)
        Path(a.out).write_text(json.dumps(prev, ensure_ascii=False, indent=2), encoding="utf-8")
        print({k: prev["ch3"][k]["issues"]["micro"] for k in ("dictionary", "dictionary_no_dish_names", "llm_zero_shot")})
        return
    both = not (a.ch3 or a.ch4 or a.rescore)
    get_client()  # ném LLMUnavailable sớm, rõ ràng nếu thiếu khóa
    factory = lambda: PacedClient(budget=Budget(max_calls=40, max_total_tokens=150_000))  # noqa: E731
    probe = get_client()
    result = dict(generated_at=datetime.now(timezone.utc).isoformat(), model=probe.model, today=str(data.today()), command="python -m eval.run_llm_eval", note="Đo trên dữ liệu mô phỏng")
    prev = json.loads(Path(a.out).read_text(encoding="utf-8")) if Path(a.out).exists() else {}
    result = prev | result
    if both or a.ch3:
        result["ch3"] = ch3(lambda: get_client(Budget(max_calls=200, max_total_tokens=1_500_000)), a.limit)
    if both or a.ch4 or a.rescore:
        rids = [a.restaurant_id] if a.restaurant_id else [int(x) for x in db.q("select restaurant_id from eatzy_interaction_db.reviews group by 1 order by count(*) desc limit 3")["restaurant_id"]]
        result["ch4"] = rescore(factory, rids) if a.rescore else ch4(factory, rids, a.limit)
    Path(a.out).write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Đã ghi {a.out}", file=sys.stderr)


if __name__ == "__main__":
    main()
