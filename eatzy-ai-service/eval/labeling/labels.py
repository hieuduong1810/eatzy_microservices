"""Đọc nhãn và tính chỉ số (P/R/F1, Cohen kappa). Tệp nhãn: CSV UTF-8 với cột
review_id, annotator, pass, issues (mã cách nhau ';'), sentiment, aspects ('ASPECT:positive;ASPECT:negative').
LƯU Ý: nhãn trong repo do MÔ HÌNH (annotator=claude) gán, không phải người; tên cột và tài liệu giữ cách gọi này."""
import csv
from pathlib import Path

HERE = Path(__file__).parent
SAMPLE = HERE / "reviews_400.csv"
MODEL_LABELS = HERE / "labels_claude.csv"
HUMAN_LABELS = HERE / "labels_human.csv"  # nếu sau này có người gán: cùng định dạng, annotator = tên người


def read_csv(path):
    with open(path, newline="", encoding="utf-8-sig") as f:
        return list(csv.DictReader(f))


def parse_issues(s):
    return {x.strip() for x in (s or "").split(";") if x.strip()}


def parse_aspects(s):
    out = set()
    for x in (s or "").split(";"):
        if ":" in x:
            a, p = x.split(":", 1)
            out.add((a.strip(), p.strip()))
    return out


def load_labels(path=MODEL_LABELS, pass_no="1"):
    """{review_id: dict(issues:set, sentiment, aspects:set, annotator)} cho một lượt gán."""
    return {int(r["review_id"]): dict(issues=parse_issues(r["issues"]), sentiment=r["sentiment"].strip(), aspects=parse_aspects(r["aspects"]), annotator=r["annotator"])
            for r in read_csv(path) if (r.get("pass") or "1") == pass_no}


def prf(tp, fp, fn):
    p = tp / (tp + fp) if tp + fp else 0.0
    r = tp / (tp + fn) if tp + fn else 0.0
    return dict(precision=round(p, 3), recall=round(r, 3), f1=round(2 * p * r / (p + r), 3) if p + r else 0.0, tp=tp, fp=fp, fn=fn)


def score_sets(gold: dict, pred: dict, key="issues", ids=None):
    """Micro và theo từng mã: so tập `key` của pred với gold trên các id chung."""
    ids = sorted(set(gold) & set(pred)) if ids is None else ids
    per = {}
    for i in ids:
        g, p = gold[i][key], pred[i][key]
        for c in g | p:
            t = per.setdefault(c, [0, 0, 0])
            t[0 if (c in g and c in p) else (1 if c in p else 2)] += 1
    tp, fp, fn = (sum(v[j] for v in per.values()) for j in range(3))
    return dict(n=len(ids), micro=prf(tp, fp, fn), per_code={(c if isinstance(c, str) else ":".join(c)): prf(*v) | dict(support=v[0] + v[2]) for c, v in sorted(per.items())})


def exact_match(gold, pred, key="issues"):
    ids = sorted(set(gold) & set(pred))
    return round(sum(gold[i][key] == pred[i][key] for i in ids) / len(ids), 3) if ids else None


def kappa_binary(a: list, b: list):
    n = len(a)
    if not n:
        return None
    po = sum(x == y for x, y in zip(a, b)) / n
    pa, pb = sum(a) / n, sum(b) / n
    pe = pa * pb + (1 - pa) * (1 - pb)
    return None if pe == 1 else round((po - pe) / (1 - pe), 3)


def kappa_categorical(a: list, b: list):
    n = len(a)
    if not n:
        return None
    cats = set(a) | set(b)
    po = sum(x == y for x, y in zip(a, b)) / n
    pe = sum((a.count(c) / n) * (b.count(c) / n) for c in cats)
    return None if pe == 1 else round((po - pe) / (1 - pe), 3)


def agreement(l1: dict, l2: dict, codes):
    """Kappa giữa hai lượt/hai người gán: từng mã (có/không), trung bình các mã, và cảm xúc."""
    ids = sorted(set(l1) & set(l2))
    per = {c: kappa_binary([c in l1[i]["issues"] for i in ids], [c in l2[i]["issues"] for i in ids]) for c in codes}
    flat1 = [c in l1[i]["issues"] for i in ids for c in codes]
    flat2 = [c in l2[i]["issues"] for i in ids for c in codes]
    return dict(n=len(ids), kappa_issues_pooled=kappa_binary(flat1, flat2), kappa_per_code=per,
                kappa_sentiment=kappa_categorical([l1[i]["sentiment"] for i in ids], [l2[i]["sentiment"] for i in ids]),
                exact_match_issues=exact_match(l1, l2), exact_match_issue_sets_sentiment=round(sum(l1[i]["sentiment"] == l2[i]["sentiment"] for i in ids) / len(ids), 3) if ids else None)
