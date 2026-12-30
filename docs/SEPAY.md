# Thanh toán chuyển khoản QR qua SePay

Khách chọn **Bank transfer** lúc đặt hàng, quét QR hoặc bấm mở app ngân hàng, tiền về thẳng tài khoản ngân hàng đã liên kết với SePay.
SePay gọi webhook, đơn tự chuyển sang đã thanh toán. Khách và tài xế cũng nạp tiền vào ví theo cách này. Để trống các biến `SEPAY_*` thì phương thức này tắt và mọi thứ khác chạy như cũ.

## 1. Cài đặt trên my.sepay.vn

Làm ở **chế độ Test** trước, xong mới làm lại y như vậy ở chế độ thật. Hai chế độ tách nhau, kể cả khóa webhook.

1. Tạo tài khoản, liên kết một tài khoản ngân hàng **dùng riêng cho Eatzy**. Gói miễn phí có 50 giao dịch tiền vào mỗi tháng, giao dịch
   riêng của bạn vào cùng tài khoản cũng bị đếm, mỗi lần nạp ví cũng vậy. Phần vượt bị tính phí theo [bảng giá](https://sepay.vn/bang-gia.html).
2. **Cấu hình Công ty → Cấu hình chung → Cấu trúc mã thanh toán**: tiền tố `EATZY`, hậu tố đúng `10` ký tự, loại *Số và chữ*.
3. **Webhooks → Thêm webhook**
   - Sự kiện: *Có tiền vào*
   - URL: `https://<tên miền API>/api/v1/payment/sepay/webhook`
   - Kiểu chứng thực: *HMAC-SHA256*. Khóa bí mật SePay đưa ra là `SEPAY_WEBHOOK_SECRET`
   - Kiểu dữ liệu: `application/json`
4. (Nên có) Tạo **API token** chỉ để đọc giao dịch. Server dùng nó để tự dò lại những lần webhook không tới được.

Ngân hàng dễ dùng nhất: MB, ACB, TPBank, VPBank. Vài ngân hàng cần thêm:

| Ngân hàng | Cần |
| --- | --- |
| VietinBank cá nhân | `SEPAY_CONTENT_PREFIX=SEVQR` |
| Tài khoản ảo nhận diện theo nội dung | `SEPAY_CONTENT_PREFIX=TKP<số tài khoản ảo>` |
| OCB, KienLongBank, MSB, BIDV cá nhân | `SEPAY_ACCOUNT_NUMBER` là số tài khoản **ảo** (VA) |

## 2. Biến môi trường trên server

Chỉ điền vào `.env` trên server. Không gửi qua chat, không commit.

| Biến | Bắt buộc | Nội dung |
| --- | --- | --- |
| `SEPAY_ACCOUNT_NUMBER` | có | số tài khoản khách chuyển tới |
| `SEPAY_ACCOUNT_NAME` | có | tên chủ tài khoản, viết hoa không dấu |
| `SEPAY_BANK_CODE` | có | mã ngắn của VietQR: `MB`, `ACB`, `TPB`, `VPB`, `ICB`… |
| `SEPAY_BANK_NAME` | | tên hiện cho khách xem |
| `SEPAY_WEBHOOK_SECRET` | có | khóa HMAC của webhook |
| `SEPAY_API_TOKEN` | | token đọc giao dịch, để dò lại |
| `SEPAY_CONTENT_PREFIX` | | xem bảng ngân hàng ở trên |

Ở chế độ production, điền thiếu biến bắt buộc thì service không khởi động và báo tên biến còn thiếu.

## 3. Luồng xử lý

1. `POST /api/v1/orders` với `paymentMethod: "SEPAY"`. Đơn ở `WAITING_PAYMENT`, quán chưa thấy đơn.
2. App hỏi `GET /api/v1/payment/sepay/orders/{orderId}` mỗi 3 giây: số tiền, hạn, nội dung chuyển khoản, link QR.
3. SePay gọi webhook. Server kiểm chữ ký, lưu giao dịch (mỗi giao dịch một lần), tìm mã `EATZY…` trong nội dung.
4. Đúng mã, đúng tài khoản, đúng số tiền, còn hạn: đơn thành đã thanh toán và được gửi tới quán.
5. Quá 15 phút chưa có tiền: đơn tự hủy.

Tiền tới khi đơn đã hủy thì tự cộng vào ví Eatzy của khách (`REFUNDED`). Thiếu, dư (`NEEDS_REVIEW`) hoặc sai nội dung (`UNMATCHED`)
thì **không tự xử lý**, giao dịch nằm chờ admin:

- `GET /api/v1/payment/sepay/transfers?status=NEEDS_REVIEW` (ADMIN) xem danh sách
- `POST /api/v1/payment/sepay/transfers/{id}/resolve` (ADMIN) với `{"toWallet": true, "note": "…"}` để cộng vào ví của khách,
  hoặc `false` khi đã chuyển trả ngoài ngân hàng

Trang admin chưa có màn hình cho phần này, hiện phải gọi API.

### Nạp tiền vào ví

1. `POST /api/v1/payment/sepay/top-ups` với `{"amount": 200000}`, từ 10.000 đến 100.000.000đ. Tiền vào ví của tài khoản đang đăng nhập.
   Còn mã cũ cùng số tiền và còn hơn 5 phút thì trả lại mã đó. Mỗi người có tối đa 10 mã đang chờ.
2. App hỏi `GET /api/v1/payment/sepay/top-ups/{id}` mỗi 3 giây: `WAITING_PAYMENT`, `PAID` hoặc `EXPIRED`.
3. Đúng mã và đúng số tiền: cộng vào ví, ghi giao dịch `DEPOSIT`. Tiền tới sau 15 phút vẫn được cộng.
4. Thiếu, dư hoặc chuyển lần hai cùng một mã: `NEEDS_REVIEW`, chờ admin như trên. `toWallet: true` cộng đúng số tiền đã nhận vào ví.

Rút tiền chưa có: SePay ở đây chỉ báo tiền vào.

## 4. Thử

1. Chế độ Test, `sepay webhook listen` đưa webhook về máy, `sepay sandbox simulate payment_in` tạo một giao dịch giả.
2. Trên server: đặt một đơn nhỏ thật và chuyển khoản thật, xem đơn đổi trạng thái trong vài giây.

Webhook phải nhận về `200` và đúng `{"success": true}`. Không thì SePay gọi lại, tối đa 8 lần trong 33 phút.

## 5. Mở app ngân hàng

App và web dùng [deeplink của VietQR](https://www.vietqr.io/deeplink). Điền sẵn số tài khoản, số tiền và nội dung **chỉ có** ở VietinBank, BIDV,
OCB, ACB và MB Bank. Các ngân hàng khác chỉ mở app lên, khách lưu ảnh QR rồi chọn ảnh trong phần quét mã. Dịch vụ miễn phí, có một
trang quảng cáo ngắn và giới hạn vài lần mỗi phút.
