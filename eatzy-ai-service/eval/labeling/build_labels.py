"""Đổi tệp nhãn thô (labels_claude.raw.txt, labels_claude_pass2.raw.txt) sang labels_claude.csv và kiểm tra khớp với reviews_400.csv.
Dòng thô: review_id|MÃ_VẤN_ĐỀ cách nhau bằng khoảng trắng|sentiment|KHÍA_CẠNH+ hoặc KHÍA_CẠNH-
NHÃN DO MÔ HÌNH (Claude) GÁN, annotator=claude. Lượt 2 gán lại 50 mẫu (mỗi mẫu thứ 8) để đo độ nhất quán của chính bộ gán nhãn.
    docker exec eatzy-ai-service python -m eval.labeling.build_labels"""
import csv
import sys

from advisor import playbook
from advisor.llm.extract import ASPECTS, SENTIMENTS

from . import labels as L

ANNOTATOR = "claude"


def convert(raw_path, pass_no, valid_ids):
    rows = []
    for ln in open(raw_path, encoding="utf-8"):
        ln = ln.rstrip("\n")
        if not ln.strip():
            continue
        rid, issues, sent, asp = ln.split("|")
        assert int(rid) in valid_ids, f"id lạ {rid}"
        codes = issues.split()
        assert all(c in playbook.ISSUES for c in codes), f"mã lạ ở {rid}: {codes}"
        assert sent in SENTIMENTS, f"cảm xúc lạ ở {rid}"
        aspects = []
        for t in asp.split():
            a, s = t[:-1], {"+": "positive", "-": "negative"}[t[-1]]
            assert a in ASPECTS, f"khía cạnh lạ ở {rid}: {a}"
            aspects.append(f"{a}:{s}")
        rows.append(dict(review_id=int(rid), annotator=ANNOTATOR, **{"pass": pass_no}, issues=";".join(codes), sentiment=sent, aspects=";".join(aspects)))
    return rows


def main():
    sample_ids = {int(r["review_id"]) for r in L.read_csv(L.SAMPLE)}
    p1 = convert(L.HERE / "labels_claude.raw.txt", 1, sample_ids)
    p2 = convert(L.HERE / "labels_claude_pass2.raw.txt", 2, sample_ids)
    assert {r["review_id"] for r in p1} == sample_ids and len(p1) == len(sample_ids), "lượt 1 phải phủ đúng toàn bộ mẫu"
    with open(L.MODEL_LABELS, "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=["review_id", "annotator", "pass", "issues", "sentiment", "aspects"])
        w.writeheader()
        w.writerows(p1 + p2)
    print(f"Đã ghi {len(p1)} nhãn lượt 1 và {len(p2)} nhãn lượt 2 vào {L.MODEL_LABELS}", file=sys.stderr)


if __name__ == "__main__":
    main()
