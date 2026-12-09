# 13 — Rủi ro, cách trình bày dữ liệu, dàn ý báo cáo và kịch bản demo

## 1. Rủi ro và cách giảm

| Rủi ro | Mức | Cách giảm |
|---|---|---|
| Mô phỏng quá "đẹp", mô hình học lại đúng công thức nên kết quả cao giả tạo | Cao | Nhiễu NegBin; tham số dao động theo quán; có sự kiện không mô hình hóa (shock ngẫu nhiên); hiệu ứng thời tiết có trễ và tương tác. Báo kết quả trên cả kịch bản "nhiễu cao". Nói rõ hạn chế này trong báo cáo |
| LLM tự chấm bài LLM sinh ra | Cao | Tập test trích xuất là văn bản người viết (VLSP, nhóm gán) |
| Hết quota hoặc tốn tiền Gemini | Trung bình | Gom lô, cache, flash-lite cho việc khối lượng lớn, trần chi phí mỗi ngày, `llm_call` để theo dõi |
| Open-Meteo đổi API hoặc lỗi mạng | Thấp | Cache parquet; job lấy lại 5 ngày; dự báo dùng snapshot gần nhất, kèm cờ "thời tiết cũ" |
| Loader ghi sai cấu trúc bảng Hibernate | Trung bình | Đọc `information_schema`; test so cột; chạy trên DB rỗng trước |
| Rò rỉ dữ liệu giữa các quán | Cao | `restaurant_id` từ token; lọc ở repository; test tự động |
| Prompt injection trong review | Trung bình | Review là dữ liệu có đánh dấu; công cụ chỉ đọc; hành động phải duyệt |
| Kết luận nhân quả sai | Trung bình | Critic; nhãn "có liên quan"; hiển thị yếu tố khác (thời tiết, lễ) cạnh mọi chẩn đoán |
| Multi-agent chậm hoặc đắt | Trung bình | Bản tin sinh nền; chat có SSE; đo chi phí và báo trung thực |
| Thiếu thời gian | Cao | Thứ tự cắt ở file 12; mỗi mốc có demo độc lập |
| Sửa service Java làm vỡ tính năng đang chạy | Trung bình | Cột mới nullable; test Java cho mọi thay đổi; làm trên nhánh con; chạy lại luồng đặt đơn đầy đủ trước khi merge |
| Nạp mô phỏng nhầm vào CSDL dùng chung hoặc production | Cao | Mỗi người CSDL riêng trên máy (cổng 3307); loader từ chối chạy nếu host không phải localhost/127.0.0.1 trừ khi có cờ `--i-know`; mọi bản ghi có `sim_run_id` |
| Lời khuyên sửa công thức sai, gây hại | Trung bình | Hành động lấy từ sổ tay có khoảng tham số; `HYGIENE` không bao giờ sinh tự do, luôn yêu cầu chủ quán xử lý trực tiếp; nhãn "AI đề xuất — bạn quyết định" |
| Nháp trả lời hứa quá chính sách | Trung bình | Kiểm tra `promises` bằng code; chủ quán luôn đọc trước khi gửi |
| Lộ dữ liệu quán khác qua xu hướng thị trường | Trung bình | Ngưỡng ≥ 5 quán, test tự động; không nêu tên quán |
| Ít sự kiện bóng đá, hiệu ứng ước lượng không chắc | Trung bình | Gộp theo nhóm món và toàn bộ quán; báo khoảng tin cậy; ghi "chưa chắc chắn" khi khoảng rộng |
| API bóng đá đổi điều khoản hoặc không có giải cần | Thấp | Sự kiện nhập tay vẫn chạy; lịch cache trong `events.yaml` |
| Chủ quán không nhập kho, định mức | Trung bình (ngoài đồ án) | Định mức mẫu, ABC chỉ theo dõi 8–15 nguyên liệu; tính năng nhập hàng tự ẩn khi không có dữ liệu |

## 2. Trình bày dữ liệu trung thực (quan trọng khi bảo vệ)

Dữ liệu đơn, đánh giá và tồn món được **mô phỏng** với dấu thời gian từ 01/09/2026, để hệ thống có hơn ba tháng lịch sử ngay khi bắt đầu. Đây là cách làm hợp lệ **khi được ghi rõ**. Viết như sau trong báo cáo và slide:

- Chương Dữ liệu có mục riêng **"Bộ mô phỏng thị trường giao đồ ăn"**: mục đích, mô hình nhu cầu, tham số, nguồn thật (thời tiết Open-Meteo, lịch lễ), kịch bản S1–S14, phản thực tế, seed để tái lập.
- Bảng nguồn dữ liệu có cột "thật hay mô phỏng" (như bảng ở file 03, mục 1).
- Không viết "thu thập từ người dùng", "dữ liệu thực tế từ tháng 9" cho phần mô phỏng.
- Biến điểm yếu thành điểm mạnh: mô phỏng có đáp án cho phép đo nhu cầu bị che, regret lợi nhuận và độ trễ phát hiện sự cố, những thứ dữ liệu thật không đo được. Nhiều nghiên cứu về tồn kho và định giá cũng đánh giá trên dữ liệu mô phỏng vì lý do này.
- Phần Hạn chế: kết quả trên mô phỏng chưa chắc giữ nguyên trên dữ liệu thật; hướng tiếp theo là chạy thử với 1–2 quán thật.

Nếu hội đồng hỏi "sao dữ liệu có từ tháng 9 mà nhóm mới làm?" thì trả lời thẳng: đó là dữ liệu mô phỏng có mốc thời gian lùi về tháng 9, sinh bằng bộ mô phỏng của nhóm, với thời tiết là số liệu thật của tháng 9 đến nay. Câu trả lời này rõ ràng và có giá trị học thuật. Một câu trả lời lấp lửng thì mất điểm.

## 3. Dàn ý báo cáo đồ án 2

1. **Mở đầu:** bối cảnh, bài toán, mục tiêu (MT1–MT11), câu hỏi nghiên cứu (CH1–CH5), phạm vi, đóng góp.
2. **Cơ sở lý thuyết và nghiên cứu liên quan**
   - Hệ hỗ trợ ra quyết định; mô hình DIKW.
   - Phân tích cảm xúc theo khía cạnh (ABSA); VLSP 2018; LLM cho trích xuất có cấu trúc.
   - Dự báo chuỗi thời gian bán lẻ: baseline, gradient boosting, hồi quy phân vị, conformal; dự báo nhu cầu bị che.
   - Bài toán newsvendor; chính sách kho xem xét định kỳ (R, S); copula Gaussian cho nhu cầu tương quan.
   - Độ co giãn giá; mô hình phân cấp; định giá khuyến mãi.
   - Menu engineering (Kasavana–Smith); luật kết hợp (FP-Growth); phát hiện xu hướng bằng hồi quy Poisson.
   - Đánh giá phản thực tế (counterfactual) trong mô phỏng.
   - Sinh văn bản có ràng buộc (grounded generation) cho phản hồi khách; lớp chỉ số (semantic layer) so với text-to-SQL.
   - Agent LLM, multi-agent, tool use, human-in-the-loop; kiểm soát ảo giác.
3. **Phân tích hệ thống hiện tại và các thay đổi:** kiến trúc microservices Eatzy, dữ liệu có sẵn, khoảng trống, những gì đã sửa ở từng service (file 14) và lý do.
4. **Dữ liệu:** nguồn thật (thời tiết, lễ, lịch thi đấu); bộ mô phỏng (mô hình, tham số, kiểm tra hợp lý, kịch bản S1–S14, quán nền, phản thực tế, vòng tác dụng của hành động); tập nhãn vàng và độ đồng thuận.
5. **Thiết kế giải pháp:** kiến trúc, CSDL, ETL, bảo mật; bốn module chính; nguyên liệu; xu hướng, sự kiện, giờ mở cửa; tri thức quán; hệ đa tác tử.
6. **Cài đặt:** công nghệ, các điểm kỹ thuật khó (unconstraining, chống rò rỉ thời tiết, kiểm tra bằng chứng, interrupt và duyệt).
7. **Thực nghiệm và đánh giá:** các bảng ở file 11, kèm phân tích lỗi, ví dụ đúng và sai, chi phí.
8. **Giao diện và kịch bản sử dụng:** ảnh màn hình, một ngày của chủ quán.
9. **Kết luận, hạn chế, hướng phát triển.**
10. **Phụ lục:** prompt, schema, hướng dẫn gán nhãn, cấu hình mô phỏng, danh sách câu hỏi chuẩn.

## 4. Kịch bản demo (10–12 phút)

1. **(1 phút) Bối cảnh:** quán "Gà Rán A" trên Eatzy, dashboard cũ chỉ có số liệu.
2. **(2 phút) Bản tin sáng:** mai mưa 17–20h, tối có trận Ngoại hạng Anh, dự báo đơn tối +30%. Chuẩn bị 56 phần gà (thay vì 49); đặt thêm 3kg ức gà trước 15:00; 17–21h cần 4 người đóng gói. Bấm "Áp dụng vào tồn" và "Tạo phiếu đặt".
3. **(1.5 phút) Review:** cảnh báo đóng gói tháng 10 (S1), bằng chứng tô sáng; chuyển sang Cơm tấm B: "sườn bị chê mặn" (S14), hành động "giảm khoảng 10% nước mắm", gợi ý liên quan phiếu nhập NCC mới. Bấm "Đã áp dụng".
4. **(1 phút) Phản hồi:** mở một review 2 sao giao trễ; nháp nói đúng "đơn giao 52 phút", đúng giọng quán, không hứa quá chính sách; sửa một chữ, gửi.
5. **(1.5 phút) Dự báo và kho:** fan chart trà sữa tuần nóng (S4), nhu cầu bị che; so chi phí P0 với P3; tab Hao hụt phát hiện S9.
6. **(1.5 phút) Thị trường:** gà sốt cay đang lên trong khu (S11), gợi ý thay món có khoảng ước tính; Cơm tấm B nên mở đến 23h cuối tuần (S12).
7. **(2 phút) Trợ lý:** hỏi nhanh "Còn bao nhiêu ức gà?" (Router đi đường tra cứu, trả lời 2 giây), rồi hỏi "Vì sao giữa tháng 10 đơn giảm và tuần sau tôi nên làm gì?". Xem các agent chạy, Critic sửa một câu khẳng định nhân quả, duyệt voucher nháp.
8. **(0.5 phút) Đóng vòng:** chạy `sim daily` cho 3 ngày; bản tin báo "tỷ lệ chê mặn đã giảm".
9. **(1 phút) Kết quả:** 3–4 con số chính từ file 11 (đã đo thật).

Chuẩn bị sẵn: tài khoản demo, dữ liệu đã backfill, cache LLM cho câu hỏi demo (phòng mất mạng), video quay dự phòng.
