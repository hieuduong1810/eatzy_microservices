# 11 — Kế hoạch thực nghiệm và bảng kết quả

> **Quy tắc:** chỉ điền số đã chạy thật. Mỗi bảng ghi `ngày chạy`, `commit`, `model`, `cấu hình`. Ô chưa có số thì để `—`. Script tương ứng nằm trong `eatzy-ai-service/eval/`, chạy lại được bằng một lệnh.

## 0. Thiết lập chung

| Mục | Giá trị |
|---|---|
| Dữ liệu | Mô phỏng `eatzy-sim` seed 2026, 01/09/2026 → ngày cắt `CUTOFF` (ghi rõ) |
| Thời tiết | Open-Meteo archive và historical forecast, 5 cụm Thủ Đức |
| Tập test review | VLSP 2018 ABSA (đã ánh xạ) và 300 review nhóm gán |
| Phần cứng | ghi cấu hình máy |
| LLM | ghi model, ngày gọi (model của nhà cung cấp có thể thay đổi theo thời gian) |

## 1. Review Intelligence (MT1, CH3)

**E1.1 — Trích xuất khía cạnh**

| Cấu hình | P | R | F1 (khía cạnh, cảm xúc) | Acc cảm xúc tổng | Chi phí / 1.000 review | Ghi chú |
|---|---|---|---|---|---|---|
| Zero-shot, flash-lite | — | — | — | — | — | |
| Few-shot 6, flash-lite | — | — | — | — | — | |
| Few-shot 6, flash | — | — | — | — | — | |
| PhoBERT fine-tune trên VLSP train (tùy chọn) | — | — | — | — | — | |
| Few-shot + tiền xử lý PyVi (thí nghiệm phụ) | — | — | — | — | — | |

Báo cáo riêng F1 theo từng khía cạnh và theo hai tập (VLSP, nhóm gán).

**E1.2 — Bằng chứng:** tỷ lệ `evidence` khớp nguyên văn trước và sau khi kiểm tra: — / —.

**E1.3 — Phát hiện sự cố**

| Kịch bản | Có cảnh báo? | Ngày bắt đầu | Ngày cảnh báo | Độ trễ (ngày) | Báo động giả trong 28 ngày quanh đó |
|---|---|---|---|---|---|
| S1 đóng gói | — | 05/10 | — | — | — |
| S3 vị | — | 02/11 | — | — | — |
| S5 quá tải | — | tuần thi | — | — | — |

**E1.4 — Báo cáo tuần:** tỷ lệ qua kiểm tra bằng code ở lần 1: —; sau tối đa 2 lần sinh lại: —; điểm người chấm (1–5): —.

## 2. Dự báo nhu cầu (MT2, CH1)

**E2.1 — Backtest, tầm 1 ngày, toàn bộ món**

| Mô hình | WAPE | MASE | Pinball | Coverage 80% | Bias |
|---|---|---|---|---|---|
| M0 seasonal naive | — | — | n/a | n/a | — |
| M1 TB 4 ngày cùng thứ | — | — | n/a | n/a | — |
| M2 LightGBM, không thời tiết | — | — | — | — | — |
| M3 LightGBM, dự báo thời tiết | — | — | — | — | — |
| M4 LightGBM, thời tiết thực tế (rò rỉ) | — | — | — | — | — |

**E2.2 — Theo điều kiện (WAPE M2 → M3)**

| Điều kiện | Số ngày-món | M2 | M3 | Cải thiện |
|---|---|---|---|---|
| Ngày mưa tối ≥ 5 mm | — | — | — | — |
| Ngày nóng ≥ 33°C | — | — | — | — |
| Ngày lễ, đặc biệt | — | — | — | — |
| Ngày thường | — | — | — | — |
| Nhóm đồ uống | — | — | — | — |
| Nhóm món nước, lẩu | — | — | — | — |

**E2.3 — Theo tầm dự báo (WAPE M3):** h=1 —, h=3 —, h=7 —.

**E2.4 — Doanh số so với nhu cầu thật:** WAPE so với `qty_sold` — ; so với nhu cầu thật (`sim_lost_demand`) — ; có và không có unconstraining.

## 3. Chuẩn bị món (MT3, CH2) — phát lại 4 tuần cuối với nhu cầu thật

| Chính sách | Chi phí thừa | Lãi mất do thiếu | Tổng chi phí | Fill rate | Số lần hết hàng | Phần đổ bỏ | So với P0 |
|---|---|---|---|---|---|---|---|
| P0 chủ quán (TB7 × 1.1) | — | — | — | — | — | — | 0% |
| P1 q = P50 (M3) | — | — | — | — | — | — | — |
| P2 newsvendor (M2) | — | — | — | — | — | — | — |
| P3 newsvendor (M3) | — | — | — | — | — | — | — |
| P* oracle | — | — | — | — | — | — | — |

## 4. Giá và khuyến mãi (MT4)

**E4.1 — Độ co giãn:** MAE(ε̂, ε) = —; tỷ lệ CI 90% chứa ε thật = —; chia theo số mức giá (1, 2, ≥ 3).

**E4.2 — Lợi nhuận phản thực tế 4 tuần**

| Chính sách | Lợi nhuận | Doanh thu | Regret so với oracle |
|---|---|---|---|
| Không khuyến mãi | — | — | — |
| Ngẫu nhiên cùng ngân sách | — | — | — |
| Quy tắc "giảm 10% ngày ế" | — | — | — |
| Advisor | — | — | — |
| Oracle (biết ε thật) | — | — | 0 |

## 5. Menu engineering (MT5)

| Thí nghiệm | Kết quả |
|---|---|
| Tỷ lệ đổi lớp tuần-tuần khi không có sự kiện | — |
| S2 phát hiện món tụt lớp sau tăng giá | — |
| S3 gợi ý làm lại món | — |
| Combo đề xuất so với combo ngẫu nhiên: lợi nhuận, AOV | — |
| Điểm chuyên gia 20 gợi ý (1–5) | — |

## 6. Đa tác tử (MT6, CH4)

| Cấu hình | Đúng số liệu | Phủ sự kiện | Vi phạm | Trích dẫn hợp lệ | Điểm người chấm | Token / câu | USD / câu | p50 / p95 (s) |
|---|---|---|---|---|---|---|---|---|
| A 1 agent | — | — | — | — | — | — | — | — |
| B 1 agent + Critic | — | — | — | — | — | — | — | — |
| C multi-agent | — | — | — | — | — | — | — | — |
| D multi-agent + Critic | — | — | — | — | — | — | — | — |
| E D, Critic chỉ bằng code | — | — | — | — | — | — | — | — |

Kiểm định D so với A (Wilcoxon): p = —. Độ đồng thuận người chấm (Krippendorff's α): —.

## 7. Vận hành

| Chỉ số | Giá trị |
|---|---|
| Thời gian phân tích 1 review (p95) | — |
| Thời gian backfill toàn bộ | — |
| Thời gian huấn luyện M3 | — |
| Thời gian job dự báo mỗi sáng | — |
| Chi phí LLM mỗi quán mỗi ngày | — |
| Độ trễ API đọc (p95) | — |
| Độ chính xác Router (`LOOKUP` / còn lại) | — |
| Chi phí tiết kiệm nhờ Router so với luôn chạy đa tác tử | — |

## 8. Nguyên liệu và nhập hàng (MT8, file 15)

### E-ING-1. Chính sách nhập — phát lại 4 tuần cuối

| Chính sách | Ngày thiếu nguyên liệu | Đơn mất vì thiếu | Giá trị hủy (VND) | Tồn bình quân (VND) | Tổng chi phí (VND) | % so với par level |
|---|---|---|---|---|---|---|
| Par level của chủ quán | — | — | — | — | — | 0% |
| S theo P50 cộng thẳng | — | — | — | — | — | — |
| S theo copula, τ tối ưu | — | — | — | — | — | — |

### E-ING-2 đến E-ING-4

| Thí nghiệm | Chỉ số | Kết quả |
|---|---|---|
| E-ING-2 Copula so với cộng thẳng | Coverage 80% của nhu cầu nguyên liệu; pinball | — |
| E-ING-3 Hao hụt (S9) | Phát hiện sau mấy kỳ kiểm kê; số cảnh báo sai trên 14 quán còn lại | — |
| E-ING-4 Dự báo trong ngày | WAPE buổi tối: bản 6:00 so với 14:00 | — |

## 9. Xu hướng, sự kiện, giờ mở cửa (MT9, file 16)

| Thí nghiệm | Chỉ số | Kết quả |
|---|---|---|
| Gán `dishType` | Accuracy trên 200 món gán tay | — |
| E-TR-1 Phát hiện xu hướng (S11) | Tuần phát hiện `RISING` sau khi bắt đầu; nhãn sai trên các loại khác | — |
| E-TR-2 Gợi ý thay món | Dấu đúng; sai số Δdoanh thu so với phản thực tế; tỷ lệ giá trị thật trong [P10, P90] | — |
| E-EV Sự kiện (S10) | WAPE các tối có trận: M3 có và không có feature sự kiện | — |
| E-OH Giờ mở cửa (S12, S13) | Dấu đúng; sai số lợi nhuận tuần so với phản thực tế | — |

## 10. Tri thức quán: hành động, phản hồi, hỏi đáp (MT10, MT11, CH5; file 17)

### E-ACT. Từ ý kiến đến hành động

| Chỉ số | Kết quả |
|---|---|
| F1 cặp (khía cạnh, mã vấn đề) trên tập test | — |
| S14: đề xuất đúng hành động (`reduce_salt` chứ không `standardize`) và đúng món | — |
| Vòng `decision_outcome` trong chế độ daily: báo `IMPROVED` sau mấy ngày | — |

### E-RP. Phản hồi khách (120 review, 3 người chấm mù)

| Cấu hình | Đúng vấn đề | Đúng giọng quán | Không hứa sai | Tự nhiên | Vi phạm chính sách (code) |
|---|---|---|---|---|---|
| (a) Prompt chung chung | — | — | — | — | — |
| (b) + hồ sơ, chính sách | — | — | — | — | — |
| (c) Đầy đủ: + dữ kiện đơn, ví dụ văn phong, kiểm tra | — | — | — | — | — |

Krippendorff's α: —. `edit_ratio` trung bình khi dùng thử: —.

### E-QA. Hỏi đáp về quán (150 câu)

| Chỉ số | Kết quả |
|---|---|
| Đúng số liệu | — |
| Chọn đúng công cụ | — |
| Hỏi lại đúng lúc (15 câu mơ hồ) | — |
| Từ chối đúng (20 câu ngoài phạm vi hoặc hỏi dữ liệu quán khác) | — |
| p50 / p95 độ trễ (s) | — |
| USD / câu | — |
