"""Sinh bộ 400 đánh giá mẫu có phân tầng để gán nhãn (CH3). Chạy trong container ai-service:
    docker exec eatzy-ai-service python -m eval.labeling.make_sample
Nguồn: cột comment của eatzy_interaction_db.reviews (đánh giá MÔ PHỎNG). KHÔNG đọc đáp án của bộ mô phỏng (sim_review_truth)
và KHÔNG ghi kết quả của từ điển hay LLM vào tệp, để người gán nhãn không bị gợi ý. Tầng: số sao x quán (vòng tròn),
tối đa 2 đánh giá trùng nguyên văn. Hạt giống cố định nên chạy lại ra đúng tệp cũ."""
import csv
import random
import sys
from collections import defaultdict
from pathlib import Path

from advisor import db, reviews

QUOTA = {1: 60, 2: 60, 3: 100, 4: 80, 5: 100}  # tổng 400; đánh giá thấp sao được lấy nhiều hơn tỉ lệ thật vì chứa phần lớn vấn đề
SEED, MAX_DUP = 20261210, 2
OUT = Path(__file__).with_name("reviews_400.csv")


def main(out: Path = OUT):
    df = db.q("""select id as review_id, restaurant_id, rating, comment from eatzy_interaction_db.reviews
                 where review_target='restaurant' and comment is not null and trim(comment)<>'' order by id""")
    rnd = random.Random(SEED)
    picked, deficit = [], 0
    for star, quota in QUOTA.items():
        quota += deficit  # tầng nào thiếu (1 sao rất hiếm) thì chuyển phần thiếu sang tầng kế tiếp
        sub = df[df["rating"] == star]
        by_rest = defaultdict(list)
        for r in sub.to_dict("records"):
            by_rest[r["restaurant_id"]].append(r)
        for v in by_rest.values():
            rnd.shuffle(v)
        order, seen, got = sorted(by_rest), defaultdict(int), []
        while len(got) < quota and any(by_rest.values()):
            for rid in order:
                while by_rest[rid]:
                    r = by_rest[rid].pop()
                    k = reviews.norm(r["comment"])
                    if seen[k] < MAX_DUP:
                        seen[k] += 1
                        got.append(r)
                        break
                if len(got) >= quota:
                    break
        picked += got
        deficit = quota - len(got)
    rnd.shuffle(picked)  # thứ tự ngẫu nhiên: người gán không đoán được số sao theo vị trí
    with open(out, "w", newline="", encoding="utf-8-sig") as f:
        w = csv.DictWriter(f, fieldnames=["review_id", "restaurant_id", "rating", "comment"])
        w.writeheader()
        for r in picked:
            w.writerow({k: r[k] for k in w.fieldnames})
    print(f"Đã ghi {len(picked)} đánh giá vào {out}", {s: sum(1 for r in picked if r['rating'] == s) for s in QUOTA}, file=sys.stderr)


if __name__ == "__main__":
    main()
