# Hợp đồng sự kiện Kafka

Mỗi file JSON ở đây là **một ví dụ hợp lệ** của một sự kiện. Test producer (Java) và consumer (Python) cùng đọc các file này (file 18, mục 4). Đổi cấu trúc sự kiện thì sửa file mẫu trước, rồi sửa hai phía.

| File | Topic | Phát bởi | Nghe bởi |
|---|---|---|---|
| `order_status_event.json` | `order_status_events_topic` | order-service | restaurant-service (trừ kho), ai-worker |
| `review_created.json` | `review_created_topic` | interaction-service | ai-worker |
| `dish_stock_event.json` | `dish_stock_events_topic` | restaurant-service | ai-worker |
| `inventory_event.json` | `inventory_events_topic` | restaurant-service | ai-worker |
| `search_event.json` | `search_events_topic` | restaurant-service | interaction-service, ai-worker |
| `ai_notification.json` | `ai_notification_topic` | ai-worker | communication-service |
