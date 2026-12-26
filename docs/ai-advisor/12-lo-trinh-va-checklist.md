# 12 — Lộ trình 18 tuần và checklist

Tuần được đánh số từ lúc bắt đầu làm (tuần 1 = tuần đầu tiên bắt tay code). Phạm vi đã mở rộng (nguyên liệu, xu hướng, sự kiện, giờ mở cửa, tri thức quán, hỏi đáp, sửa các service Java), nên lộ trình là **18 tuần cho nhóm 3 người làm song song**. Nếu hạn nộp ngắn hơn, cắt theo thứ tự ở mục cuối, **không cắt phần đánh giá**.

Ba làn việc (xem mục Phân công):

- **A – Dữ liệu và dự báo:** mô phỏng, ETL, dự báo, nguyên liệu, sự kiện, giờ mở cửa.
- **B – Ngôn ngữ và kinh doanh:** review, tri thức quán, phản hồi, giá, thực đơn, xu hướng, hỏi đáp.
- **C – Hệ thống và giao diện:** sửa service Java (file 14), API Gateway, frontend, agent.

## Tổng quan

| Tuần | Giai đoạn | Mốc |
|---|---|---|
| 1–4 | 0. Nền tảng dữ liệu và sửa hệ thống | Service Java có đủ dữ liệu (file 14); dữ liệu từ 01/09 nằm trong CSDL; thời tiết, lịch, sự kiện, ETL chạy |
| 5–6 | 1a. Review, hành động từ ý kiến, phản hồi | Trích xuất có `issue_code`, cảnh báo, báo cáo tuần, sổ tay hành động, nháp trả lời theo giọng quán |
| 7–9 | 1b. Dự báo, chuẩn bị, nguyên liệu | M0–M4 có thời tiết và sự kiện, newsvendor, nhân sự, dự báo "tối nay", danh sách nhập hàng |
| 10 | 1c. Giá và khuyến mãi | Co giãn, ΔProfit, voucher nháp theo món |
| 11 | 1d. Thực đơn, xu hướng, giờ mở cửa | Ma trận, combo, xu hướng khu vực, gợi ý thay món, phân tích giờ mở cửa |
| 12 | 1e. Hỏi đáp về quán, giao diện, đo GĐ1 | `query_metric`, trang AI, bảng kết quả GĐ1 |
| 13–14 | 2a. Khung agent và chat | LangGraph, công cụ, bộ định tuyến, SSE |
| 15 | 2b. Strategist, Critic, duyệt, đóng vòng | Mọi loại hành động, `decision_outcome`, mô phỏng phản ứng với hành động |
| 16 | 2c. Bản tin sáng và "tối nay", trang Trợ lý | Bản tin 6:00, thông báo 14:00, học từ chỉnh sửa |
| 17 | 2d. Đánh giá giai đoạn 2 | 80 câu, cấu hình A–E |
| 18 | Hoàn thiện | Báo cáo, slide, video demo |

## Giai đoạn 0 — Nền tảng (tuần 1–4)

### Tuần 1

- [ ] **A** Cấu trúc `eatzy-ai-service/app/` (file 04, 18); `config.py`, `db/session.py`, Alembic; `scripts/ai/init_db.sql`.
- [ ] **A** `weather/`: archive và historical forecast từ 01/09 cho 5 cụm; job forecast 3 giờ.
- [ ] **A** `calendar/`: Nager.Date + `calendar.yaml` (Tết, 20/10, 20/11, 24/12, lịch thi, âm lịch).
- [ ] **A** `events/`: đăng ký key football-data.org, kiểm tra giải có trong gói miễn phí, tải lịch Ngoại hạng Anh từ 01/09; bảng `event`.
- [ ] **B** `annotation/guideline.md` (khía cạnh + mã vấn đề), `annotation/vlsp_mapping.md`; kiểm tra giấy phép VLSP 2018.
- [ ] **B** `taxonomy/dish_types.yaml` (khoảng 40 loại), `templates/bom/*.yaml` (8 loại món), `playbook/issues.yaml` bản nháp.
- [ ] **C** I1: `restaurantId` cho review, backfill, sửa endpoint lọc theo `targetName`.
- [ ] **C** O1, O2: `order_status_events_topic`, đủ mốc thời gian; file mẫu ở `contracts/`.
- [ ] **C** Thêm `eatzy-ai-worker`, `chromadb` vào compose; route `/api/v1/ai/**` trên gateway.

### Tuần 2

- [ ] **C** R1 (thuộc tính món), R3 (giờ mở cửa có cấu trúc + màn hình), R5 (sự kiện tồn món; **kiểm tra chỗ trừ `availabilityQuantity` khi đặt đơn**), R6 (mở rộng sự kiện tìm kiếm).
- [ ] **A** `tools/eatzy-sim`: `world.yaml` gồm 15 quán + 25 quán nền, món + `dishType`, giá vốn, định mức, NCC, giờ mở cửa, ca nhân viên, tri thức quán; khách; tài xế.
- [ ] **A** `demand.py` (thời tiết, lịch, sự kiện, xu hướng loại món), `operations.py`; chạy thử 7 ngày.
- [ ] **A** Kiểm tra hợp lý: mưa tối đơn tăng; trà sữa ngày nóng; tối có trận thì pizza, ăn vặt tăng; không có đơn khi quán đóng. Vẽ 6 biểu đồ.
- [ ] **B** Cả nhóm bắt đầu viết và gán nhãn 400 review thật.

### Tuần 3

- [ ] **C** R2 (module kho nguyên liệu: entity, API, trừ kho theo `DELIVERED`), R4 (ca nhân viên); test Java.
- [ ] **A** Mô phỏng kho: nhập hàng kiểu par level, kiểm kê Chủ nhật, hủy hàng, quên đặt.
- [ ] **A** Mô phỏng lượt xem và tìm kiếm (kể cả khi quán đóng), lý do từ chối đơn, phản hồi review cũ của chủ quán.
- [ ] **B** `reviews.py`, `texts.py`: sao, khía cạnh + mã vấn đề đáp án, văn bản theo giọng khách; kiểm tra trùng và đa dạng.
- [ ] **A+B** `scenarios.yaml` S1–S14 (file 03, 15, 16, 17); bảng `action_effects`.

### Tuần 4

- [ ] **A** `loaders/mariadb.py`; `sim init`, `sim backfill --until yesterday`; `sim daily` theo lịch; `sim counterfactual` bản đầu (thay món, đổi giờ).
- [ ] **A** ETL `incremental`, `marts`; `fact_dish_daily` (`demand_hat`, `censored`, `is_open` từ giờ mở cửa), `fact_restaurant_hourly`, `fact_order`, `fact_ingredient_daily`.
- [ ] **C** Frontend: nhóm "Chi phí và vận hành" khi sửa món, tab Định mức, màn hình Kho nguyên liệu (danh sách, nhập, kiểm kê, hủy), Nhân sự.
- [ ] **Cả nhóm** Ảnh chụp dữ liệu `snapshot-YYYYMMDD` (file 18, mục 2.5).
- [ ] **Mốc giai đoạn 0:** đăng nhập một quán mô phỏng, thấy đơn, review, kho, giờ mở cửa từ tháng 9 trên app hiện có.

## Giai đoạn 1 — Các module phân tích (tuần 5–12)

### Tuần 5 — Trích xuất review

- [ ] **B** Prompt v1 có `issue_code`; schema Pydantic; gom lô; kiểm tra evidence, dish, mã vấn đề khớp khía cạnh.
- [ ] **B** Consumer Kafka; backfill; `llm_call`; embedding vào ChromaDB.
- [ ] **B** Đo trên tập dev; chỉnh; chốt v1. Chạy E1.1.
- [ ] **A** Bắt đầu feature pipeline dự báo (song song).

### Tuần 6 — Cảnh báo, báo cáo, hành động, phản hồi

- [ ] **B** `review_weekly_stats`, cảnh báo hằng ngày, báo cáo tuần có kiểm tra bằng code.
- [ ] **B** Sổ tay hành động: chọn hành động và tham số bằng code; nối phiếu nhập NCC (S14).
- [ ] **B** Tri thức quán: `restaurant_profile`, chính sách, `recipe_card`, `kb_document`; trình khởi tạo 5 bước (API).
- [ ] **B** Nháp trả lời: dữ kiện đơn, ví dụ văn phong, schema `ReplyDraft`, kiểm tra mục 3.3 file 17.
- [ ] **C** Trang Phân tích đánh giá, tab Cần trả lời, Cài đặt tri thức quán.

### Tuần 7 — Dự báo

- [ ] **A** M0–M4; feature thời tiết, lịch, sự kiện; backtest rolling origin; SHAP top-3.
- [ ] **A** E2.1–E2.4 và thí nghiệm sự kiện (E-EV).

### Tuần 8 — Chuẩn bị, nhân sự, "tối nay"

- [ ] **A** Newsvendor, ràng buộc mẻ và công suất, món ít dữ liệu; nhân sự theo giờ so với ca đã khai báo.
- [ ] **A** Cảnh báo sắp hết món mỗi 15 phút; dự báo cập nhật 10:00 và 14:00.
- [ ] **A** E3 (P0–P3, P*), E-ING-4.
- [ ] **C** Trang Dự báo và chuẩn bị; hộp "Đặt số phần hôm nay".

### Tuần 9 — Nguyên liệu

- [ ] **A** Tồn lý thuyết, chênh lệch kiểm kê, đề xuất hiệu chỉnh định mức.
- [ ] **A** Monte Carlo copula; chính sách (R, S); ràng buộc xấp, hạn dùng, giờ chốt; `purchase_recommendation`.
- [ ] **A** E-ING-1 đến E-ING-3 (có S9).
- [ ] **C** Trang Nhập hàng: danh sách theo NCC, "Đã đặt", "Đã nhận".

### Tuần 10 — Giá và khuyến mãi

- [ ] **B** Co giãn phân cấp, khoảng tin cậy; bộ sinh hành động, ΔProfit, quy tắc thời tiết và sự kiện.
- [ ] **C** P1: voucher theo món, khung giờ, trạng thái `DRAFT` ở payment-service (và chỗ tính `discountAmount`).
- [ ] **B** Voucher nháp; theo dõi hiệu quả; E4.1, E4.2.
- [ ] **C** Trang Giá và khuyến mãi. **Xóa endpoint insights cũ (ADR-11).**

### Tuần 11 — Thực đơn, xu hướng, giờ mở cửa

- [ ] **B** Ma trận Kasavana–Smith + cảm xúc + co giãn; FP-Growth, combo.
- [ ] **B** Gán `dishType` (đo trên 200 món); `market_trends_weekly` có ngưỡng ẩn danh ≥ 5 quán; `dish_opportunities`.
- [ ] **A** Phân tích giờ mở cửa; S12, S13.
- [ ] **A+B** Đánh giá bằng `sim counterfactual`: E5, E-TR, E-OH.
- [ ] **C** Trang Thực đơn và xu hướng; thẻ giờ mở cửa.

### Tuần 12 — Hỏi đáp về quán, giao diện, đo giai đoạn 1

- [ ] **B** `metrics.yaml` (≥ 25 chỉ số), `query_metric`, công cụ đọc dữ liệu sống bằng `ai_ro`; agent đơn cho tra cứu.
- [ ] **B** E-QA (150 câu, script đáp án độc lập).
- [ ] **C** Trang Bản tin (bản template), khung hỏi đáp; trạng thái rỗng và lỗi.
- [ ] **Cả nhóm** Điền phần giai đoạn 1 của file 11; viết chương kết quả GĐ1.
- [ ] **Mốc giai đoạn 1:** demo đủ các câu hỏi trong bảng đầu file 16 trên dữ liệu mô phỏng có thời tiết thật.

## Giai đoạn 2 — Đa tác tử (tuần 13–17)

### Tuần 13 — Khung LangGraph và công cụ

- [ ] **C** Bọc mọi hàm GĐ1 thành công cụ có schema và `evidence_id` (file 09, 16, 17).
- [ ] **C** Planner, ba agent phân tích chạy song song, ngân sách; `agent_run`, `agent_step`.
- [ ] **B** Bộ định tuyến `LOOKUP` / `ANALYSIS` / `PLANNING` / `STRATEGY`; đo độ chính xác.

### Tuần 14 — Chat và SSE

- [ ] **C** `/advisor/chat`, SSE qua gateway (cấu hình timeout); Writer.
- [ ] **B** Bộ nhớ hội thoại ngắn, bộ nhớ sở thích.
- [ ] **A+B** Viết 80 câu hỏi chuẩn (thêm nhóm nguyên liệu, xu hướng, giờ mở cửa), `must_include`, `must_not`.

### Tuần 15 — Strategist, Critic, duyệt, đóng vòng

- [ ] **C** Strategist (`simulate_promo`), Critic (code + LLM), tối đa 2 vòng.
- [ ] **C** `action_proposal`, `interrupt`, approve/reject, thực thi mọi loại hành động ở file 09, audit.
- [ ] **A** `decision_outcome` cho mọi loại; `sim daily` đọc `action_audit` và áp tác dụng.

### Tuần 16 — Bản tin và trang Trợ lý

- [ ] **C** Bản tin 6:00 dùng agent; thông báo "tối nay" 14:00 qua communication-service (C1).
- [ ] **C** Trang Trợ lý: tiến trình, trích dẫn bấm được, thẻ đề xuất, trace.
- [ ] **B** Học từ chỉnh sửa trả lời; E-RP (3 người chấm).

### Tuần 17 — Đánh giá giai đoạn 2

- [ ] **Cả nhóm** Chạy A–E trên 80 câu; chấm mù; Wilcoxon; chi phí, độ trễ; tiết kiệm nhờ bộ định tuyến.
- [ ] Điền phần giai đoạn 2 của file 11.

### Tuần 18 — Hoàn thiện

- [ ] Báo cáo theo dàn ý ở file 13; slide; video demo 5 phút (kịch bản ở file 13).
- [ ] `bootstrap.ps1` chạy từ đầu trên một máy sạch; README.
- [ ] Dọn code, test xanh, merge vào `main`, tag phiên bản nộp.

## Phân công gợi ý

| Người | Làn | File chính | Thực nghiệm |
|---|---|---|---|
| A | Dữ liệu và dự báo | 03, 06, 15, 16 (sự kiện, giờ mở cửa) | E2, E3, E-ING, E-EV, E-OH |
| B | Ngôn ngữ và kinh doanh | 05, 07, 08, 16 (xu hướng), 17 | E1, E4, E5, E-TR, E-RP, E-QA |
| C | Hệ thống, giao diện, agent | 09, 10, 14 | E6, E7 |

Nhóm 2 người: C chia cho A (service Java, kho) và B (giao diện, agent), và kéo dài thêm 2–3 tuần, hoặc cắt theo mục dưới.

## Nếu thiếu thời gian: thứ tự cắt

1. Google Trends (chỉ dùng dữ liệu nền tảng).
2. PhoBERT fine-tune.
3. Chế độ `sim live`.
4. Học từ chỉnh sửa trả lời (giữ nháp và kiểm tra).
5. Cấu hình E (giữ A–D).
6. Copula (dùng cộng phân vị, ghi rõ là xấp xỉ bảo thủ).
7. Phân tích giờ mở cửa.
8. API bóng đá (nhập sự kiện bằng tay).
9. Gợi ý thay món (giữ phát hiện xu hướng).

**Không cắt:** mô phỏng có đáp án; dự báo có thời tiết; newsvendor và danh sách nhập hàng; từ ý kiến đến hành động; nháp trả lời có kiểm tra; Critic; mọi bảng đánh giá.
