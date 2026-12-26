# 01 — Đề tài, mục tiêu và phạm vi

## 1. Bài toán

Một quán ăn trên nền tảng giao đồ ăn hằng ngày phải ra nhiều quyết định nhỏ nhưng tốn tiền:

| Câu hỏi của chủ quán | Hệ quả nếu sai |
|---|---|
| Ngày mai nấu bao nhiêu phần mỗi món? | Thừa thì đổ bỏ; thiếu thì mất đơn, khách hủy |
| Chiều nay mưa, có cần thêm người đóng gói không? | Đơn trễ, khách chê, rating giảm |
| Có nên giảm giá món X cuối tuần này không, giảm bao nhiêu? | Giảm sai làm mất lợi nhuận |
| Khách đang phàn nàn gì nhiều nhất, từ khi nào? | Vấn đề âm ỉ kéo tụt doanh thu nhiều tuần |
| Món nào nên giữ, món nào nên bỏ hoặc làm lại? | Thực đơn phình to, tốn nguyên liệu |
| Mai cần nhập thêm nguyên liệu gì, bao nhiêu, đặt trước mấy giờ? | Hết nguyên liệu giữa giờ cao điểm, hoặc nhập thừa rồi hỏng |
| Tối nay có trận bóng, trời mưa: đơn tăng bao nhiêu? | Thiếu hàng, thiếu người đúng lúc đông nhất |
| Món nào đang "lên", món nào đang "nguội" trong khu? | Giữ món hết thời, bỏ lỡ món đang được tìm |
| Có nên mở cửa muộn hơn, nghỉ khung giờ vắng? | Trả lương cho giờ không có khách, bỏ lỡ khách khuya |
| Khách chê mặn: sửa công thức thế nào, trả lời khách ra sao? | Sửa sai chỗ; trả lời chung chung hoặc hứa quá chính sách |
| Còn bao nhiêu ức gà, tuần này lãi món nào nhất? | Phải mở nhiều màn hình, tự tính tay |

Dashboard hiện tại của Eatzy (`RestaurantReportService`) cho biết **cái gì đã xảy ra** (doanh thu, số đơn, điểm sao). Nó chưa trả lời được **vì sao** và **nên làm gì tiếp**.

## 2. Mục tiêu

**Mục tiêu tổng quát:** xây dựng một hệ hỗ trợ ra quyết định (Decision Support System) cho chủ quán. Hệ này kết hợp dữ liệu giao dịch, đánh giá của khách và dữ liệu ngoại vi (thời tiết, lịch lễ) để đưa ra đề xuất hành động có bằng chứng, đo được độ chính xác, và luôn để chủ quán quyết định cuối.

**Mục tiêu cụ thể:**

| Mã | Mục tiêu | Đo bằng |
|---|---|---|
| MT1 | Trích xuất khía cạnh và cảm xúc từ đánh giá tiếng Việt | F1 theo cặp (khía cạnh, cảm xúc) trên tập nhãn vàng |
| MT2 | Dự báo số phần bán theo món, 1–7 ngày, có dùng thời tiết | WAPE, MASE, pinball loss; mức cải thiện so với mô hình không dùng thời tiết |
| MT3 | Đề xuất số phần chuẩn bị giúp giảm chi phí thừa và thiếu | Chi phí (thừa + mất đơn) so với cách chủ quán đang làm, đo trong mô phỏng |
| MT4 | Ước lượng độ co giãn giá và đề xuất khuyến mãi có lợi | Sai số so với độ co giãn thật của mô phỏng; regret lợi nhuận |
| MT5 | Phân loại thực đơn và gợi ý combo | Đối chiếu với kịch bản cài sẵn; lift của luật kết hợp |
| MT6 | Hệ đa tác tử trả lời câu hỏi tự do và sinh bản tin sáng | Độ đúng số liệu, trích dẫn hợp lệ, điểm người chấm; so với một agent |
| MT7 | Phát hiện các sự cố đã cài vào mô phỏng | Recall, độ trễ phát hiện (số ngày) |
| MT8 | Đề xuất nhập nguyên liệu và phát hiện hao hụt | Số ngày thiếu, giá trị hủy, tổng chi phí so với cách đặt cố định; độ trễ phát hiện S9 |
| MT9 | Phát hiện xu hướng loại món, gợi ý thay món, gợi ý giờ mở cửa | Độ trễ phát hiện S11; dấu đúng và sai số so với kết quả phản thực tế của mô phỏng (S11–S13) |
| MT10 | Biến ý kiến tiêu cực thành hành động cụ thể và đo lại hiệu quả | F1 mã vấn đề; S14 được đề xuất đúng; vòng `decision_outcome` báo đúng chiều |
| MT11 | Soạn phản hồi đúng giọng quán, đúng chính sách; trả lời câu hỏi về quán | Điểm người chấm, tỷ lệ vi phạm chính sách; độ đúng số liệu của hỏi đáp (E-QA) |

## 3. Câu hỏi nghiên cứu

- **CH1.** Thêm biến thời tiết (dự báo, không phải thời tiết thực tế) cải thiện dự báo nhu cầu món ăn giao tận nơi bao nhiêu, và ở nhóm món nào?
- **CH2.** Đề xuất số phần chuẩn bị theo mô hình newsvendor trên dự báo phân vị giảm được bao nhiêu chi phí so với quy tắc "trung bình 7 ngày × 1.1"?
- **CH3.** LLM trích xuất khía cạnh (zero-shot, few-shot) đạt độ chính xác bao nhiêu trên đánh giá tiếng Việt thật, so với mô hình học có giám sát?
- **CH4.** Kiến trúc đa tác tử có agent phản biện có trả lời chính xác hơn một agent duy nhất không, và đắt hơn bao nhiêu?
- **CH5 (phụ).** Đưa dữ kiện đơn hàng và tri thức của quán vào lời nhắc có làm phản hồi khách tốt hơn và ít vi phạm chính sách hơn so với lời nhắc chung chung không?

## 4. Phạm vi

### Trong phạm vi

- Phía **chủ quán** (`apps/restaurant`). Không làm tính năng AI cho khách hay tài xế.
- Bốn module ở giai đoạn 1 (file 05–08), cùng các phần mở rộng: nguyên liệu và nhập hàng (15), xu hướng, sự kiện, giờ mở cửa (16), tri thức quán, phản hồi, hỏi đáp (17). Hệ đa tác tử ở giai đoạn 2 (09).
- **Sửa và bổ sung các service hiện có** để có đủ dữ liệu: giá vốn, kho nguyên liệu, giờ mở cửa, ca nhân viên, sự kiện đơn, review gắn quán (file 14).
- Dữ liệu: thời tiết thật (Open-Meteo), lịch lễ Việt Nam, lịch thi đấu bóng đá, và bộ mô phỏng cho đơn, đánh giá, tồn món, nguyên liệu, lượt xem từ 01/09/2026.
- Khu vực: TP. Thủ Đức, TP.HCM (quanh làng đại học). Khu này có đặc trưng sinh viên rõ ràng, nên lịch học và lịch thi trở thành biến giải thích.

### Ngoài phạm vi (ghi vào phần "Hướng phát triển")

- Tự động đổi giá theo từng khách (dynamic pricing cá nhân hóa). Đề tài chỉ đề xuất khuyến mãi theo thời gian và nhóm món.
- Kho như một ERP: theo lô, hạn dùng từng lô, nhiều kho, kế toán giá vốn. Đề tài làm kho nguyên liệu mức quán nhỏ: định mức, nhập, kiểm kê, hủy, tồn lý thuyết (file 15).
- Tự gửi đơn đặt hàng cho nhà cung cấp, tự đổi giá, tự đổi giờ mở cửa. Hệ thống chỉ tạo nháp; chủ quán xác nhận.
- Thu thập dữ liệu từ nền tảng bên ngoài. Xem lý do trong file 03.

## 5. Đóng góp của đề tài

1. **Một pipeline phân tích đánh giá tiếng Việt theo khía cạnh**, có kiểm tra bằng chứng bằng code, chạy theo sự kiện (Kafka) trong kiến trúc microservices sẵn có.
2. **Một mô hình dự báo nhu cầu theo món có dùng dự báo thời tiết**, kèm khoảng dự báo và quy tắc ra quyết định newsvendor, đánh giá bằng backtest và bằng chi phí trong mô phỏng.
3. **Một bộ mô phỏng thị trường giao đồ ăn có kiểm soát.** Bộ này có thời tiết thật và có "đáp án" (độ co giãn thật, nhu cầu thật, sự cố cài sẵn), nhờ vậy đánh giá được những thứ dữ liệu thật không cho đo: regret lợi nhuận, nhu cầu bị che bởi hết hàng, khả năng phát hiện sự cố.
4. **Một hệ đa tác tử có phản biện và có người duyệt**, cùng một thí nghiệm so sánh có số liệu với kiến trúc một agent.
5. **Một vòng khép kín từ ý kiến khách đến hành động và đo lại:** mã vấn đề → sổ tay hành động có tham số tính bằng code → chủ quán duyệt → đo hiệu quả. Trong mô phỏng, hành động đã duyệt có tác dụng thật nên kiểm chứng được cả vòng.
6. **Đánh giá đề xuất chiến lược bằng phản thực tế:** gợi ý thay món, đổi giờ mở cửa được so với kết quả "nếu làm thì sẽ ra sao" do chính bộ mô phỏng tính.

## 6. Các giai đoạn

| Giai đoạn | Tuần | Kết quả |
|---|---|---|
| 0. Nền tảng dữ liệu và sửa hệ thống | 1–4 | Service Java có đủ dữ liệu (file 14); bộ mô phỏng; dữ liệu từ 01/09 đã nạp; `eatzy_ai_db`, ETL, thời tiết, lịch, sự kiện |
| 1. Các module phân tích | 5–12 | Review và hành động, phản hồi, dự báo, nguyên liệu, giá, thực đơn, xu hướng, giờ mở cửa, hỏi đáp; API, giao diện, kết quả đo |
| 2. Đa tác tử | 13–17 | Bản tin sáng và "tối nay", trợ lý, duyệt và đóng vòng hành động, thí nghiệm so sánh |
| Báo cáo | 18 | Báo cáo, slide, demo |

Chi tiết từng tuần nằm ở file 12.
