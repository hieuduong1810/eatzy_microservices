# 19. Kết quả đo (trên dữ liệu mô phỏng)

Lệnh: `docker exec eatzy-ai-service python -m eval.run_eval`. Mọi con số dưới đây đo trên **dữ liệu mô phỏng**, không phải dữ liệu thật.

| Hạng mục | Kết quả | Đọc thế nào |
|---|---|---|
| Dự báo nhu cầu (WAPE, 15 quán) | mô hình 0,354; trung bình 7 ngày 0,358; cùng thứ 0,360 | Chỉ nhỉnh hơn mốc đơn giản rất ít |
| Khoảng dự báo 80% | phủ 81,6% | Khoảng tin cậy khớp |
| Chính sách chuẩn bị (newsvendor) | lãi +0,16%; bán 15.413 so với 15.135 phần | Lợi ích gần như không đáng kể. `exp_profit_gain` hiển thị trong bản tin là kỳ vọng của mô hình, không phải mức đã đo |
| Phát hiện sự cố qua đánh giá | S1 trễ 5 ngày, S3 6 ngày, S14 3 ngày; báo nhầm 3/150 quán-tuần (2%) | |
| Thất thoát kho (S9) | báo đúng "Đùi gà" ở mốc 08/12; không báo nhầm quán khác | Các mốc tuần trước đó chưa phát hiện |
| Độ co giãn giá | 8/96 món đủ tin cậy (MAE 0,33); toàn bộ 50 món ước lượng được MAE 1,68 | Phần lớn món phải trả "chưa đủ dữ liệu" |
| Trích vấn đề từ đánh giá (5.881 câu) | micro P 1,00, R 0,91, F1 0,95 | Lần đo đầu F1 0,65 do quy tắc "giá đắt" nhận nhầm chữ "đặt". Từng mã F1 0,83–1,00 |

Lưu ý:
- Văn bản đánh giá do mẫu sinh ra, nên F1 là cận trên.
- Precision 1,00 chỉ có được vì mẫu câu và từ điển cùng do nhóm viết; không suy ra độ chính xác trên văn bản người thật.
- Hỏi đáp và nháp phản hồi chạy bằng quy tắc và mẫu câu (chưa có khóa LLM).

## Chưa làm so với kế hoạch
Multi-agent LangGraph và SSE, kịch bản S10, quán nền, phản thực (counterfactual), mô phỏng chạy hằng ngày và nạp qua Kafka, thông báo AI.

## Kiểm thử chức năng đã chạy (10/12/2026)
- 10 kiểm thử tự động của AI service (trích đánh giá, combo, cách ly dữ liệu giữa quán) đều đạt.
- Tự trừ kho đầu cuối: một đơn thử đi qua sẵn sàng → lấy hàng → đến nơi → đã giao; kho trừ đúng định mức ở cả 6 nguyên liệu. Đơn thử đã được xóa sau khi kiểm tra.
- Trên trình duyệt: khai nguyên liệu (trang Kho và màn sửa món), ca làm, ngày nghỉ, hỏi đáp, bỏ qua đề xuất.
- Chưa có kiểm thử tự động cho các service Java và giao diện.
