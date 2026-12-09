# 14 — Những gì phải sửa, bổ sung trong hệ thống Eatzy hiện tại

Advisor chỉ tốt bằng dữ liệu nó có. Rà soát code `main` (09/12/2026) cho thấy nhiều dữ liệu cần cho các tính năng chưa được ghi lại:

- không có giá vốn, định mức, nguyên liệu;
- không có lịch sử tồn;
- không có giờ mở cửa có cấu trúc;
- không có số nhân viên;
- review không có `restaurantId`;
- không có sự kiện khi đơn đổi trạng thái;
- sự kiện tìm kiếm thiếu thời điểm và món.

File này liệt kê **mọi thay đổi** cần làm ở các service Java và frontend, kèm mức ưu tiên và tuần làm.

Mức ưu tiên:

- **P0**: bắt buộc trước khi làm module tương ứng.
- **P1**: cần cho tính năng đầy đủ.
- **P2**: nên có nếu kịp.

Quy ước: các service đang dùng `ddl-auto: update`, nên thêm cột hoặc bảng mới thì Hibernate tự tạo. Cột mới phải **nullable** hoặc có giá trị mặc định để không làm vỡ dữ liệu cũ. Sau khi thêm cột, chạy script backfill.

## 1. restaurant-service

### R1 (P0, tuần 2) — Bổ sung thuộc tính món `Dish`

| Trường | Kiểu | Mặc định | Dùng cho |
|---|---|---|---|
| `costPrice` | `BigDecimal(10,2)` | null; tính từ định mức nếu có | Menu engineering, giá, newsvendor |
| `perishability` | enum `HIGH, MEDIUM, LOW` | `HIGH` | Newsvendor |
| `salvageRate` | `BigDecimal(3,2)` | 0 | Newsvendor |
| `batchSize` | `Integer` | 1 | Làm tròn số phần chuẩn bị |
| `maxDailyQty` | `Integer` | null | Công suất |
| `prepTimeMinutes` | `Integer` | null | Nhân sự |
| `dishType` | `String(64)` | null; do AI gán, chủ quán sửa được | Xu hướng thị trường (file 16) |
| `active` | `Boolean` | true (nếu chưa có cờ ẩn/hiện) | `TOGGLE_DISH` |
| `stockUpdatedAt` | `Instant` | | Cảnh báo |

- DTO, mapper, API sửa món nhận thêm các trường này.
- Giao diện "Sửa món" có thêm nhóm **"Chi phí và vận hành"**.

### R2 (P0, tuần 3) — Module kho nguyên liệu `inventory`

Gói mới `com.eatzy.restaurant.inventory`. Chi tiết nghiệp vụ ở file 15.

| Entity | Trường chính |
|---|---|
| `Supplier` | `id, restaurantId, name, phone, leadTimeDays, orderCutoffTime, note` |
| `Ingredient` | `id, restaurantId, name, unit (g, ml, cái, kg…), unitCost, shelfLifeDays, packSize, minOrderQty, supplierId, safetyDays, active` |
| `DishIngredient` (định mức, BOM) | `id, dishId, ingredientId, qtyPerPortion, wastePct` |
| `OptionIngredient` | định mức cho tùy chọn (thêm topping, size lớn): `menuOptionId, ingredientId, qty` |
| `StockTransaction` | `id, restaurantId, ingredientId, type (RECEIPT, STOCKTAKE, WASTE, ADJUST, CONSUMPTION), qty, unitCost, ts, note, createdBy, sourceOrderId` |
| `IngredientStock` | `ingredientId, onHandQty, lastStocktakeAt, updatedAt` (bảng tổng hợp, cập nhật theo giao dịch) |

API (`/api/v1/restaurants/my/inventory/...`):

- CRUD nhà cung cấp, nguyên liệu, định mức.
- `POST /receipts`: nhập hàng.
- `POST /stocktakes`: kiểm kê; nhập tồn thực tế, hệ thống tính chênh lệch.
- `POST /waste`: ghi hủy.
- `GET /stock`: tồn hiện tại.
- `GET /variance?from=&to=`: tồn lý thuyết so với thực tế.

Trừ kho tự động: khi nhận sự kiện `DELIVERED` từ `order_status_events` (O1), ghi `CONSUMPTION` = Σ số lượng × định mức × (1 + wastePct). Có idempotency theo `orderId`.

Sự kiện phát ra: `inventory_events_topic` (`RECEIPT`, `STOCKTAKE`, `LOW_STOCK`).

### R3 (P0, tuần 2) — Giờ mở cửa có cấu trúc

- Entity `RestaurantOpeningHours`: `restaurantId, dayOfWeek (1–7), openTime, closeTime, seq` (cho phép 2 ca, ví dụ 6–10h và 16–22h; `closeTime < openTime` nghĩa là qua đêm).
- Entity `RestaurantClosure`: ngày nghỉ đột xuất hoặc lễ (`date, reason`).
- Giữ `schedule` (TEXT) để tương thích. Viết script chuyển `schedule` cũ sang bảng mới; màn hình "schedule" ở `apps/restaurant` (đã có `activeSection === 'schedule'`) chuyển sang ghi cấu trúc mới.
- Hàm dùng chung `isOpenAt(restaurantId, instant)`.

### R4 (P1, tuần 3) — Kế hoạch nhân sự

- Entity `StaffShift`: `restaurantId, dayOfWeek, startTime, endTime, role (KITCHEN, PACKING, CASHIER), headcount, hourlyWage`.
- Màn hình "Nhân sự" đơn giản, dạng lưới tuần. Đây là dữ liệu so sánh cho đề xuất nhân sự (file 06) và giờ mở cửa (file 16).

### R5 (P0, tuần 2) — Sự kiện thay đổi tồn món

- Mỗi khi `availabilityQuantity` thay đổi (chủ quán sửa, đặt đơn trừ, hủy đơn trả lại), phát `dish_stock_events_topic`:
  `{dishId, restaurantId, availableQty, delta, reason (OWNER_SET, ORDER_PLACED, ORDER_CANCELLED, DAILY_RESET), ts}`.
- **Cần kiểm tra trước:** hiện chỗ nào trừ `availabilityQuantity` khi đặt đơn (order-service gọi sang, hay không trừ). Nếu chưa trừ thì bổ sung, vì không có thì "hết món" không có ý nghĩa.
- Thêm tính năng "Đặt số phần đầu ngày": mỗi sáng chủ quán đặt số phần (hoặc bấm "Áp dụng đề xuất AI"). Phát `reason = DAILY_RESET`.

### R6 (P1, tuần 2) — Mở rộng sự kiện tìm kiếm, xem quán

`search_events_topic` hiện có `{action, userId, restaurantId, restaurantTypeIds}` với các action `RESTAURANT_CLICKED`, `DISH_CLICKED`, `RESTAURANT_VIEWED`. Bổ sung:

| Trường mới | Ý nghĩa |
|---|---|
| `ts` | thời điểm (hiện thiếu) |
| `dishId` | với `DISH_CLICKED` |
| `query` | action mới `SEARCH_QUERY`, kèm từ khóa khách gõ |
| `restaurantOpen` | quán có đang mở lúc xem không. Đây là tín hiệu "nhu cầu ngoài giờ" cho file 16 |
| `lat`, `lng` (làm tròn 3 chữ số) | khu vực, phục vụ xu hướng theo khu |

### R7 (P2) — Ảnh và mô tả món

Không bắt buộc cho AI, nhưng gợi ý "đổi tên, ảnh món Puzzle" (file 08) cần có `imageUrl` và `description`. Đã có sẵn.

## 2. order-service

### O1 (P0, tuần 1) — Sự kiện đổi trạng thái đơn

Topic mới `order_status_events_topic`, phát ở mọi lần đổi trạng thái:

```json
{ "orderId": 8812, "restaurantId": 3, "customerId": 120, "status": "DELIVERED",
  "prevStatus": "PICKED_UP", "ts": "2026-10-05T11:42:10Z",
  "items": [{"dishId": 301, "qty": 2, "priceAtPurchase": 45000, "options": [12]}],
  "subtotal": 90000, "discountAmount": 9000, "voucherIds": [55],
  "cancellationReason": null }
```

Người dùng sự kiện này:

- restaurant-service (trừ kho nguyên liệu);
- ai-worker (cảnh báo trong ngày, dự báo trong ngày);
- interaction-service (thay cho `order_events_topic` cũ nếu muốn).

### O2 (P0, tuần 1) — Đủ mốc thời gian

`Order` hiện có `createdAt, preparingAt, assignedAt, deliveredAt`. Thêm `acceptedAt, readyAt, pickedUpAt, rejectedAt, cancelledAt`. Cần các mốc này để tính thời gian chế biến (`preparingAt → readyAt`), thời gian chờ tài xế, và tỷ lệ hủy theo giờ.

### O3 (P1) — Phân biệt hủy

Trạng thái hiện có `REJECTED` (quán từ chối). Thêm `CANCELLED` (khách hủy hoặc hệ thống hủy) và `cancelledBy (CUSTOMER, RESTAURANT, SYSTEM)`. Lý do từ chối nên là enum (`OUT_OF_STOCK, OVERLOADED, CLOSED, OTHER`) cộng ghi chú. `OUT_OF_STOCK` là tín hiệu nhu cầu bị che rất tốt.

## 3. interaction-service

### I1 (P0, tuần 1) — Review có `restaurantId`

- Thêm `restaurantId` (lấy từ đơn lúc tạo review), `repliedAt`, `replySource` (`MANUAL, AI_ASSISTED`), `aiDraftId` (nullable).
- Backfill `restaurantId` cho review cũ từ `orderId`.
- Sửa endpoint `/api/v1/reviews/target` và mọi chỗ lọc theo `targetName` sang lọc theo `restaurantId`.
- `review_created_topic` payload: `{reviewId, orderId, restaurantId, customerId, rating, hasComment, createdAt}`.

### I2 (P1) — Trả lời review từ AI

Endpoint trả lời hiện có (`PUT /api/v1/reviews` hoặc tương đương, cần kiểm tra) nhận thêm `replySource` và `aiDraftId`. Nhờ vậy đo được tỷ lệ chủ quán dùng nháp và mức sửa (file 17).

## 4. payment-service

### P1 (P1, tuần 10) — Voucher cho món và khung giờ

| Trường mới | Ý nghĩa |
|---|---|
| `status` | `DRAFT, ACTIVE, PAUSED, EXPIRED` (thay cho chỉ có `active`) |
| `createdBy` | `ADMIN, OWNER, AI_SUGGESTED` |
| `applicableDishIds` | voucher chỉ áp khi đơn có món trong danh sách; giảm tính trên món đó |
| `timeWindows` | JSON `[{"dow":[1,2,3], "from":"14:00", "to":"16:00"}]` (happy hour) |
| `comboDishIds`, `comboPrice` | voucher kiểu combo |

Logic kiểm tra voucher lúc đặt đơn phải hiểu các điều kiện mới (sửa ở nơi đang tính `discountAmount`, cần kiểm tra là order-service hay payment-service). Nếu không kịp thì giữ voucher theo đơn và ghi hạn chế (file 07).

## 5. communication-service

### C1 (P1, tuần 16) — Thông báo từ AI

Topic `ai_notification_topic`, payload `{restaurantId, ownerId, type (BRIEFING, STOCK_ALERT, REVIEW_ALERT, ACTION_PENDING), title, body, deepLink}`. communication-service đẩy thông báo trong app (dùng cơ chế thông báo hiện có, cần kiểm tra là WebSocket hay FCM).

## 6. api-gateway

- Route `/api/v1/ai/**` vào `eatzy-ai-service` (kiểm tra đã có chưa).
- **SSE:** tắt buffer và đặt timeout đọc ≥ 120s cho `/api/v1/ai/advisor/runs/*/stream`. Spring Cloud Gateway hỗ trợ SSE, nhưng cần cấu hình `response-timeout`.

## 7. Frontend `apps/restaurant`

| Màn hình | Thay đổi | Tuần |
|---|---|---|
| Sửa món | Nhóm "Chi phí và vận hành" (R1), tab "Định mức" (R2) | 4 |
| Kho nguyên liệu (mới) | Danh sách nguyên liệu, nhập hàng, kiểm kê, hủy, chênh lệch | 4 |
| Giờ mở cửa | Lưới giờ có cấu trúc, ngày nghỉ (R3) | 2 |
| Nhân sự (mới) | Lưới ca tuần (R4) | 4 |
| Đầu ngày | Hộp "Đặt số phần hôm nay", nút "Dùng đề xuất AI" (R5) | 8 |
| Trợ lý AI | các trang ở file 10 | 6–16 |
| Cài đặt AI | Giọng điệu, tri thức quán (file 17), quy tắc giá | 6–10 |

## 8. Bộ mô phỏng phải theo kịp

Mọi trường và bảng mới ở trên đều phải được `eatzy-sim` điền dữ liệu từ 01/09:

- nguyên liệu, định mức, nhập hàng, kiểm kê hằng tuần (có chênh lệch giả lập do hao hụt);
- giờ mở cửa, ngày nghỉ;
- ca nhân viên;
- sự kiện tìm kiếm, xem quán (gồm cả lúc quán đóng cửa);
- các mốc thời gian đơn; lý do từ chối;
- `replySource` của các phản hồi cũ.

Xem file 03, mục 11.

## 9. Kiểm thử cho thay đổi Java

- Unit test service cho logic mới (trừ kho theo định mức, `isOpenAt` qua đêm, kiểm tra voucher theo món và khung giờ).
- Test Kafka producer bằng `@EmbeddedKafka` (hoặc Testcontainers nếu dự án đã dùng): đúng topic, đúng payload.
- Contract nhỏ: file JSON mẫu của từng sự kiện lưu ở `docs/ai-advisor/contracts/`. Cả test Java (producer) và test Python (consumer) cùng đọc file mẫu này.
