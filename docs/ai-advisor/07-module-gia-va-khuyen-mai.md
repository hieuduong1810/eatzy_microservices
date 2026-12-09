# 07 — Trục 3: Độ co giãn giá và đề xuất khuyến mãi theo thời tiết

**Mục tiêu:** cho chủ quán biết món nào nhạy giá. Đề xuất **khi nào, món nào, giảm bao nhiêu** để lợi nhuận kỳ vọng tăng, có tính tới thời tiết và dự báo nhu cầu. Đồng thời cảnh báo khi một khuyến mãi đang chạy làm lỗ.

> Phạm vi: chỉ đề xuất khuyến mãi theo **thời gian và nhóm món**, áp như nhau cho mọi khách. Không định giá riêng cho từng người. Không tự đổi giá niêm yết; đổi giá chỉ là lời khuyên kèm phân tích.

## 1. Ước lượng độ co giãn giá

### 1.1 Mô hình

Với món *i*, ngày *d*:

```
ln(q_id + 1) = α_i + ε_g(i) · ln(p_id / p_i^ref) + θ · promo_id + β · X_d + u_id
```

- `p_id` là giá thực trả trung bình (sau giảm). `p_i^ref` là giá trung vị 56 ngày.
- `X_d`: thứ, lễ, thời tiết, xu hướng (giống feature của module 06, không có lag).
- `α_i`: hiệu ứng cố định của món.
- `ε_g` theo nhóm món *g*, có **gộp từng phần (partial pooling)**: mô hình phân cấp (hierarchical). Món có biến động giá riêng thì có `ε_i` riêng, co về `ε_g` của nhóm.
- Cài đặt: `statsmodels` MixedLM (hiệu ứng ngẫu nhiên theo món cho độ dốc giá). Hoặc cách đơn giản hơn: hồi quy từng nhóm, rồi co bằng trung bình có trọng số theo phương sai (empirical Bayes). Chọn cách nào thì ghi rõ trong báo cáo.

### 1.2 Điều kiện để tin

- Món phải có ít nhất 2 mức giá khác nhau, mỗi mức ≥ 7 ngày, **hoặc** ≥ 2 đợt khuyến mãi. Nếu không thì dùng giá trị của nhóm và ghi "ước lượng theo nhóm".
- Báo **khoảng tin cậy 90%**. Nếu khoảng chứa 0 hoặc rộng hơn 1.5 đơn vị thì giao diện ghi "Chưa đủ dữ liệu để kết luận về giá món này".
- Cảnh báo nhiễu nội sinh: chủ quán hay giảm giá vào lúc ế, nên ước lượng có thể lệch. Thêm biến kiểm soát nhu cầu dự báo; trong mô phỏng thì đo độ lệch so với đáp án.

### 1.3 Đầu ra `elasticity_estimate`

`restaurant_id, dish_id, group, epsilon, ci_low, ci_high, n_price_levels, method, run_id`.

## 2. Bộ đề xuất khuyến mãi

### 2.1 Tập hành động ứng viên (mỗi ngày, cho 1–7 ngày tới)

| Loại | Tham số | Ví dụ |
|---|---|---|
| Giảm giá món | món, mức {5, 10, 15, 20, 25}%, khung giờ | Giảm 15% Trà đào 14–17h thứ Tư |
| Combo | 2–3 món (từ luật kết hợp ở module 08), giá combo | Gà sốt cay + Trà đào 59.000đ |
| Voucher đơn | % hoặc số tiền, đơn tối thiểu, số lượng | Giảm 20k cho đơn từ 120k, 100 lượt |
| Không làm gì | | Ngày mưa: nhu cầu đã cao, giữ giá |

### 2.2 Lợi nhuận kỳ vọng

Với hành động *a* trên tập món *S*, khung giờ *H*:

```
q_i(a)   = q_i^base · (p_i(a) / p_i)^ε_i · (1 + spill_i(a))      # q^base = P50 dự báo của module 06
ΔProfit  = Σ_{i∈S} [ q_i(a)·(p_i(a) − c_i) − q_i^base·(p_i − c_i) ]
         − cannibal(a)                                            # món khác trong quán bị giảm
         − cost_fixed(a)                                          # phí nền tảng, phí chạy voucher (nếu có)
```

- `spill`: hiệu ứng kéo thêm món đi kèm, lấy từ lift của luật kết hợp, có chặn trên.
- `cannibal`: ước lượng bằng tỷ trọng thay thế trong cùng danh mục (mặc định 30% phần tăng lấy từ món cùng danh mục).
- **Giới hạn năng lực:** nếu `q_i(a)` vượt `recommended_qty` hay công suất bếp thì cắt phần vượt; không đề xuất khuyến mãi ở khung giờ đã quá tải.
- **Bất định:** tính ΔProfit với ε ở hai đầu khoảng tin cậy. Chỉ đề xuất khi **cận dưới** vẫn ≥ 0 (thận trọng).

### 2.3 Quy tắc theo thời tiết

Các quy tắc này là hệ quả của mô hình ở trên, nhưng được ghi ra để giải thích cho chủ quán:

| Dự báo | Gợi ý thường gặp | Lý do |
|---|---|---|
| Mưa vừa, lớn giờ tối | **Không giảm giá** món nóng; tăng chuẩn bị; có thể giảm phí cho đơn sớm 16–17h để dàn tải | Nhu cầu đã tăng; giảm giá chỉ mất lãi |
| Nắng nóng ≥ 33°C buổi chiều | Combo đồ uống, happy hour 14–16h | Đồ uống co giãn mạnh, nhu cầu nền đang cao |
| Ngày dự báo thấp (đầu tuần, sau lễ, nghỉ học) | Giảm giá món biên lợi nhuận cao, co giãn mạnh | Lấp công suất thừa |
| Mát, lạnh | Đẩy món nước, lẩu; không cần giảm sâu | Nhu cầu tự nhiên tăng |
| Quán đang có cảnh báo review xấu | Ưu tiên sửa lỗi trước khuyến mãi | Khuyến mãi kéo thêm khách vào trải nghiệm tệ |
| Tối có trận bóng lớn (file 16) | Không giảm giá giờ trận; có thể chạy combo "xem bóng" đặt trước 18h | Nhu cầu đã tăng; đặt sớm giúp dàn tải bếp |
| Nguyên liệu sắp hết hạn, tồn dư (file 15) | Khuyến mãi món dùng nguyên liệu đó, mức giảm vừa đủ để bán hết | `c_o` của nguyên liệu sắp hỏng gần bằng giá vốn, nên giảm giá vẫn có lời so với đổ bỏ |
| Loại món đang lên trong khu (file 16) | Không cần giảm; đẩy hiển thị, combo | Nhu cầu đang tự tăng |

### 2.4 Ràng buộc kinh doanh (chủ quán cài đặt)

- Biên lợi nhuận sau giảm ≥ X% (mặc định 15%).
- Mức giảm tối đa (mặc định 25%).
- Tối đa N khuyến mãi đang chạy cùng lúc (mặc định 2), tối đa M mỗi tuần.
- Danh sách món không bao giờ giảm.

### 2.5 Đầu ra `promo_recommendation`

`type, dishes, discount, time_window, start, end, expected_extra_qty, expected_delta_profit (low/mid/high), reasons[], status (draft/approved/rejected/expired)`.

Khi duyệt, hệ thống tạo **voucher nháp** đúng cấu trúc `payment-service.Voucher`:

| Trường | Ví dụ |
|---|---|
| `code` | `ADV-TRA-1210` |
| `discountType` | `PERCENT` (kiểm tra giá trị enum thực tế trong payment-service) |
| `discountValue` | 15 |
| `minOrderValue`, `maxDiscountAmount` | 0, 15.000 |
| `startDate`, `endDate` | khung giờ đề xuất |
| `totalQuantity` | ước lượng từ `expected_extra_qty × 1.3` |
| `restaurantIds` | [quán] |

| `status`, `createdBy` | `DRAFT`, `AI_SUGGESTED` (sau thay đổi P1, file 14) |
| `applicableDishIds` | [330] — giảm tính trên món |
| `timeWindows` | `[{"dow":[2,3,4],"from":"14:00","to":"16:00"}]` |
| `comboDishIds`, `comboPrice` | với đề xuất combo (file 08) |

> Voucher hiện áp theo **đơn**, không theo món. Thay đổi **P1 ở file 14** thêm voucher theo món, khung giờ và combo; đó là việc của tuần 10. Nếu không kịp thì đề xuất món được trình bày dạng "voucher cho đơn có món X" và ghi vào hạn chế.

## 3. Theo dõi khuyến mãi đang chạy

- Mỗi ngày so số bán thực tế với **P50 dự báo không có khuyến mãi** (counterfactual từ mô hình).
- Uplift ước tính = thực tế − counterfactual; lợi nhuận tăng thêm = uplift × biên − phần giảm cho khách vốn đã mua.
- Nếu 3 ngày liên tiếp lợi nhuận tăng thêm < 0 thì đề xuất dừng.

## 4. Đánh giá

| Thí nghiệm | Cách làm | Chỉ số |
|---|---|---|
| Độ chính xác ε | So `epsilon` ước lượng với ε thật của mô phỏng | MAE, tỷ lệ khoảng tin cậy chứa giá trị thật, theo số mức giá đã có |
| Lợi ích đề xuất | Mô phỏng phản thực tế 4 tuần: (a) không khuyến mãi, (b) khuyến mãi ngẫu nhiên cùng ngân sách, (c) quy tắc đơn giản "giảm 10% ngày ế", (d) Advisor, (e) oracle biết ε thật | Lợi nhuận, doanh thu, regret = lợi nhuận(oracle) − lợi nhuận(chính sách) |
| Đúng với thời tiết | Tỷ lệ đề xuất "không giảm giá" vào ngày mưa lớn so với ngày thường | Tỷ lệ, kiểm tra hợp lý |
| Kịch bản S2, S7 | Hệ thống có phát hiện món bị tăng giá mất đơn (S2), combo có lời (S7) không | Đúng hay sai, số ngày trễ |

## 5. Định nghĩa "xong"

- [ ] `elasticity_estimate` cho mọi món, có khoảng tin cậy và cờ đủ hay không đủ dữ liệu.
- [ ] `promo_recommendation` sinh hằng ngày, tuân thủ ràng buộc.
- [ ] Duyệt đề xuất thì tạo được voucher nháp trong payment-service.
- [ ] Theo dõi khuyến mãi đang chạy, có đề xuất dừng.
- [ ] Bảng đánh giá ở file 11 đã điền.
