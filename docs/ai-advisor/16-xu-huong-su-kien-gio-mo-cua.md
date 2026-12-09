# 16 — Xu hướng thị trường, sự kiện, và giờ mở cửa

File này bổ sung ba nguồn tín hiệu mà bốn module ban đầu chưa có. Chúng cần cho các quyết định trong đề bài "Cố vấn chiến lược kinh doanh":

| Quyết định chủ quán hỏi | Module trả lời |
|---|---|
| Giảm giá món nào, khi nào? | 07 Giá và khuyến mãi (có thời tiết, sự kiện) |
| Mai nhập thêm nguyên liệu gì? | 15 Nguyên liệu và nhập hàng |
| Tối nay chuẩn bị gì, cần mấy người? | 06 + 15 (dự báo trong ngày, có sự kiện ở file này) |
| Có nên đổi giờ mở cửa? | **File này, mục 3** |
| Món nào đang giảm nhiệt, nên thay bằng món gì? | **File này, mục 1** + 08 Menu engineering |
| Khách chê gì, nên sửa công thức thế nào? | 05 + 17 |

## 1. Xu hướng thị trường

### 1.1 "Thị trường" lấy từ đâu

| Nguồn | Dùng làm gì | Ghi chú pháp lý |
|---|---|---|
| **Đơn của toàn nền tảng Eatzy trong khu vực** (chính) | Tỷ trọng và tốc độ tăng của từng **loại món** theo tuần | Dữ liệu của chính nền tảng. Chỉ hiển thị **tổng hợp**: một con số chỉ được hiện khi gộp từ ≥ 5 quán; không bao giờ nêu tên hay số liệu của quán khác. |
| **Tìm kiếm và lượt xem trên Eatzy** (`search_events_topic`, sau khi mở rộng R6) | Nhu cầu đang tìm, kể cả nhu cầu chưa được đáp ứng (tìm mà ít kết quả) | Như trên |
| Google Trends (tùy chọn) | Bối cảnh: một từ khóa có đang "nổi" ở Việt Nam không | Chỉ tải tay file CSV từ trang Google Trends cho vài từ khóa, lưu kèm ngày tải; **không** dùng thư viện cào không chính thức. Google có API Trends chính thức nhưng cần đăng ký truy cập; kiểm tra nếu muốn tự động. |

Trong mô phỏng, "thị trường" là 15 quán của thế giới mô phỏng cộng **25 quán nền** chỉ tồn tại để tạo xu hướng chung (không có chủ quán, không hiện trong demo). Ghi rõ trong báo cáo.

### 1.2 Phân loại món (`dishType`)

Tên món mỗi quán đặt khác nhau ("Gà sốt cay Hàn Quốc", "Gà cay phô mai"…), nên phải quy về **bộ loại món cố định** khoảng 40 loại (file `taxonomy/dish_types.yaml`). Ví dụ:

`ga_ran_truyen_thong`, `ga_sot_cay`, `com_tam`, `bun_bo`, `pho`, `tra_sua`, `tra_trai_cay`, `ca_phe`, `banh_mi`, `pizza`, `mi_cay`, `lau`, `an_vat_chien`, `chay`, `healthy_bowl`, …

Gán loại bằng LLM (tên + mô tả + danh mục quán → một mã trong danh sách, kèm độ tin cậy). Độ tin cậy thấp thì để chủ quán chọn. Đo: 200 món gán tay, accuracy ≥ 90%.

### 1.3 Chỉ số xu hướng

Cho mỗi loại món k, mỗi tuần w, trong bán kính 3km quanh quán:

```
orders_k,w       = số phần bán của loại k
offer_k,w        = số quán có bán loại k (tuần đó có ít nhất 1 đơn)
demand_per_offer = orders_k,w / offer_k,w      # tách "nhiều quán bán hơn" khỏi "khách thích hơn"
share_k,w        = orders_k,w / Σ_k orders_k,w  # tỷ trọng, loại bỏ mùa vụ chung
```

Ước lượng tốc độ tăng bằng **hồi quy Poisson** trên 8 tuần gần nhất:

```
orders_k,w ~ Poisson(exp(α + β·w + γ·log(offer_k,w) + log(total_orders_w)))
```

`β` là tốc độ tăng của **tỷ trọng** sau khi đã tính đến số quán bán. Phân loại:

| Nhãn | Điều kiện |
|---|---|
| `RISING` | β > 0, khoảng tin cậy 90% không chứa 0, tăng ≥ 15% sau 4 tuần |
| `DECLINING` | β < 0, tương tự, giảm ≥ 15% |
| `EMERGING` | nền nhỏ (< 1% tỷ trọng), tăng ≥ 50% sau 4 tuần, ≥ 3 quán |
| `STABLE` | còn lại |

Tín hiệu tìm kiếm: số lượt `SEARCH_QUERY` khớp loại món (từ điển từ khóa cộng so khớp embedding), và tỷ lệ "tìm mà xem < 3 quán". Hai thứ này thành bằng chứng phụ cho nhãn.

### 1.4 Gợi ý thay món, thêm món

Đây là câu trong đề bài: *"Món gà rán đang giảm nhiệt, gà sốt cay đang tăng. Bạn nên thay món A bằng món B để tăng 15% doanh thu."* Cách tính để con số "15%" có căn cứ:

1. **Ứng viên A (nên thay):** món của quán thuộc lớp `Dog` hoặc `Plowhorse` (file 08) **và** loại món `DECLINING` hoặc tự nó giảm ≥ 20% trong 4 tuần.
2. **Ứng viên B (nên thêm):** loại món `RISING`/`EMERGING`, **hợp** với quán. Một loại được coi là hợp khi:
   - cùng nhóm danh mục quán (theo bảng tương thích trong `taxonomy`);
   - **dùng chung nguyên liệu**: tỷ lệ nguyên liệu của B (theo định mức mẫu) mà quán đã có ≥ 50%. Tận dụng file 15.
3. **Ước tính doanh số B tại quán** bằng **quán tương tự (analog)**: những quán cùng danh mục, cùng khu, đã bán loại B ≥ 4 tuần.
   ```
   qty_B ≈ traffic_quán × share_B_trong_analog × hệ_số_điều_chỉnh_giá
   ```
   Lấy phân phối qua các analog (bootstrap) → P10, P50, P90.
4. **Ăn mòn (cannibalization):** một phần khách mua B vốn sẽ mua món khác của quán. Dùng tỷ lệ thay thế học được từ mô hình chọn món (file 07, nếu đã có) hoặc mặc định 40% (ghi rõ là giả định).
5. **Kết quả:** Δdoanh thu và Δlãi gộp mỗi tuần (P10–P90) cho từng phương án "thêm B", "thay A bằng B". Câu gợi ý luôn ghi khoảng và giả định:
   > "Loại *gà sốt cay* tăng 38% tỷ trọng trong khu sau 6 tuần (12 quán bán). Nếu thay *Gà rán truyền thống* bằng *Gà sốt cay* dùng chung ức gà, ước tính doanh thu tuần **+6% đến +17%** (giữa: +11%), dựa trên 7 quán tương tự. Nên thử 2 tuần, hệ thống sẽ đo lại."
6. **Theo dõi sau khi làm:** đánh dấu ngày thay đổi; sau 2 tuần, so doanh thu thực tế với dự báo của M3 khi chưa thay (counterfactual). Kết quả ghi vào `decision_outcome` (bảng chung cho mọi đề xuất đã duyệt, xem file 09).

### 1.5 Mô phỏng và đánh giá

- **S11 – Xu hướng gà sốt cay:** từ 26/10, sức hút loại `ga_sot_cay` tăng dần đến +45% sau 6 tuần trên toàn khu; `ga_ran_truyen_thong` giảm 15%. Hai quán nền bắt đầu bán gà sốt cay ngày 02/11.
- Bộ mô phỏng **chạy được giả định phản thực tế**: `sim counterfactual --restaurant A --replace-dish 101 --with-type ga_sot_cay --from 2026-11-16 --weeks 4`. Nó cho biết hiệu quả **thật** của đề xuất trong thế giới mô phỏng.
- Chỉ số:
  - độ trễ phát hiện `RISING` cho S11 (tuần);
  - số loại món bị gắn nhãn sai so với hệ số ẩn;
  - với gợi ý thay món: dấu đúng (tăng hay giảm), sai số Δdoanh thu dự kiến so với counterfactual thật, tỷ lệ giá trị thật nằm trong [P10, P90].

## 2. Sự kiện

### 2.1 Loại sự kiện và nguồn

| Loại | Ví dụ | Nguồn |
|---|---|---|
| Bóng đá lớn | Ngoại hạng Anh, Champions League, trận của đội tuyển Việt Nam | football-data.org (gói miễn phí, cần đăng ký key; **kiểm tra giải nào có trong gói miễn phí khi làm**) + nhập tay trận đội tuyển |
| Lễ, ngày đặc biệt | Đã có ở `calendar.yaml` (file 03) | |
| Trường học | Thi, nghỉ, nhập học, sự kiện ở Làng Đại học | Nhập tay theo lịch trường |
| Sự kiện địa phương | Lễ hội, ca nhạc gần khu | Admin nhập |
| Khuyến mãi của nền tảng | Ngày đôi 11/11, 12/12 | Admin nhập |

Bảng `event` trong `eatzy_ai_db`:

| Cột | Ý nghĩa |
|---|---|
| `id`, `type`, `name` | `FOOTBALL`, "Arsenal – Chelsea" |
| `start_at`, `end_at` | giờ thi đấu, giờ kết thúc ước tính |
| `importance` | 1 (thường), 2 (lớn), 3 (rất lớn: chung kết, đội tuyển) |
| `scope` | `CITY` hoặc danh sách cụm khu vực |
| `source`, `external_id` | `football-data`, mã trận; `MANUAL` |

Job `events_sync` chạy 03:00 hằng ngày, lấy lịch 14 ngày tới. Admin có màn hình đơn giản để thêm, sửa sự kiện.

### 2.2 Đưa vào dự báo

Feature theo khung giờ: `event_in_window`, `event_importance_max`, `event_type`, `minutes_to_event` (khách hay đặt trước giờ đá 30–60 phút).

**Ít mẫu** là vấn đề chính: 3 tháng chỉ có vài chục trận, vài trận rất lớn. Cách xử lý:

- Feature dùng chung toàn bộ quán (mô hình toàn cục học được "tối có trận thì ăn vặt, pizza tăng").
- Thêm tương tác với **độ nhạy sự kiện của loại món** (học theo nhóm món, không theo món).
- Báo cáo hiệu ứng với khoảng tin cậy từ bootstrap theo sự kiện. Nếu khoảng quá rộng thì giao diện ghi "có trận bóng, ảnh hưởng chưa chắc chắn" thay vì một con số.

### 2.3 Mô phỏng

- **S10 – Bóng đá:** dùng **lịch thi đấu thật** của giải Ngoại hạng Anh mùa 2026–27 từ 01/09 (tải qua football-data.org; nếu không lấy được thì dùng lịch tự đặt và ghi rõ). Hiệu ứng ẩn: trong khung [−60, +120] phút quanh giờ đá tối, nhóm pizza, ăn vặt, gà rán +20% đến +35% tùy độ lớn trận; nhóm cơm văn phòng không đổi; ngay trước giờ đá 15 phút giảm nhẹ.
- Đo: sai số dự báo các tối có trận, M3 có và không có feature sự kiện.

## 3. Giờ mở cửa

### 3.1 Câu hỏi

- Có nên **mở sớm hơn / đóng muộn hơn** không?
- Có **khung giờ nào nên nghỉ** (bán không đủ bù chi phí) không?
- Có nên **nghỉ một ngày trong tuần** không?

### 3.2 Dữ liệu

- Giờ mở cửa có cấu trúc (R3), ca nhân viên và lương giờ (R4), chi phí cố định theo giờ (điện, gas; chủ quán nhập một con số trong Cài đặt, mặc định 30.000đ/giờ).
- Đơn theo giờ của quán.
- **Tín hiệu ngoài giờ:** lượt xem và tìm kiếm khi quán đang đóng (`restaurantOpen = false`, R6).
- Nhu cầu theo giờ của **loại quán** đó trong khu (tổng hợp ≥ 5 quán).

### 3.3 Cách tính cho một khung giờ đang đóng h (chỉ xét giờ liền kề giờ đang mở)

```
orders_h ≈ blend( views_closed_h × conv_rate_quán,
                  area_orders_h(loại quán) × market_share_quán_giờ_lân_cận )
lợi_nhuận_h = orders_h × (1 − shift) × lãi_gộp_bình_quân_đơn
            − nhân_viên_cần_h × lương_giờ − chi_phí_cố_định_h
```

- `conv_rate_quán`: tỷ lệ xem → đặt khi quán mở, của chính quán.
- `blend`: trung bình có trọng số theo số lượt xem (ít lượt xem thì dựa vào dữ liệu khu nhiều hơn).
- `shift`: tỷ lệ đơn chỉ **dời giờ** (khách vốn sẽ đặt giờ khác) chứ không phải đơn mới. Mặc định 30% (giả định, ghi rõ); đo lại sau khi thử.
- Phân phối: bootstrap theo tuần → P10, P50, P90 lợi nhuận mỗi tuần.

Giờ đang mở thì làm ngược lại: nếu P90 lợi nhuận của khung giờ đầu hoặc cuối < 0 trong ≥ 4 tuần thì gợi ý rút ngắn.

### 3.4 Đề xuất

> "Từ 21:00–23:00 quán đang đóng nhưng có trung bình 46 lượt xem mỗi tối (cao nhất thứ Sáu, Bảy), loại quán cơm trong khu bán khá vào giờ này. Mở thêm đến 23:00 vào **thứ Sáu và thứ Bảy** ước tính lãi thêm **180.000–520.000đ/tuần** sau lương 1 người. Nên thử 3 tuần."

Hành động mới `OPENING_HOURS_TRIAL` (file 09): khi duyệt thì **không** tự đổi giờ trên app. Hệ thống tạo nháp giờ mới; chủ quán xác nhận lần cuối ở màn hình Giờ mở cửa, có ngày bắt đầu và ngày tự đánh giá.

### 3.5 Mô phỏng và đánh giá

- **S12 – Nhu cầu khuya chưa đáp ứng:** Cơm tấm B đóng cửa 21:00, nhưng sinh viên xem quán đến 23:30 (mô phỏng sinh lượt xem khi đóng cửa). Đáp án ẩn: mở đến 23:00 vào cuối tuần có lãi dương.
- **S13 – Khung giờ lỗ:** Cơm văn phòng G mở 14:00–16:00, gần như không có đơn. Đáp án: nên nghỉ khung này.
- Đo bằng `sim counterfactual --restaurant B --hours "Fri,Sat 10:00-23:00"`: dấu đúng, sai số lợi nhuận dự kiến, phủ khoảng.

## 4. Công cụ mới cho giai đoạn 2

Thêm vào file 09, mục 2:

| Công cụ | Agent | Trả về |
|---|---|---|
| `market_trends(radius_km, weeks)` | Pricing & Menu | Loại món tăng/giảm kèm β, khoảng tin cậy, số quán |
| `dish_opportunities()` | Pricing & Menu | Ứng viên thay/thêm món, Δdoanh thu P10–P90, giả định |
| `events_outlook(days)` | Demand & Ops | Sự kiện sắp tới, khung giờ, ảnh hưởng ước tính |
| `opening_hours_analysis()` | Demand & Ops | Khung giờ nên mở thêm hoặc nghỉ, lợi nhuận P10–P90 |
| `ingredient_plan(date)` | Demand & Ops | Danh sách nhập hàng (file 15) |
| `intraday_outlook()` | Demand & Ops | Dự báo "tối nay" mới nhất (file 15, mục 5) |

## 5. Định nghĩa "xong"

- [ ] `dishType` cho mọi món, accuracy ≥ 90% trên 200 món gán tay.
- [ ] Job `market_trends_weekly` (thứ Hai 04:00) ghi `market_trend` theo khu; ngưỡng ẩn danh ≥ 5 quán được kiểm thử.
- [ ] `dish_opportunities` sinh đề xuất cho S11, có khoảng và giả định.
- [ ] Bảng `event`, job `events_sync`, màn hình admin; feature sự kiện vào M3.
- [ ] Phân tích giờ mở cửa cho mọi quán; S12, S13 được phát hiện.
- [ ] Lệnh `sim counterfactual` chạy được cho thay món và đổi giờ; kết quả E-TR, E-EV, E-OH ở file 11.
