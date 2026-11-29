# Eatzy backend — hướng dẫn chạy và dữ liệu test

**Tiến độ hiện tại và điểm dừng trước deploy:** [TIEN_DO_HOAN_THIEN.md](TIEN_DO_HOAN_THIEN.md). Đây là checklist theo dõi chính; các bản review/kế hoạch cũ giữ để tham khảo phạm vi và lịch sử.

Hướng dẫn này dành cho người mới nhận repo, chạy local trên Windows với Docker Desktop. Nhánh bàn giao: `work/from-main`. Java 17 được build trong Docker; không cần cài Java/Gradle trên Windows nếu chỉ chạy ứng dụng. JDK 17 vẫn cần khi chạy test Java trực tiếp bằng IDE/Gradle.

Cập nhật 24/11: Payment đã kiểm thử 121 ca trên MariaDB cách ly, gồm voucher và ví/lịch sử giao dịch. Chạy đồng bộ image Auth và Payment mới để lịch sử dùng API nội bộ batch tên người dùng; URL/DTO dành cho web/mobile giữ nguyên, `size` lịch sử tối đa 100. Thiếu Auth chỉ làm tên hiển thị null, không mất ledger. Cleanup Order mới kiểm tra lại trạng thái và hạn chót dưới khóa trước khi stage Saga; 726 ca MariaDB/Redis đã qua, gồm SQL claim bị kill/recovery. Các số này là kiểm thử local, không chứng nhận khả năng chịu tải production hay thanh toán provider.

## 1. Chuẩn bị

### Môi trường demo riêng (đợt chốt 26/11, đang hoàn thiện nghiệm thu)

Nếu muốn giữ nguyên DB hiện có và dùng dữ liệu demo sạch, chạy từ repo backend:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/start-demo.ps1
```

Helper tạo `.env.demo`/khóa riêng từ template công khai, dùng `docker-compose.demo.yml` cùng Compose gốc trong project `eatzy-demo`. Không lấy secret provider từ `.env` cá nhân. Cần Docker Compose ≥ 2.24.4. `-SkipBuild` dùng lại image đã có; `-InfrastructureOnly` chỉ bật DB và hộp thư OTP. Không nên chạy đồng thời hai stack Java đầy đủ trên máy 8 GB.

- Gateway demo: `http://localhost:18880`; DBeaver DB: `127.0.0.1:13327`; OTP xem ở `http://localhost:18025`. DB username/password lấy từ `.env.demo`, không dùng cấu hình production.
- FE khi dùng demo: đặt `BACKEND_URL=http://127.0.0.1:18880` và `NEXT_PUBLIC_WS_URL=http://localhost:18880/ws` trong môi trường chạy dev, rồi chạy lệnh dev như bình thường. FE dùng port 3000–3004 như cũ.
- DB demo mới tự nhập [seed lịch sử demo](database/eatzy-demo-seed.sql), chụp ngày28/11/2026:8đơn (3giao thành công,5từ chối), ledger/kho/trip đã đối chiếu25bất biến. Đây là giao dịch từ luồng demo, tiền/GPS giả; không phải thanh toán ngân hàng. Đã loại session/OTP/vị trí tài xế, tài xế khởi tạo OFFLINE. Actor chính: admin16,customer18,driver17,restaurant owner1; mật khẩu test `EatzyDev123!`. `DEMO10` giảm10% tiền món, tối đa20.000đ. Có voucher thử inactive để minh họa DELETE giữ lịch sử. Hồ sơ tài xế17 có revision đã duyệt và revision mới chờ duyệt.
- Seed này dành riêng cho server DB demo trống; chứa DROP DATABASE cho8schema, không import vào DB đang dùng. Helper chỉ nhập khi volume trống, không tự nâng cấp dữ liệu volume cũ. Bộ tải cách ly tiếp tục dùng baseline không lịch sử và đang tạm gác C07.
- Seed chỉ chạy lần đầu với volume trống; không tự reset khi up/restart. Dừng bằng `docker compose --env-file .env.demo -p eatzy-demo -f docker-compose.yml -f docker-compose.demo.yml down` (giữ volume). Không thêm `-v` nếu muốn giữ dữ liệu demo.

### Kiểm thử tải cách ly (chưa có kết quả nghiệm thu)

Chỉ dùng trên máy test; cần Node22 và image demo đã build. Dừng các app Java demo/local trước để tránh thiếu RAM; không xóa volume. Các lệnh sau tạo project `eatzy-load`, khóa/credential/DB riêng; không nhập `.env` hoặc dữ liệu cá nhân. Directions/weather được stub công khai, GPS và tiền hoàn toàn giả lập. Gateway `18881`, DB `13328`, hộp thư `18026` chỉ bind loopback.

```powershell
python scripts/prepare-demo-load.py
docker compose -p eatzy-load -f build/review/eatzy-load/compose.json up -d --no-build --wait --wait-timeout 900
python scripts/prepare-demo-load.py --seed
# Chạy collector trong terminal riêng, trước khi phát tải:
python scripts/collect-demo-load.py --seconds 2700
# Terminal khác, smoke trước; mặc định runner đầy đủ là 1800 giây:
$env:EATZY_LOAD_SECONDS='30'
node performance/demo-mixed.cjs
# Chỉ sau khi smoke và đối soát đạt:
$env:EATZY_LOAD_SECONDS='1800'
$env:EATZY_STRESS_AFTER='true'
node performance/demo-mixed.cjs
python scripts/verify-demo-invariants.py --project eatzy-load
python scripts/explain-demo-load.py
```

Seed tạo 90 customer, 8 driver, restaurant/admin (100 actor); chạy seed lần nữa sẽ từ chối thay vì reset tiền/trạng thái. Fixture riêng ở `performance/private/`, kết quả ở `performance/results/`; không commit credential/token hay log riêng. Runner xác minh danh tính, mở STOMP, chạy COD/WALLET/hủy với think time2–5giây, đo nhận lệnh và hoàn tất Saga riêng, chờ đơn được nhận xử lý xong sau cửa sổ phát tải. Bài30giây không thay soak30phút. Stress1.000 chỉ đo đọc/kết nối, không chứng nhận1.000người đặt đơn hoặc quota provider thật. Kết quả chỉ được chấp nhận khi đối soát DB đạt và ngưỡng D7 trong checklist đạt; không build image đồng thời lúc đo.

Sau khi các đơn đã hoàn tất/hủy, `explain-demo-load.py` lấy năm execution plan (lịch sử khách, đơn quán, đơn tài xế, idempotency, GMV) trên dữ liệu tải hiện tại. Lệnh chỉ đọc project `eatzy-load`, không ép dùng index và không thay thống kê DB; xem cả số dòng dữ liệu trong kết quả, không coi plan trên vài chục đơn là bằng chứng cho hàng triệu đơn.

Muốn chỉ đo stress đọc/kết nối sau khi đã đối soát hết đơn: đặt `$env:EATZY_STRESS_ONLY='true'` rồi chạy `node performance/demo-mixed.cjs`. Chế độ này đăng nhập lại 100 actor, không tạo đơn và không xuất kết quả nghiệm thu mixed/soak. Bỏ biến bằng `Remove-Item Env:EATZY_STRESS_ONLY` trước khi chạy bài mixed tiếp theo. Đọc số kết nối thực tế và lỗi trong kết quả, không coi exit code 0 là đạt mục tiêu 1.000 kết nối.

Phần dưới đây vẫn là cách chạy stack local gốc qua `docker compose up -d --build`.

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

Build Gradle loại keystore/key và `.env` khỏi resource/JAR; `prepareDockerArtifacts` kiểm tra cả 11 archive thực tế và từ chối artifact còn các file này. Auth đọc keystore được mount từ ngoài, không lấy khóa ký từ image. Các artifact/image tạo bằng cấu hình cũ không được kiểm tra hoặc xóa tự động bởi thay đổi này.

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
pnpm dev
```

Customer `3000`, driver `3001`, restaurant `3002`, super-admin `3003`, admin `3004`. Proxy dev mặc định đến Gateway `127.0.0.1:8080`; có thể đặt `BACKEND_URL` ở từng app rồi restart dev server.

| Tài khoản seed | Role | Mật khẩu chỉ trong seed |
|---|---|---|
| `customer@gmail.com` | CUSTOMER | `EatzyDev123!` |
| `driver@gmail.com` | DRIVER | `EatzyDev123!` |
| `restaurant@gmail.com` | RESTAURANT | `EatzyDev123!` |
| `admin@gmail.com` | ADMIN | `EatzyDev123!` |

Các tài khoản restaurant/driver khác trong seed cũng dùng password này, nhưng phải còn active và không bị blocked. Code hiện xét tên role; `ADMIN` không tự kế thừa mọi role và bảng `permission_role` chưa điều khiển mọi API. Đổi role thì đăng nhập lại.

**Có thể mở các app trong cùng trình duyệt bằng các tài khoản khác nhau.** Web gửi `X-Eatzy-App` theo app và backend dùng cookie `refresh_token_customer`, `refresh_token_driver`, `refresh_token_restaurant`, `refresh_token_admin` hoặc `refresh_token_super-admin`. Restart dev server và đăng nhập lại từng app sau cập nhật. Không gửi header vẫn dùng `refresh_token` cũ; không tự fallback giữa các cookie. Chính sách một phiên/tài khoản giữ nguyên: đăng nhập lại cùng tài khoản có thể thu hồi phiên trước. Cookie Secure và hành vi trình duyệt/device vẫn cần kiểm thử trên môi trường HTTPS thực tế.

## 8. Test một luồng mới

1. Admin kiểm tra nhà hàng đang mở, món có tồn kho và tài xế có đầy đủ 8 nhóm giấy tờ được duyệt/còn hiệu lực. Tài xế cần vị trí hợp lệ và đủ COD limit theo đơn.
2. Customer chọn nhà hàng/món/tùy chọn. Một ID tùy chọn chỉ gửi một lần; cùng món khác tùy chọn phải là hai dòng giỏ.
3. Lấy quote phí giao hàng, tạo đơn COD với `Idempotency-Key`. HTTP `202` nghĩa là đã nhận yêu cầu, cần theo dõi `workflowStatus`, `orderStatus`, `paymentStatus`.
4. Nhà hàng nhận đơn → chuẩn bị/ready. Tài xế online và nhận đơn được phân công → đến lấy → lấy món → giao/hoàn tất theo nút hiện có.
5. Theo dõi `orders`, `order_operations`, wallet ledger và outbox bằng DBeaver. Kiểm tra chat/GPS qua STOMP; mobile gửi JWT trong CONNECT header.
6. Đơn `REQUIRES_REVIEW` cần kiểm tra, không được coi là thanh toán/hoàn tiền đã hoàn tất. Tài xế đang giữ đơn không được offline. Snapshot lịch sử chưa đầy đủ Saga không thay thế việc test đơn mới.

Team frontend/mobile đọc **[docs/FRONTEND_MOBILE_HANDOFF.md](docs/FRONTEND_MOBILE_HANDOFF.md)** trước khi nối backend nhánh `work/from-main`. File này tổng hợp thay đổi từ main, request/response, phân trang, auth, Saga, KYC và realtime. `docs/API_HANDOFF.md` của repo frontend giữ chi tiết/lịch sử phía web. Không đổi tên field theo model giao diện nếu wire DTO của Java dùng tên khác.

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
| Tranh chấp GPS với online/offline | Lệnh online/offline/GPS mới dùng READ COMMITTED và giữ row lock; đã có regression MariaDB bật snapshot. Lỗi SQL 1020 còn xảy ra ở transaction khác được trả 409, cần tải lại trạng thái trước khi thử lại |
| SMTP timeout | Kiểm tra cấu hình/kết nối mail; local mail health probe mặc định tắt, không vô hiệu hóa worker gửi mail mới |
| DB non-empty thiếu Flyway history | Không tự bật baseline/reset. Backup và đối chiếu schema trước; người mới dùng DB trống + seed hoặc để Flyway tạo schema mới |

Kiểm thử Java: `./gradlew test` (Windows: `.\gradlew.bat test`). Các bài DB/Kafka/Redis riêng cần fixture theo script `verify-*`; test H2 không chứng minh tương thích MariaDB hay tải thực tế. Repo có kiểm thử tải nhưng chưa có cam kết 1.000 user cho mọi luồng trên mọi server.

### Cập nhật 07/11/2026 — transaction trạng thái tài xế

Online/offline/GPS dùng READ COMMITTED khi tự mở transaction, vẫn khóa bản ghi tài xế và commit projection cùng SQL. Không đổi isolation toàn DB, không tự retry lệnh có side effect và không bỏ guard tài xế đang giữ đơn. Nếu được gọi bên trong transaction khác, các lệnh vẫn tham gia transaction của caller để giữ rollback chung; conflict snapshot từ transaction bên ngoài phải hủy và được trả 409, không tiếp tục trên transaction lỗi.

Test tái hiện chế độ `innodb_snapshot_isolation=ON` trên MariaDB Docker riêng: GPS commit sau lúc user/profile đã được đọc, online/offline giữ tọa độ mới, reservation vẫn chặn offline và projection vị trí đúng trạng thái. Xem `DriverSnapshotIsolationIntegrationTest`; bật bằng script `verify-database-transactions.ps1 -Service eatzy-auth-service`. Frontend driver cũng phải coi BUSY là đang online để thao tác tắt gọi `go-offline`, thay vì gọi nhầm `go-online` và báo lỗi KYC.

Đợt kiểm tra 07/11: Auth 485 test và common 63 test đều đạt với fixture MariaDB/Redis thật, không skip; thêm 5 regression web driver. Đây là kiểm thử hồi quy có giới hạn, không phải xác nhận tải 1.000 người dùng hoặc toàn bộ hành trình thanh toán/mobile.
### Phiên đăng nhập web khi chạy nhiều app

Web mới gửi `X-Eatzy-App` cố định theo app (`customer`, `driver`, `restaurant`, `admin`, `super-admin`). Auth tách cookie thành `refresh_token_<app>`, giúp các tài khoản khác nhau chạy đồng thời trên localhost khác cổng. Sau cập nhật, khởi động lại frontend và đăng nhập lại mỗi app một lần. Header này không cấp role/permission; quyền vẫn từ tài khoản DB. Cùng một tài khoản đăng nhập lần nữa vẫn thay phiên trước theo chính sách hiện tại. Client không gửi header giữ cookie `refresh_token` để tương thích mobile/legacy.

Communication có migration **V2** thêm bảng `notification_inbox`; **V3** thêm `recipient_user_id` để email được dùng lại không làm lộ lịch sử tài khoản cũ. Migration giữ nguyên dòng V2 chưa có user ID và ẩn khỏi API để đối soát riêng; không tự gán chủ theo email. Retention 30 ngày vẫn áp dụng cho các dòng này, không phải lưu trữ vô thời hạn. Inbox order/system đọc theo user ID trong JWT qua `GET /api/v1/notifications` (`size=1..100`, cursor `beforeId`), đánh dấu đọc bằng `PUT /api/v1/notifications/{id}/read` (204). SQL được ghi trước khi đẩy socket; Kafka giao lại dùng cùng `event-id` không tạo thêm bản ghi cho cùng user ID. Fanout cũng giữ ID nội bộ để không gửi vào phiên mới tái sử dụng email. Khi replay DLT phải giữ event-id. Chat/GPS có cơ chế riêng; UI phục hồi offline và cửa sổ gửi email trùng vẫn cần xử lý riêng. Hợp đồng chi tiết nằm trong `docs/API_HANDOFF.md` ở repo frontend.

Khi nâng nhiều replica Communication, cần phối hợp chuyển sang cùng phiên bản: fanout order/system cũ thiếu user ID bị từ chối. Không dựa vào delivery realtime giữa replica cũ/mới trong giai đoạn chuyển đổi; inbox API là nguồn phục hồi, UI tự phục hồi vẫn là việc còn lại.

Kafka consumer dùng `ErrorHandlingDeserializer`: JSON hỏng/type không được tin cậy đi vào DLT thay vì chặn partition trước listener. Serializer giữ bytes gốc cho DLT và giữ JSON/type header cho event bình thường; không dùng trust-all class. `scripts/verify-event-delivery.ps1` chạy broker cách ly để kiểm tra cả lỗi listener và lỗi deserialize. Khi xử lý DLT, phải đọc lỗi, sửa nguyên nhân và giữ `event-id`; không phát lại vô điều kiện message hỏng.

Alertmanager local mặc định không gửi email. Cấu hình SMTP cũ đã được loại khỏi source; credential từng commit cần được chủ tài khoản thu hồi/đổi ở provider, việc xóa khỏi source không vô hiệu hóa credential cũ.

### Monitoring local (tùy chọn)

Chạy `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/init-local.ps1` để bổ sung khóa metrics còn thiếu và tạo file mật khẩu Grafana. Script giữ nguyên credential không rỗng và keystore hiện có. Nếu đã có keystore, `.env` phải chứa `JWT_KEYSTORE_PASSWORD` khớp khóa đó; script từ chối sinh mật khẩu ngẫu nhiên thay thế. Khi chưa đặt `JWT_KEYSTORE_FILE`, script nhận file legacy giống Compose nếu file đó đã tồn tại. Thư mục `local/` bị Git và Docker build context bỏ qua; không chia sẻ các file trong đó.

Sau khi backend chạy, bật monitoring bằng:

```powershell
docker compose -f docker-compose.yml -f monitoring/docker-compose.monitoring.yml --profile monitoring up -d prometheus alertmanager grafana
```

Prometheus ở `http://localhost:9090`, Alertmanager ở `http://localhost:9093`, Grafana ở `http://localhost:3005`. Grafana dùng user `admin`; mật khẩu nằm trong `local/monitoring/grafana-admin-password`. Dashboard Eatzy có 13 panel cho HTTP, JVM, connection pool, Saga/outbox và Kafka. HTTP P95 được ước lượng từ SLO buckets; không có dữ liệu không đồng nghĩa không có lỗi. Counter DLT đếm lần publish được broker xác nhận, không phải số record chưa xử lý còn trong DLT.

`GET /actuator/prometheus` yêu cầu riêng header `X-Eatzy-Metrics-Token`, không dùng bearer admin. Prometheus đọc khóa từ `local/monitoring/metrics-token`; không cần dán khóa vào cấu hình. API nghiệp vụ và health giữ chính sách hiện có. Job này scrape 9 ứng dụng Java, chưa bao gồm FastAPI AI, Config Server và Discovery Server.

Rule theo dõi scrape thất bại, HTTP 5xx/CPU, Saga cần đối soát, outbox, lag và DLT. Alertmanager chỉ giữ cảnh báo local, chưa gửi email/webhook. Image monitoring được khóa digest đã dùng trong kiểm thử; cấu hình này chưa thay thế TLS/ACL/HA và quy trình vận hành production.

`python scripts/verify-monitoring.py` kiểm tra config/rule, provisioning Grafana và diễn tập cảnh báo thật trong project Docker riêng với secret giả, rồi dọn project đó. Script không dùng DB hay `.env` hiện tại và không gửi thông báo ra ngoài.

Compose local dùng instance ID ổn định theo tên service/cổng, registry refresh 5 giây và tắt cache LoadBalancer bổ sung. Discovery local dọn lease hết hạn nhanh và không giữ self-preservation; cấu hình production không đổi. Đây là cấu hình cho một instance/service trong local, không dùng nguyên mẫu để scale production. Khi downstream không kết nối được, Gateway trả envelope 503; timeout trả 504 với cảnh báo trạng thái lệnh có thể chưa biết. Gateway không tự replay POST; kiểm tra trạng thái hoặc dùng lại đúng Idempotency-Key của lệnh cũ trước khi thử lại.

Danh sách `/api/v1/users` giữ nguyên DTO/filter/sort/pagination nhưng chỉ đọc projection cần thiết. Regression trang 20 user giảm từ 43 SQL xuống tối đa 3, không hydrate User/profile/refresh token; đã kiểm tra trên H2 và MariaDB riêng. Đây là giới hạn số query của fixture, không phải cam kết latency trên mọi DB.

Hai trang quản trị `/api/v1/customer-profiles` và `/api/v1/driver-profiles` cũng đọc projection theo field cần dùng: fixture trang 20 hồ sơ tái hiện 82 SQL trên H2, sau sửa còn tối đa 3 trên cả H2/MariaDB. Không nạp entity User chứa password/refresh token hay các profile liên quan. Giữ nguyên DTO, filter/sort/phân trang, dòng chưa có user và kết quả KYC; mapper và policy KYC tài xế dùng chung hợp đồng đọc cho entity/projection. Test so sánh toàn bộ DTO và các tình huống khóa tài khoản, role thiếu/ngừng hoạt động, giấy tờ thiếu/bị từ chối/hết hạn. Không thay đổi luồng duyệt hoặc nhận đơn.

Cleanup Order kiểm tra lại trạng thái, thời điểm timeout và assignment dưới row lock khi tạo intent Saga. Một đơn vừa được quán nhận, vừa có tài xế hoặc vừa được xác nhận thanh toán không bị xử lý theo snapshot timeout cũ. Query có thứ tự ổn định, tối đa 100 dòng/loại; ngân sách monotonic 30 giây được kiểm tra giữa các lệnh, không ngắt RPC đang chạy. Lỗi từng đơn không bỏ dở cả batch. Đơn lịch sử thiếu requestKey không được cleanup tự động và không chặn batch đơn mới; cần đối soát riêng. Các lệnh timeout dùng cùng Saga/participant idempotency và recovery hiện có, không mở endpoint mới cho client.

### Xem trước và replay một record DLT local

Tạo plan trong thư mục bị Git bỏ qua, ví dụ `build/review/replay-plan.json`:

```json
{"bootstrapServers":"127.0.0.1:9092","topic":"order-events.DLT","partition":0,"offset":0,"execute":false}
```

Chạy `./gradlew :eatzy-communication-service:replayDlt -PreplayPlan=build/review/replay-plan.json` (Windows dùng `./gradlew.bat`). Mặc định chỉ xem metadata/hash, không in payload, không publish, không reset/commit offset DLT. Công cụ chỉ nhận bootstrap loopback và topic Eatzy trong allowlist; dùng Kafka local có advertised listener localhost như Compose, không trỏ vào port-forward production chưa được duyệt.

Sửa nguyên nhân trước khi replay. Nếu cần sửa JSON/type, đặt file JSON ngay trong thư mục plan rồi thêm `correctedPayloadFile` và `correctedType` (tên class event `com.eatzy.common.event.*` hợp lệ hoặc `java.util.LinkedHashMap`). Chạy preview lại. Khi đã duyệt, chép đúng `sourceSha256` (key/value/headers của record nguồn), `payloadSha256` (bytes sẽ gửi) vào plan và đặt `execute:true`. Công cụ chỉ gửi một record, giữ key, partition gốc và `event-id`; bỏ header exception của DLT. Hash đổi hoặc metadata/type/JSON không hợp lệ thì không gửi.

Record thiếu `event-id` cần đối soát riêng. Công cụ không sửa quy tắc nghiệp vụ/thứ tự event và không chứng minh mọi consumer chống trùng; inbox đã hết retention hoặc handler gửi SMTP vẫn có giới hạn riêng. Nếu mất xác nhận broker sau khi gửi, kiểm tra consumer trước khi chạy lại; không tự coi đó là chưa publish.

### Kiểm thử realtime và tải trên dữ liệu giả

`python scripts/verify-isolated-realtime.py` dùng Auth/Restaurant, Kafka/Redis/MariaDB và hai replica Communication riêng để kiểm tra STOMP thật, gửi đúng người và inbox sau reconnect. Cần Node có WebSocket tích hợp (`EATZY_AUDIT_NODE` nếu Node không có trong PATH), JDK 17, Docker, các image cache và JAR mới từ `prepareDockerArtifacts`. Script không đọc `.env` hoặc dùng DB/volume của stack đang chạy; tự dọn project test, giữ log đã lọc trong `build/review/`. Đây là native WebSocket, chưa thay cho test browser/SockJS qua Gateway.

Script tải catalog hỗ trợ các kiểu tải riêng, ví dụ:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-isolated-capacity.ps1 -Profile stress -VirtualUsers 1000 -StepDuration 15s -HoldDuration 30s -RestaurantCpus 2 -RestaurantMemoryMb 768 -RestaurantHeapMb 384 -GatewayCpus 2
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-isolated-capacity.ps1 -Profile spike -VirtualUsers 1000 -HoldDuration 60s -RestaurantCpus 2 -RestaurantMemoryMb 768 -RestaurantHeapMb 384 -GatewayCpus 2
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-isolated-capacity.ps1 -Profile soak -VirtualUsers 1000 -Duration 10m -RestaurantCpus 2 -RestaurantMemoryMb 768 -RestaurantHeapMb 384 -GatewayCpus 2
```

`arrival` dùng `-Rate` request journey/giây và `-Duration`; k6 báo lỗi nếu thiếu VU đáp ứng tốc độ yêu cầu. VU là số hành trình đồng thời, không đồng nghĩa request/giây. Mỗi lần chạy ghi profile, budget, latency, lỗi và mẫu CPU/RAM; chỉ tải catalog công khai với 100 nhà hàng/2.000 món giả, không gọi provider nearby. Không chạy build nặng trong lúc đo tải. Ngưỡng thất bại được giữ và script trả lỗi; kết quả này không chứng nhận Order/Payment/realtime hoặc server production.

`python scripts/verify-isolated-catalog.py` kiểm tra 60 tình huống HTTP/JWT thật cho category, group và option với các role khác nhau, gồm so sánh SQL trước/sau lệnh bị từ chối. Category không hỗ trợ đổi parent trong PUT; group/option kiểm tra quyền cả parent cũ và mới. Fixture dùng cùng cơ chế cách ly/dọn dẹp như bài Saga; không ghi vào catalog của người dùng. Các API dish/nhà hàng/approval/type có suite riêng và chưa được bao phủ hết bởi ma trận này.

`python scripts/verify-isolated-wallet.py` chạy WALLET nội bộ với tiền giả trong 6 service/DB tmpfs riêng: capture/replay, từ chối người khác hủy, refund/replay, giao hàng và quyết toán khi Payment đã commit nhưng Order mất phản hồi rồi bị kill/restart. Kiểm tra số bút toán, tổng ledger/số dư, kho và giải phóng tài xế; không gọi VNPay/ngân hàng/provider. Đây không phải kiểm thử mọi tổ hợp voucher hoặc giao dịch đồng thời. Cùng yêu cầu image/JAR/JDK như fixture Saga, không dùng `.env`, account hay số dư của stack người dùng.
