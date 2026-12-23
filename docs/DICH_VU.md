# VietQR và dịch vụ website

Nhánh `feature/platform-services` kế thừa `feature/rental-deposit` tại `d0bd8e1`. Các màn hình dùng Spring MVC, Thymeleaf và phiên đăng nhập của Trọ Việt.

## Nâng cấp từ V10

V10 gốc có checksum `1221590281`. V11 bổ sung `owner_plans.term_price` và `term_days` theo đơn đăng ký đã thanh toán gần nhất của cùng chủ trọ và gói. Nếu thiếu đơn đối ứng, PostgreSQL sẽ hủy giao dịch nâng cấp để kiểm tra dữ liệu. Nếu môi trường từng chạy bản thử V10 có checksum `1881671705`, hãy giữ nguyên dữ liệu và đối chiếu bản sao lưu trước khi nâng cấp riêng. Không dùng Flyway repair.

## Tiền chuyển cho ai?

| Khoản | Bên nhận | Cách ghi nhận |
|---|---|---|
| Cọc, bảng kê tháng | Chủ trọ của phòng | VietQR qua ngân hàng hoặc thu trực tiếp |
| Mua gói, gia hạn, quảng bá | Merchant website trên VNPAY Sandbox | IPN hợp lệ cho đơn có tiền tố DV |

**VietQR có thể chuyển tiền thật.** Khi thử nghiệm, chỉ dùng dữ liệu giả, không chuyển tiền từ ứng dụng ngân hàng. Sandbox của VNPAY chỉ áp dụng cho luồng VNPAY. Website không nhận hộ tiền thuê và không phát lệnh chuyển tiền khi ghi sổ hoàn.

## Cấu hình

1. Sao lưu dữ liệu, kiểm tra cấu hình kết nối và lịch sử Flyway. Dùng Java 21. Bật `MIGRATIONS_ENABLED=true` trên database đã kiểm tra để chạy đến V11. Profile demo dùng database riêng đuôi `_demo`. Không sửa checksum hay dùng repair.
2. Cấu hình biến môi trường trong shell hoặc IntelliJ. Spring Boot không tự đọc `.env`. Xem [.env.example](../.env.example). Không đưa khóa thật vào Git.
3. Muốn thử dịch vụ, cấu hình `VNPAY_ENABLED=true`, `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET` và `APP_BASE_URL` HTTPS. Đăng ký IPN GET `/vnpay/ipn`. Trình duyệt trở về `/landlord/services` chỉ đọc trạng thái. VNPAY cho người thuê mặc định tắt. Hai profile kiểm thử bật `app.vnpay.legacy-rent` để kiểm tra hồi quy V9. IPN cũ vẫn được tiếp nhận theo mã tham chiếu.
4. Để gửi thư nhắc hạn, cấu hình SMTP theo README. `APP_PLANS_CRON` mặc định chạy đầu mỗi giờ theo giờ Việt Nam. Hệ thống nhắc ở các mốc còn 7, 3, 1 ngày, mỗi mốc một lần trong kỳ. Lịch chạy trễ chỉ nhắc mốc gần nhất. Sau khi gia hạn, bộ đếm được đặt lại. Lỗi gửi thư được ghi log, không tự gửi lại. Dùng `MAIL_MODE=local` để tắt SMTP.
5. Kiểm tra HTTPS, giới hạn quyền truy cập và bảo vệ sao lưu vì hệ thống lưu tên thụ hưởng, số tài khoản và thông tin đối soát. Không nhập mật khẩu ngân hàng hoặc mã OTP.

## Tiền thuê và cọc

- Chủ trọ mở [Ngân hàng](http://localhost:8080/landlord/transfers), chọn ngân hàng, nhập số tài khoản, tên thụ hưởng và xác thực bằng mật khẩu Trọ Việt. Hiện hỗ trợ 10 ngân hàng khai báo trong `VietQr.BANKS`.
- Quản trị viên vào [Dịch vụ & ngân hàng](http://localhost:8080/admin/services), xác minh chủ tài khoản qua kênh độc lập rồi duyệt hoặc từ chối có ghi chú. Đây là bước đối chiếu thủ công. Tài khoản đầu tiên được duyệt trở thành mặc định. Có thể đăng ký thêm và đổi mặc định bằng mật khẩu. Thay đổi chỉ áp dụng cho mã cấp sau đó.
- Người thuê mở **Tiền cọc** hoặc **Bảng kê tiền thuê** và chọn VietQR. Máy chủ lấy số tiền nguyên đồng, người nhận và nội dung duy nhất từ dữ liệu nghiệp vụ. Mỗi khoản có một mã, mở lại giữ nguyên tài khoản. ZXing tạo ảnh PNG tại máy chủ. Kiểm tra đúng tên người nhận trong ứng dụng ngân hàng trước khi xác nhận.
- Nút **Tôi đã chuyển khoản** chỉ ghi thời gian báo chuyển. Kiểm tra tại [Lịch sử chuyển khoản](http://localhost:8080/tenant/transfers). Chủ trọ kiểm tra sao kê, tên phòng, mã nội dung và số tiền, nhập mã giao dịch ngân hàng rồi xác nhận. Trả bằng tiền mặt vẫn dùng thao tác thu trực tiếp cũ.
- Mã đã tải xuống có thể vẫn được ngân hàng chấp nhận sau khi phòng hết hạn. Trường hợp đã thu, sai tiền hoặc đã đóng cần đối chiếu chứng từ, liên hệ người thuê và hoàn thủ công nếu cần. Việc ghi chú đối soát không làm phát sinh giao dịch. Không cấp lại phòng vì chuyển muộn.

### Tùy chọn SePay

Gói PRO hoặc BUSINESS cho phép tự ghi nhận tiền vào khi đã thiết lập kết nối. Cần có tài khoản dịch vụ và quyền liên kết tài khoản ngân hàng tương ứng. Mỗi tài khoản đã xác minh dùng một bí mật riêng do người vận hành cấu hình. Ví dụ tài khoản nội bộ số 42 dùng biến `SEPAY_SECRET_42` và URL HTTPS POST `/sepay/webhook/42`. Số 42 là ID hiển thị trong mục Ngân hàng, không phải số tài khoản.

- Chọn xác thực HMAC-SHA256 theo [hướng dẫn SePay](https://developer.sepay.vn/en/sepay-webhooks/xac-thuc). Đặt cấu hình nhận diện mã chuyển khoản để trường `code` có tiền tố `COC` hoặc `HD` và 15 chữ số. Đối chiếu giá trị `gateway` với tên trong `VietQr.BANKS`. Cần kiểm thử tương thích tên ngân hàng với kết nối thực tế trước khi bật.
- Máy chủ xác thực chữ ký trên timestamp và nội dung gốc, giới hạn chênh lệch 300 giây, đối chiếu hướng tiền vào, ngân hàng, số tài khoản, mã, số tiền và ID giao dịch. Không có bí mật thì từ chối. Chỉ đường dẫn webhook được miễn CSRF cho xác thực HMAC.
- Giao dịch khớp và còn hiệu lực được ghi đúng một lần. Với mã và tài khoản đã nhận diện, khoản lệch tiền, chuyển muộn hoặc chuyển thêm được lưu để đối soát. Nếu gói không còn quyền tự động, chủ trọ kiểm tra và xác nhận thủ công. Khoản thiếu mã hoặc sai tài khoản bị từ chối và cần tra trên sao kê. Chưa có tác vụ lấy bù webhook bị thất lạc.

## Dịch vụ và quảng bá

Giá khởi tạo theo đề xuất. Quản trị viên chỉnh tên, giá, thời hạn, hạn mức, trạng thái bán, mã giảm giá và xem báo cáo trong `/admin/services`. Mã giảm là phần trăm, có thể sử dụng nhiều lần đến hết ngày hiệu lực. Đơn lưu thông tin tại thời điểm tạo.

| Dịch vụ | Giá | Quyền |
|---|---:|---|
| Miễn phí | 0 ₫ | 3 phòng |
| Cơ bản | 49.000 ₫ / 30 ngày | 15 phòng và báo cáo theo kỳ |
| Chuyên nghiệp | 99.000 ₫ / 30 ngày | 50 phòng, báo cáo và tùy chọn SePay |
| Doanh nghiệp | 199.000 ₫ / 30 ngày | 150 phòng, báo cáo và tùy chọn SePay |
| Nổi bật | 20.000 ₫ / 7 ngày | Nhãn tài trợ |
| VIP | 50.000 ₫ / 7 ngày | Ưu tiên trong danh sách mặc định |
| VIP đặc biệt | 100.000 ₫ / 7 ngày | Ưu tiên cao nhất, gồm trang chủ |
| Đẩy tin | 5.000 ₫ / lượt | Cập nhật thứ tự trong cùng nhóm |

- Chủ trọ vào `/landlord/services` để mua, gia hạn hoặc nâng cấp. Một đơn chờ tại một thời điểm, hiệu lực 15 phút. Máy chủ tính tiền sau giảm, rà soát hạn mức và quyền sở hữu phòng. Kiểm tra số tiền cuối ở cổng Sandbox trước khi đồng ý.
- Gia hạn cộng thêm thời gian. Nâng cấp quy đổi thời gian còn lại theo tỷ lệ giá niêm yết mỗi ngày. Hết hạn trở về gói miễn phí, chỉ chặn tạo hoặc khôi phục phòng vượt hạn mức và quyền nâng cao. Phòng lưu trữ không tính vào hạn mức. Dữ liệu, hợp đồng, báo cáo cọc, thu tiền và hoàn cọc vẫn truy cập được.
- Tin phải công khai, đã duyệt và còn phòng. Bộ lọc và thứ tự giá, diện tích, khoảng cách vẫn được tôn trọng. Thời hạn quảng bá tiếp tục khi tin ẩn. Mua lại cùng loại cộng thời gian. Nếu nhiều hạng trùng nhau sẽ hiển thị hạng cao nhất còn hiệu lực.
- Đơn thành công sau hạn, chủ bị khóa hoặc tin đã không còn đủ điều kiện khi nhận IPN chuyển sang chờ đối soát. Quản trị viên ghi biên nhận sau khi hoàn bên ngoài. Chỉ đơn đã kích hoạt được tính vào phí ngày, tháng, năm và tổng cộng theo giờ Việt Nam. Bảng kê của chủ trọ, cọc và khoản chờ đối soát được tách riêng.
- Phạm vi gói hiện gồm hạn mức, báo cáo và đối soát. Chưa có phân quyền nhân viên, tổ chức khu trọ riêng, hỗ trợ ưu tiên hoặc tự trừ tiền gia hạn.

## Kiểm thử

```bash
./mvnw verify
./mvnw -Dtest='ApplicationFlowTest#platform*' test
./mvnw -Dintegration.profile=postgres-test -Dtest=PostgresConstraintsIT test
```

Dùng một database PostgreSQL mới, trống, đuôi `_test` cho mỗi lần chạy bộ tích hợp. Cấu hình `TEST_DB_URL`, `TEST_DB_USERNAME`, `TEST_DB_PASSWORD` riêng. Không dùng DB vận hành.

Ngày 23/12/2026, bản xuất Git và thư mục làm việc đều qua 63 kiểm thử Maven verify. Bộ PostgreSQL 18.6 qua 59 kiểm thử, bao gồm các trường hợp kế thừa. Đã thử nâng V9 lên V10 trên DB riêng và đối chiếu mẫu hợp đồng đã ký. Chrome headless ở 360, 375 và 1366 px đã kiểm tra trang dịch vụ, đăng ký, duyệt tài khoản thử, tạo QR cọc, báo chuyển và xác nhận thủ công. Đã giải mã lại QR PNG trong kiểm thử. IPN và webhook dùng chữ ký kiểm thử. Chưa gửi SMTP thật, quét chuyển tiền qua ngân hàng, gọi SePay hay thanh toán qua merchant bên ngoài.

## Thay đổi dữ liệu

Flyway V10 mở rộng phương thức cọc và bảng kê với VIETQR. Bảng `payout_accounts` lưu tài khoản và xét duyệt, `bank_transfers` gắn QR với khoản cọc hoặc bảng kê, `bank_receipts` chống lặp thông báo báo có. `service_offers` lưu cấu hình thay thế giá mặc định, `service_coupons` lưu ưu đãi, `service_orders` lưu giao dịch phí, `owner_plans` lưu gói của chủ trọ và `listing_promotions` lưu hiệu lực quảng bá. Không chỉnh V1–V9.

## Danh sách tệp so với d0bd8e1

### Tạo mới (33)

- `docs/DICH_VU.md`
- `src/main/java/com/quanlyphongtro/controller/PlatformController.java`
- `src/main/java/com/quanlyphongtro/controller/SePayController.java`
- `src/main/java/com/quanlyphongtro/controller/TransferController.java`
- `src/main/java/com/quanlyphongtro/entity/BankReceipt.java`
- `src/main/java/com/quanlyphongtro/entity/BankTransfer.java`
- `src/main/java/com/quanlyphongtro/entity/ListingPromotion.java`
- `src/main/java/com/quanlyphongtro/entity/OwnerPlan.java`
- `src/main/java/com/quanlyphongtro/entity/PayoutAccount.java`
- `src/main/java/com/quanlyphongtro/entity/ServiceCoupon.java`
- `src/main/java/com/quanlyphongtro/entity/ServiceOffer.java`
- `src/main/java/com/quanlyphongtro/entity/ServiceOrder.java`
- `src/main/java/com/quanlyphongtro/repository/BankReceiptRepository.java`
- `src/main/java/com/quanlyphongtro/repository/BankTransferRepository.java`
- `src/main/java/com/quanlyphongtro/repository/ListingPromotionRepository.java`
- `src/main/java/com/quanlyphongtro/repository/OwnerPlanRepository.java`
- `src/main/java/com/quanlyphongtro/repository/PayoutAccountRepository.java`
- `src/main/java/com/quanlyphongtro/repository/ServiceCouponRepository.java`
- `src/main/java/com/quanlyphongtro/repository/ServiceOfferRepository.java`
- `src/main/java/com/quanlyphongtro/repository/ServiceOrderRepository.java`
- `src/main/java/com/quanlyphongtro/service/PayoutService.java`
- `src/main/java/com/quanlyphongtro/service/PlanReminderJob.java`
- `src/main/java/com/quanlyphongtro/service/PlanService.java`
- `src/main/java/com/quanlyphongtro/service/PlatformDashboard.java`
- `src/main/java/com/quanlyphongtro/service/PlatformPaymentService.java`
- `src/main/java/com/quanlyphongtro/service/TransferService.java`
- `src/main/java/com/quanlyphongtro/service/VietQr.java`
- `src/main/resources/db/migration/V10__direct_transfers_and_platform_services.sql`
- `src/main/resources/templates/payments/admin.html`
- `src/main/resources/templates/payments/orders.html`
- `src/main/resources/templates/payments/qr.html`
- `src/main/resources/templates/payments/services.html`
- `src/main/resources/templates/payments/transfers.html`

### Chỉnh sửa (29)

- `.env.example`
- `README.md`
- `docs/DAT_COC.md`
- `pom.xml`
- `src/main/java/com/quanlyphongtro/config/Labels.java`
- `src/main/java/com/quanlyphongtro/config/SecurityConfig.java`
- `src/main/java/com/quanlyphongtro/controller/BillingController.java`
- `src/main/java/com/quanlyphongtro/controller/DepositController.java`
- `src/main/java/com/quanlyphongtro/controller/ModelDefaults.java`
- `src/main/java/com/quanlyphongtro/dto/Views.java`
- `src/main/java/com/quanlyphongtro/entity/Room.java`
- `src/main/java/com/quanlyphongtro/enums/PaymentMethod.java`
- `src/main/java/com/quanlyphongtro/repository/RoomRepository.java`
- `src/main/java/com/quanlyphongtro/service/DepositClause.java`
- `src/main/java/com/quanlyphongtro/service/DepositService.java`
- `src/main/java/com/quanlyphongtro/service/ListingService.java`
- `src/main/java/com/quanlyphongtro/service/RoomQueryService.java`
- `src/main/java/com/quanlyphongtro/service/ViewMapper.java`
- `src/main/java/com/quanlyphongtro/service/VnPayPaymentService.java`
- `src/main/resources/static/css/app.css`
- `src/main/resources/templates/billing/detail.html`
- `src/main/resources/templates/fragments/card.html`
- `src/main/resources/templates/fragments/layout.html`
- `src/main/resources/templates/index.html`
- `src/main/resources/templates/rental/deposits.html`
- `src/test/java/com/quanlyphongtro/ApplicationFlowTest.java`
- `src/test/java/com/quanlyphongtro/ChatServiceTest.java`
- `src/test/resources/application-postgres-test.properties`
- `src/test/resources/application-test.properties`
