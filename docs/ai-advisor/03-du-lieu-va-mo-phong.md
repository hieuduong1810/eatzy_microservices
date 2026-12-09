# 03 — Dữ liệu: nguồn thật, bộ mô phỏng từ 01/09/2026, và cách nạp vào CSDL

Đây là phần quyết định chất lượng của cả đề tài. Mô hình dự báo, độ co giãn giá và hệ agent chỉ tốt khi dữ liệu có **quy luật thật bên trong**: có tác động của mưa, nắng, lễ, giá; có sự cố; có hết hàng. Dữ liệu rải ngẫu nhiên không có những thứ đó. Vì vậy dữ liệu được **sinh ra từ một mô hình** chứ không rải ngẫu nhiên.

## 1. Tổng quan nguồn dữ liệu

| Loại | Nguồn | Thật hay mô phỏng | Ghi chú |
|---|---|---|---|
| Thời tiết theo giờ, 01/09/2026 → hôm qua | Open-Meteo Historical Weather API (`archive-api.open-meteo.com/v1/archive`) | **Thật** | Đã chạy thử, có số liệu 01/09/2026 cho tọa độ 10.87, 106.80 |
| Dự báo thời tiết đã phát hành trong quá khứ | Open-Meteo Historical Forecast API (`historical-forecast-api.open-meteo.com/v1/forecast`) | **Thật** | Dùng để huấn luyện bằng *dự báo* chứ không bằng *thời tiết thực tế*, tránh rò rỉ thông tin (xem file 06) |
| Dự báo 16 ngày tới | Open-Meteo Forecast API (`api.open-meteo.com/v1/forecast`) | **Thật** | Không cần API key; cần ghi nguồn (CC BY 4.0) và dùng phi thương mại |
| Ngày lễ Việt Nam | Nager.Date (`date.nager.at/api/v3/PublicHolidays/{năm}/VN`) cùng một file bổ sung tự viết | **Thật** | Nager.Date có lễ cố định. Tết âm lịch và các ngày "có ảnh hưởng nhưng không nghỉ" (20/10, 20/11, Giáng sinh) thì tự khai báo |
| Lịch học, thi của khu làng đại học | File cấu hình tự khai báo, dựa trên lịch năm học công khai | Gần thật | Ghi rõ là ước lượng |
| Quán, món, giá, giá vốn | Bộ mô phỏng, theo cấu hình tham khảo mặt bằng giá thực tế | Mô phỏng | Tên quán là **tên hư cấu** |
| Khách hàng, đơn hàng, tài xế | Bộ mô phỏng | Mô phỏng | |
| Văn bản đánh giá | LLM sinh có điều kiện, cộng mẫu từ bộ dữ liệu công khai nếu giấy phép cho phép | Mô phỏng | Xem mục 5 |
| Tập nhãn vàng để đo trích xuất | VLSP 2018 ABSA (miền nhà hàng) và 400 review do nhóm tự gán nhãn | **Thật** (người viết, người gán) | Cần đọc điều khoản sử dụng VLSP trước khi dùng |

### Vì sao không cào Google Maps hay ShopeeFood

- Điều khoản dịch vụ của Google Maps cấm thu thập tự động và lưu trữ nội dung. Đánh giá trên đó thuộc về người viết, kèm tên và ảnh của họ, tức là dữ liệu cá nhân của người khác. Đề tài nộp cho trường nên phần nguồn dữ liệu phải sạch.
- Dữ liệu cào về cũng không khớp với hệ thống: không có đơn hàng, giá, tồn món tương ứng, nên không dùng được cho dự báo hay định giá.
- Nếu cần dữ liệu Google một cách hợp lệ, có thể dùng **Google Places API (New)**. Đây là API chính thức nhưng mỗi địa điểm chỉ trả tối đa 5 đánh giá và có điều kiện lưu trữ; chỉ nên dùng để **tham khảo văn phong**, không nạp hàng loạt.
- Mô phỏng có đáp án lại cho phép đánh giá mà dữ liệu cào không cho phép (mục 9).

## 2. Thời gian

- **Giai đoạn lịch sử:** 01/09/2026 00:00 → 23:59 của ngày trước ngày chạy lần đầu (khoảng 100 ngày nếu chạy giữa tháng 12).
- **Giai đoạn tiếp diễn:** mỗi đêm lúc 00:30, job `sim-daily` mô phỏng ngày hôm qua và ghi tiếp, nên dữ liệu luôn mới đến hôm qua. Review của ngày đó được phát qua Kafka như review thật, nhờ vậy pipeline chạy đúng đường thật.
- **Chế độ demo:** lệnh `sim live --speed 60` phát đơn và review theo thời gian thực tăng tốc, để trình diễn trước hội đồng.

## 3. Thế giới mô phỏng

### 3.1 Khu vực và quán

- Khu vực: TP. Thủ Đức, quanh làng đại học. Gồm 5 cụm: Linh Trung, Linh Xuân, Đông Hòa (Dĩ An giáp ranh), Tân Lập, Hiệp Phú.
- 15 quán, tên hư cấu, phân bố theo loại:

| Loại | Số quán | Ví dụ món | Đặc trưng nhu cầu |
|---|---|---|---|
| Cơm văn phòng, cơm tấm | 3 | cơm sườn, cơm gà xối mỡ | Đỉnh trưa 11–13h, ổn định, nhạy giá |
| Bún, phở, hủ tiếu | 2 | bún bò, phở bò | Tăng khi mưa hoặc trời mát, đỉnh sáng và tối |
| Gà rán, pizza, đồ ăn nhanh | 2 | gà sốt cay, pizza cá nhân, khoai tây | Đỉnh tối, cuối tuần, tối có trận bóng; nhạy khuyến mãi |
| Trà sữa, đồ uống | 3 | trà sữa, trà trái cây | Tăng mạnh khi nóng; chiều 14–17h |
| Ăn vặt | 2 | bánh tráng trộn, xiên que | Sinh viên, tối, mùa thi |
| Lẩu, nướng phần | 1 | lẩu thái phần 1 người | Tăng khi mưa, cuối tuần |
| Chay | 1 | cơm chay, bún chay | Đỉnh ngày rằm và mùng 1 âm lịch |
| Bánh mì, đồ sáng | 1 | bánh mì, xôi | Đỉnh 6–9h |

- Mỗi quán 12–25 món, chia 3–5 danh mục. Mỗi món có:
  - `price`, `cost` (giá vốn chiếm 28–42% giá);
  - `perishability` (`HIGH`: đồ chín, nước dùng; `MEDIUM`: đồ sơ chế; `LOW`: đồ đóng gói, topping khô);
  - `salvage_rate` (phần giá vốn thu hồi được nếu dư, 0–0.6);
  - `weather_affinity` (độ hợp với nóng, mưa, mát);
  - `base_popularity`, `complexity` (để tính thời gian chế biến);
  - `elasticity` (**đáp án**, ẩn).

### 3.2 Khách hàng

- 4.000 khách, chia 3 nhóm, mỗi khách có tọa độ, nhóm, độ nhạy giá, giờ hay đặt, xác suất viết đánh giá, phong cách viết.

| Nhóm | Tỷ lệ | Độ nhạy giá | Giờ hay đặt | Phong cách viết |
|---|---|---|---|---|
| Sinh viên | 60% | cao | trưa, tối, khuya | teencode, không dấu, ngắn, nhiều cảm thán |
| Nhân viên văn phòng | 30% | trung bình | trưa | câu đầy đủ, ngắn gọn |
| Gia đình | 10% | thấp | tối, cuối tuần | dài, chi tiết, hay góp ý |

### 3.3 Tài xế

- 120 tài xế, ca làm khác nhau. Vào giờ mưa, số tài xế sẵn sàng giảm 20–35%, nên thời gian chờ nhận đơn tăng.

## 4. Mô hình sinh nhu cầu

### 4.1 Số đơn theo giờ của mỗi quán

Cường độ đơn của quán *r* ở giờ *t*:

```
λ_r(t) = B_r · DOW_r(d) · HOUR_type(h) · CAL(d) · WX_type(t) · REP_r(t) · PROMO_r(t) · TREND_r(d)
N_r(t) ~ NegBin(mean = λ_r(t), dispersion = k_type)
```

| Thành phần | Ý nghĩa | Giá trị tham khảo |
|---|---|---|
| `B_r` | quy mô quán (đơn mỗi giờ lúc bình thường) | 1.5–8 |
| `DOW_r(d)` | hệ số thứ trong tuần | T7, CN: ×1.15–1.35 với gà rán, lẩu; ×0.8 với cơm văn phòng |
| `HOUR_type(h)` | đường cong theo giờ của loại quán | chuẩn hóa tổng 24h bằng 1 |
| `CAL(d)` | lịch: lễ, đầu tháng (lương), mùa thi, nghỉ | 2/9: ×0.7 với cơm văn phòng, ×1.2 với lẩu; tuần thi: ăn vặt và trà sữa ×1.25 vào khuya; 20/10, 20/11: trà sữa, bánh ×1.3 |
| `WX_type(t)` | thời tiết thật tại giờ *t* | xem bảng 4.2 |
| `REP_r(t)` | uy tín: rating trung bình trượt 14 ngày, có độ trễ | `(rating/4.3)^2.5`, chặn trong [0.6, 1.15] |
| `PROMO_r(t)` | khuyến mãi đang chạy | theo độ co giãn (mục 4.3) |
| `TREND_r(d)` | xu hướng dài hạn và sự cố cài sẵn | quán mới mở tăng dần; sự cố làm giảm |

### 4.2 Tác động thời tiết (đáp án, ẩn khỏi AI)

| Điều kiện (theo giờ) | Cơm | Bún/phở | Gà rán | Trà sữa | Ăn vặt | Lẩu | Thời gian giao |
|---|---|---|---|---|---|---|---|
| Mưa nhẹ 0.5–2.5 mm/h | ×1.10 | ×1.20 | ×1.10 | ×0.90 | ×1.05 | ×1.25 | +15% |
| Mưa vừa, lớn > 2.5 mm/h | ×1.20 | ×1.35 | ×1.15 | ×0.80 | ×1.00 | ×1.40 | +35%, tài xế giảm |
| Nóng ≥ 33°C (nhiệt độ cảm nhận) | ×0.95 | ×0.85 | ×1.00 | ×1.35 | ×1.10 | ×0.80 | +0% |
| Mát ≤ 25°C | ×1.00 | ×1.15 | ×1.05 | ×0.90 | ×1.00 | ×1.20 | +0% |

Mưa tác động mạnh hơn vào giờ cao điểm tối (17–20h) và có hiệu ứng "đặt trước": nếu dự báo mưa thì nhu cầu tăng sớm 1 giờ.

### 4.3 Chọn món trong đơn (multinomial logit)

Mỗi đơn có số món ~ 1 + Poisson(0.6), nhóm gia đình thì cộng thêm. Xác suất chọn món *i*:

```
U_i = α_i + Σ_c β_c · weather_c(t) · affinity_{i,c} + ε_i · ln(p_i / p_i^ref) + γ · promo_i + δ · combo_i
P(i) = exp(U_i) / Σ_j exp(U_j)     (chỉ tính các món còn hàng)
```

- `ε_i` là độ co giãn giá (**đáp án**), theo nhóm món: đồ uống −1.6 đến −2.2; gà rán −1.4; cơm −0.8 đến −1.1; món đặc trưng của quán −0.5.
- **Món hết hàng thì bị loại khỏi tập chọn**, khách chuyển sang món khác hoặc bỏ đơn (xác suất 35%). Nhu cầu bị mất được ghi vào bảng ẩn `sim_lost_demand`. Đây là "nhu cầu bị che" (censored demand) mà module dự báo phải xử lý.

### 4.4 Tồn món mỗi ngày (cách chủ quán đang làm)

- Mỗi sáng lúc giờ mở cửa, chủ quán mô phỏng đặt `availabilityQuantity = round(TB 7 ngày cùng loại × 1.1 × noise(0.9–1.1))`. Đây là **chính sách baseline**, dùng để so sánh với đề xuất của Advisor.
- Bán đến đâu trừ đến đó. Về 0 thì món hiện "hết". Cuối ngày phần còn lại × `(1 − salvage_rate)` × `cost` là chi phí hủy bỏ.
- Bộ mô phỏng ghi lại ảnh chụp tồn lúc mở cửa, lúc hết và lúc đóng cửa vào bảng `dish_stock_snapshot` của `eatzy_ai_db`. Dữ liệu này hợp lệ vì hệ thống thật cũng sẽ chụp như vậy từ khi triển khai.

### 4.5 Giá và khuyến mãi trong lịch sử

Để ước lượng được độ co giãn, lịch sử phải **có biến động giá**:

- Mỗi quán có 2–4 chiến dịch voucher trong giai đoạn (giảm 10–25%, có điều kiện đơn tối thiểu), ghi vào `eatzy_payment_db.voucher`.
- 30% số món có 1 lần đổi giá (tăng 5–15% hoặc giảm 5–10%), ghi vào bảng ẩn `sim_price_history`. `OrderItem.priceAtPurchase` phản ánh giá tại thời điểm bán.
- Một số khung giờ "happy hour" (14–16h giảm 15% đồ uống) ở 2 quán trà sữa.

### 4.6 Vận hành

- Thời gian chế biến ~ LogNormal(trung bình theo `complexity`, tăng 30–60% khi bếp quá tải, tức là số đơn đang làm vượt sức chứa).
- Thời gian giao = thời gian chờ tài xế + quãng đường / tốc độ (18–25 km/h, mưa giảm 25%).
- Quán từ chối đơn (`REJECTED`) khi quá tải hoặc hết món chính; khách hủy khi chờ nhận quá 15 phút.
- Các mốc `createdAt`, `preparingAt`, `assignedAt`, `deliveredAt` được ghi đầy đủ.

## 5. Sinh đánh giá

### 5.1 Có viết đánh giá không, chấm mấy sao

- Xác suất viết = 0.10 (nền) + 0.12 nếu trải nghiệm tệ + 0.05 nếu rất tốt, nhân hệ số của khách.
- Mức hài lòng ẩn được tính từ: chất lượng món (có dao động theo sự cố), độ trễ so với kỳ vọng, sự cố đóng gói, cảm nhận giá, thái độ. Sao = làm tròn có nhiễu, giới hạn 1–5.
- Mỗi đánh giá có **khía cạnh đáp án** (ví dụ `DELIVERY:negative`, `TASTE:positive`), lưu ở bảng ẩn `sim_review_truth`.

### 5.2 Văn bản đánh giá

Sinh bằng LLM (`gemini-2.5-flash-lite`), mỗi lần gọi 20 đánh giá, với đầu vào có cấu trúc:

```json
{
  "persona": "sinh viên, viết teencode, không dấu 30%",
  "rating": 2,
  "dishes": ["Gà sốt cay", "Trà đào"],
  "aspects": [{"aspect": "PACKAGING", "polarity": "negative", "detail": "sốt đổ ra túi"},
              {"aspect": "TASTE", "polarity": "positive"}],
  "length": "short",
  "context": "trời mưa, giao trễ 20 phút"
}
```

Quy tắc chất lượng:

- 15% đánh giá **không có chữ** (chỉ có sao). 5% chỉ có 1–3 từ ("ngon", "ok"). 3% là spam hoặc không liên quan.
- Kiểm tra trùng lặp: khoảng cách embedding giữa hai câu bất kỳ trong cùng quán phải lớn hơn ngưỡng; trùng thì sinh lại.
- Đa dạng cách nói cho cùng một ý (ví dụ "đổ hết nước sốt", "túi lênh láng", "sốt tràn ra ngoài").
- Có câu khen chê lẫn lộn, câu mỉa mai, câu nhắc món sai tên ("gà cay" thay cho "Gà sốt cay").
- Có một số chủ quán đã trả lời (`reply`) để có dữ liệu cho tính năng gợi ý trả lời.

> **Lưu ý về đánh giá thực nghiệm:** văn bản do LLM sinh **không được dùng** làm tập đo cho bộ trích xuất bằng LLM (làm vậy là tự chấm bài mình). Tập đo trích xuất là VLSP 2018 và 400 review do người viết, người gán nhãn (mục 8).

## 6. Sự cố cài sẵn (kịch bản đáp án)

Các kịch bản này làm cho dữ liệu "có chuyện để kể" và là đáp án để đo khả năng phát hiện của hệ thống (MT7). Lưu ở bảng ẩn `sim_scenario`; AI **không được đọc** bảng này.

| Mã | Quán | Thời gian | Điều gì xảy ra | Dấu vết trong dữ liệu |
|---|---|---|---|---|
| S1 | Gà rán A | 05/10–18/10 | Đổi nhà cung cấp hộp, sốt hay đổ | `PACKAGING` tiêu cực tăng từ 4% lên ~25%; rating −0.4; đơn −10% sau 5 ngày |
| S2 | Cơm tấm B | từ 20/10 | Tăng giá món đặc trưng 15% | Số phần món đó −12%, món thay thế tăng |
| S3 | Bún bò C | 02/11–15/11 | Đầu bếp mới, nước dùng nhạt | `TASTE` tiêu cực tăng; khách quay lại giảm |
| S4 | Trà sữa D | 14/09–20/09, 12/10–18/10 | Nắng nóng kéo dài | Đơn tăng mạnh, hết hàng nhiều buổi chiều (nhu cầu bị che) |
| S5 | Ăn vặt E | tuần thi giữa kỳ, cuối kỳ | Đơn khuya tăng, bếp quá tải | Thời gian chế biến +40%, `DELIVERY` và `SERVICE` tiêu cực |
| S6 | Lẩu F | các ngày mưa lớn | Thiếu tài xế | Thời gian giao +35%, hủy đơn tăng |
| S7 | Cơm văn phòng G | từ 16/11 | Chạy combo trưa giảm 10% | Đơn trưa +18%, giá trị đơn trung bình giảm |
| S8 | Chay H | ngày rằm, mùng 1 | Nhu cầu đột biến | Hết hàng trước 12h |
| S9 | Gà rán A | từ 23/11 | Thất thoát ức gà 8% ngoài định mức | Chênh lệch kiểm kê âm ở 29/11, 06/12 (file 15) |
| S10 | Pizza, ăn vặt, gà rán | các tối có trận Ngoại hạng Anh lớn | Khách đặt khi xem bóng | Đơn +20% đến +35% trong khung [−60, +120] phút quanh giờ đá (file 16) |
| S11 | Toàn khu | từ 26/10 | Loại `ga_sot_cay` lên, `ga_ran_truyen_thong` nguội | Tỷ trọng loại món đổi dần trong 6 tuần (file 16) |
| S12 | Cơm tấm B | cả kỳ | Có nhu cầu khuya nhưng quán đóng 21:00 | Lượt xem khi đóng cửa 21–23:30 cao, nhất là thứ Sáu, Bảy (file 16) |
| S13 | Cơm văn phòng G | cả kỳ | Khung 14–16h gần như không có đơn | Lỗ khung giờ (file 16) |
| S14 | Cơm tấm B | từ 08/11 | Đổi nhà cung cấp nước mắm, sườn mặn | `TASTE`/`TOO_SALTY` tăng từ 09/11; phiếu nhập NCC mới ngày 08/11 (file 17) |

Lưu ý: S2 và S12, S14 cùng ở Cơm tấm B. Đó là cố ý: hệ thống phải tách được ba câu chuyện khác nhau ở cùng một quán.

## 7. Bộ mô phỏng: cấu trúc code

```
eatzy_microservices/tools/eatzy-sim/
├── pyproject.toml
├── config/
│   ├── world.yaml          # khu vực, quán, món, khách, tài xế, tham số
│   ├── calendar.yaml       # lễ, lịch học/thi, rằm/mùng 1, payday
│   ├── scenarios.yaml      # S1–S14
│   ├── events.yaml         # sự kiện nhập tay; lịch bóng đá tải về lưu cache
│   └── action_effects.yaml # tác dụng ẩn của hành động đã duyệt (file 17, mục 2.4)
├── eatzy_sim/
│   ├── weather.py          # tải Open-Meteo archive + historical forecast → cache parquet
│   ├── calendar.py
│   ├── world.py            # dựng quán, món, khách, tài xế
│   ├── demand.py           # λ_r(t), chọn món, khuyến mãi
│   ├── operations.py       # bếp, tài xế, giao, hủy, tồn món
│   ├── inventory.py        # định mức, nhập hàng par level, kiểm kê, hủy, thất thoát
│   ├── browsing.py         # lượt xem, tìm kiếm (kể cả khi quán đóng)
│   ├── knowledge.py        # hồ sơ giọng điệu, chính sách, công thức, phản hồi cũ
│   ├── market.py           # 25 quán nền, xu hướng loại món
│   ├── counterfactual.py   # chạy lại một khoảng với một thay đổi, cùng seed
│   ├── reviews.py          # xác suất, sao, khía cạnh + mã vấn đề đáp án
│   ├── texts.py            # gọi LLM sinh văn bản, cache, kiểm tra trùng
│   ├── engine.py           # vòng lặp theo phút, sinh event log
│   ├── loaders/
│   │   ├── mariadb.py      # ghi vào eatzy_*_db theo đúng bảng Hibernate
│   │   └── kafka.py        # phát review_created khi chạy chế độ daily/live
│   └── cli.py              # sim init | sim backfill | sim daily | sim live | sim reset
└── tests/
```

### Lệnh

| Lệnh | Việc |
|---|---|
| `sim init --seed 2026` | Tạo quán, món, khách, tài xế, tài khoản chủ quán; ghi vào auth, restaurant, payment DB |
| `sim backfill --from 2026-09-01 --to yesterday` | Mô phỏng toàn bộ lịch sử, ghi đơn, đánh giá, ảnh chụp tồn |
| `sim daily` | Mô phỏng ngày hôm qua (chạy bằng cron 00:30) |
| `sim live --speed 60` | Chạy demo thời gian thực |
| `sim counterfactual --restaurant B --hours "Fri,Sat 10:00-23:00" --from 2026-11-16 --weeks 4` | Kết quả nếu đã làm khác đi (ghi vào `eatzy_sim_db`, không chạm DB nguồn) |
| `sim reset --confirm` | Xóa dữ liệu mô phỏng (theo `sim_run_id`) |

### Nạp vào CSDL đúng cách

1. **Bật các service một lần** để Hibernate tạo bảng (`ddl-auto: update`). Sau đó đọc `information_schema` để loader biết đúng tên cột. Không đoán tên cột.
2. Ghi theo thứ tự khóa: users (auth) → restaurants, categories, dishes (restaurant) → vouchers (payment) → orders, order_items (order) → reviews (interaction).
3. Ghi theo lô 1.000 dòng, trong transaction; mọi bản ghi có cột hoặc bảng phụ `sim_run_id` để xóa được.
4. Sau khi nạp, tính lại `Restaurant.averageRating` và số lượng 1–5 sao từ review.
5. Mật khẩu tài khoản mô phỏng dùng BCrypt giống auth-service. Ghi tài khoản demo vào `tools/eatzy-sim/DEMO_ACCOUNTS.md` (không commit mật khẩu thật).
6. Chạy `ai backfill` để phân tích review cũ và dựng các bảng fact.

### Quy mô dự kiến (khoảng 100 ngày)

| Đối tượng | Số lượng |
|---|---|
| Đơn hàng | khoảng 70.000–90.000 |
| Dòng món trong đơn | khoảng 130.000 |
| Đánh giá | khoảng 9.000–11.000 (khoảng 8.000 có chữ) |
| Lời gọi LLM để sinh văn bản | khoảng 450 (20 review mỗi lần) |
| Thời gian chạy backfill | dưới 15 phút, không tính sinh văn bản |

Tất cả tham số nằm trong `world.yaml`; giảm số quán xuống 8 khi máy yếu.

## 8. Tập nhãn vàng (để đo, không để huấn luyện)

- **VLSP 2018 ABSA – miền nhà hàng:** ánh xạ nhãn VLSP về bộ khía cạnh của Eatzy (bảng ánh xạ trong `docs/ai-advisor/annotation/vlsp_mapping.md`). Khía cạnh không ánh xạ được thì bỏ. Đây là văn bản do người viết.
- **400 review do nhóm tự viết, tự gán:** mỗi thành viên viết review theo trải nghiệm thật khi đi ăn quanh trường, rồi hai người gán độc lập. Đo Cohen's kappa; dưới 0.6 thì sửa hướng dẫn và gán lại phần lệch.
- Chia: 100 câu dev (để chỉnh prompt) và 300 câu test (chỉ chạy lúc chấm cuối).
- Hướng dẫn gán nhãn: `docs/ai-advisor/annotation/guideline.md` (viết ở tuần 1).

## 9. Vì sao mô phỏng có đáp án là điểm mạnh

| Câu hỏi | Dữ liệu thật | Mô phỏng có đáp án |
|---|---|---|
| Dự báo đúng nhu cầu hay chỉ đúng *doanh số* (đã bị che khi hết hàng)? | Không biết nhu cầu thật | Có `sim_lost_demand` |
| Ước lượng độ co giãn sai bao nhiêu? | Không có đáp án | So với `ε_i` thật |
| Đề xuất khuyến mãi có lời hơn không? | Phải chạy A/B thật nhiều tuần | Chạy lại mô phỏng phản thực tế (counterfactual) |
| Hệ thống phát hiện sự cố sau mấy ngày? | Không biết sự cố nào có thật | Có `sim_scenario` |

## 10. Bảng ẩn và quy tắc tách biệt

Các bảng `sim_*` nằm trong schema riêng `eatzy_sim_db`. User CSDL của `eatzy-ai-service` **không có quyền** đọc schema này. Chỉ script đánh giá (`eval/`) mới đọc. Nhờ vậy AI không thể "nhìn đáp án".

## 11. Dữ liệu bổ sung cho các phần mở rộng (file 14–17)

Mọi bảng mới ở file 14 đều phải có dữ liệu từ 01/09. Bộ mô phỏng sinh:

| Dữ liệu | Cách sinh | Ghi vào |
|---|---|---|
| Thuộc tính món (giá vốn, `perishability`, mẻ, công suất, thời gian chế biến, `dishType`) | Từ `world.yaml` | restaurant DB (R1) |
| Nguyên liệu, định mức, NCC | Thư viện định mức mẫu theo loại món; định mức "thật" ẩn lệch ±10% so với định mức khai báo | restaurant DB (R2); định mức thật ở `eatzy_sim_db` |
| Nhập hàng, kiểm kê, hủy | Chính sách par level của chủ quán (file 15, mục 7); kiểm kê Chủ nhật có sai số đếm ±3%; S9 | restaurant DB (R2) |
| Giờ mở cửa, ngày nghỉ | Theo loại quán; nghỉ Tết theo lịch; S12, S13 | restaurant DB (R3) |
| Ca nhân viên, lương giờ | Theo loại quán; số người cố định theo ca (chủ quán chưa tối ưu) | restaurant DB (R4) |
| Sự kiện tồn món | Mỗi lần đổi `availabilityQuantity` | Kafka khi chạy daily; bảng chụp khi backfill |
| Mốc đơn, lý do từ chối | Từ `operations.py`; hết món thì `OUT_OF_STOCK` | order DB (O2, O3) |
| Lượt xem, tìm kiếm | Khách "lướt" theo giờ hay đặt; có xem cả lúc quán đóng; từ khóa theo loại món | interaction DB, Kafka (R6) |
| Sự kiện | Lịch Ngoại hạng Anh thật (nếu lấy được), sự kiện trường, 11/11, 12/12 | `eatzy_ai_db.event` qua job, cache trong `events.yaml` |
| 25 quán nền | Cùng mô hình nhu cầu, không có review chữ, không có tài khoản đăng nhập | các DB nguồn, đánh dấu `sim_role = BACKGROUND` trong `eatzy_sim_db` |
| Tri thức quán | Giọng điệu, chính sách theo loại quán; công thức 2–3 món; phản hồi cũ của chủ quán cho ~40% review tiêu cực, sinh bằng LLM theo giọng | interaction DB (reply), `eatzy_ai_db` (hồ sơ) |

**Quy mô thêm:** 40 quán (15 chính + 25 nền) làm số đơn tăng lên khoảng 180.000–220.000; review chữ vẫn chỉ ở 15 quán chính nên số lời gọi LLM không đổi nhiều. Máy yếu thì giảm quán nền xuống 10 (xu hướng vẫn tính được vì ngưỡng là ≥ 5 quán).

**Vòng phản hồi với hành động (chế độ `daily`):** `sim daily` đọc `action_audit` (chỉ các hành động đã `EXECUTED` hoặc chủ quán đánh dấu "Đã áp dụng") và áp `action_effects.yaml` từ ngày hiệu lực. Ví dụ: `reduce_salt` cho S14 làm xác suất `TOO_SALTY` về mức nền sau 2 ngày; thêm người đóng gói làm thời gian chế biến giờ cao điểm giảm. Đây là phần duy nhất mô phỏng đọc từ phía AI, và chỉ đọc quyết định của chủ quán, không đọc dự báo hay phân tích.
