"""Đo CH3 (LLM trích xuất đánh giá) và CH4 (đa tác tử có phản biện so với một tác tử). Cần khóa Gemini và CSDL:
    docker exec -e GOOGLE_API_KEY=... -e GEMINI_MODEL=... eatzy-ai-service python -m eval.run_llm_eval            # cả hai
    docker exec ... python -m eval.run_llm_eval --ch3 | --ch4 [--restaurant-id N] [--limit N]
    python -m eval.run_llm_eval --selftest            # client giả, KHÔNG gọi mạng, KHÔNG ghi kết quả (chỉ thử đường ống)
Kết quả ghi ra eval/llm_eval.json. CH3 so với nhãn của MÔ HÌNH (annotator=claude, eval/labeling/labels_claude.csv), không phải nhãn người.
CH4: câu hỏi sinh theo mẫu; đáp án là kết quả công cụ chạy trực tiếp (độc lập với vết của tác tử); xem docs/ai-advisor/20."""
import argparse
import json
import statistics
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

from advisor import data, db, reviews
from advisor.llm import Budget, agents, critic, extract, get_client
from advisor.llm.client import LLMClient
from advisor.llm.fake import FakeClient
from advisor.llm.tools import TOOLS

from .labeling import labels as L

OUT = Path(__file__).with_name("llm_eval.json")
DISCLAIMER_CH3 = ("Nhãn gán bởi MÔ HÌNH (Claude), không phải người; văn bản đánh giá do mẫu câu sinh ra nên F1 là cận trên; "
                  "đây là độ đồng thuận với một bộ gán nhãn là mô hình, không phải độ chính xác trên đánh giá người thật.")
DISCLAIMER_CH4 = ("Câu hỏi sinh theo mẫu trên dữ liệu mô phỏng; đáp án là kết quả công cụ chạy trực tiếp tại thời điểm đo; "
                  "chỉ đo độ đúng SỐ LIỆU và độ phủ số liệu chính, chưa đo chất lượng diễn đạt (cần người chấm).")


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

    dic = []
    for i in items:
        dic.append(extract._fallback(i["id"], i["comment"], i["rating"]))
    out["dictionary"] = score(dic)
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
def key_facts(tool, r):
    """Vài số liệu chính mà một câu trả lời đúng nên nhắc tới (lấy từ kết quả công cụ chạy trực tiếp)."""
    if tool == "revenue_orders":
        return [r["revenue_vnd"], r["delivered_orders"]]
    if tool == "review_summary":
        return [r["n"], r["avg_rating"]]
    if tool == "review_alerts":
        return [r[0]["n_mentions"]] if r else []
    if tool == "demand_forecast":
        return [r[0]["q50"]] if r else []
    if tool == "inventory_plan":
        return [r[0]["days_left"]] if r else []
    if tool == "opening_hours":
        return [r["missed"][0]["est_orders_per_week"]] if r.get("missed") else []
    if tool == "promo_ideas":
        return [r[0]["discount_pct"]] if r else []
    if tool == "menu_matrix":
        return [r[0]["qty"]] if r else []
    if tool == "combo_rules":
        return [r[0]["lift"]] if r else []
    return []


TEMPLATES = [  # (nhóm, các cách hỏi, công cụ tham chiếu)
    ("tra_cuu", ["Doanh thu {d} ngày qua của quán là bao nhiêu?", "{d} ngày gần đây bán được bao nhiêu đơn và doanh thu thế nào?", "Cho mình xem số đơn và doanh thu {d} ngày vừa rồi"], [("revenue_orders", "days")]),
    ("tra_cuu", ["Điểm đánh giá trung bình và số đánh giá gần đây của quán?", "Tháng này khách đánh giá quán mấy sao, có bao nhiêu đánh giá?", "Tỉ lệ trả lời đánh giá của quán đang thế nào?"], [("review_summary", None)]),
    ("chan_doan", ["Khách đang phàn nàn vấn đề gì tăng bất thường?", "Có vấn đề nào trong đánh giá đang tăng so với trước không?", "Khách chê gì nhiều nhất dạo này, nên sửa thế nào?"], [("review_alerts", None)]),
    ("du_bao", ["Mai nên chuẩn bị bao nhiêu phần mỗi món?", "Dự báo món bán chạy hôm nay là gì, số phần bao nhiêu?", "Chuẩn bị bao nhiêu phần cho các món chính?"], [("demand_forecast", "horizon")]),
    ("du_bao", ["Nguyên liệu nào sắp hết, cần nhập thêm gì?", "Còn tồn bao nhiêu nguyên liệu, đủ mấy ngày?", "Tuần này cần mua thêm nguyên liệu nào?"], [("inventory_plan", None)]),
    ("chien_luoc", ["Có nên giảm giá món nào không, giảm bao nhiêu?", "Gợi ý khuyến mãi có lợi nhuận cho quán", "Món nào nên giảm giá để tăng lãi?"], [("promo_ideas", None)]),
    ("chien_luoc", ["Món nào là ngôi sao, món nào nên bỏ trong thực đơn?", "Phân loại thực đơn của quán theo bán chạy và lợi nhuận", "Món nào bán chạy nhất 28 ngày qua?"], [("menu_matrix", None)]),
    ("chien_luoc", ["Nên bán combo gồm những món nào?", "Gợi ý combo từ các món hay được mua cùng nhau", "Combo nào có độ kết hợp cao nhất?"], [("combo_rules", None)]),
    ("chien_luoc", ["Có nên mở cửa thêm khung giờ nào không?", "Khung giờ nào đang đóng cửa mà khách vẫn muốn đặt?", "Nên đổi giờ mở cửa thế nào?"], [("opening_hours", None)]),
    ("tong_hop", ["Tuần này quán thế nào: doanh thu, đánh giá của khách và vấn đề cần xử lý?", "Cho mình bản tóm tắt: doanh thu {d} ngày qua và khách đang phàn nàn gì", "Doanh thu {d} ngày và điểm đánh giá hiện tại ra sao?"], [("revenue_orders", "days"), ("review_summary", None), ("review_alerts", None)]),
    ("tong_hop", ["Mai chuẩn bị gì và có nên khuyến mãi gì không?", "Kế hoạch ngày mai: số phần cần làm và món nên giảm giá", "Dự báo ngày mai và gợi ý khuyến mãi phù hợp"], [("demand_forecast", "horizon"), ("promo_ideas", None)]),
    ("tong_hop", ["Tồn kho và dự báo ngày mai cho thấy cần nhập gì?", "Cần đặt hàng gì trước khi hết, dựa trên dự báo?", "Nguyên liệu nào cần nhập gấp theo dự báo tuần này?"], [("inventory_plan", None), ("demand_forecast", "horizon")]),
]


def build_questions(rid, cache):
    qs, n = [], 0
    for ti, (group, variants, refs) in enumerate(TEMPLATES):
        for vi, v in enumerate(variants):
            days = (7, 30, 14)[vi]
            args_for = {"days": {"days": days}, "horizon": {"horizon": 1}, None: {}}
            ref = []
            for tool, a in refs:
                args = args_for[a]
                ref.append((tool, args, cache(tool, args)))
            n += 1
            qs.append(dict(id=f"q{n:02d}", group=group, text=v.format(d=days), ref=ref))
    return qs


def number_scores(answer, question, ref_results):
    v = critic.verify(answer, ref_results, question["text"], {k.split("#")[0] for k in ref_results})
    nums = [t for t in critic.numbers_in(answer) if critic.candidates(t)]
    return dict(n_numbers=len(nums), n_wrong=len(v["unsupported"]), wrong=v["unsupported"], bad_citations=v["bad_citations"])


def fact_recall(answer, question):
    vals, hits = [], 0
    toks = [c for t in critic.numbers_in(answer) for c in critic.candidates(t)]
    for tool, args, res in question["ref"]:
        for f in key_facts(tool, res):
            vals.append(f)
            hits += any(abs(a - f * s) <= 0.5 * 10 ** -d + 1e-9 for a, d in toks for s in (1.0, 100.0, 1e-3, 1e-6))
    return hits, len(vals)


def ch4(client_factory, rid, limit=None):
    memo = {}

    def cache(tool, args):
        k = (tool, json.dumps(args, sort_keys=True))
        if k not in memo:
            memo[k] = TOOLS[tool].run(rid, args)
        return memo[k]

    questions = build_questions(rid, cache)[:limit] if limit else build_questions(rid, cache)
    cfgs = {"A_single": ("single", False), "B_single_critic": ("single", True), "C_multi": ("multi", False), "D_multi_critic": ("multi", True)}
    out = dict(restaurant_id=rid, n_questions=len(questions), disclaimer=DISCLAIMER_CH4, configs={}, questions=[q["text"] for q in questions])
    per_cfg = {}
    for name, (mode, use_critic) in cfgs.items():
        rows, usage_tot = [], dict(calls=0, prompt_tokens=0, completion_tokens=0, cost_usd=0.0, latency_s=0.0)
        for q in questions:
            client = client_factory()
            fn = agents.run_multi if mode == "multi" else agents.run_single
            t0 = time.monotonic()
            try:
                r = fn(client, rid, q["text"], use_critic, "quán", executor=lambda tool, args: cache(tool, args))
                err = None
            except Exception as e:  # noqa - ghi lại thay vì dừng cả phép đo
                r, err = None, type(e).__name__
            wall = time.monotonic() - t0
            if r is None:
                rows.append(dict(id=q["id"], error=err))
                continue
            ref_results = {f"{t}#{i}": res for i, (t, a, res) in enumerate(q["ref"])}
            ns = number_scores(r["answer"], q, ref_results)
            hit, tot = fact_recall(r["answer"], q)
            called = {t["tool"] for t in r["tools"]}
            u = r["usage"]["total"]
            for k in usage_tot:
                usage_tot[k] += u["latency_s" if k == "latency_s" else k]
            rows.append(dict(id=q["id"], group=q["group"], **ns, facts_hit=hit, facts_total=tot, ref_tools_called=all(t in called for t, _, _ in q["ref"]),
                             rule_fallback=r["fallback"], critic_rounds=r["critic"].get("rounds", 0), critic_corrected=bool(r["critic"].get("corrected")),
                             critic_redacted=r["critic"].get("redacted", 0), agent_initial_unsupported=len(r["critic"].get("initial_unsupported", [])),
                             calls=u["calls"], tokens=u["total_tokens"], cost_usd=u["cost_usd"], wall_s=round(wall, 2), violations=len(r["violations"])))
        ok = [x for x in rows if "error" not in x]
        tn, tw = sum(x["n_numbers"] for x in ok), sum(x["n_wrong"] for x in ok)
        fh, ft = sum(x["facts_hit"] for x in ok), sum(x["facts_total"] for x in ok)
        lat = sorted(x["wall_s"] for x in ok)
        out["configs"][name] = dict(
            mode=mode, critic=use_critic, answered=len(ok), errors=len(rows) - len(ok),
            numbers_total=tn, numbers_wrong=tw, number_accuracy=round(1 - tw / tn, 4) if tn else None,
            answers_all_numbers_correct=round(sum(x["n_wrong"] == 0 for x in ok) / len(ok), 3) if ok else None,
            fact_recall=round(fh / ft, 3) if ft else None, tool_recall=round(sum(x["ref_tools_called"] for x in ok) / len(ok), 3) if ok else None,
            rule_fallbacks=sum(x["rule_fallback"] for x in ok),
            critic_corrected_answers=sum(x["critic_corrected"] for x in ok), critic_redacted_items=sum(x["critic_redacted"] for x in ok),
            critic_fix_rounds=sum(x["critic_rounds"] for x in ok), initial_unsupported_numbers=sum(x["agent_initial_unsupported"] for x in ok),
            tokens=dict(prompt=usage_tot["prompt_tokens"], completion=usage_tot["completion_tokens"], per_question=round((usage_tot["prompt_tokens"] + usage_tot["completion_tokens"]) / max(len(ok), 1))),
            cost_usd=round(usage_tot["cost_usd"], 5), cost_usd_per_question=round(usage_tot["cost_usd"] / max(len(ok), 1), 6),
            llm_calls_per_question=round(usage_tot["calls"] / max(len(ok), 1), 2),
            latency_s=dict(p50=round(statistics.median(lat), 2) if lat else None, p95=lat[int(0.95 * (len(lat) - 1))] if lat else None))
        per_cfg[name] = rows
        c = out["configs"][name]
        print(f"[CH4] {name}: số đúng {c['number_accuracy']}  phủ số liệu chính {c['fact_recall']}  token/câu {c['tokens']['per_question']}  USD/câu {c['cost_usd_per_question']}", file=sys.stderr)
    out["per_question"] = per_cfg
    out["paired_D_vs_A"] = paired(per_cfg["D_multi_critic"], per_cfg["A_single"])
    out["paired_B_vs_A"] = paired(per_cfg["B_single_critic"], per_cfg["A_single"])
    out["paired_D_vs_C"] = paired(per_cfg["D_multi_critic"], per_cfg["C_multi"])
    return out


def paired(x_rows, y_rows):
    """So cặp theo câu: tỉ lệ số sai mỗi câu (n_wrong/n_numbers), Wilcoxon signed-rank."""
    y = {r["id"]: r for r in y_rows if "error" not in r}
    d = []
    for r in x_rows:
        if "error" in r or r["id"] not in y or not r["n_numbers"] or not y[r["id"]]["n_numbers"]:
            continue
        d.append(r["n_wrong"] / r["n_numbers"] - y[r["id"]]["n_wrong"] / y[r["id"]]["n_numbers"])
    res = dict(n_pairs=len(d), mean_diff_wrong_rate=round(sum(d) / len(d), 4) if d else None, note="âm = cấu hình đầu ít sai số hơn")
    try:
        from scipy.stats import wilcoxon
        if d and any(v != 0 for v in d):
            res["wilcoxon_p"] = round(float(wilcoxon(d).pvalue), 4)
        else:
            res["wilcoxon_p"] = None
    except Exception:  # noqa
        res["wilcoxon_p"] = None
    return res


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
    ap.add_argument("--restaurant-id", type=int)
    ap.add_argument("--limit", type=int, help="giới hạn số mẫu/câu hỏi (chạy thử rẻ)")
    ap.add_argument("--selftest", action="store_true")
    ap.add_argument("--out", default=str(OUT))
    a = ap.parse_args()
    if a.selftest:
        r = ch3(selftest_client, limit=a.limit or 40, few_shot_too=True)
        print(json.dumps(dict(selftest=True, note="client giả: số liệu KHÔNG phải kết quả đo", ch3_micro_dictionary=r["dictionary"]["issues"]["micro"]), ensure_ascii=False, indent=1))
        return
    both = not (a.ch3 or a.ch4)
    get_client()  # ném LLMUnavailable sớm, rõ ràng nếu thiếu khóa
    factory = lambda: get_client(Budget(max_calls=40, max_total_tokens=150_000))  # noqa: E731
    probe = get_client()
    result = dict(generated_at=datetime.now(timezone.utc).isoformat(), model=probe.model, today=str(data.today()), command="python -m eval.run_llm_eval", note="Đo trên dữ liệu mô phỏng")
    prev = json.loads(Path(a.out).read_text(encoding="utf-8")) if Path(a.out).exists() else {}
    result = prev | result
    if both or a.ch3:
        result["ch3"] = ch3(lambda: get_client(Budget(max_calls=200, max_total_tokens=1_500_000)), a.limit)
    if both or a.ch4:
        rid = a.restaurant_id or int(db.q("select restaurant_id from eatzy_interaction_db.reviews group by 1 order by count(*) desc limit 1").iloc[0, 0])
        result["ch4"] = ch4(factory, rid, a.limit)
    Path(a.out).write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Đã ghi {a.out}", file=sys.stderr)


if __name__ == "__main__":
    main()
