"""Chấm bộ nhãn: Cohen kappa giữa hai lượt gán (hoặc hai người gán) và F1 của bộ từ điển hiện có so với nhãn.
Chạy (không cần khóa API, không cần CSDL):
    docker exec eatzy-ai-service python -m eval.labeling.score_labels                # nhãn mô hình, lượt 1 so với lượt 2
    docker exec eatzy-ai-service python -m eval.labeling.score_labels --gold eval/labeling/labels_human.csv
Nhãn trong repo do MÔ HÌNH (annotator=claude) gán; độ đồng thuận ở đây là với một người gán là mô hình, không phải người."""
import argparse
import json

from advisor import reviews

from . import labels as L
from advisor.llm.extract import ISSUE_CODES


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--gold", default=str(L.MODEL_LABELS))
    ap.add_argument("--sample", default=str(L.SAMPLE))
    a = ap.parse_args()
    gold, gold2 = L.load_labels(a.gold, "1"), L.load_labels(a.gold, "2")
    sample = {int(r["review_id"]): r for r in L.read_csv(a.sample)}
    ids = sorted(set(gold) & set(sample))
    out = dict(gold_file=a.gold, annotator=sorted({g["annotator"] for g in gold.values()}), n_labeled=len(ids))
    if gold2:
        out["intra_rater_agreement"] = L.agreement(gold, gold2, ISSUE_CODES)
    pred = {}
    for i in ids:
        iss, _ = reviews.analyze_text(sample[i]["comment"], int(sample[i]["rating"]), ())
        pred[i] = dict(issues=set(iss))
    out["dictionary_vs_gold"] = L.score_sets(gold, pred, "issues", ids)
    print(json.dumps(out, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
