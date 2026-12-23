# Hướng dẫn gán nhãn 400 đánh giá (CH3)

**Về người gán:** bộ nhãn trong repo (`labels_claude.csv`, cột `annotator=claude`) do **mô hình Claude gán, không phải người**. Không ai được ghi nhãn này là "nhãn người". Nếu có người gán, lưu vào `labels_human.csv` cùng định dạng, `annotator` là tên người đó. Không tự điền nhãn thay người.

## Việc cần làm
Mở `reviews_400.csv` (cột `review_id, restaurant_id, rating, comment`; đánh giá là dữ liệu mô phỏng). Với mỗi dòng ghi một dòng nhãn gồm:

| Cột | Giá trị |
|---|---|
| `review_id` | giữ nguyên |
| `annotator` | tên người (hoặc `claude`) |
| `pass` | `1` (lượt đầu), `2` (gán lại để đo nhất quán) |
| `issues` | các mã vấn đề khách **thực sự phàn nàn**, cách nhau dấu `;`, để trống nếu không có |
| `sentiment` | `positive`, `negative`, `neutral` hoặc `mixed` |
| `aspects` | các khía cạnh được nhắc, dạng `KHÍA_CẠNH:positive` hoặc `KHÍA_CẠNH:negative`, cách nhau dấu `;` |

Gán **độc lập**: không mở kết quả của bộ từ điển hay của LLM trước khi gán xong.

## 13 mã vấn đề (không thêm bớt)
| Mã | Khi nào gán | Khía cạnh |
|---|---|---|
| `SAUCE_SPILL` | sốt đổ, tràn, túi ướt, hộp không kín | PACKAGING |
| `BOX_DAMAGED` | hộp móp, rách, đóng gói sơ sài, bao bì cẩu thả | PACKAGING |
| `BLAND` | vị nhạt, nêm chưa vừa, nước dùng nhạt | TASTE |
| `TOO_SALTY` | mặn | TASTE |
| `TOO_SPICY` | cay quá mức, cay xé lưỡi | TASTE |
| `LATE` | giao trễ, giao chậm, đợi lâu | DELIVERY |
| `COLD_FOOD` | đồ nguội, lạnh | DELIVERY |
| `SMALL` | phần ít, nhỏ, ít hơn trước | PORTION |
| `EXPENSIVE` | giá cao, mắc, đắt hơn quán khác | PRICE |
| `RUDE` | thái độ không tốt, trả lời cộc lốc, không ai nghe máy | SERVICE |
| `NOT_FRESH` | không tươi, rau héo, có mùi lạ | FRESHNESS |
| `MISSING_ITEM` | thiếu món, lấy nhầm món, giao thiếu | WRONG_ITEM |
| `DIRTY` | có tóc trong đồ ăn, vệ sinh chưa tốt | HYGIENE |

## Quy ước
1. Chỉ gán mã khi văn bản **nói rõ** vấn đề. Gán theo ý khách, không theo số sao.
2. Phủ định không tính ("không mặn", "không đổ").
3. Tên món không tính ("xôi mặn", "thịt nguội", "Lẩu Thái (1 người)").
4. Câu chung chung ("bình thường thôi", "dở", "tệ", "không ngon", "mong shop khắc phục") không có mã, nhưng vẫn có `sentiment`.
5. Một đánh giá có thể có nhiều mã.
6. Khen lẫn chê: `sentiment=mixed`.
7. Spam, quảng cáo, "test", "...", "haha": `neutral`, không mã, không khía cạnh.
8. `aspects`: khía cạnh khen là `positive` (ngon, vừa miệng, đậm đà: TASTE; tươi: FRESHNESS; đầy đặn, nhiều: PORTION; rẻ, đáng đồng tiền: PRICE; giao nhanh, đúng giờ, còn nóng: DELIVERY; đóng gói cẩn thận, hộp gọn gàng không đổ: PACKAGING; nhiệt tình, lịch sự: SERVICE). Mỗi mã vấn đề kéo theo khía cạnh `negative` tương ứng ở bảng trên.
9. Khía cạnh dùng: TASTE, PORTION, PRICE, FRESHNESS, DELIVERY, PACKAGING, SERVICE, WRONG_ITEM, HYGIENE.

## Chấm
`python -m eval.labeling.score_labels` tính Cohen kappa giữa lượt 1 và lượt 2 (hoặc giữa hai người gán nếu chỉ tệp), và F1 của bộ từ điển so với nhãn. `run_llm_eval --ch3` tính F1 của Gemini.
