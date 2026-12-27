# Bàn giao backend cho frontend và Eatzy Mobile

Chốt ngày **29/11/2026**, nhánh **`work/from-main`** ở cả backend và frontend. Team đang lấy frontend từ `main` cần cập nhật các hợp đồng dưới đây trước khi nối mobile với backend nhánh này.

Phạm vi đối chiếu: backend `main` tại `fa272178` → code hiện tại (gồm commit `14f85ff` và thay đổi tiếp theo); frontend `main` tại `d85005b4` → code hiện tại (gồm commit `5fdf2dc` và thay đổi tiếp theo). Đây là các mốc `main` local khi bàn giao, không khẳng định trùng HEAD remote sau này. Tài liệu mô tả **trạng thái cuối**, bao gồm sửa đổi đã commit trước đợt này, không chỉ diff chưa commit. Không có thay đổi repo mobile trong đợt này.

Commit frontend đi kèm: **`44ae165`** trên `work/from-main` (194file, gồm code và tài liệu phía web). Team dùng main cũ nên đối chiếu main→commit này, không chỉ xem riêng commit cuối.

## 1. Những việc mobile phải mang sang

| Nhóm | Khác với cách nối cũ / điều phải giữ |
| --- | --- |
| HTTP/phiên | Unwrap envelope một lần; refresh bằng cookie xoay vòng; chỉ một refresh đang chạy; không retry request phiên cũ bằng tài khoản mới. |
| Phân quyền | Đúng tài khoản CUSTOMER/DRIVER/RESTAURANT/ADMIN và đúng chủ dữ liệu; không dùng ADMIN cho mọi app rồi mặc định có mọi quyền nghiệp vụ. |
| Hồ sơ/địa chỉ | Self endpoint, field DOB đọc/ghi khác nhau, POST hồ sơ lần đầu và PUT lần sau; cache theo user ID. |
| Menu/giỏ | Phân biệt wire DTO với model UI, giữ giá trị0/false, chống option trùng; POST giỏ là thay toàn bộ giỏ theo quán. |
| Đặt đơn | `Idempotency-Key`, quote phí, enum đúng, phân biệt `orderStatus`/`paymentStatus`/`workflowStatus`; xử lý202/pending. |
| Ví/voucher | Owner lấy từ JWT; không gọi API cộng/trừ tiền trực tiếp. PUT số lượng voucher là **delta**, DELETE là vô hiệu hóa. |
| Driver/KYC | User ID khác profile ID; hồ sơ đã duyệt và bản sửa chờ duyệt riêng; xung đột version phải reload. BUSY vẫn online. |
| Realtime | JWT trong STOMP CONNECT; reconnect đăng ký lại/đọc bù, giữ bản nháp gửi lỗi; publish thành công chưa phải server ACK. |
| Notification | Inbox REST/cursor + STOMP; dedup theo notification ID, đánh dấu đọc đúng chủ, đọc bù sau reconnect. |
| Rating/báo cáo | Target ID cố định, dữ liệu thật và trường nullable; không dựng điểm/tăng trưởng/thu nhập giả từ fallback UI. |

## 2. Địa chỉ backend, envelope và phân trang

- **Compose mặc định:** Gateway `http://localhost:8080`. Stack demo riêng dùng `http://localhost:18880` → Gateway8080 trong container. Chọn đúng môi trường, không trộn Auth/DB giữa hai stack.
- Web gọi `/api/proxy/api/v1/...` qua Next proxy. **Mobile gọi Gateway trực tiếp `/api/v1/...`**, không mang `/api/proxy` sang mobile.
- Điện thoại thật phải dùng hostname/IP máy backend có thể truy cập; `localhost` trên điện thoại không phải máy chạy backend. Cổng demo18880 hiện chỉ bind loopback, **không tự truy cập được từ LAN**; cấu hình môi trường thiết bị riêng trước khi test. Không mở cổng DB để mobile gọi trực tiếp.
- Đường dẫn REST trong các bảng dưới đây có prefix **`/api/v1`**. `/ws`, `/app/...`, `/user/queue/...` không thêm prefix này.
- Response Java thông thường: `{statusCode,error,message,data}`. Axios web đã bỏ lớp Axios response, còn mobile thường phải đọc `response.data.data`. Không unwrap hai lần. `message` có thể là chuỗi/mảng validation; `data` có thể null. HTTP204 không có JSON body.

```json
{"statusCode":200,"error":null,"message":"...","data":{"meta":{"page":1,"pageSize":20,"total":42,"pages":3},"result":[]}}
```

Các API dùng `Pageable` nhận **page bắt đầu1**, thường size20, tối đa100. Trang tiếp theo là `meta.page + 1`, dừng ở `meta.pages`; không suy ra tất cả endpoint đều trả mảng.

**Ngoại lệ:** lịch sử chat nhận `page=0` và trả `data` là mảng; notification dùng cursor `beforeId`, không dùng page. Một số API chuyên biệt vẫn trả mảng theo controller; không ép mọi response vào page object.

ID JSON thường là number; ID string trong model web chỉ phục vụ UI. Tiền do backend tính bằng BigDecimal; không sửa tổng để vượt validation. Ngày giấy tờ/DOB dùng `YYYY-MM-DD`, timestamp thường ISO8601. Dùng URL/query builder để encode filter, tên tiếng Việt, `&`, `?`; không ghép chuỗi người dùng nhập vào DSL.

| HTTP | Cách xử lý |
| --- | --- |
| 400 | Hiện validation; sửa input/filter. Không tự coi mọi400 là dữ liệu trống. |
| 401 | Refresh một lần nếu phù hợp; refresh thất bại thì yêu cầu đăng nhập lại. |
| 403 | Sai role/quyền/chủ dữ liệu; refresh liên tục không giải quyết được. |
| 409 | Reload trạng thái/version; cùng idempotency key nhưng payload khác cũng xung đột. |
| 413 | Body/tập dữ liệu vượt giới hạn; giảm dữ liệu hoặc dùng phân trang. |
| 429 | Chờ theo `Retry-After` khi có, khóa nút/cooldown; không gửi lặp liên tục. |
| 502/503/504 | Hiện lỗi dependency/Thử lại. Timeout có thể xảy ra sau commit; không tự replay lệnh ghi. |

## 3. Đăng ký, đăng nhập, refresh và quyền

| Method/path | Request / kết quả quan trọng |
| --- | --- |
| POST `/auth/register` | `{name,email,password,phoneNumber?,age?}`; public signup chỉ tạo CUSTOMER. Không gửi role ADMIN/DRIVER để tự cấp quyền. |
| POST `/auth/register/driver` | `{email,password}`; tạo tài khoản DRIVER chưa kích hoạt và gửi OTP. Sau OTP: đăng nhập rồi `POST /driver-profiles` để nộp giấy tờ (mục 8). |
| POST `/auth/password/forgot` | `{email}`; luôn trả 200 dù email không có tài khoản; `data.resendAfterSeconds`, `data.validForSeconds`. Mã 6 số gửi qua email. |
| POST `/auth/password/check` | `{email,code}`; chỉ kiểm tra mã, chưa dùng mã. |
| POST `/auth/password/reset` | `{email,code,newPassword}`; mã dùng một lần, mọi phiên cũ bị thu hồi. |
| POST `/auth/password/change` | Bearer; `{currentPassword,newPassword}`; phiên đang dùng vẫn chạy tiếp. |
| POST `/email/verify-otp` | `{email,otpCode}`; OTP là **string6 chữ số** để giữ số0 đầu; đọc `data.success`. |
| POST `/email/resend` | `{email}`; có admission/cooldown, không gửi lại liên tục. |
| POST `/auth/login` | `{username,password}`, username=email; đọc `data.access_token`, `data.user` và nhận Set-Cookie. |
| GET `/auth/account` | Bearer hiện tại; đọc `data.user`, không lấy quyền từ route/app đang mở. |
| GET `/auth/refresh` | Gửi cookie, không gửi bearer access token đã hết hạn; lưu Set-Cookie xoay vòng và access token mới. |
| POST `/auth/logout` | Bearer hiện tại; server thu hồi phiên và xóa refresh cookie tương ứng. |

Refresh token **không nằm trong JSON**. Cookie là HttpOnly/Secure/Path=/; mobile cần cookie jar phù hợp và kiểm tra login → app restart → refresh → logout trên thiết bị. Không tự chuyển refresh token thành body khác hợp đồng. HTTP local trên thiết bị có thể không giữ/gửi cookie Secure; không mặc định login thành công nghĩa là refresh đã hoạt động. Tích hợp cookie trên mobile mới **chưa được nghiệm thu**.

Web gửi `X-Eatzy-App`: `customer`, `driver`, `restaurant`, `admin`, `super-admin`. Cookie tên `refresh_token_<app>`. Header chỉ chọn cookie, không cấp role. Không gửi header thì dùng `refresh_token`; mobile có thể dùng cách này nhất quán hoặc chọn một app context hợp lệ cố định. Có header thì server không fallback cookie cũ/app khác. Không tự đặt `X-Eatzy-App: mobile` vì không thuộc allowlist.

Một tài khoản hiện dùng **một phiên**: đăng nhập lại cùng tài khoản thay phiên cũ. Cookie tách app cho phép mở các app bằng **các tài khoản khác nhau**, không biến thành multi-session cho cùng tài khoản. Đổi role/thu hồi phiên có thể làm REST/socket cũ bị từ chối; đăng nhập lại để lấy phiên đúng.

Nhiều endpoint kiểm tra `ROLE_*` và ownership riêng ngoài cấu hình permission của role. ADMIN không đồng nghĩa được giả làm CUSTOMER/DRIVER ở mọi route. Phân biệt role, user ID, customer/driver profile ID, restaurant ID và favorite ID. Xóa cache/query/socket của phiên cũ khi logout/đổi tài khoản; bỏ response đang bay thuộc phiên cũ. Không log token, cookie hay CONNECT frame.

### Tải ảnh lên

`POST /files` (Bearer, multipart `file` + `folder`): JPEG, PNG hoặc WebP, tối đa 5 MB; `data.fileName` là địa chỉ đầy đủ của ảnh. Lưu địa chỉ đó vào `avatarUrl`/`coverImageUrl` của quán, `imageUrl` của món, `user.avatar` của khách hoặc giấy tờ tài xế. `GET /files/{id}` là công khai: ai có địa chỉ đều mở được ảnh, kể cả ảnh giấy tờ, dù id là ngẫu nhiên. Server giữ nguyên file nhận được, nên web và app vẽ lại ảnh JPEG trước khi gửi để bỏ vị trí chụp. Ảnh nằm trong database của auth service, nên nạp lại database là mất ảnh. Trên server phải đặt `EATZY_PUBLIC_URL` là địa chỉ công khai của gateway, nếu không ảnh sẽ trỏ về `localhost`.

## 4. Hồ sơ khách và địa chỉ

`GET /customer-profile/me`: trường hợp chưa có hồ sơ hiện trả **400, message `Customer profile not found for current user`**. Chỉ trường hợp cụ thể này được coi là chưa tạo;403/503 phải hiển thị lỗi.

- Ảnh đại diện: tải ảnh lên `POST /files` rồi gửi `user.avatar` là địa chỉ nhận được; chuỗi rỗng là gỡ ảnh.
- Lần lưu đầu `POST /customer-profile/me`; các lần sau `PUT` cùng URL.
- **Request `dateOfBirth`**, nhưng response là **`date_of_birth`**. Field này khác casing, phải map rõ ràng.
- Request tự cập nhật chỉ gồm trường được phép; không replay toàn bộ `user` từ GET. ID/email/role/password/session do client chèn không được áp dụng.

```json
{"dateOfBirth":"2000-11-03","hometown":"Thanh pho test","user":{"name":"Khach test","phoneNumber":"0900000000","gender":"MALE","address":"Dia chi test"}}
```

Bỏ gender khi chưa chọn thay vì gửi chuỗi rỗng. Sau lưu refetch hồ sơ và `/auth/account`; key cache có user ID. Đây là lưu hồ sơ, không phải API đổi email/quyền.

Địa chỉ khách dùng `GET /addresses/me`, `POST /addresses/me`, `PUT /addresses/me/{id}`, `DELETE /addresses/me/{id}`. Các route `/addresses` quản trị bị giới hạn ADMIN. Tải địa chỉ đã lưu khi mở chọn giao hàng; giữ trạng thái lỗi/đang tải, không giả báo lưu thành công. Request phải theo `Address`/API adapter hiện tại, không đổi tên trường theo nhãn UI.

## 5. Danh mục, món, options, giỏ và favorites

| Wire backend | Model UI web / lưu ý |
| --- | --- |
| `menuOptionGroups` | `optionGroups`; không gửi tên model UI thay field wire. |
| `groupName` | `title`; dùng DTO theo endpoint, không tin type khai báo cũ có `name` cho mọi nhóm. |
| `minChoices`, `maxChoices` | `minSelect`, `maxSelect`; `required` được suy ra từ minimum. |
| `menuOptions` | `options`. |
| `priceAdjustment` | Giá cộng option;0 là hợp lệ. |
| `isAvailable` | Giữ false qua đọc/sửa/ghi; không tự bật lại option. |
| `availabilityQuantity` | Tồn kho;0 là hết hàng, không thay0 bằng giá trị mặc định. |

Danh sách món có thể chỉ có `menuOptionGroupCount`, chưa chứa đủ nhóm; lấy chi tiết trước customize/edit. API đọc quán theo ID và `/restaurants/slug/{slug}` phải cho cùng identity/rating; slug phục vụ điều hướng, ID dùng liên kết nghiệp vụ. Rating/quán không có ảnh hoặc metadata thì hiển thị thiếu dữ liệu, không dựng số giả.

Khi tạo nested group/option, bỏ ID tạm UI hoặc dùng null theo request DTO; khi sửa giữ ID đã lưu. Category/option phải đúng cây nhà hàng/món. Tạo category gửi `restaurant:{id}`, không nhầm `restaurantId` của model UI. ADMIN có thể sửa món hiện có theo quyền đã mở, không đổi chủ nhà hàng của món; luồng tạo vẫn dựa vào nhà hàng của tài khoản.

**`POST /carts` thay toàn bộ giỏ của customer + restaurant, không phải append command:**

```json
{"restaurant":{"id":1},"cartItems":[{"dish":{"id":1},"quantity":1,"cartItemOptions":[{"menuOption":{"id":42}}]}]}
```

Tải giỏ hiện tại rồi gửi snapshot mới. Một dish + cùng **tập option ID** mới được cộng quantity; khác lựa chọn là dòng khác. Dedup các lựa chọn từ variant/addons/groups trước khi gửi, nếu không sẽ gặp `Duplicate menu option`. Quyền khách lấy từ JWT. Giỏ rỗng bị xóa; quote giỏ không giữ chỗ tồn kho. Write có thể đã commit trước lỗi response enrichment: reload để đối chiếu thay vì tự append lại.

Lấy giỏ theo quán: `GET /carts?page=1&size=1&filter=restaurantId:1`, đọc `data.result[0]`. Không tải mọi giỏ rồi tự lọc phía client. Các array legacy bị giới hạn, không dùng làm lịch sử vô hạn.

Favorites: `GET /favorites?page=1&size=20&sort=id,desc`; kiểm tra một quán bằng filter `restaurantId : <id>`. Thêm `POST /favorites`, xóa `DELETE /favorites/{favoriteId}` — ID bản ghi favorite khác restaurant ID. Không chỉ đọc trang đầu rồi suy ra tất cả quán còn lại chưa được yêu thích.

## 6. Đặt đơn, Saga và các bước xử lý

Lấy phí: `POST /orders/delivery-fee` với `{restaurantId,deliveryLatitude,deliveryLongitude}`. Dùng `data.deliveryFee` từ quote; xử lý dependency lỗi, không tự thay phí bằng0. Tiếp theo:

```http
POST /api/v1/orders
Authorization: Bearer <access-token>
Idempotency-Key: <UUID-cua-mot-lan-dat-don>
Content-Type: application/json
```

```json
{"customer":{"id":18},"restaurant":{"id":1},"vouchers":[],"deliveryAddress":"Dia chi giao test","deliveryLatitude":10.77,"deliveryLongitude":106.69,"deliveryFee":15000,"paymentMethod":"COD","specialInstructions":"","orderItems":[{"dish":{"id":1},"quantity":1,"orderItemOptions":[{"menuOption":{"id":42}}]}]}
```

IDs, tọa độ và phí trên chỉ minh họa: dùng dữ liệu/quyền/quote hiện tại. Customer ID phải khớp JWT. Tối đa100 dòng, quantity1–100,30 option/dòng không trùng,10 voucher. Backend tính/kiểm tra giá và membership; không gửi driver/status/earnings để điều khiển server.

Key16–100 ký tự `[A-Za-z0-9_-]`; UUID phù hợp. Giữ **cùng key và payload** khi retry một intent sau mất response, kể cả app phải khôi phục intent. Payload khác với cùng key trả409. Không tạo UUID mới mỗi lần retry; payload thật sự đổi là intent mới. Tạo đơn trả201 khi ACTIVE,202 khi tiếp tục xử lý; web còn chấp nhận200 để tương thích.

| Field | Ý nghĩa / UI |
| --- | --- |
| `orderStatus` | `PENDING`, `PREPARING`, `DRIVER_ASSIGNED`, `READY`, `PICKED_UP`, `ARRIVED`, `DELIVERED`, `REJECTED`. Không lấy `PLACED` từ comment/type cũ làm enum server. |
| `workflowStatus` | Có `INITIATE_PENDING`, `ACTIVE`, `WAITING_PAYMENT`, các action`_PENDING`, `COMPLETED`, `CANCELLED`, `REQUIRES_REVIEW`. Pending chưa phải kết quả cuối. |
| `paymentStatus` | Trạng thái thanh toán độc lập; không suy ra đã thu/hoàn tiền chỉ từ HTTP2xx hoặc nút bấm. |
| `cancellationReason` | Hiện lý do hủy/từ chối khi có. |
| `driverNetEarning`, `restaurantNetEarning`, các commission amount | Ưu tiên số backend từ snapshot đã chốt; sau quyết toán dùng earnings summary. Null lịch sử phải giữ ý nghĩa chưa có dữ liệu. |
| `vnpayPaymentUrl` | Có thể null; provider thật/sandbox hiện chưa nghiệm thu lại. |

Ví dụ: đơn chốt thu nhập driver15.300đ thì giữ số đó dù commission config sau này thay đổi. **Số dự kiến không phải tiền đã quyết toán.** Dùng `priceAtPurchase`/snapshot của dòng đơn, không tính lại giá theo menu live; tên/option/ảnh cũ có thể thiếu, `vouchers[].code` có thể null.

| Method/path | Dùng cho |
| --- | --- |
| GET `/orders/my-customer`, `/my-driver`, `/my-restaurant` | Page `data.result/meta` theo actor hiện tại; query `page,size,filter`. |
| GET `/orders/{id}` | Poll kết quả/khôi phục sau timeout, theo quyền chủ/actor được cho phép. |
| PATCH `/orders/{id}/customer/cancel?reason=...` | Khách hủy; body `{}`. |
| PATCH `/orders/{id}/restaurant/accept`, `/ready` | Nhà hàng nhận/chuẩn bị rồi sẵn sàng. |
| PATCH `/orders/{id}/restaurant/reject?reason=...` | Nhà hàng từ chối; body `{}`. |
| PATCH `/orders/{id}/driver/accept`, `/reject` | Tài xế nhận/từ chối offer hợp lệ. |
| PATCH `/orders/{id}/driver/picked-up`, `/arrived`, `/delivered` | Nhận món → đến điểm giao → giao thành công. |

Các path rút gọn trong cùng ô vẫn có `/orders/{id}/<actor>/...` đầy đủ. Không PUT status tổng quát, không dùng `/payment/initiate`, `/payment/refund`, `/payment/cod/delivery` để tự quyết toán: các đường ghi trực tiếp này bị chặn, Order/Saga điều phối nghiệp vụ.

Ví dụ filter enum: `orderStatus:'PENDING' or orderStatus:'PREPARING'`. Endpoint danh sách theo `/orders/customer/{id}`, `/driver/{id}`, `/restaurant/{id}` hiện trả page; chuyển code cũ đang xử lý array. Khi hủy chỉ thông báo **đã hủy** nếu workflow `CANCELLED`; `_PENDING` thì hiện đang xử lý/refetch. Driver khóa thao tác khi workflow pending, chưa READY thì không cho lấy món. Reset thanh xác nhận sau request để chuyển bước/thử lại, không kẹt ở trạng thái completed của nút cũ.

## 7. Ví và voucher

| Endpoint | Hợp đồng cần giữ |
| --- | --- |
| GET `/wallets/my-wallet` | Ví chủ JWT, tạo ví0 an toàn khi chưa có; `data={id,userId,balance}`, không có object user lồng. |
| GET `/wallets/user/{userId}` | ADMIN đọc; có thể `data:null`, không tự tạo ví. |
| GET `/wallet-transactions/my-transactions` | Page theo ví JWT; filter/search không chuyển chủ. |
| GET `/wallet-transactions/wallet/{walletId}` | Chủ ví hoặc ADMIN; danh sách toàn hệ thống chỉ ADMIN. |
| POST/PUT `/vouchers`, DELETE `/vouchers/{id}` | Ghi quản trị chỉ ADMIN; DELETE vô hiệu hóa và giữ lịch sử. |
| POST `/payment/calculate-discount` | Quote `{voucherIds,subtotal,deliveryFee,restaurantId,customerId}`; `data` là số tiền discount. Không phải lệnh thu tiền. |

Giao dịch ví vẫn có `wallet.user.{id,name}`; name có thể null khi Auth tạm lỗi, dùng ID dự phòng. Lịch sử size≤100, sort mặc định `createdAt,desc` với ID tie-break; whitelist `id,createdAt,transactionDate,amount,balanceAfter,transactionType,status,orderId`. `search` tối đa100 ký tự; không filter `wallet.user.name` vì Payment không có JPA User. `transactionId` là số nguyên dương. Không dùng hàm client cũ `getWalletById/addBalance/subtractBalance` hoặc tự cộng số dư sau thao tác.

Voucher write: `restaurantIds:[]` = tất cả quán; danh sách ID = giới hạn quán. Legacy `restaurants:[{id}]` còn được nhận; hai field cùng gửi phải thống nhất. Bỏ các field server-owned `remainingQuantity/version/usedQuantity` khỏi request.

- POST `totalQuantity` là stock ban đầu; **PUT là delta**: `{id:7,totalQuantity:-2}` giảm2,0 giữ nguyên. Không gửi tổng stock mới ở PUT; không chuyển unlimited→limited bằng delta.
- PUT `{id:7,active:false}` để tắt; sửa code không tự bật active. Không gọi toggle endpoint cũ không tồn tại; GET rồi PUT active rõ ràng.
- Quote tối đa20 voucher ID; Order tối đa10. FIXED/PERCENTAGE bị chặn theo subtotal; FREESHIP theo phí giao và hạn mức mã. Discount có thể lớn hơn subtotal khi có freeship; không tự cap lại discount theo subtotal. Order vẫn yêu cầu tổng tiền>0.
- Capture kiểm tra lại ngày/scope/stock/usage/giá; quote không bảo đảm mã còn dùng được lúc đặt. Nếu bị từ chối, reload quote và hiện lỗi thật.

## 8. Driver online và KYC phiên bản

Tài xế mới: tài khoản DRIVER đã xác thực email gọi `POST /driver-profiles` với `user:{id,name,phoneNumber,address,gender,age}` và các trường giấy tờ. Server tự đặt mọi mục là PENDING. `GET /driver-profiles/my-profile` trả 400 `No driver profile found…` khi chưa nộp. Mục bị từ chối: gửi lại bằng `PUT /driver-profiles` với `id` và ảnh mới, mục đó trở về PENDING. Đủ 8 mục APPROVED thì `kycEligible=true`.

`GET /driver-profiles/my-profile`, `GET /driver-profiles/my-profile/status`, `POST /driver-profiles/go-online`, `POST /driver-profiles/go-offline` (body `{}`). Online phải có hồ sơ/giấy tờ approved còn hạn và vị trí hợp lệ. Offline bị chặn khi đang giữ đơn/reservation; không bỏ qua validation bằng cách đổi cache UI.

Trạng thái AVAILABLE/UNAVAILABLE/BUSY đều được web coi là còn kết nối; BUSY vẫn gửi vị trí và nút tắt gọi **go-offline**, không go-online. `Approved valid driver documents required` là validation khi online, không phải lỗi mạng. `Record has changed since last read` còn gặp ở transaction khác được trả409: reload trạng thái, không suy diễn thành lỗi giấy tờ.

**Profile ID khác user ID.** Các endpoint revision dùng profile ID:

| Method/path | Payload |
| --- | --- |
| POST `/driver-profiles/{profileId}/kyc-revisions` | `{baseRevisionNumber,expectedVersion,documents}` |
| GET cùng path | Lịch sử private, page1/size10. |
| GET `/driver-kyc-revisions/pending` | ADMIN, page1/size20. |
| POST `/driver-profiles/{profileId}/kyc-revisions/{revisionId}/review` | ADMIN: `{expectedVersion,decision:"APPROVE" hoặc "REJECT",reason?}` |

Đọc `kycEligible`, `kycRevisionState:{activeRevisionNumber,legacyApproved,pendingRevision}`. Submit dùng activeRevisionNumber làm base, pendingRevision.lockVersion làm expectedVersion hoặc null nếu chưa có pending. Legacy base0. Pending có revisionNumber/baseRevisionId/lockVersion/status/documents và audit fields. **Hồ sơ đã duyệt tiếp tục được dùng; bản sửa riêng chờ duyệt.** Khi409 phải reload và cho người dùng đối chiếu, không âm thầm đổi version rồi ghi đè.

Allowlist `documents` (giữ đúng casing):

```text
vehicleDetails, national_id_front, national_id_back, national_id_number, profile_photo,
driver_license_image, driver_license_number, driver_license_class, driver_license_expiry,
bank_name, bank_branch, bank_account_holder, bank_account_number, tax_code, bank_account_image,
vehicle_type, vehicle_brand, vehicle_model, vehicle_license_plate, vehicle_year,
vehicle_registration_image, vehicle_insurance_image, vehicle_insurance_expiry, vehicle_photo,
criminal_record_image, criminal_record_number, criminal_record_issue_date
```

Không gửi user/approval flags/codLimit/completedTrips/reservedOrderId trong documents. Omitted giữ giá trị, null là chủ động xóa nếu được phép. Admin edit gửi field thay đổi + profile ID, không replay toàn bộ DTO/counter/status cũ.

## 9. Review, rating và báo cáo

- Ưu tiên `GET /reviews/target-id?reviewTarget=restaurant&targetId=<id>&page=1&size=20`; driver dùng `reviewTarget=driver` và target user ID của driver. Không dùng tên hiển thị để định danh bền vững.
- `/reviews/customer/{id}/paginated`, `/reviews/order/{id}/paginated`, `/reviews/target/paginated` trả page. Legacy arrays còn tồn tại nhưng giới hạn100.
- Tạo `POST /reviews`: `{order:{id},reviewTarget:"restaurant" hoặc "driver",rating:1..5,comment}`. Server lấy customer/target từ đơn, kiểm tra đơn đã giao và quyền; không chèn customer/target khác. PUT dùng `{id,rating,comment}`, DELETE `/reviews/{id}` theo quyền; reply/status thuộc owner/admin theo route tương ứng.
- Rating projection quán/tài xế cập nhật bất đồng bộ theo ID, chống replay/tombstone. UI refetch, không tự cộng bucket vào nhiều cache rồi coi đó là dữ liệu server. Hiển thị nội dung review như text, không render HTML người dùng.
- Web đã bỏ mock rating/tăng trưởng. Trường `averageRating`, `reviewCount`, `trend`, `trendPercent` của báo cáo menu và `averageResponseTime` có thể null; dùng trạng thái thiếu dữ liệu, không dựng số0/+12%.
- Báo cáo hoàn thành/hủy/đang xử lý tính từng nhóm từ số đơn; không lấy100%-hủy làm hoàn thành. GMV đã quyết toán chỉ tính đơn DELIVERED/PAID theo bộ lọc. Overview doanh thu món khác tổng tiền có phí giao.
- CSV thực từ dữ liệu/bộ lọc đang chọn, tối đa31ngày/500đơn ở đường details; không hứa xuất đầy đủ khi vượt giới hạn. Lỗi dependency có thông báo/Thử lại, không biến lỗi thành báo cáo rỗng.
- API báo cáo nhà hàng: GET `/restaurants/reports/full`, `/revenue`, `/orders` nhận `startDate/endDate` ISO8601; `/menu`, `/reviews` không dùng date query theo controller hiện tại. Nhà hàng lấy từ chủ JWT, không tự truyền restaurantId để đọc quán khác. Full report là object, revenue/orders là mảng trong envelope, không phải page.
- Admin dashboard dùng GET `/orders/dashboard` (ADMIN), không đếm dữ liệu từ trang đầu của `/orders` rồi coi là tổng hệ thống. Các collection quản trị customer/driver/restaurant/finance vẫn phải xử lý page/filter/ID đúng chủ.
- Nếu mobile dùng AI: POST `/api/v1/ai/restaurants/{restaurant_id}/insights` chỉ ADMIN hoặc chủ quán; service tự lấy tối đa50 review theo target ID. Trả `restaurant_id,restaurant_name,total_reviews_analyzed,scope,insights`, có thể thêm `analysis:{summary,strengths,improvements,actions}`. **FastAPI không dùng envelope Java**, lỗi thường ở `detail`; không áp dụng unwrap `data` cho response này. Xử lý429quota/503chưa cấu hình hoặc bận/502upstream/cache/không có review. GET `/api/v1/ai/models` chỉ ADMIN; health/ready không chứng minh provider còn quota. Không gửi review/name từ client để thay dữ liệu tin cậy hoặc dựng kết quả giả. AI/provider không thuộc màn nghiệm thu demo cuối.

## 10. STOMP, chat, vị trí và notification inbox

SockJS handshake qua Gateway **`/ws`**. Web dùng SockJS/STOMP; không mặc định `/ws` là raw WebSocket. Native transport `/ws/websocket` đã dùng trong fixture local, nhưng React Native/thiết bị cần tự nghiệm thu transport/auth/reconnect.

CONNECT header `Authorization: Bearer <access-token>`; không JWT query URL. Chờ CONNECTED rồi subscribe. Thay token/account phải hủy client/listener cũ, không replay chat/GPS của phiên cũ. Mỗi listener có owner riêng; unmount một màn không được làm mất subscription của màn khác.

| Loại | Destination / payload |
| --- | --- |
| SUBSCRIBE order/system | `/user/queue/orders`, `/user/queue/system` |
| SUBSCRIBE GPS | `/user/queue/driver-location` |
| SUBSCRIBE chat/typing | `/user/queue/chat/order/{orderId}`, `/user/queue/chat/order/{orderId}/typing` |
| SEND chat | `/app/chat/{orderId}` với `{message,messageType:"TEXT"}` |
| SEND typing | `/app/typing/{orderId}` với `{message:"TYPING"}` hoặc `"STOPPED"` |
| SEND GPS | `/app/driver/location` với `{latitude,longitude}`; user lấy từ phiên. |

Chat/typing chỉ customer/driver participant; GPS cần DRIVER và trạng thái/đơn hợp lệ. Cap frame8KiB,64subscriptions/session; gửi GPS không dày hơn khoảng2giây/lần. Driver poll đơn5giây là dự phòng, không chứng minh realtime đang hoạt động. READY vẫn là điểm lấy món; PICKED_UP/ARRIVED mới dẫn tới khách.

Lịch sử `GET /chat/order/{orderId}?page=0&size=50` trả mảng trong envelope; DTO có `orderId,senderId,recipientId,senderName,senderType,senderAvatar,message,timestamp,messageType`. `/chat/order/{orderId}/read` PUT và `/unread` GET nhận query `userId` phải khớp JWT. Không tự gán người gửi/người nhận bằng payload.

Web đã sửa: publish trả boolean xuyên suốt; false/throw thì giữ draft và hiện lỗi. True chỉ có nghĩa transport chấp nhận, **chưa phải server đã lưu/đã đọc**. Không tự replay tin sau reconnect. Mỗi CONNECT đọc bù lịch sử và merge với tin realtime trong lúc request đang chạy; bỏ response của order/account đã rời, không để history ghi đè tin mới. Không có giao thức business ACK/exactly-once chat mới; tránh hứa đã gửi chắc chắn khi chỉ thấy socket connected.

Inbox bền vững:

```text
GET /api/v1/notifications?size=50&beforeId=123
data = {items:[{id,notification:{notificationId,type,message,timestamp,destination,orderId?,orderStatus?,title?,severity?,data?},createdAt,readAt}],nextBeforeId,hasMore}
PUT /api/v1/notifications/{id}/read → HTTP204
```

Lần đầu bỏ beforeId, size1–100, ID giảm dần; dùng nextBeforeId khi hasMore. Chủ theo JWT user ID, không query email/userId để chọn chủ. Notification STOMP có notificationId để nối inbox. Load inbox khi đăng nhập, đọc bù reconnect, dedup cùng ID giữa REST/STOMP và theo readAt. HTTP204 không parse JSON. Logout xóa inbox cũ. Inbox có retention30ngày, không phải lưu vĩnh viễn. Email SMTP vẫn có cửa sổ gửi trùng khi mất xác nhận; không hứa exactly-once email.

## 11. Thay đổi riêng web và nơi tra code

Web đã lên Next15.5.28, Node≥22, pnpm9 theo `packageManager`; chạy `pnpm install --frozen-lockfile`, `pnpm dev`. Mobile không cần nâng Next hoặc sao chép proxy/PWA để nối API. Service worker customer/driver/restaurant dùng NetworkOnly cho `/api/proxy/**`, tránh cache dữ liệu riêng tư sau đổi tài khoản.

| Phần frontend đã thay đổi từ main | File/nhóm để team tham khảo |
| --- | --- |
| HTTP/auth/OTP | `packages/api/src/http.ts`, `auth.ts`; AuthInitializer các app; RegisterForm/OTPInput. |
| Hồ sơ/địa chỉ | `packages/api/src/customer.ts`; profile API/hooks customer, SavedAddresses/DeliveryLocationButton. |
| Menu/options/cart/favorite | `packages/api/src/restaurant/*`, `cart.ts`, `favorite.ts`; DishCustomizeDrawer, cart-request, useCart/useFavorites. |
| Checkout/đơn | `packages/api/src/order/order.api.ts`, `packages/types/src/order-api.ts`; useCreateOrder, CurrentOrdersDrawer, driver CurrentOrderPanel/useOrderOffers, drawer/history nhà hàng. |
| Ví/voucher/KYC | `packages/api/src/wallet/*`, `voucher-write.ts`, `voucher.ts`, `driver.ts`, `driver-kyc.ts`; form promotions/driver và hooks ví. |
| Realtime/inbox | `packages/socket/src/*`, `packages/api/src/notification.ts`, UI NotificationInboxButton; MessagesLayout/MessageDetail/useChatSession và SocketInitializer. |
| Rating/reports/admin | review API/hooks, restaurant mapper/reports/export; super-admin dashboard/finance/customer/driver/restaurant/config. Bỏ mock khi có dữ liệu thật, mapping page/filter/null đúng hợp đồng. |
| Chỉ UI/runtime web | Shared SwipeToConfirm/confirmation layer, scroll/shimmer/date picker, Next/package/Docker/PWA config. Không đổi endpoint vì đổi giao diện. |

Đường dẫn frontend ở trên tính từ repo `eatzy_frontend`, nhánh `work/from-main`. Không copy comment/type cũ mâu thuẫn với source controller/DTO. Tài liệu bổ sung phía web: `docs/API_HANDOFF.md`.

Source backend để đối chiếu: `AuthController`, `RefreshCookies`, `CustomerProfileController`, `DriverKycRevisionController`, `AddressController`; `OrderController/ReqOrderDTO/ResOrderDTO/OrderMapper`; Cart/Voucher/Wallet controller; `ReviewController`; `ChatRestController/ChatController/WebSocketAuthChannelInterceptor`; `NotificationController`.

## 12. Checklist nghiệm thu phía mobile

- [ ] Chọn đúng Gateway/DB test; thiết bị truy cập được API và `/ws`, không thêm Next proxy prefix.
- [ ] Signup→OTP→login→restart app→refresh xoay cookie→logout;401/403/429/503 hiển thị đúng. Đổi tài khoản không lộ cache/socket/inbox cũ.
- [ ] Hồ sơ mới POST, lần sau PUT; DOB đọc/ghi đúng; địa chỉ self CRUD/reload đúng chủ.
- [ ] Menu detail/options0đ/unavailable/hết hàng; cùng món khác options không gộp sai; giỏ replacement không trùng option.
- [ ] Quote→COD/WALLET→nhà hàng→driver lấy/đến/giao→rating; retry cùng key chỉ một đơn; pending không báo hoàn tất.
- [ ] Hủy/từ chối/thiếu tiền/voucher sai; trạng thái ví/kho/đơn/thu nhập khớp backend sau hội tụ.
- [ ] Driver BUSY/READY hiển thị đúng; không offline khi giữ đơn; KYC sửa riêng chờ duyệt,409 reload.
- [ ] Chat hai chiều, reload lịch sử, mất kết nối giữ draft, reconnect đọc bù, thu hồi phiên không tiếp tục nhận dữ liệu riêng tư; vị trí mô phỏng ghi rõ là mô phỏng.
- [ ] Inbox cursor/read/dedup; review target ID/paging; báo cáo/export/null đúng dữ liệu nếu app có các màn này.

Các dấu trống là việc **team mobile cần nghiệm thu trên mobile**, không phải backend đang thiếu implementation tương ứng. Trước commit bàn giao, chạy đủ22script contract/regression FE hiện có: **139/139test đạt**. Bằng chứng nghiệm thu trước đó: typecheck5app,2 test OrderMapper mới và25 bất biến tiền/kho/trip đạt; UI rating tạo/sửa/xóa hội tụ1,803/1,808/1,348giây; CSV11đơn khớp GMV214.500đ. Không coi đây là lần chạy mới toàn bộ Java suite hoặc SLA trên mọi thiết bị.

Chưa chứng nhận: cookie/native STOMP/GPS thiết bị mobile, VNPay/provider thật, tải100/1.000người, HA/production/deploy. Không đưa các mục này thành tính năng đã nghiệm thu khi trình diễn. Setup và seed dùng [README backend](../README.md); seed chỉ nhập DB test riêng/trống theo hướng dẫn, không ghi đè DB đang có dữ liệu.

## 13. Bổ sung contract tháng 12/2026

| Luồng | Hành vi cần giữ khi tích hợp |
| --- | --- |
| Đơn và realtime | Kết nối SockJS/STOMP qua Gateway `/ws`, gửi JWT ở frame `CONNECT` và đăng ký `/user/queue/orders` bằng phiên đã xác thực. Event báo cần tải lại đơn qua `GET /api/v1/orders/my-restaurant` hoặc `GET /api/v1/orders/my-driver`. Event có thể lặp hoặc có cùng trạng thái cũ và mới khi tài xế nhận đơn `READY`. |
| Lời mời tài xế | DTO trả `assignedAt` và `driverOfferExpiresAt` dạng ISO 8601 hoặc `null`. Đọc thời hạn tuyệt đối từ API khi còn lời mời. Hai field về `null` sau khi nhận. Mặc định server tự xác nhận lời mời chưa phản hồi sau 30 giây, ở lượt quét khoảng mỗi 10 giây. Trạng thái cuối cùng luôn đọc từ Order Service. |
| Thời hạn xử lý đơn | Backend quét đơn mới `PENDING` quá 15 phút và đơn `PREPARING` chưa có tài xế quá 30 phút mỗi 5 phút. Quy tắc thứ hai áp dụng riêng cho `PREPARING`; đơn `READY` tiếp tục vào vòng tìm tài xế. Vòng gán tài xế mặc định có delay 10 giây. `ARRIVED` vẫn là đang giao, còn `DELIVERED` xác nhận hoàn tất. |
| Đọc toàn bộ inbox | `PUT /api/v1/notifications/read-all` trả `204`. Đánh dấu thông báo chưa đọc còn trong thời gian lưu 30 ngày của người dùng xác thực, bao gồm các mục ở trang chưa tải. Sau đó tải lại inbox. Đọc inbox và đọc hội thoại là hai thao tác riêng. |
| Quán gần và món đại diện | `GET /api/v1/restaurants/nearby` có `coverImageUrl` và trả tối đa 10 món thật trong `category[].dishes` cho mỗi quán trên trang hiện tại. Truy vấn ưu tiên món khớp từ khóa. ID nhóm và URL ảnh có thể là `null`. Mảng nhóm rỗng là kết quả hợp lệ. |

Khi cập nhật môi trường Docker, build lại Communication, Order và Restaurant Service trước frontend cùng đợt. Dockerfile local dùng Eclipse Temurin 17 trên Ubuntu Noble. Với web trên thiết bị thật, cấu hình origin đầy đủ (scheme, host, port) trong `APP_ALLOWED_ORIGINS` cho Gateway và Communication Service. Dùng HTTPS tin cậy để trình duyệt cho phép định vị và gửi cookie `Secure`.

Nghiệm thu với một đơn mới từ Customer. Giữ Restaurant ở tab nền, xem bộ đếm ở Driver rồi nhận đơn, quay lại Restaurant và kiểm tra trạng thái mà không reload. Lặp lại sau khi ngắt kết nối và kết nối lại. Mở chuông để kiểm tra đọc toàn bộ. Dùng dữ liệu menu có ảnh, thiếu ảnh và không có món để kiểm tra contract quán gần. Các chỉnh sửa dữ liệu thực hiện trực tiếp trên DB test là riêng cho môi trường đó.
