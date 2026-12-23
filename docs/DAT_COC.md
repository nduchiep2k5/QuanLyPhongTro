# Đặt cọc và quyết toán phòng trọ

> Tài liệu lịch sử của V9. Từ V10, thanh toán mặc định là VietQR hoặc trực tiếp. VNPAY dành cho phí website. Xem [hướng dẫn V10](DICH_VU.md).

Nhánh `feature/rental-deposit` dựa trên `develop` tại `2a210cb`. Chức năng dùng lại tài khoản, yêu cầu thuê, hồ sơ thuê, quyền Spring Security, VNPAY Sandbox và hợp đồng có phiên bản.

## Cách sử dụng

1. **Chủ trọ** mở biểu mẫu phòng, nhập số tiền theo đồng, hạn thanh toán, hạn giữ sau thu, điều kiện hoàn, điều kiện khấu trừ và số ngày hoàn trả. Nhập 0 nếu không yêu cầu cọc. Mặc định là 24 giờ thanh toán, 7 ngày giữ sau khi xác nhận thu và 7 ngày hoàn. Có thể đặt từ 1 đến 720 giờ và từ 1 đến 365 ngày.
2. **Người thuê** đọc điều khoản trên trang phòng, chọn ngày nhận và gửi yêu cầu. Hệ thống chốt số tiền cùng điều khoản của tin tại thời điểm gửi. Trang `/tenant/deposits` hiển thị hạn theo giờ Việt Nam, trạng thái và lịch sử.
3. **Chủ trọ** mở `/landlord/deposits` để duyệt hoặc từ chối có lý do. Khi duyệt, hệ thống tạo hồ sơ chờ nhận phòng, giữ phòng và từ chối các yêu cầu khác theo quy trình cũ.
4. **Người thuê** chọn VNPAY hoặc giao tiền trực tiếp. Chủ trọ chỉ bấm xác nhận sau khi nhận đủ tiền. Nếu đã chuyển qua ngân hàng, chờ IPN và kiểm tra lịch sử trước khi thử lại.
5. **Hợp đồng** chỉ mở tạo và ký sau khi xác nhận thu. Chủ trọ tạo bản nháp, hai bên kiểm tra cùng phiên bản và nhập lại mật khẩu để ký. Chữ ký thứ hai chuyển phòng sang đang thuê. Ngày bắt đầu tính theo ngày dự kiến hoặc ngày ký đủ, lấy ngày muộn hơn. Hợp đồng có cọc không thể dùng thao tác nhận phòng để bỏ qua chữ ký.
6. **Quyết toán** sau khi kết thúc thuê, hủy giữ hoặc hết hạn giữ đã thu cọc. Chủ trọ đối chiếu thỏa thuận, chuyển tiền hoàn bên ngoài hệ thống, sau đó nhập số tiền, lý do hoặc mã biên nhận, đánh dấu xác nhận và ghi sổ. Khi khấu trừ cần ghi lý do. Mỗi lần chỉ xử lý tối đa số dư còn lại. Bản ghi mới làm mất hiệu lực biểu mẫu cũ.

## Trạng thái và đối soát

| Trạng thái | Diễn giải |
|---|---|
| `PENDING_APPROVAL` | Chưa giữ phòng. Có thể duyệt, từ chối hoặc hủy. |
| `PENDING_PAYMENT` | Phòng `RESERVED`, ẩn khỏi tìm kiếm công khai. Có thể trả cọc hoặc hủy trước hạn. |
| `REJECTED`, `CANCELLED`, `EXPIRED` | Yêu cầu kết thúc. Nếu đã giữ thì giải phóng phòng. Tin chỉ công khai nếu vẫn đủ điều kiện. |
| `PAID` | Đã nhận cọc. Phòng giữ đến hạn ký, sau khi ký đủ là `OCCUPIED`. Cọc tiếp tục được giữ trong thời gian thuê. |
| `SETTLING`, `PARTIALLY_REFUNDED` | Còn số dư sau khi đóng hồ sơ. Có thể hoàn và khấu trừ nhiều lần. |
| `REFUNDED`, `DEDUCTED` | Hết số dư. Nếu vừa hoàn vừa trừ, trạng thái là đã hoàn số dư. Khấu trừ toàn bộ có trạng thái riêng. |

- Lịch mặc định quét mỗi phút và nhắc một lần trong 30 phút cuối. Đổi bằng `APP_DEPOSITS_CRON` theo cú pháp cron Spring. Giá trị `-` tắt lịch trong kiểm thử. Từng thao tác thu và ký cũng kiểm tra hạn trong giao dịch. Sau thời hạn giữ mà chưa ký đủ, phòng được giải phóng và tiền chuyển sang chờ quyết toán.
- Mỗi lần mở VNPAY có mã `DC` kèm chuỗi ngẫu nhiên, hiệu lực tối đa 15 phút và không vượt hạn cọc. Trong thời gian chờ, hệ thống chặn mở thêm giao dịch và thu trực tiếp. Trình duyệt quay lại `/tenant/deposits` chỉ đọc dữ liệu. IPN kiểm tra chữ ký, merchant, tham chiếu, số tiền, mã và trạng thái giao dịch. Trả mã 02 cho kết quả đã xử lý.
- IPN thành công khi cọc hết hạn, đã hủy hoặc đã thu được ghi vào khoản thừa. Chủ trọ đối chiếu mã VNPAY, hoàn thực tế rồi chọn **Đã hoàn khoản thừa**. Khoản này không cấp lại phòng, không được khấu trừ và được theo dõi riêng khỏi tổng cọc hợp lệ. Tích hợp hiện tại chưa có API tự động hoàn.
- Tổng đã nhận bằng đang giữ cộng đã hoàn cộng đã trừ. Bảng kê tháng tiếp tục quản lý tiền thuê và phí. Cọc không đi vào bảng kê hoặc doanh thu thuê.
- Lịch sử trong tài khoản lưu ngay trong giao dịch. Người thuê còn xem được ở **Thông báo**. Email gửi riêng cho hai bên sau commit nếu bật SMTP. Lỗi gửi được ghi log, chưa có hàng đợi gửi lại bền vững cho cọc.

## Dữ liệu và triển khai

Sao lưu và thử trên bản sao trước khi triển khai. Kiểm tra URL, schema và lịch sử Flyway. Profile mặc định dùng Hibernate validate, cần bật `MIGRATIONS_ENABLED=true` khi áp dụng migration. Nếu checksum lệch, dừng và đối chiếu mã nguồn gốc. Không dùng repair, clean hoặc tự baseline để vượt lỗi.

- V9 thêm `payment_hours`, `hold_days`, `refund_days`, `refund_terms`, `deduction_terms` vào `listings`. Tin có cọc dương dùng các giá trị mặc định cho yêu cầu mới. Chủ trọ nên rà soát trước khi nhận yêu cầu. Yêu cầu và hồ sơ cũ không bị gán giao dịch cọc.
- `rental_deposits` gắn với phòng, yêu cầu và hồ sơ thuê. Chủ trọ lấy từ phòng, người thuê từ yêu cầu, hợp đồng qua hồ sơ. Khóa ghi phòng trước khi thay đổi, kết hợp chỉ mục duy nhất có điều kiện `ux_deposit_reserved` và `ux_active_tenancy`. Số tiền dùng BigDecimal và numeric với ràng buộc số dư.
- `deposit_events` lưu người thực hiện, thời gian, nội dung, số tiền, lần mở VNPAY và kết quả. Mỗi tham chiếu chỉ có một kết quả. Chỉ mục `ux_deposit_receipt` bảo vệ số giao dịch thành công. Sự kiện cọc tách khỏi `vnpay_payment_attempts` của bảng kê.
- Nội dung được băm và ký bao gồm số tiền bằng số và chữ, số đã thu, thời điểm, phương thức và điều khoản. Phiên bản mới phải giữ mục cọc đã xác nhận. PDF được tạo từ phiên bản đã ký và lịch sử ký bằng Apache PDFBox, nhúng Noto Sans theo giấy phép SIL OFL. Ký tự ngoài phạm vi phông chữ có thể làm xuất PDF thất bại.
- Giữ cấu hình VNPAY trong môi trường chạy theo README. Dùng `VNPAY_ENABLED`, `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET`, `APP_BASE_URL` HTTPS và đăng ký GET `/vnpay/ipn` cho merchant Sandbox. Dùng `MAIL_MODE=local` khi thử nội bộ. Để gửi SMTP, cấu hình `MAIL_MODE=smtp`, `MAIL_FROM` và các biến `SMTP_*` như phần khôi phục mật khẩu.

## Kiểm thử

Chạy với Java 21 tại thư mục dự án. Dùng một database PostgreSQL **mới và trống cho mỗi lần chạy toàn bộ**. Tên phải kết thúc bằng `_test`. Cung cấp `TEST_DB_URL`, `TEST_DB_USERNAME`, `TEST_DB_PASSWORD` qua môi trường. Dữ liệu mẫu tồn tại sau khi chạy, dùng lại DB có thể trùng mã giao dịch hóa đơn và làm thay đổi kết quả phân trang.

```bash
./mvnw verify
./mvnw -Dtest='ApplicationFlowTest#deposit*' test
./mvnw -Dintegration.profile=postgres-test -Dtest=PostgresConstraintsIT test
```

Kết quả ngày 23/12/2026

| Phạm vi | Kết quả |
|---|---|
| Maven verify trên bản xuất từ Git, H2 | 55 đạt, 0 lỗi, 0 bỏ qua. Đã đóng gói JAR. |
| PostgreSQL 18.6, Flyway V1–V9 | 51 đạt, 0 lỗi, 0 bỏ qua. Có kiểm thử kế thừa từ bộ H2. |
| Nâng từ V8 đã có hợp đồng ký đủ | Chỉ áp dụng V9. Đối chiếu mẫu trước và sau cho thấy nội dung và hash hợp đồng, người ký và hash hai xác nhận, số tiền cọc trên tin và hồ sơ, checksum V1–V8 giữ nguyên. |
| Chrome headless, database demo, rộng 360, 375 và 1366 px | Đã gửi, duyệt, xác nhận thu trực tiếp 2.500.000 ₫, ký đủ, tải PDF, kết thúc, trừ 500.000 ₫ và hoàn 2.000.000 ₫. Số dư 0 ₫. |

Kiểm thử tự động bao gồm tranh chấp duyệt, IPN song song, sai chữ ký và số tiền, thất bại, quá hạn, hủy, nhắc một lần, kiểm tra quyền, CSRF, giữ điều khoản, khóa thao tác lặp, hoàn một phần và toàn bộ, khấu trừ, đọc lại PDF và hồi quy. IPN dùng dữ liệu ký với cấu hình test. Chưa gọi merchant Sandbox bên ngoài, gửi SMTP thật hay chuyển tiền thật.

## Danh sách tệp

So với nhánh develop tại thời điểm tách nhánh.

### Tạo mới (18)

- `docs/DAT_COC.md`
- `src/main/java/com/quanlyphongtro/controller/DepositController.java`
- `src/main/java/com/quanlyphongtro/entity/DepositEvent.java`
- `src/main/java/com/quanlyphongtro/entity/DepositTerms.java`
- `src/main/java/com/quanlyphongtro/entity/RentalDeposit.java`
- `src/main/java/com/quanlyphongtro/enums/DepositStatus.java`
- `src/main/java/com/quanlyphongtro/repository/DepositEventRepository.java`
- `src/main/java/com/quanlyphongtro/repository/RentalDepositRepository.java`
- `src/main/java/com/quanlyphongtro/service/ContractPdf.java`
- `src/main/java/com/quanlyphongtro/service/DepositClause.java`
- `src/main/java/com/quanlyphongtro/service/DepositJob.java`
- `src/main/java/com/quanlyphongtro/service/DepositQueryService.java`
- `src/main/java/com/quanlyphongtro/service/DepositService.java`
- `src/main/resources/db/migration/V9__rental_deposits.sql`
- `src/main/resources/fonts/LICENSE`
- `src/main/resources/fonts/NotoSans-Regular.ttf`
- `src/main/resources/templates/rental/deposit-terms.html`
- `src/main/resources/templates/rental/deposits.html`

### Chỉnh sửa (30)

- `README.md`
- `docs/KET_QUA_KIEM_THU.md`
- `pom.xml`
- `src/main/java/com/quanlyphongtro/config/Labels.java`
- `src/main/java/com/quanlyphongtro/controller/PaymentReminderController.java`
- `src/main/java/com/quanlyphongtro/controller/RentalContractController.java`
- `src/main/java/com/quanlyphongtro/dto/Forms.java`
- `src/main/java/com/quanlyphongtro/dto/Views.java`
- `src/main/java/com/quanlyphongtro/entity/Listing.java`
- `src/main/java/com/quanlyphongtro/service/AdminService.java`
- `src/main/java/com/quanlyphongtro/service/ListingService.java`
- `src/main/java/com/quanlyphongtro/service/RentalContractService.java`
- `src/main/java/com/quanlyphongtro/service/RentalService.java`
- `src/main/java/com/quanlyphongtro/service/RoomQueryService.java`
- `src/main/java/com/quanlyphongtro/service/ViewMapper.java`
- `src/main/java/com/quanlyphongtro/service/VnPayPaymentService.java`
- `src/main/resources/static/css/app.css`
- `src/main/resources/templates/billing/notifications.html`
- `src/main/resources/templates/fragments/card.html`
- `src/main/resources/templates/fragments/layout.html`
- `src/main/resources/templates/landlord/form.html`
- `src/main/resources/templates/rental/contract.html`
- `src/main/resources/templates/rental/requests.html`
- `src/main/resources/templates/rental/tenancies.html`
- `src/main/resources/templates/rooms/detail.html`
- `src/test/java/com/quanlyphongtro/ApplicationFlowTest.java`
- `src/test/java/com/quanlyphongtro/ChatServiceTest.java`
- `src/test/java/com/quanlyphongtro/PostgresConstraintsIT.java`
- `src/test/resources/application-postgres-test.properties`
- `src/test/resources/application-test.properties`
