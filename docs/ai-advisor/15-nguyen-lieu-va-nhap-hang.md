# 15 — Nguyên liệu và nhập hàng: "Mai nên nhập gì, bao nhiêu?"

File 06 trả lời *nên làm bao nhiêu phần mỗi món*. File này đi tiếp một bước, xuống tầng **nguyên liệu**:

1. **Ngày mai (và tối nay) cần nhập thêm nguyên liệu gì, bao nhiêu, đặt trước mấy giờ?**
2. **Nguyên liệu nào sắp hết** theo tồn lý thuyết?
3. **Hao hụt bao nhiêu?** So tồn lý thuyết với tồn kiểm kê; cảnh báo khi lệch bất thường.

Ví dụ thông điệp đích (đúng tinh thần yêu cầu của đề tài):

> **Tối nay (Thứ Bảy 12/12) dự báo 96 đơn từ 17h, cao hơn thường lệ 31%** (có trận Ngoại hạng Anh 19:30 và mưa nhẹ sau 18h).
> - Vỏ bánh pizza: cần khoảng 58 cái tối nay, đang còn 31 → **đặt thêm 30 cái (3 xấp) trước 15:00** với NCC Bánh Phúc Lộc.
> - Phô mai mozzarella: đủ đến trưa mai; **đặt 2kg cho ngày mai** trước 20:00.
> - **17–21h nên có 4 người đóng gói** (lịch hiện tại: 2).

Mọi con số do code tính. LLM chỉ viết lại câu cho tự nhiên (giai đoạn 2), và code đối chiếu số.

## 1. Dữ liệu cần có

Bảng và API ở file 14, mục R2. Tóm tắt nghiệp vụ:

| Khái niệm | Ví dụ | Ai nhập |
|---|---|---|
| Nguyên liệu | Ức gà (g), vỏ bánh (cái), sốt cay (ml), ly nhựa 500ml (cái) | Chủ quán, một lần |
| Định mức (BOM) | 1 phần Gà sốt cay = 180g ức gà + 40ml sốt + 1 hộp + 1 túi sốt, hao hụt chế biến 5% | Chủ quán, một lần mỗi món |
| Nhà cung cấp | Lead time 1 ngày, chốt đơn trước 15:00, bán theo xấp 10 cái | Chủ quán |
| Nhập hàng | 12/12 nhập 50 vỏ bánh, 4.500đ/cái | Mỗi lần nhập |
| Kiểm kê | Chủ nhật đếm thực tế: còn 3,2kg ức gà | Hằng tuần (khuyến nghị) |
| Hủy | Đổ 0,8kg rau hết hạn | Khi xảy ra |
| Tiêu hao | Tự động: món bán × định mức | Hệ thống, khi đơn `DELIVERED` |

**Giảm công nhập liệu** (quan trọng cho tính thực tế):

- Thư viện định mức mẫu cho 8 loại món (file `templates/bom/*.yaml`). Chủ quán chọn món mẫu gần nhất rồi sửa số.
- Nhập hàng nhanh: chụp hóa đơn (mở rộng, không bắt buộc) hoặc chọn từ "lần nhập trước".
- Nguyên liệu không khai định mức thì không tính, không báo lỗi. Hệ thống chỉ ghi "chưa theo dõi".

### Chọn nguyên liệu để theo dõi

Không cần theo dõi mọi thứ. Đề xuất cho chủ quán theo quy tắc **ABC**: xếp nguyên liệu theo giá trị tiêu hao 28 ngày; nhóm A (80% giá trị) và mọi nguyên liệu dễ hỏng (`shelfLifeDays ≤ 3`) là bắt buộc theo dõi. Thường chỉ 8–15 nguyên liệu mỗi quán.

## 2. Tồn lý thuyết và hao hụt

```
onHand_theory(t) = tồn kiểm kê gần nhất
                 + Σ nhập (RECEIPT) sau mốc đó
                 − Σ tiêu hao (CONSUMPTION) sau mốc đó
                 − Σ hủy (WASTE) sau mốc đó
```

Khi có kiểm kê mới:

```
variance      = actual − onHand_theory        (âm: hao hụt chưa giải thích)
variance_rate = −variance / Σ tiêu hao trong kỳ
```

Cảnh báo `INGREDIENT_VARIANCE` khi `variance_rate` > max(5%, P90 lịch sử của chính nguyên liệu đó) **và** giá trị chênh lệch > 100.000đ. Thông điệp gợi ý nguyên nhân cần kiểm tra (định mức sai, hủy không ghi, cân sai, thất thoát), **không kết luận** nguyên nhân.

Sau mỗi kiểm kê, đề xuất **hiệu chỉnh định mức** nếu lệch có hệ thống ≥ 3 lần liên tiếp cùng chiều: `qtyPerPortion_new = qtyPerPortion × (1 + mean_variance_rate)`. Đây là đề xuất chờ duyệt, không tự sửa.

## 3. Nhu cầu nguyên liệu có phân phối, không chỉ một con số

Nhu cầu nguyên liệu i trong khoảng thời gian T:

```
D_i(T) = Σ_món  Q_món(T) × định_mức(món, i) × (1 + wastePct)
```

`Q_món` là biến ngẫu nhiên, có dự báo phân vị từ file 06. Các món **tương quan với nhau** (trời mưa thì cả quán cùng tăng). Cộng các P90 của từng món sẽ ra con số quá cao. Vì thế dùng **mô phỏng Monte Carlo có tương quan**:

1. Với mỗi món, dựng hàm phân phối ngược từ P10–P90 (nội suy tuyến tính, đuôi ngoại suy có chặn như file 06).
2. Ước lượng ma trận tương quan của phần dư dự báo giữa các món trong quán (dữ liệu backtest 8 tuần), co về một ma trận "một yếu tố chung" (shrinkage Ledoit–Wolf, hoặc đơn giản ρ chung = trung bình tương quan) để ổn định.
3. Sinh N = 2.000 mẫu bằng **Gaussian copula**: z ~ N(0, Σ), u = Φ(z), q_món = F⁻¹_món(u_món).
4. Mỗi mẫu tính D_i. Lấy các phân vị của D_i.

Thư viện: `numpy`, `scipy.stats.norm`. Chạy dưới 1 giây cho 30 món × 15 nguyên liệu.

So sánh trong báo cáo: copula so với cộng thẳng P50 và cộng thẳng P90. Đây là một thí nghiệm nhỏ nhưng dễ hiểu.

## 4. Chính sách đặt hàng

Mô hình **xem xét định kỳ, đặt đến mức S** (periodic review, order-up-to), phổ biến trong quản trị kho:

```
L   = lead time của nhà cung cấp (ngày)
R   = chu kỳ đặt (thường 1 ngày cho đồ tươi, 3–7 ngày cho đồ khô)
S   = phân vị τ của D_i trong (L + R) ngày tới
đặt = max(0, S − onHand_theory − onOrder)
```

- **Mức phục vụ τ:**
  - Đồ tươi (`shelfLifeDays ≤ 3`): τ theo newsvendor ở tầng nguyên liệu, `c_u` = lãi mất bình quân trên đơn vị nguyên liệu (trọng số theo món dùng nó), `c_o` = `unitCost`.
  - Đồ khô, bao bì: τ = 0,95 (thiếu thì mất đơn, thừa thì không hỏng).
  - Chủ quán chỉnh được trong Cài đặt.
- **Ràng buộc:**
  - làm tròn lên theo `packSize`, không dưới `minOrderQty`;
  - **hạn dùng:** `onHand + đặt ≤ P50 tiêu hao trong shelfLifeDays`, để không nhập nhiều hơn mức dùng kịp trước khi hỏng. Nếu ràng buộc này chặn mức S thì ghi rõ "chấp nhận rủi ro thiếu, vì nhập thêm sẽ hỏng";
  - **giờ chốt đơn:** nếu đã qua `orderCutoffTime` thì đơn này chỉ về sau L+1 ngày; tính lại và ghi chú.
- **Gộp theo nhà cung cấp:** đầu ra nhóm theo NCC, mỗi NCC một danh sách, kèm tổng tiền ước tính.

### Ví dụ tính tay (đưa vào báo cáo)

Vỏ bánh pizza: lead time 1 ngày, R = 1, xấp 10 cái, hạn dùng 3 ngày, tồn 31, đang đặt 0.

| Bước | Giá trị |
|---|---|
| D trong 2 ngày tới (Monte Carlo): P50 / P80 / P95 | 74 / 86 / 97 |
| c_u = lãi mất bình quân / cái vỏ | 52.000đ |
| c_o = giá vỏ | 4.500đ |
| τ = 52.000 / 56.500 | 0,92 |
| S = P92 | 93 |
| Đặt = 93 − 31 − 0 = 62 → làm tròn xấp 10 | **70** |
| Kiểm tra hạn dùng: P50 trong 3 ngày = 108 ≥ 31 + 70 | đạt |

## 5. Dự báo cập nhật trong ngày ("tối nay")

Ví dụ của đề tài nói "dự báo **tối nay** đơn hàng tăng 30%". Bản tin 6:00 chưa đủ, nên thêm job **14:00** (và 10:00 cho quán bán trưa):

1. Lấy dự báo thời tiết mới nhất, sự kiện trong tối (file 16).
2. Chạy lại M3 cho phần còn lại của ngày.
3. Hiệu chỉnh theo thực tế buổi sáng: `k = (đơn thực tế đến giờ + 5) / (đơn dự báo đến giờ + 5)`, co về 1 bằng `k* = 1 + w × (k − 1)`, với `w = n / (n + 20)` (n = số đơn đã có). Nhân phần còn lại với `k*`.
4. So với kế hoạch buổi sáng. Nếu tăng > 15% hoặc lệch đủ làm đổi số người hay số nguyên liệu cần đặt, thì gửi thông báo "Tối nay" và cập nhật `purchase_recommendation`, `staffing_recommendation`.

Đánh giá riêng: WAPE của dự báo buổi tối lúc 6:00 so với lúc 14:00.

## 6. Đầu ra

`purchase_recommendation` (trong `eatzy_ai_db`):

| Cột | Ví dụ |
|---|---|
| `restaurant_id`, `ingredient_id`, `supplier_id` | 9, 41, 3 |
| `generated_at`, `run_kind` | 2026-12-12 14:00, `INTRADAY` |
| `need_p50`, `need_p_tau`, `tau` | 74, 93, 0.92 |
| `on_hand_theory`, `on_order` | 31, 0 |
| `order_qty`, `order_unit`, `est_cost` | 70, cái, 315000 |
| `order_by` | 2026-12-12 15:00 |
| `constraint_notes` | `["làm tròn xấp 10"]` |
| `drivers` | `["trận EPL 19:30 (+18%)", "mưa sau 18h (+9%)"]` |
| `confidence` | high / medium / low |

Hành động mới `CREATE_PURCHASE_LIST` (thêm vào file 09, mục 6):

- Chủ quán duyệt → hệ thống tạo `PurchaseOrder` nháp (gộp theo NCC), xuất văn bản sẵn để dán Zalo hoặc gọi điện, và ghi `onOrder`.
- Khi hàng về, chủ quán bấm "Đã nhận" → tạo `RECEIPT` với số thực nhận.
- Không tự gửi tin cho nhà cung cấp.

Cảnh báo `INGREDIENT_LOW` khi `onHand_theory` < P50 tiêu hao đến lần nhập kế tiếp có thể về.

## 7. Mô phỏng phải có gì (bổ sung file 03)

- Định mức cho **tất cả 15 quán** (5–12 nguyên liệu mỗi quán), từ thư viện mẫu, có nhiễu ±10% so với định mức "thật" ẩn (để có chênh lệch kiểm kê).
- NCC: 1–3 mỗi quán, lead time 0–2 ngày, giờ chốt khác nhau.
- Hành vi nhập hàng "cách cũ" của chủ quán: đặt đến mức cố định (par level) = TB 7 ngày tiêu hao × 1,3; có ngày quên đặt (xác suất 5%).
- Kiểm kê mỗi Chủ nhật, có sai số đếm ±3%.
- Hủy hàng khi quá hạn.
- **S9 – Thất thoát nguyên liệu:** quán Gà rán A từ 23/11, ức gà mất thêm 8% ngoài định mức. Đáp án: cảnh báo hao hụt ở kỳ kiểm kê 29/11 hoặc 06/12.

## 8. Đánh giá

| Thí nghiệm | Cách | Chỉ số |
|---|---|---|
| E-ING-1: chính sách nhập | Phát lại 4 tuần cuối với nhu cầu thật của mô phỏng: (a) par level của chủ quán, (b) S theo P50 cộng thẳng, (c) S theo copula, τ tối ưu | Số ngày thiếu nguyên liệu, số đơn mất vì thiếu, giá trị hủy, tồn kho bình quân, tổng chi phí |
| E-ING-2: copula | So phân vị D_i từ copula với cộng thẳng; đo coverage 80% của D_i thực tế | Coverage, pinball |
| E-ING-3: hao hụt | Có phát hiện S9 không, sau mấy kỳ kiểm kê; số cảnh báo sai trên các quán khác | Độ trễ phát hiện, false positive |
| E-ING-4: dự báo trong ngày | WAPE dự báo buổi tối lúc 6:00 và 14:00 | WAPE, bias |

## 9. Định nghĩa "xong"

- [ ] Bảng, API kho nguyên liệu ở restaurant-service chạy; trừ kho tự động theo `DELIVERED`, idempotent.
- [ ] Màn hình Kho nguyên liệu: danh sách, nhập hàng, kiểm kê, hủy, chênh lệch.
- [ ] Mô phỏng sinh đủ định mức, nhập hàng, kiểm kê từ 01/09.
- [ ] `purchase_recommendation` sinh lúc 6:00 và 14:00; cảnh báo `INGREDIENT_LOW`, `INGREDIENT_VARIANCE`.
- [ ] Hành động `CREATE_PURCHASE_LIST` duyệt và theo dõi được đến khi nhận hàng.
- [ ] E-ING-1 đến E-ING-4 đã chạy, kết quả ở file 11.
