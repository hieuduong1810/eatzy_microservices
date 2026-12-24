# eatzy-sim — bộ mô phỏng dữ liệu cho Eatzy Advisor

Sinh dữ liệu thống nhất cho 15 quán, 2.000 khách, 60 tài xế từ 01/09/2026 đến hôm qua, ghi thẳng vào các CSDL của Eatzy
(tên cột đọc từ `information_schema`). Thiết kế: `docs/ai-advisor/03-du-lieu-va-mo-phong.md`.

```powershell
./run.ps1 backfill                       # dựng lại toàn bộ (xóa dữ liệu cũ trong các DB local)
./run.ps1 backfill --from 2026-09-01 --to 2026-09-07
./run.ps1 reset --confirm
```

Cần: Docker, MariaDB local (cổng 3307) đã được Flyway tạo bảng (mỗi service Java tự chạy migration khi khởi động trên DB trống). Python chạy trong container.

Để có đúng bộ dữ liệu dùng trong báo cáo (64.800 đơn, 6.903 đánh giá), chạy:

```powershell
./run.ps1 backfill --from 2026-09-01 --to 2026-12-08
```

Ngày kết thúc phải khớp `ADVISOR_TODAY` (2026-12-09) trong `docker-compose.local.yml`. Bộ mô phỏng cũng ghi biểu phí giao hàng và số dư ví giả lập để đặt được đơn mới khi demo; Advisor không đọc các bảng này.

**Đã làm:** quán/món/giá/giá vốn, thời tiết thật Open-Meteo, lịch (lễ, rằm, thi), nhu cầu NegBin theo giờ × thứ × thời tiết × uy tín × khuyến mãi,
chọn món logit có độ co giãn, hết hàng và nhu cầu bị che, vận hành (chế biến, tài xế, giao, hủy), voucher, review có khía cạnh đáp án,
trả lời của chủ quán, kho nguyên liệu (định mức khai báo lệch định mức thật ±10%, nhập hàng, kiểm kê, hủy, thất thoát), giờ mở cửa, ca nhân viên,
lượt xem theo giờ (kể cả lúc đóng cửa), kịch bản S1–S14 (S10: lịch bóng đá tự đặt, 23 trận, nạp vào `eatzy_ai_db.event` như dữ liệu công khai). Đáp án ẩn ở schema `eatzy_sim_db`.

**Chưa làm / khác thiết kế:** văn bản review sinh bằng mẫu (không gọi LLM); chưa có 25 quán nền; lịch bóng đá S10 là lịch tự đặt (không phải lịch thật); S11 chỉ Gà rán A bán hai loại món có xu hướng; lịch rằm/mùng 1 là xấp xỉ;
chưa có `counterfactual`, `sim daily/live`; tiêu hao nguyên liệu ghi gộp theo ngày (không theo từng đơn).
