"""Độ nhạy của tác tử phản biện: cố ý sửa sai MỘT con số trong các câu trả lời thật của CH4 rồi xem critic.verify có bắt được không.
Không gọi LLM. Kết quả công cụ được chạy lại đúng tham số đã ghi trong ch4_runs.jsonl. Ghi eval/critic_eval.json.
Chạy: python -m eval.run_critic_eval"""
from __future__ import annotations

import json
import random
import re
from collections import defaultdict
from pathlib import Path

from advisor.llm import agents, critic
from advisor.llm.tools import TOOLS

HERE = Path(__file__).parent
PER_NUMBER = 5  # số lần sửa thử cho mỗi con số
SEED = 20261224


def fmt(v: float, dec: int, like: str) -> str:
    """Viết lại số mới theo đúng kiểu của số cũ (dấu nghìn, số chữ số thập phân) để chỉ khác giá trị."""
    if dec:
        s = f"{v:.{dec}f}"
        return s.replace(".", ",") if "," in like and "." not in like else s
    n = str(int(round(v)))
    if re.fullmatch(r"\d{1,3}([.,]\d{3})+", like):
        return re.sub(r"(?<=\d)(?=(\d{3})+$)", like[-4], n)
    return n


def spans(text: str):
    """Vị trí các con số mà phản biện có kiểm (bỏ nhãn nguồn, số thứ tự đầu dòng, nhãn phân vị và ngày tháng)."""
    masked = text
    for rx in (critic.CITE, critic.LIST_MARK, critic.QUANTILE, re.compile(r"\d{1,4}[-/]\d{1,2}([-/]\d{2,4})?")):
        masked = rx.sub(lambda m: " " * len(m.group()), masked)
    return [(m.start(), m.end(), m.group()) for m in critic.NUM.finditer(masked)]


def mask_names(text: str, results: dict) -> str:
    """Che số nằm trong tên món ("Combo gà 3 miếng"): đó là tên, không phải số liệu nên không đem ra sửa thử."""
    records: dict = {}
    critic.split_records(list(results.values()), records, [])
    for n in sorted(records, key=len, reverse=True):
        text = re.sub(re.escape(n), lambda m: " " * len(m.group()), text, flags=re.I)
    return text


def main():
    rng = random.Random(SEED)
    rows = [json.loads(x) for x in (HERE / "ch4_runs.jsonl").read_text(encoding="utf-8").splitlines()]
    memo: dict = {}
    kinds = {"lech_5_15": (0.05, 0.15), "lech_15_50": (0.15, 0.50), "lech_50_200": (0.50, 2.0)}
    res = {k: [0, 0] for k in kinds}
    size = defaultdict(lambda: [0, 0])
    swap = [0, 0]
    clean_flagged = 0
    for r in rows:
        results = {}
        for name, args in r["tools"]:
            k = (r["rid"], name, json.dumps(args, sort_keys=True))
            if k not in memo:
                memo[k] = TOOLS[name].run(r["rid"], args)
            results[name if name not in results else f"{name}#{json.dumps(args, sort_keys=True)}"] = memo[k]
        asked = f"{r['question']} {agents.today_text()}"
        text = r["final_text"]
        check = lambda t: critic.verify(t, results, asked)["ok"]
        if not check(text):
            clean_flagged += 1
            print("BI NEU:", r["id"], r["mode"], critic.verify(text, results, asked)["unsupported"], flush=True)
            continue
        sp = spans(mask_names(text, results))
        for a, b, tok in sp:
            val, dec = critic.candidates(tok)[0]
            for kind, (lo, hi) in kinds.items():
                for _ in range(PER_NUMBER):
                    f = rng.uniform(lo, hi) * rng.choice((1, -1) if hi <= 0.5 else (1,))
                    new = fmt(val * (1 + f), dec, tok)
                    if new == tok or critic.candidates(new)[0][0] == val:
                        continue  # số quá nhỏ, làm tròn xong không đổi
                    bad = not check(text[:a] + new + text[b:])
                    res[kind][0] += bad; res[kind][1] += 1
                    g = "duoi_100" if val < 100 else "100_den_9999" if val < 10_000 else "tu_10000"
                    size[g][0] += bad; size[g][1] += 1
            others = [t for _, _, t in sp if t != tok]  # tráo với một số ĐÚNG khác trong cùng câu trả lời: giới hạn đã biết của phản biện
            if others:
                swap[0] += not check(text[:a] + rng.choice(others) + text[b:]); swap[1] += 1
    rate = lambda p: dict(detected=p[0], n=p[1], rate=round(p[0] / p[1], 4) if p[1] else None)
    tot = [sum(v[i] for v in res.values()) for i in (0, 1)]
    out = dict(answers=len(rows), clean_answers_flagged=clean_flagged, per_number=PER_NUMBER, seed=SEED, overall=rate(tot),
               by_error={k: rate(v) for k, v in res.items()}, by_magnitude={k: rate(v) for k, v in size.items()}, swapped_with_other_true_number=rate(swap))
    (HERE / "critic_eval.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    print(json.dumps(out, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()
