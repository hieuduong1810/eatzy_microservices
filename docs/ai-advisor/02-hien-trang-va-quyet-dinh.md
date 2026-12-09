# 02 — Hiện trạng code và các quyết định kiến trúc

## 1. Hiện trạng (đã kiểm tra trên `main`, 09/12/2026)

### Các service liên quan

| Service | CSDL (MariaDB) | Dữ liệu dùng cho Advisor |
|---|---|---|
| `eatzy-restaurant-service` | `eatzy_restaurant_db` | `Restaurant` (có `latitude`, `longitude`, `averageRating`, số lượng 1–5 sao, `schedule`), `Dish` (có `price`, **`availabilityQuantity`**, `category`), `DishCategory`, `MenuOption*` |
| `eatzy-order-service` | `eatzy_order_db` | `Order` (`restaurantId`, `customerId`, `driverId`, `orderStatus`, `subtotal`, `discountAmount`, `deliveryFee`, `createdAt`, `preparingAt`, `assignedAt`, `deliveredAt`, `cancellationReason`, `voucherIds`), `OrderItem` (`dishId`, `quantity`, `priceAtPurchase`) |
| `eatzy-interaction-service` | `eatzy_interaction_db` | `Review` (`orderId`, `customerId`, `reviewTarget`, `targetName`, `rating`, `comment`, `reply`, `createdAt`) |
| `eatzy-payment-service` | `eatzy_payment_db` | `Voucher` (`code`, `discountType`, `discountValue`, `minOrderValue`, `maxDiscountAmount`, `startDate`, `endDate`, `totalQuantity`, `restaurantIds`…) |
| `eatzy-auth-service` | `eatzy_auth_db` | Người dùng, hồ sơ tài xế |
| `eatzy-ai-service` | chưa có | FastAPI, port 8089, Eureka, Prometheus; một endpoint `POST /api/v1/ai/restaurants/{id}/insights` |

### Kafka đang có

| Topic | Bên gửi | Nội dung |
|---|---|---|
| `order_events_topic` | order-service | `{action: "PLACED", userId, restaurantId}` (dùng cho chấm điểm tương tác) |
| `review_created_topic` | interaction-service | sự kiện review mới |
| `review_score_topic` | interaction-service | điểm tương tác |
| `cart_events_topic`, `search_events_topic` | | không dùng cho Advisor |

Trạng thái đơn đang thấy trong code: `PENDING`, `PREPARING`, `READY`, `PICKED_UP`, `DELIVERED`, `REJECTED`.

### Những điểm cần lưu ý

1. `Review` **không có** `restaurant_id` và `dish_id`. Quán được suy ra từ `orderId → Order.restaurantId`; món được suy ra từ các `OrderItem` của đơn đó.
2. Endpoint AI hiện tại lọc review theo **tên quán** (`targetName`). Hai quán trùng tên sẽ lẫn dữ liệu. Phải bỏ cách này.
3. `Dish.availabilityQuantity` là **tồn phần hiện tại**, không có lịch sử. Muốn dự báo thì phải lưu ảnh chụp mỗi ngày (xem file 03 và 06).
4. Không có giá vốn (food cost) của món. Menu engineering và tối ưu giá **bắt buộc** cần giá vốn, nên phải bổ sung (ADR-06).
5. CSDL dùng `ddl-auto: update` (Hibernate tự tạo bảng), không có script seed. Bộ mô phỏng phải ghi đúng tên bảng và cột Hibernate sinh ra.
6. Không có sự kiện Kafka khi đơn chuyển trạng thái `DELIVERED` hay `REJECTED`. Advisor lấy dữ liệu đơn bằng ETL định kỳ (ADR-03); bổ sung sự kiện ở file 14 (O1) cho trừ kho và dự báo trong ngày.
7. Không có: kho nguyên liệu, giờ mở cửa có cấu trúc (chỉ có `schedule` dạng chuỗi), ca nhân viên, mốc `readyAt`/`pickedUpAt` của đơn, thời điểm và món trong sự kiện tìm kiếm. Toàn bộ danh sách thay đổi ở file 14.

## 2. Các quyết định kiến trúc (ADR)

### ADR-01 — Mọi thứ AI nằm trong `eatzy-ai-service` (Python), chạy thành hai tiến trình

- **Quyết định:** giữ một codebase Python, build một image, chạy hai container:
  - `eatzy-ai-service` (API FastAPI);
  - `eatzy-ai-worker` (Kafka consumer cùng bộ lập lịch cho ETL, dự báo, báo cáo).
- **Lý do:** hệ sinh thái ML và LLM (pandas, LightGBM, LangGraph) là Python. Tách worker ra để job nặng không làm chậm API.
- **Thay thế đã cân nhắc:** viết bằng Spring. Bị loại vì thiếu thư viện ML; tách nhiều service Python thì quá phức tạp so với quy mô đồ án.

### ADR-02 — CSDL riêng `eatzy_ai_db` trên cùng MariaDB

- **Quyết định:** schema mới, migration bằng Alembic, truy cập bằng SQLAlchemy 2.
- **Lý do:** đúng nguyên tắc "mỗi service một CSDL" của dự án; MariaDB đã có sẵn.
- **Vector:** ChromaDB chạy container riêng (ADR-07).

### ADR-03 — Lấy dữ liệu giao dịch bằng ETL đọc-chỉ (reporting replica pattern)

- **Quyết định:** worker dùng một user MariaDB **chỉ có quyền SELECT** trên `eatzy_order_db`, `eatzy_restaurant_db`, `eatzy_interaction_db`, `eatzy_payment_db`. Mỗi 15 phút đọc phần thay đổi, mỗi đêm tổng hợp vào các bảng fact trong `eatzy_ai_db`.
- **Lý do:** service khác không phải viết thêm API hay sự kiện; truy vấn phân tích không chạm vào luồng giao dịch. Đây là mẫu CQRS hay "reporting database" phổ biến, có thể viện dẫn trong báo cáo.
- **Đánh đổi:** phụ thuộc vào cấu trúc bảng của service khác. Giảm rủi ro bằng cách gom toàn bộ câu SQL đọc vào một module `etl/sources.py` và viết test kiểm tra cột tồn tại.
- **Ngoại lệ:** review mới vẫn đi qua Kafka `review_created_topic` để phân tích gần thời gian thực.

### ADR-04 — "Con số do code, lời do LLM"

- **Quyết định:** LLM không bao giờ tự tính số liệu. Số liệu đến từ SQL hoặc mô hình ML. LLM chỉ chọn, diễn giải, đề xuất, và mọi con số nó viết ra đều được code đối chiếu lại.
- **Lý do:** đây là cách chắc chắn nhất để chống ảo giác, và kiểm chứng được.

### ADR-05 — Mô phỏng dữ liệu có "đáp án", thời tiết thật

- **Quyết định:** xây bộ mô phỏng `tools/eatzy-sim` sinh đơn, đánh giá, tồn món từ 01/09/2026 theo một mô hình nhu cầu có tham số biết trước. Thời tiết lấy thật từ Open-Meteo; ngày lễ lấy thật.
- **Lý do:** dự án chưa có người dùng thật. Mô phỏng có đáp án lại cho phép đo những thứ dữ liệu thật không đo được. Chi tiết và cách trình bày trung thực nằm ở file 03 và 13.

### ADR-06 — Giá vốn, định mức, kho nguyên liệu nằm ở `restaurant-service` *(sửa lại 09/12/2026)*

- **Quyết định:** thêm thuộc tính chi phí vào `Dish` và tạo module kho nguyên liệu (`Ingredient`, `DishIngredient`, `Supplier`, `StockTransaction`) trong **restaurant-service** (file 14, R1–R2). `eatzy_ai_db` chỉ giữ bản chép để phân tích.
- **Lý do:** đây là dữ liệu nghiệp vụ của quán, có giá trị cả khi không có AI (chủ quán quản lý kho). Đặt ở AI service sẽ tạo hai nguồn sự thật. Bản trước của ADR này đặt ở `eatzy_ai_db` để tránh sửa service Java; đã bỏ vì nhóm quyết định sửa hệ thống hiện có khi cần (ADR-12).

### ADR-07 — ChromaDB cho tìm kiếm ngữ nghĩa, mỗi review một vector

- **Quyết định:** dùng ChromaDB (container, có volume). Metadata gồm `restaurant_id`, `review_id`, `rating`, `aspects`, `created_at`. Không chia chunk.
- **Lý do:** review ngắn; ChromaDB dễ dùng từ Python và có lọc metadata. MariaDB 10.11 đang dùng chưa có kiểu VECTOR.

### ADR-08 — Gemini qua `google-genai`, có lớp trừu tượng

- **Quyết định:**
  - `gemini-2.5-flash-lite` cho trích xuất hàng loạt;
  - `gemini-2.5-flash` cho báo cáo và agent.
  - Mọi lời gọi đi qua `llm/client.py` (đếm token, ghi log, retry, cache theo hash của input).
- **Lý do:** đã dùng sẵn trong dự án; có structured output. Lớp trừu tượng giúp đổi model để làm thí nghiệm.

### ADR-09 — Dự báo bằng LightGBM toàn cục (global model) có hồi quy phân vị

- **Quyết định:** một mô hình chung cho mọi món của mọi quán, học các phân vị 0.1 đến 0.9. So với các baseline seasonal naive và moving average.
- **Lý do:** dữ liệu mỗi món ít (khoảng 100 ngày), mô hình toàn cục học được quy luật chung. LightGBM nhanh, dễ giải thích bằng feature importance và SHAP.

### ADR-10 — Hệ đa tác tử bằng LangGraph, công cụ chỉ đọc, hành động phải duyệt

- **Quyết định:** LangGraph `StateGraph`. Agent chỉ gọi các hàm Python dựng sẵn; không cho LLM viết SQL. `restaurant_id` được server gắn vào mọi lời gọi công cụ. Hành động ghi chỉ tạo bản nháp, chờ duyệt.
- **Lý do:** an toàn, kiểm thử được, và đúng tinh thần "AI đề xuất, người quyết".

### ADR-11 — Bỏ endpoint insights cũ sau khi giao diện mới chạy

- **Quyết định:** giữ `POST /api/v1/ai/restaurants/{id}/insights` đến tuần 10, sau đó xóa.
- **Lý do:** frontend đang gọi endpoint này; tránh làm vỡ giao diện giữa chừng. (Theo lộ trình 18 tuần: xóa ở tuần 10.)

### ADR-12 — Sửa service hiện có khi thiếu dữ liệu, không đoán bù trong AI

- **Quyết định:** dữ liệu nghiệp vụ còn thiếu được bổ sung ở service sở hữu nó (file 14): kho, giờ mở cửa, ca nhân viên, mốc đơn, sự kiện. Cột mới nullable hoặc có mặc định; có script backfill; có test Java.
- **Lý do:** AI đoán bù dữ liệu thiếu (ví dụ đoán giờ mở cửa từ chuỗi tự do) vừa sai vừa khó kiểm chứng. Hội đồng cũng đánh giá cao việc hoàn thiện hệ thống chứ không chỉ gắn thêm AI.

### ADR-13 — Danh mục chỉ số có kiểm soát thay cho text-to-SQL

- **Quyết định:** hỏi đáp dùng `query_metric` trên `metrics.yaml` (file 17, mục 4.2).
- **Lý do:** linh hoạt gần bằng text-to-SQL, nhưng không thể đọc nhầm quán, không thể chạy câu lệnh tùy ý, và kiểm thử được từng chỉ số.

### ADR-14 — Dữ liệu thị trường chỉ ở dạng tổng hợp ≥ 5 quán

- **Quyết định:** xu hướng, nhu cầu theo giờ của khu, vị trí trong khu chỉ tính và hiển thị khi gộp từ ít nhất 5 quán; không nêu tên quán khác.
- **Lý do:** dữ liệu của quán khác là bí mật kinh doanh của họ trên cùng nền tảng.

### ADR-15 — Hành động sửa lỗi lấy từ sổ tay, tham số tính bằng code

- **Quyết định:** từ mã vấn đề đến hành động đi qua `playbook/issues.yaml`; LLM chỉ viết câu (file 17, mục 2).
- **Lý do:** "giảm 10% muối" là lời khuyên có hệ quả thật; phải có quy tắc rõ, kiểm tra được và giải thích được trước hội đồng.

### ADR-16 — Đánh giá đề xuất chiến lược bằng phản thực tế của mô phỏng

- **Quyết định:** bộ mô phỏng có lệnh `counterfactual` chạy lại một khoảng thời gian với một thay đổi (thêm/thay món, đổi giờ, khuyến mãi), cùng seed nhiễu; hiệu quả thật = kết quả có thay đổi − kết quả gốc.
- **Lý do:** đây là cách duy nhất để đo đề xuất kiểu "thay món A bằng B tăng 15% doanh thu" có đúng không.

## 3. Những gì **không** làm, và vì sao

| Không làm | Lý do |
|---|---|
| Tách từ tiếng Việt (PyVi), chuyển chữ thường, sửa teencode trước khi đưa vào LLM hay embedding | Các mô hình hiện đại có tokenizer riêng. Tiền xử lý kiểu cũ thường làm kết quả kém đi. Có thể giữ làm thí nghiệm phụ. |
| Chunk cha-con cho review | Review đã ngắn |
| RAG làm lõi trả lời mọi câu hỏi | Câu hỏi đếm và xếp hạng phải trả lời bằng SQL |
| Cho LLM tự viết SQL (text-to-SQL) | Rủi ro bảo mật và sai số; thay bằng hàm dựng sẵn |
| Tự động đổi giá, tự gửi phản hồi, tự gửi đơn cho nhà cung cấp, tự đổi giờ mở cửa | Phải có người duyệt |
| Cào Google Maps, ShopeeFood, Google Trends bằng thư viện không chính thức | Vi phạm điều khoản; dữ liệu không gắn với giao dịch của Eatzy (file 03) |
