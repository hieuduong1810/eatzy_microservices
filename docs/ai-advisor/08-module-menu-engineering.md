# 08 — Trục 4: Menu engineering, combo và cải tiến món

**Mục tiêu:** cho chủ quán biết món nào là "ngôi sao", món nào bán nhiều nhưng lời ít, món nào lời nhiều nhưng ít người biết, món nào nên bỏ. Đồng thời gợi ý combo dựa trên hành vi mua thật và ý kiến của khách về từng món.

## 1. Ma trận Kasavana–Smith (1982)

Tính cho mỗi quán, theo cửa sổ 28 ngày, chỉ trên các món đang bán:

```
MM_i   = q_i / Σ q                       # menu mix (tỷ trọng số phần)
CM_i   = p_i − c_i                       # lãi gộp mỗi phần (p là giá thực trả trung bình)
ngưỡng_phổ_biến = 0.7 × (1 / N)          # N = số món
ngưỡng_lãi      = Σ(q_i · CM_i) / Σ q_i  # lãi gộp trung bình có trọng số
```

| Lớp | Phổ biến | Lãi | Hành động gợi ý |
|---|---|---|---|
| **Star** | cao | cao | Giữ chất lượng, đặt vị trí nổi bật, không giảm giá |
| **Plowhorse** | cao | thấp | Tăng giá nhẹ (nếu ít co giãn), giảm giá vốn, ghép combo với món lãi cao |
| **Puzzle** | thấp | cao | Quảng bá, đổi tên hoặc ảnh, đưa lên đầu danh mục, combo |
| **Dog** | thấp | thấp | Làm lại hoặc bỏ; trừ khi là món "neo" khách (xem luật kết hợp) |

Bổ sung từ các module khác để lời khuyên không máy móc:

- **Cảm xúc theo món** (module 05): tỷ lệ tiêu cực `TASTE`, `PORTION` của món. Món "Dog" mà khách chê vị thì nên **làm lại**; món "Dog" mà khách khen nhưng ít người gọi thì là **Puzzle tiềm năng**, nên quảng bá.
- **Độ co giãn** (module 07): Plowhorse ít co giãn thì tăng giá 5–8% an toàn. Co giãn mạnh thì không tăng giá, mà giảm giá vốn.
- **Xu hướng**: so lớp của 28 ngày này với 28 ngày trước. Món đi từ Star xuống Plowhorse là tín hiệu cần chú ý (ví dụ S2: tăng giá; S3: chất lượng giảm).

Đầu ra `menu_class_snapshot`: `restaurant_id, dish_id, window_end, mm, cm, class, prev_class, neg_taste_rate, epsilon, suggestion_code, suggestion_text_params`.

## 2. Luật kết hợp cho combo

- Dữ liệu: giỏ hàng là tập món trong một đơn (28–56 ngày).
- Thuật toán: FP-Growth (`mlxtend`). `min_support` thích nghi theo số đơn của quán: mặc định 1% nhưng ít nhất 15 đơn chứa cả cặp.
- Chỉ số: support, confidence, **lift** (> 1.2 mới xét), conviction.
- Lọc:
  - bỏ cặp cùng danh mục đồ uống;
  - ưu tiên cặp (món chính, đồ uống hoặc món phụ);
  - ưu tiên cặp có một món Puzzle hoặc lãi cao.
- Định giá combo:
  - `p_combo = (p_a + p_b) × (1 − d)`, chọn *d* ∈ {5, 8, 10, 12}% sao cho ΔProfit kỳ vọng (cùng công thức ở module 07) lớn nhất;
  - ràng buộc biên lợi nhuận combo ≥ ngưỡng.
- Theo thời tiết: chạy luật kết hợp riêng cho tập "ngày nóng" và "ngày mưa" nếu đủ dữ liệu. Ví dụ "ngày nóng: gà rán + trà đào lift 1.9, ngày thường 1.3".

Đầu ra `association_rule`: `antecedent, consequent, support, confidence, lift, segment (all/hot/rain), window_end`.

## 3. Gợi ý cải tiến món

Mỗi tuần, với mỗi món có ≥ 10 lượt nhắc trong review:

- Tổng hợp khía cạnh tiêu cực nhiều nhất của món và các đoạn trích đại diện. Gom ý bằng embedding cộng phân cụm đơn giản (HDBSCAN hoặc k-means nhỏ) để thấy các ý lặp lại như "mặn", "ít sốt", "da không giòn".
- Với cụm khớp một mã vấn đề có trong sổ tay (file 17, mục 2.2), hành động và tham số lấy từ sổ tay; ví dụ "Giảm nước mắm trong sốt khoảng 10%: 14 lượt chê mặn trong 28 ngày [#1201, #1240]".
- Cụm không khớp mã nào (ý mới): LLM viết 1–3 gợi ý cải tiến, gắn nhãn "gợi ý mở, chưa có trong sổ tay"; nhóm xem định kỳ để bổ sung sổ tay.
- Kiểm tra bằng code: số lượt nhắc khớp với dữ liệu; review id hợp lệ.

## 3b. Thay món, thêm món theo xu hướng

Ma trận cho biết món nào yếu **trong quán**; xu hướng thị trường cho biết loại món nào đang lên **trong khu**. Kết hợp hai thứ thành gợi ý "thay món A bằng món B" có khoảng ước tính: **file 16, mục 1.4**. Món `Dog` thuộc loại đang nguội là ứng viên thay đầu tiên; món `Puzzle` thuộc loại đang lên thì nên đẩy hiển thị thay vì bỏ.

## 4. Đánh giá

| Thí nghiệm | Chỉ số |
|---|---|
| Ổn định của phân lớp | Tỷ lệ món đổi lớp giữa hai tuần liên tiếp khi không có sự kiện; càng thấp càng tốt |
| Phát hiện kịch bản | S2: món đặc trưng chuyển từ Star sang lớp thấp hơn sau tăng giá; S3: món bún bò có cảnh báo vị và gợi ý làm lại |
| Combo | Trong mô phỏng, chạy combo đề xuất so với combo ngẫu nhiên cùng mức giảm: lợi nhuận, giá trị đơn trung bình |
| Đánh giá chuyên gia | 2–3 người (ví dụ chủ quán quen) chấm 20 gợi ý theo thang 1–5: hợp lý, cụ thể, làm được |

## 5. Định nghĩa "xong"

- [ ] Ma trận cập nhật hằng ngày cho mọi quán, có biểu đồ 4 góc trên giao diện.
- [ ] Luật kết hợp và combo đề xuất có giá, có ΔProfit.
- [ ] Gợi ý cải tiến món có trích dẫn, qua kiểm tra bằng code.
- [ ] Bảng đánh giá ở file 11 đã điền.
