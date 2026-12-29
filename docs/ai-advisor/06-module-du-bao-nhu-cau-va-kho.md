# 06 — Trục 2: Dự báo nhu cầu theo thời tiết, đề xuất chuẩn bị món và nhân sự

Đây là module "ăn tiền" nhất. Nó trả lời ba câu hỏi chủ quán hỏi mỗi sáng:

1. **Hôm nay và vài ngày tới mỗi món bán được bao nhiêu phần?** (kèm khoảng dao động)
2. **Nên chuẩn bị bao nhiêu phần?** Đây là cân bằng giữa mất đơn khi thiếu và đổ bỏ khi thừa.
3. **Giờ nào cần thêm người?** Ví dụ chiều mưa thì đơn dồn, cần thêm người đóng gói.

## 1. Khái niệm quan trọng: doanh số khác nhu cầu

Khi món hết hàng lúc 18h, số bán của ngày đó **thấp hơn** nhu cầu thật. Nếu huấn luyện thẳng trên doanh số, mô hình học rằng "món này bán ít", rồi đề xuất chuẩn bị ít, rồi lại hết hàng: một vòng luẩn quẩn.

Cách xử lý (gọi là **unconstraining demand**):

- `dish_stock_snapshot` (dữ liệu mô phỏng) và `dish_sold_out` (khách thật) cho biết thời điểm món về 0. Gọi *s* là tỷ lệ nhu cầu của ngày đã "đi qua" trước lúc hết, tính theo đường cong giờ của món (học từ những ngày không hết hàng).
- Nhu cầu ước lượng: `demand_hat = sold / max(s, 0.3)`, kèm cờ `censored = 1`.
- Mô hình huấn luyện trên `demand_hat`, có thêm feature `censored`. Khi đánh giá thì báo cả hai: sai số so với doanh số và so với nhu cầu thật (`sim_lost_demand`, chỉ trong mô phỏng).

## 2. Dữ liệu đầu vào

### 2.1 `fact_dish_daily` (một dòng mỗi món mỗi ngày)

| Cột | Ý nghĩa |
|---|---|
| `restaurant_id`, `dish_id`, `biz_date` | khóa |
| `qty_sold`, `revenue`, `avg_price` | từ `order_item` của đơn `DELIVERED` |
| `qty_rejected` | trong đơn bị `REJECTED` |
| `list_price` | giá niêm yết trong ngày |
| `promo_depth` | mức giảm trung bình áp lên món (voucher, happy hour) |
| `open_qty`, `sold_out_at`, `close_qty` | từ `dish_stock_snapshot` |
| `censored`, `demand_hat` | mục 1 |
| `is_open`, `open_hours` | quán có mở cửa, số giờ mở trong ngày (giờ mở cửa có cấu trúc, file 14 R3) |
| `qty_rejected_oos` | số phần trong đơn bị từ chối vì hết món (O3); tín hiệu nhu cầu bị che |

### 2.2 Thời tiết: dùng dự báo, không dùng thời tiết thực tế

Lúc 5h sáng ra quyết định thì chưa biết chiều nay **thật sự** mưa bao nhiêu, chỉ biết **dự báo**. Nếu huấn luyện bằng thời tiết thực tế rồi dự đoán bằng dự báo, mô hình sẽ đánh giá quá cao vai trò thời tiết. Đây là lỗi rò rỉ thông tin (data leakage) phổ biến.

- **Huấn luyện:** dùng Open-Meteo **Historical Forecast API** (dự báo đã phát hành trong quá khứ), lấy bản phát hành gần 5h sáng của ngày cần dự báo. Với ngày D+k thì lấy bản phát hành k ngày trước.
- **Dự báo:** dùng `weather_forecast_snapshot` mới nhất.
- **Thí nghiệm phụ:** huấn luyện bằng thời tiết thực tế để cho thấy chênh lệch. Đây là một điểm thú vị để viết trong báo cáo.

Biến thời tiết theo ngày và theo khung giờ:

| Feature | Cách tính |
|---|---|
| `rain_mm_lunch`, `rain_mm_evening` | tổng lượng mưa dự báo 10–14h và 16–21h |
| `rain_prob_evening` | xác suất mưa lớn nhất 16–21h |
| `apparent_temp_max`, `apparent_temp_lunch` | nhiệt độ cảm nhận |
| `is_hot` | nhiệt độ cảm nhận max ≥ 33°C |
| `is_cool` | max ≤ 26°C |
| `rain_x_affinity` | `rain_mm_evening × weather_affinity_rain` của món (tương tác) |

### 2.3 Lịch

`dow`, `is_weekend`, `is_holiday`, `holiday_type`, `days_to_holiday`, `is_payday_window` (ngày 1–5 và 25–31), `exam_week`, `semester_break`, `lunar_day` (rằm, mùng 1), `special_day` (20/10, 20/11, 24/12).

**Sự kiện** (file 16, mục 2): `event_in_window_lunch`, `event_in_window_evening`, `event_importance_max`, `event_type`, tương tác với độ nhạy sự kiện của nhóm món. Theo khung giờ thì thêm `minutes_to_event`.

**Xu hướng thị trường** (file 16, mục 1): `type_share_trend_4w` của loại món (tốc độ tăng tỷ trọng trong khu, tính đến mốc T).

### 2.4 Đặc trưng lịch sử (không rò rỉ)

Với dự báo cho ngày D từ mốc ngày T (T < D):

- `lag_k` = nhu cầu ngày D−k, chỉ dùng khi D−k ≤ T. Với tầm xa h = D − T thì k ≥ h. Mỗi tầm dự báo huấn luyện một bộ lag riêng, hoặc dùng "direct strategy" với cột `horizon`.
- `rm7`, `rm28`: trung bình trượt tính đến T.
- `same_dow_mean_4`: trung bình 4 ngày cùng thứ gần nhất tính đến T.
- `dish_share_28`: tỷ trọng món trong quán.
- `price_ratio` = `list_price / median_price_56d`; `promo_depth`.
- `rating_14d`, `neg_rate_taste_14d`, `neg_rate_packaging_14d`, lấy từ module 05. Feature này nối review với dự báo.
- `dish_id` và `restaurant_id` dạng categorical; `category`, `perishability`, `weather_affinity_*`.

## 3. Mô hình

| Mã | Mô hình | Vai trò |
|---|---|---|
| M0 | Seasonal naive: nhu cầu cùng thứ tuần trước | Baseline bắt buộc |
| M1 | Trung bình 4 ngày cùng thứ | Baseline giống cách chủ quán nghĩ |
| M2 | LightGBM toàn cục, **không** có thời tiết | Đo giá trị của thời tiết (CH1) |
| M3 | LightGBM toàn cục, **có** dự báo thời tiết | Mô hình chính |
| M4 | M3 huấn luyện bằng thời tiết thực tế | Thí nghiệm rò rỉ (mục 2.2) |

### M3 chi tiết

- Mục tiêu: `demand_hat`, biến đổi `log1p` (hoặc dùng `objective="tweedie"` cho dữ liệu đếm, so cả hai).
- Phân vị: huấn luyện 9 mô hình `objective="quantile"` với α ∈ {0.1, 0.2, …, 0.9}. Sau đó **sắp xếp lại** để các phân vị không cắt nhau.
- Tầm dự báo: 1–7 ngày, kiểu direct strategy (cột `horizon`).
- Tham số khởi đầu: `num_leaves=31, learning_rate=0.05, n_estimators≈800 (early stopping), min_data_in_leaf=30, feature_fraction=0.8, bagging_fraction=0.8, lambda_l2=1`.
- Hiệu chỉnh khoảng: trên tập validation, đo tỷ lệ phủ của [P10, P90]. Nếu lệch 80% thì giãn bằng **conformal prediction** (cộng phần dư phân vị). Ghi rõ phương pháp trong báo cáo.
- Giải thích: SHAP trên mẫu, lưu 3 yếu tố đóng góp lớn nhất cho mỗi dự báo (ví dụ "mưa tối +18%, thứ Bảy +12%, đang khuyến mãi +6%"). Giao diện và agent dùng thông tin này để giải thích.

### Dự báo theo giờ cho cả quán (phục vụ nhân sự)

- Mục tiêu: số đơn mỗi giờ của quán (`fact_restaurant_hourly`).
- Cách làm: dự báo tổng đơn của ngày bằng M3 ở mức quán, nhân với đường cong theo giờ có điều chỉnh mưa. Đường cong học từ lịch sử, tách hai trường hợp "giờ có mưa" và "giờ không mưa".
- So với LightGBM theo giờ trực tiếp; chọn cách tốt hơn theo WAPE.

## 4. Đề xuất số phần chuẩn bị (newsvendor)

Với món dễ hỏng, phần dư cuối ngày mất gần hết giá trị. Đây đúng là **bài toán người bán báo (newsvendor)**.

```
c_u = giá bán − giá vốn             # thiệt hại khi thiếu 1 phần (mất lãi; chưa tính mất uy tín)
c_o = giá vốn × (1 − salvage_rate)   # thiệt hại khi thừa 1 phần
τ*  = c_u / (c_u + c_o)              # tỷ lệ phục vụ tối ưu
q*  = F⁻¹(τ*)                        # phân vị τ* của phân phối nhu cầu ngày mai
```

- Lấy `F⁻¹(τ*)` bằng nội suy tuyến tính giữa các phân vị P10–P90. Ngoài khoảng đó thì ngoại suy có chặn.
- Ví dụ: Gà sốt cay giá 45.000đ, giá vốn 17.000đ, salvage 0 cho c_u = 28.000, c_o = 17.000, τ* = 0.62. Nên chuẩn bị bằng P62 của dự báo.
- **Phạt mất khách:** chủ quán có thể chọn mức "ưu tiên không hết hàng" (thấp, vừa, cao). Mức này cộng 0 / 5.000 / 15.000đ vào c_u.
- **Ràng buộc:**
  - làm tròn theo bội số mẻ nấu (`batch_size`, mặc định 1);
  - không vượt công suất bếp (`max_daily_qty`);
  - món `LOW perishability` thì tính thêm tồn hôm trước.
- **Món ít dữ liệu** (< 21 ngày bán) thì dùng phân phối của nhóm món, nhân tỷ trọng; đánh dấu "độ tin cậy thấp".

Đầu ra `prep_recommendation`:

| Cột | Ví dụ |
|---|---|
| `dish_id`, `biz_date` | 301, 2026-12-10 |
| `p10`, `p50`, `p90` | 38, 52, 71 |
| `tau`, `recommended_qty` | 0.62, 56 |
| `baseline_qty` | 49 (cách cũ: TB 7 ngày × 1.1) |
| `expected_cost_rec`, `expected_cost_base` | chi phí kỳ vọng của hai cách |
| `drivers` | `["mưa tối 8mm (+15%)", "thứ Năm (−3%)"]` |
| `confidence` | high / medium / low |

### Cảnh báo trong ngày

Mỗi 15 phút, so `available_qty` hiện tại với **nhu cầu còn lại** của ngày (P50 × phần còn lại của đường cong giờ). Nếu tồn hiện tại nhỏ hơn P50 còn lại và còn ít nhất 2 giờ bán thì cảnh báo "Gà sốt cay có thể hết lúc khoảng 18:40, nên làm thêm 12 phần". Cảnh báo này cũng là một `action_proposal` loại `ADJUST_STOCK` (file 09).

### Dự báo cập nhật trong ngày và nguyên liệu

- Dự báo phần còn lại của ngày lúc 10:00 và 14:00 (thông báo "tối nay"): file 15, mục 5.
- Từ số phần món xuống nguyên liệu, danh sách nhập hàng, hao hụt: **file 15** (đã là phần chính, không còn là mở rộng).

## 5. Đề xuất nhân sự theo giờ

```
tải_bếp(h)    = Σ_món P80(h, món) × thời_gian_chế_biến(món)   (phút)
nhân_bếp(h)   = ceil(tải_bếp(h) / (60 × 0.75))
nhân_gói(h)   = ceil(P80_đơn(h) × 1.5 phút / (60 × 0.75))
```

- Hệ số 0.75 là mức sử dụng mục tiêu (không ai làm liên tục 100%). Dùng P80 để đủ người trong phần lớn trường hợp.
- Thời gian chế biến mỗi món ước lượng từ `preparingAt → READY` (dữ liệu mô phỏng có sẵn) hoặc do chủ quán nhập.
- Đầu ra: bảng ca theo giờ, so với ca nhân viên đã khai báo (`StaffShift`, file 14 R4) theo từng vai trò (bếp, đóng gói); tô đỏ giờ thiếu người, tô vàng giờ thừa người. Ghép các giờ liên tiếp thành ca gợi ý.
- Giờ thừa người kéo dài nhiều tuần là đầu vào cho phân tích giờ mở cửa (file 16, mục 3).

## 6. Thông điệp cho chủ quán (ví dụ)

> **Thứ Năm 10/12 — dự báo 214 đơn (khoảng 180–252), cao hơn thứ Năm thường 14%.**
> Mưa vừa dự kiến 17–20h (xác suất 80%): đơn tối +22%, giao chậm hơn khoảng 10 phút.
> - Chuẩn bị **Gà sốt cay 56 phần** (thường làm 49). Hôm qua hết lúc 19:10.
> - Trà đào giảm còn **30 phần**, trời mát hơn hôm qua.
> - **17–20h cần 3 người đóng gói** (đang có 2).

Mọi con số trong thông điệp được sinh từ bảng dữ liệu bằng template. Ở giai đoạn 2, LLM chỉ viết lại cho tự nhiên, và code đối chiếu lại các con số.

## 7. Đánh giá

### 7.1 Backtest (rolling origin)

- Mốc huấn luyện: mỗi Chủ nhật từ 18/10/2026 đến hết dữ liệu. Huấn luyện trên dữ liệu trước mốc, dự báo 1–7 ngày sau.
- Chỉ số cho từng mô hình M0–M4, theo nhóm món và theo tầm dự báo:

| Chỉ số | Công thức | Ghi chú |
|---|---|---|
| WAPE | Σ\|y − ŷ\| / Σ y | chỉ số chính, dễ hiểu |
| MASE | MAE / MAE(seasonal naive trên tập train) | < 1 nghĩa là thắng baseline |
| Pinball loss | trung bình qua các phân vị | đánh giá cả phân phối |
| Coverage 80% | tỷ lệ y ∈ [P10, P90] | mục tiêu khoảng 0.8 |
| Bias | Σ(ŷ − y) / Σ y | dự báo thừa hay thiếu |

- Báo riêng: ngày mưa, ngày nóng, ngày lễ, ngày có khuyến mãi. CH1 trả lời ở đây (M3 so với M2).

### 7.2 Đánh giá theo chi phí (chỉ làm được nhờ mô phỏng)

Phát lại 4 tuần cuối với **nhu cầu thật** của mô phỏng, áp từng chính sách chuẩn bị:

| Chính sách | Mô tả |
|---|---|
| P0 | Chủ quán: TB 7 ngày × 1.1 |
| P1 | q = P50 của M3 |
| P2 | Newsvendor trên M2 (không thời tiết) |
| P3 | Newsvendor trên M3 |
| P* | Oracle: biết trước nhu cầu (cận dưới chi phí) |

Báo: chi phí thừa, chi phí thiếu (lãi mất), tỷ lệ phục vụ (fill rate), số lần hết hàng, số phần đổ bỏ, và **% chi phí giảm so với P0**. Đây là câu trả lời cho CH2.

## 8. Định nghĩa "xong"

- [ ] `fact_dish_daily` đầy đủ từ 01/09, có `demand_hat` và `censored`.
- [ ] Lưu được snapshot dự báo thời tiết hằng ngày; dữ liệu historical forecast đã tải cho giai đoạn lịch sử.
- [ ] M0–M4 chạy trong backtest; bảng kết quả ở file 11 đã điền.
- [ ] `prep_recommendation` và `staffing_recommendation` sinh lúc 5h mỗi ngày.
- [ ] Cảnh báo sắp hết món chạy mỗi 15 phút.
- [ ] Đánh giá chi phí P0–P3 và P* đã chạy.
- [ ] Màn hình "Dự báo và chuẩn bị" hiển thị đúng (file 10).
