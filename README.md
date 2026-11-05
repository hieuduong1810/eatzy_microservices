# Eatzy backend — hướng dẫn chạy và dữ liệu test

Hướng dẫn này dành cho người mới nhận repo, chạy local trên Windows với Docker Desktop. Nhánh bàn giao: `work/from-main`. Java 17 được build trong Docker; không cần cài Java/Gradle trên Windows nếu chỉ chạy ứng dụng. JDK 17 vẫn cần khi chạy test Java trực tiếp bằng IDE/Gradle.

## 1. Chuẩn bị

- Cài Git và Docker Desktop, bật Linux containers/WSL 2. Docker cần đủ RAM cho 11 JVM cùng Kafka, Redis và AI; nên cấp khoảng 8 GB trở lên và chừa RAM cho Windows/IDE. Nếu máy chậm, lần khởi động đầu có thể mất vài phút.
- Chọn **một** cách chạy MariaDB ở bước 2. Không chạy hai DB cùng chiếm cổng 3307.
- DBeaver là công cụ xem/sửa DB, không phải DB server.
- Clone repo và checkout nhánh bàn giao:

```powershell
git clone git@github.com:hieuduong1810/eatzy_microservices.git
cd eatzy_microservices
git checkout work/from-main
```

## 2. Chạy MariaDB

### Cách A: MariaDB riêng trong Docker — dễ tái tạo

Chạy một lần; mật khẩu dưới đây chỉ dành cho bộ dữ liệu phát triển này:

```powershell
docker volume create eatzy-mariadb-data
docker run -d --name eatzy-dev-mariadb --restart unless-stopped `
  -p 3307:3306 -v eatzy-mariadb-data:/var/lib/mysql `
  -e MARIADB_ROOT_PASSWORD=EatzyDb123! mariadb:10.11
docker logs eatzy-dev-mariadb --tail 25
```

Đợi log `ready for connections`. DB này nằm ngoài Compose ứng dụng, nên `docker compose down` không dừng/xóa nó. Volume giữ dữ liệu qua lần tạo lại container. Không xóa volume nếu muốn giữ dữ liệu.

### Cách B: MariaDB cài trên Windows

Cài MariaDB 10.11, bật service và đặt cổng **3307**. Ghi lại tài khoản/mật khẩu đã chọn. Bộ seed đã được kiểm tra restore trên MariaDB 10.11; bản chụp nguồn lấy từ MariaDB 12.1. Không dùng MySQL thay thế mà chưa kiểm tra tương thích.

Backend trong Docker dùng `host.docker.internal:3307` để đến DB trên host. DBeaver trên Windows dùng `127.0.0.1:3307`. `localhost` bên trong container là chính container đó.

## 3. Import toàn bộ dữ liệu test

File duy nhất: [`database/eatzy-dev-seed.sql`](database/eatzy-dev-seed.sql). Snapshot ngày 05/11/2026 gồm **8 schema, 61 bảng, 2.727 dòng**, bao gồm cấu trúc, index, quan hệ, dữ liệu và lịch sử Flyway.

| Schema | Dữ liệu chính |
|---|---|
| `eatzy_auth_db` | User, role/permission, địa chỉ, hồ sơ tài xế/KYC |
| `eatzy_restaurant_db` | Nhà hàng, món, nhóm tùy chọn, tồn kho |
| `eatzy_order_db` | Đơn, chi tiết, snapshot giá, Saga/outbox |
| `eatzy_cart_db` | Giỏ và lựa chọn món |
| `eatzy_payment_db` | Ví, ledger, voucher, giao dịch test |
| `eatzy_communication_db` | Chat/thông báo |
| `eatzy_interaction_db` | Review, yêu thích, scoring |
| `eatzy_system_config_db` | Cấu hình nghiệp vụ |

**Chỉ import vào DB trống**, trước khi chạy backend lần đầu. Seed không có `DROP DATABASE`/`DROP TABLE`, nhưng không được dùng để merge với dữ liệu đang chạy. Nếu đã có tám schema, hãy backup và dùng một instance MariaDB riêng; không xóa DB của đồng đội.

Với cách A, copy nguyên file để tránh PowerShell làm hỏng tiếng Việt khi pipe SQL:

```powershell
docker cp .\database\eatzy-dev-seed.sql eatzy-dev-mariadb:/tmp/eatzy-dev-seed.sql
docker exec eatzy-dev-mariadb sh -c 'mariadb --default-character-set=utf8mb4 -uroot -pEatzyDb123! < /tmp/eatzy-dev-seed.sql'
```

Với cách B, dùng MariaDB client (sửa đường dẫn file phù hợp):

```powershell
mariadb --host=127.0.0.1 --port=3307 --user=root --password --default-character-set=utf8mb4 --execute="SOURCE C:/eatzy/eatzy_microservices/database/eatzy-dev-seed.sql"
```

Hoặc mở file trong DBeaver và chọn **Execute SQL Script** trên connection MariaDB có quyền tạo schema. File tự chọn từng schema bằng `USE`. Không chỉ chạy dòng đang đặt con trỏ. Sau import, Refresh connection để thấy đủ 8 schema.

### Những gì đã thay trong bản seed để chia sẻ

- Giữ nguyên số bảng/dòng và dữ liệu nghiệp vụ từ snapshot, không chỉnh DB nguồn.
- Mật khẩu **mọi user trong bản seed** đổi thành `EatzyDev123!`; trạng thái active, blocked và role vẫn giữ nguyên. Đây là mật khẩu công khai dành riêng cho local.
- Xóa refresh token/session ID; OTP cũ bị vô hiệu hóa, payload gửi OTP mã hóa bị xóa, job cũ chuyển `FAILED`.
- Outbox lịch sử được đánh dấu đã publish để không gửi lại sự kiện cũ vào Kafka mới.
- Lệnh Saga lịch sử chưa xong được dời `next_attempt_at` đến năm 2099 để không tự chạy tác vụ từ bản chụp. Đơn mới vẫn chạy bình thường.
- URL thanh toán cũ bị xóa; giá trị cấu hình có tên thể hiện secret/token/password/API key được làm trống. Không có secret trong `.env` của máy chủ/người sở hữu trong seed.
- Redis và lịch sử Kafka không nằm trong SQL. Chúng được tạo riêng khi chạy Compose. Thông tin vị trí realtime được cập nhật khi tài xế online/gửi GPS.

Các đơn cũ không có đủ Saga identity vẫn để nguyên để đọc lịch sử; hãy tạo **đơn mới** khi test giao dịch, không tiếp tục các đơn lịch sử để đánh giá Saga. Giấy tờ đã hết hạn/chưa duyệt trong dữ liệu cũ cũng được giữ nguyên; cần cập nhật và duyệt hợp lệ nếu muốn tài xế nhận đơn.

## 4. Tạo cấu hình local và khóa JWT

Từ root backend:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\init-local.ps1
```

Script tạo `.env` từ `.env.example`, sinh các token nội bộ độc lập, khóa mã hóa OTP và RSA keystore 2048 bit trong `local/secrets/`. Script không thay các giá trị đã có; không in secret. `.env` và `local/` không được commit.

Mở `.env` và kiểm tra:

```dotenv
LOCAL_DB_HOST=host.docker.internal
LOCAL_DB_PORT=3307
DB_USERNAME=root
DB_PASSWORD=EatzyDb123!
```

Nếu dùng MariaDB Windows, thay bằng credentials của bạn. Không dùng password seed để suy ra password DB: chúng là hai thứ khác nhau. Giữ `OTP_DELIVERY_KEY` ổn định qua restart khi có job mail mới đang chờ. Chia sẻ keystore/secret giữa replica của cùng môi trường qua kênh riêng; không đưa vào Git.

Tích hợp ngoài:

- Đăng nhập tài khoản seed, đọc món/giỏ và nhiều thao tác nội bộ không cần SMTP.
- Đăng ký mới/OTP cần `MAIL_USERNAME`, `MAIL_PASSWORD` hợp lệ; health `UP` không chứng minh gửi email thành công.
- Bản đồ và tính tuyến đường/phí giao hàng cần `MAPBOX_ACCESS_TOKEN` của môi trường test. Không có token thì không thể khẳng định checkout thực tế hoạt động đầy đủ.
- VNPay đang tạm gác; dùng luồng COD để kiểm tra nghiệp vụ. Đừng dùng giao dịch thật để test bộ dữ liệu này.
- AI insights cần `GEMINI_API_KEY` riêng và quota của môi trường test. `/api/v1/ai/health` chỉ báo tiến trình sống; `/api/v1/ai/ready` có thể 503 khi chưa cấu hình key/dependency. Không bắt buộc gọi AI để test đặt đơn COD.

## 5. Build và chạy backend

```powershell
docker compose up -d --build
docker compose ps
```

Docker build source thành JAR qua `Dockerfile.local`. Đợi Auth và Gateway **healthy** rồi thử API. Auth có thời gian ân hạn khởi động 600 giây; nếu ready sớm, healthcheck báo healthy ngay. Script tiện ích có thể build và chờ cả stack:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-local.ps1
```

Không cần chạy các script `verify-*` để sử dụng hệ thống. Chúng là công cụ kiểm thử riêng, có thể tạo container/test data hoặc phát tải.

| Thành phần | Địa chỉ trên máy |
|---|---|
| Gateway, điểm vào của frontend/mobile | `http://localhost:8080` |
| Swagger qua Gateway | `http://localhost:8080/swagger-ui.html` |
| Eureka | `http://localhost:8761` |
| Auth / Restaurant / Order | `8081` / `8082` / `8083` |
| Communication / Cart / Payment | `8084` / `8085` / `8086` |
| Interaction / System config / AI | `8087` / `8088` / `8089` |
| SockJS/STOMP qua Gateway | `http://localhost:8080/ws` |

Đừng gọi endpoint có `/internal/` từ web/mobile. Chúng dùng credential giữa các service và Gateway chặn truy cập công khai.

## 6. DBeaver và Redis

DBeaver → New Connection → MariaDB:

- Host `127.0.0.1`, port `3307`; user/password lấy ở bước 2, không phải password đăng nhập app.
- Có thể bật hiển thị tất cả schema thay vì chỉ một database.
- Xem dữ liệu: `eatzy_auth_db.users`, `driver_profiles`; `eatzy_restaurant_db.restaurants`, `dishes`; `eatzy_order_db.orders`, `order_operations`; các bảng wallet trong `eatzy_payment_db`.
- Đọc dữ liệu bằng SQL: `SELECT id, order_status, payment_status, workflow_status FROM eatzy_order_db.orders ORDER BY id DESC LIMIT 20;` Không tự sửa số dư, trạng thái Saga hoặc role để bỏ qua validation.

Redis chạy trong Compose, có volume `eatzy-redis-data:/data` và AOF. Mặc định không publish cổng Redis ra Windows. Mở CLI:

```powershell
docker compose exec redis redis-cli
```

Nếu `REDIS_PASSWORD` khác rỗng, dùng cách dưới để truyền mật khẩu đã có trong container mà không gõ/in ra terminal:

```powershell
docker compose exec redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli'
```

Trong CLI: `PING`, `SCAN 0 COUNT 100`, `TYPE <key>`, rồi đọc bằng lệnh đúng loại (`GET`, `HGETALL`, `ZRANGE ... WITHSCORES`). Không dùng `FLUSHALL` để sửa lỗi. Redis chứa trạng thái realtime/cache; SQL là nguồn dữ liệu nghiệp vụ lâu dài.

## 7. Chạy frontend và đăng nhập

Trong repo frontend:

```powershell
corepack enable
corepack prepare pnpm@9.0.0 --activate
pnpm install --frozen-lockfile
npm run dev
```

Customer `3000`, driver `3001`, restaurant `3002`, super-admin `3003`, admin `3004`. Proxy dev mặc định đến Gateway `127.0.0.1:8080`; có thể đặt `BACKEND_URL` ở từng app rồi restart dev server.

| Tài khoản seed | Role | Mật khẩu chỉ trong seed |
|---|---|---|
| `customer@gmail.com` | CUSTOMER | `EatzyDev123!` |
| `driver@gmail.com` | DRIVER | `EatzyDev123!` |
| `restaurant@gmail.com` | RESTAURANT | `EatzyDev123!` |
| `admin@gmail.com` | ADMIN | `EatzyDev123!` |

Các tài khoản restaurant/driver khác trong seed cũng dùng password này, nhưng phải còn active và không bị blocked. Code hiện xét tên role; `ADMIN` không tự kế thừa mọi role và bảng `permission_role` chưa điều khiển mọi API. Đổi role thì đăng nhập lại.

**Để test nhiều role local, dùng các browser profile riêng.** Refresh cookie tên `refresh_token` hiện chưa tách theo app; cookie localhost dùng chung giữa các cổng, nên login app khác có thể ghi đè phiên refresh. Đây là giới hạn hiện còn, không phải yêu cầu phải dùng một role cho tất cả user.

## 8. Test một luồng mới

1. Admin kiểm tra nhà hàng đang mở, món có tồn kho và tài xế có đầy đủ 8 nhóm giấy tờ được duyệt/còn hiệu lực. Tài xế cần vị trí hợp lệ và đủ COD limit theo đơn.
2. Customer chọn nhà hàng/món/tùy chọn. Một ID tùy chọn chỉ gửi một lần; cùng món khác tùy chọn phải là hai dòng giỏ.
3. Lấy quote phí giao hàng, tạo đơn COD với `Idempotency-Key`. HTTP `202` nghĩa là đã nhận yêu cầu, cần theo dõi `workflowStatus`, `orderStatus`, `paymentStatus`.
4. Nhà hàng nhận đơn → chuẩn bị/ready. Tài xế online và nhận đơn được phân công → đến lấy → lấy món → giao/hoàn tất theo nút hiện có.
5. Theo dõi `orders`, `order_operations`, wallet ledger và outbox bằng DBeaver. Kiểm tra chat/GPS qua STOMP; mobile gửi JWT trong CONNECT header.
6. Đơn `REQUIRES_REVIEW` cần kiểm tra, không được coi là thanh toán/hoàn tiền đã hoàn tất. Tài xế đang giữ đơn không được offline. Snapshot lịch sử chưa đầy đủ Saga không thay thế việc test đơn mới.

Chi tiết field/endpoint cho client nằm trong `docs/API_HANDOFF.md` của repo frontend. Không đổi tên field theo model giao diện nếu wire DTO của Java dùng tên khác.

## 9. Dừng, chạy lại và xem lỗi

```powershell
docker compose logs --tail 100 eatzy-auth-service
docker compose logs --tail 100 eatzy-order-service
docker compose logs --tail 100 eatzy-api-gateway
docker compose down
docker compose up -d --build
```

`down` không xóa MariaDB Windows/DB container riêng và không xóa named volume Redis. `down -v` xóa volume thuộc Compose, vì vậy không dùng nếu muốn giữ trạng thái Redis. Muốn dừng DB riêng: `docker stop eatzy-dev-mariadb`; bật lại: `docker start eatzy-dev-mariadb`.

| Hiện tượng | Kiểm tra |
|---|---|
| Auth unhealthy nhưng sau đó healthy | Khởi động lâu; đọc dòng `Started ... seconds`. Chạy lại `docker compose up -d` để bật Gateway còn chờ |
| Gateway 503 | Auth/downstream/Eureka chưa ready; kiểm tra `compose ps` và log service |
| Access Denied/403 | Account trong tab, role đúng nghiệp vụ, cookie lẫn app và quyền sở hữu; không chỉ nhìn tên tài khoản |
| `Approved valid driver documents required` | KYC/expiry/trường bắt buộc, không chỉ cờ đã duyệt |
| `An unexpected error occurred` khi offline | Phải xem log; đã quan sát lỗi concurrent snapshot trên MariaDB 12.1, chưa có bản sửa xác nhận |
| SMTP timeout | Kiểm tra cấu hình/kết nối mail; local mail health probe mặc định tắt, không vô hiệu hóa worker gửi mail mới |
| DB non-empty thiếu Flyway history | Không tự bật baseline/reset. Backup và đối chiếu schema trước; người mới dùng DB trống + seed hoặc để Flyway tạo schema mới |

Kiểm thử Java: `./gradlew test` (Windows: `.\gradlew.bat test`). Các bài DB/Kafka/Redis riêng cần fixture theo script `verify-*`; test H2 không chứng minh tương thích MariaDB hay tải thực tế. Repo có kiểm thử tải nhưng chưa có cam kết 1.000 user cho mọi luồng trên mọi server.
