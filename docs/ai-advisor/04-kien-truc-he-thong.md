# 04 — Kiến trúc hệ thống

## 1. Sơ đồ thành phần

```mermaid
flowchart LR
  subgraph Eatzy hiện có
    RS[restaurant-service]
    OS[order-service]
    IS[interaction-service]
    PS[payment-service]
    GW[API Gateway]
  end
  subgraph Ngoài
    OM[Open-Meteo]
    HD[Nager.Date + calendar.yaml]
    FD[football-data.org]
    GM[Gemini API]
  end
  CS[communication-service]
  subgraph eatzy-ai-service
    API[ai-api: FastAPI]
    WK[ai-worker: Kafka consumer + scheduler]
  end
  DB[(eatzy_ai_db)]
  VDB[(ChromaDB)]
  K{{Kafka}}

  IS -- review_created_topic --> K --> WK
  OS -- order_status_events_topic --> K
  RS -- dish_stock_events_topic, inventory_events_topic --> K
  RS -- search_events_topic --> K
  K -- order_status_events_topic --> RS
  WK -- ai_notification_topic --> K --> CS
  WK -- SELECT chỉ đọc (ETL) --> RS & OS & IS & PS
  WK --> OM & HD & FD
  WK --> GM
  WK --> DB & VDB
  API --> DB & VDB & GM
  GW --> API
  FE[apps/restaurant] --> GW
  API -. "hành động đã duyệt" .-> IS & PS & RS
```

## 2. Cấu trúc code `eatzy-ai-service`

```
eatzy-ai-service/
├── pyproject.toml / requirements.txt
├── alembic/                      # migration cho eatzy_ai_db
├── app/
│   ├── main.py                   # FastAPI app, Eureka, Prometheus (giữ phần đang có)
│   ├── config.py                 # pydantic-settings, đọc biến môi trường
│   ├── db/
│   │   ├── session.py            # SQLAlchemy engine: ai (ghi), sources (chỉ đọc)
│   │   └── models.py             # ORM cho mọi bảng eatzy_ai_db
│   ├── auth/                     # xác thực JWT, lấy restaurant_id của chủ quán
│   ├── llm/
│   │   ├── client.py             # bọc google-genai: retry, cache, đếm token, log
│   │   └── prompts/              # prompt dạng file .md có version
│   ├── etl/
│   │   ├── sources.py            # mọi câu SQL đọc DB của service khác (một chỗ duy nhất)
│   │   ├── incremental.py        # 15 phút: orders, items, reviews mới
│   │   └── marts.py              # đêm: fact_dish_daily, fact_restaurant_hourly
│   ├── weather/                  # Open-Meteo client, lưu lịch sử + snapshot dự báo
│   ├── calendar/                 # ngày lễ, lịch học, âm lịch
│   ├── events/                   # sự kiện, đồng bộ lịch bóng đá (file 16)
│   ├── core/                     # time.py, ids (evidence_id), tiện ích chung
│   ├── reviews/                  # module 05 (+ issue_code, playbook)
│   ├── knowledge/                # tri thức quán, nháp trả lời (file 17)
│   ├── forecasting/              # module 06 (+ dự báo trong ngày)
│   ├── inventory/                # nguyên liệu, nhập hàng, hao hụt (file 15)
│   ├── pricing/                  # module 07
│   ├── menu/                     # module 08
│   ├── market/                   # xu hướng loại món, gợi ý thay món (file 16)
│   ├── hours/                    # phân tích giờ mở cửa (file 16)
│   ├── metrics/                  # metrics.yaml + query_metric (file 17)
│   ├── outcomes/                 # decision_outcome: đo lại hiệu quả đề xuất
│   ├── briefing/                 # bản tin sáng (gộp các module)
│   ├── agents/                   # giai đoạn 2 (LangGraph)
│   ├── actions/                  # đề xuất hành động, duyệt, thực thi
│   ├── api/                      # router FastAPI theo nhóm
│   └── worker.py                 # điểm vào của ai-worker
├── eval/                         # script thực nghiệm (được đọc eatzy_sim_db)
└── tests/
```

Thư viện chính: `fastapi`, `sqlalchemy>=2`, `alembic`, `pymysql` (hoặc `mariadb`), `pydantic-settings`, `aiokafka`, `apscheduler`, `httpx`, `pandas`, `numpy`, `lightgbm`, `scikit-learn`, `statsmodels`, `shap`, `mlxtend` (luật kết hợp), `chromadb`, `google-genai`, `langgraph`, `langchain-google-genai`, `python-jose` (JWT), `lunardate` (âm lịch). Ghim phiên bản trong `requirements.txt`.

## 3. CSDL `eatzy_ai_db`

### 3.1 Danh mục bảng

| Nhóm | Bảng | Mô tả | Ghi bởi |
|---|---|---|---|
| Dữ liệu nguồn đã chép | `src_order`, `src_order_item`, `src_review`, `src_dish`, `src_restaurant`, `src_voucher` | Bản sao tối giản cột cần dùng, có `synced_at` | ETL incremental |
| Ngoại vi | `weather_hourly` | thời tiết thật theo giờ, theo ô lưới | weather job |
| | `weather_forecast_snapshot` | mỗi lần lấy dự báo: `issued_at`, `target_time`, biến | weather job |
| | `calendar_day` | ngày, thứ, lễ, loại lễ, âm lịch, rằm/mùng 1, tuần thi, payday | calendar job |
| Kho | `dish_stock_snapshot` | `dish_id`, `ts`, `available_qty`, `event` (`OPEN`, `SOLD_OUT`, `CLOSE`, `ADJUST`) | consumer `dish_stock_events_topic`; ETL chụp bổ sung mỗi 15 phút |
| | `dish_sold_out` (trong `eatzy_restaurant_db`) | giờ đầu tiên trong ngày món không đặt được nữa: chủ quán đặt 0, bán hết, hoặc hết nguyên liệu; xoá khi có hàng lại trong ngày | restaurant-service |
| | `src_dish_ext`, `src_ingredient`, `src_dish_ingredient`, `src_supplier`, `src_stock_txn`, `src_opening_hours`, `src_staff_shift` | bản chép dữ liệu mới của restaurant-service (file 14) | ETL |
| | `fact_ingredient_daily` | tiêu hao lý thuyết, nhập, hủy, tồn lý thuyết theo ngày | marts |
| | `purchase_recommendation`, `ingredient_alert` | file 15 | inventory job |
| Thị trường | `src_search_event`, `fact_area_hourly`, `market_trend`, `dish_type_assignment`, `dish_opportunity` | file 16 | ETL, market job |
| | `store_view_hourly` (trong `eatzy_restaurant_db`) | số lượt khách mở trang quán theo giờ, `is_open` = 0 khi quán đang đóng; một khách mở lại trong 10 phút tính một lượt | restaurant-service |
| | `event` | sự kiện (bóng đá, trường, lễ hội) | events job, admin |
| | `opening_hours_analysis` | file 16 | hours job |
| Tri thức | `restaurant_profile`, `recipe_card`, `kb_document`, `reply_example`, `reply_draft`, `owner_preference` | file 17 | API, worker |
| Đo lại | `decision_outcome` | hiệu quả của đề xuất đã áp dụng | outcomes job |
| Fact | `fact_dish_daily` | số bán, doanh thu, giá TB, khuyến mãi, cờ hết hàng, giờ hết hàng, tồn đầu ngày | marts |
| | `fact_restaurant_hourly` | số đơn, thời gian chế biến và giao TB, tỷ lệ hủy, mưa, nhiệt độ | marts |
| Review | `review_analysis`, `review_aspect`, `review_weekly_stats`, `review_alert` | file 05 | worker |
| Dự báo | `forecast_run`, `forecast_dish_daily`, `forecast_restaurant_hourly` | phân vị P10–P90 | forecasting job |
| | `prep_recommendation`, `staffing_recommendation` | đề xuất chuẩn bị, nhân sự | forecasting job |
| Giá | `elasticity_estimate`, `promo_recommendation` | file 07 | pricing job |
| Menu | `menu_class_snapshot`, `association_rule` | file 08 | menu job |
| Báo cáo | `insight_report`, `daily_briefing` | báo cáo tuần, bản tin sáng | briefing job |
| Agent | `agent_run`, `agent_step`, `action_proposal`, `action_audit` | file 09 | agents |
| Vận hành | `job_run`, `llm_call` | lịch sử job, mọi lời gọi LLM (token, ms, chi phí) | mọi job |

### 3.2 Quy ước

- Mọi bảng nghiệp vụ có `restaurant_id` và chỉ mục bắt đầu bằng `restaurant_id`.
- Thời gian lưu `DATETIME` UTC; ngày nghiệp vụ (`biz_date`) là ngày theo giờ Việt Nam, tính lúc ETL.
- Bảng kết quả mô hình có `model_version` và `run_id` để so sánh các lần chạy.

## 4. Lịch chạy (APScheduler trong ai-worker)

| Job | Lịch | Việc |
|---|---|---|
| `etl.incremental` | mỗi 15 phút | Chép đơn, món, review mới; chụp `available_qty` |
| `weather.forecast` | mỗi 3 giờ | Lấy dự báo 7 ngày cho mỗi cụm khu vực, lưu snapshot |
| `weather.archive` | 01:00 | Lấy thời tiết thật của ngày hôm trước (archive API có độ trễ vài ngày, nên lấy lại cả 5 ngày gần nhất) |
| `etl.marts` | 01:30 | Dựng `fact_*` của ngày hôm qua |
| `reviews.weekly` | 02:00 thứ Hai | Thống kê tuần và báo cáo tuần |
| `forecast.train` | 02:30 Chủ nhật | Huấn luyện lại mô hình dự báo |
| `forecast.predict` | 05:00 hằng ngày | Dự báo 7 ngày, đề xuất chuẩn bị và nhân sự |
| `pricing.estimate` | 03:00 Chủ nhật | Ước lượng lại độ co giãn |
| `pricing.recommend`, `menu.analyze` | 05:15 hằng ngày | Đề xuất khuyến mãi, cập nhật ma trận thực đơn |
| `briefing.daily` | 06:00 hằng ngày | Bản tin sáng (giai đoạn 2 dùng agent) |
| `events.sync` | 03:00 hằng ngày | Lịch sự kiện 14 ngày tới |
| `market.trends` | 04:00 thứ Hai | Xu hướng loại món theo khu, gợi ý thay món |
| `hours.analyze` | 04:30 thứ Hai | Phân tích giờ mở cửa |
| `inventory.plan` | 05:30 hằng ngày | Tồn lý thuyết, danh sách nhập hàng |
| `forecast.intraday` | 10:00 và 14:00 | Dự báo phần còn lại của ngày, cập nhật nhập hàng và nhân sự, thông báo "tối nay" |
| `stock.alerts` | mỗi 15 phút, trong giờ mở cửa | Cảnh báo sắp hết món, nguyên liệu |
| `outcomes.evaluate` | 02:15 hằng ngày | Đo lại các đề xuất đã áp dụng đủ thời gian |
| `knowledge.reply_drafts` | theo sự kiện review | Nháp trả lời cho review cần trả lời |
| Kafka `review_created_topic` | liên tục | Phân tích review mới |
| Kafka `order_status_events_topic`, `dish_stock_events_topic` | liên tục | Cập nhật số liệu trong ngày cho cảnh báo |

Mỗi job ghi `job_run` (bắt đầu, kết thúc, số dòng, lỗi). Có endpoint quản trị `POST /api/v1/ai/admin/jobs/{name}/run` để chạy tay khi demo.

## 5. Bảo mật và cách ly dữ liệu

1. **Xác thực:** ai-api kiểm tra JWT bằng cùng khóa hoặc cơ chế với các service Spring (xem cấu hình `eatzy-auth-service`). Lấy `userId` và vai trò.
2. **Xác định quán:** từ `userId` của chủ quán, tra `src_restaurant.owner_id` để lấy `restaurant_id` (cache 10 phút). **Bỏ qua mọi `restaurant_id` do client gửi.** Riêng vai trò admin được chỉ định quán.
3. **Lọc mọi truy vấn** theo `restaurant_id` ở tầng repository. Viết test chứng minh quán A không đọc được dữ liệu quán B.
4. **User CSDL tách quyền:**
   - `ai_rw`: ghi `eatzy_ai_db`;
   - `ai_ro`: chỉ SELECT trên các DB nguồn;
   - không user nào của AI đọc được `eatzy_sim_db`.
5. **Chống prompt injection:** văn bản review luôn nằm trong khối dữ liệu có đánh dấu. Công cụ của agent chỉ đọc. Hành động ghi phải được duyệt.
6. **Bí mật:** `GEMINI_API_KEY`, mật khẩu DB qua biến môi trường hoặc Docker secret; không commit.

## 6. Cấu hình (biến môi trường)

| Biến | Ví dụ | Ghi chú |
|---|---|---|
| `AI_DB_URL` | `mysql+pymysql://ai_rw:***@mariadb:3306/eatzy_ai_db` | |
| `SRC_DB_URL` | `mysql+pymysql://ai_ro:***@mariadb:3306/` | đọc nhiều schema |
| `KAFKA_BOOTSTRAP` | `kafka:9092` | |
| `CHROMA_URL` | `http://chromadb:8000` | |
| `GEMINI_API_KEY` | | |
| `LLM_MODEL_FAST`, `LLM_MODEL_MAIN` | `gemini-2.5-flash-lite`, `gemini-2.5-flash` | |
| `LLM_DAILY_BUDGET_USD` | `2` | vượt thì dừng job không cấp thiết |
| `TZ_BUSINESS` | `Asia/Ho_Chi_Minh` | |
| `WEATHER_ZONES` | `linh_trung:10.870,106.803;...` | 5 cụm |
| `FOOTBALL_DATA_API_KEY` | | tùy chọn; không có thì chỉ dùng sự kiện nhập tay |
| `MARKET_MIN_RESTAURANTS` | `5` | ngưỡng ẩn danh (ADR-14) |

## 7. Docker Compose (thêm)

- `eatzy-ai-worker`: cùng image với `eatzy-ai-service`, lệnh `python -m app.worker`.
- `chromadb`: image chính thức, có volume.
- Healthcheck cho worker: tệp heartbeat cập nhật mỗi phút.

## 8. Quan sát (observability)

- Prometheus: thời gian job, số review đã phân tích, độ trễ API, token LLM theo model, chi phí ước tính.
- Thêm một dashboard Grafana "AI Advisor" vào thư mục `monitoring/` đang có.
- Log có cấu trúc (JSON) kèm `restaurant_id`, `job`, `run_id`.
