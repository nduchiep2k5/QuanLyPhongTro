# QuanLyPhongTro — Trọ Việt

Ứng dụng quản lý và cho thuê phòng trọ trực tuyến, tiếp tục từ dự án Spring Boot hiện có. Java 21 · Spring Boot 4.1.1 · Maven Wrapper · PostgreSQL · Spring MVC/JPA/Security · Thymeleaf.

## 1. Tình trạng bản bàn giao

**V10 · [Thanh toán và dịch vụ website](docs/DICH_VU.md)**

- Chủ trọ đăng ký tài khoản tại **Ngân hàng**, quản trị viên đối chiếu tại **Dịch vụ & ngân hàng**. Người thuê mở VietQR trong mục cọc hoặc bảng kê. Tiền chuyển trực tiếp cho chủ trọ. Mã QR có thể dùng chuyển tiền thật, kể cả khi website đang dùng VNPAY Sandbox.
- Mua gói, gia hạn và quảng bá trong **Dịch vụ**. VNPAY Sandbox xử lý phí website. Số liệu quản trị là số liệu thử nghiệm.
- Sao lưu trước khi áp dụng Flyway đến V11. Xem [hướng dẫn cấu hình và kiểm thử](docs/DICH_VU.md) trước khi dùng tài khoản ngân hàng.

Đã xây dựng các luồng UC01–UC16: tài khoản, hồ sơ, tìm kiếm/chi tiết, yêu thích, yêu cầu thuê, bài đăng/kiểm duyệt, hồ sơ thuê, bảng kê tiền thuê theo tháng, đánh giá, tài khoản quản trị, danh mục và thống kê CSV. Nhánh `feature/rental-deposit` bổ sung đặt cọc, quyết toán và xuất hợp đồng PDF. Bản này đã chạy Maven verify trên JDK 21 và kiểm thử tích hợp PostgreSQL 18.6 trong môi trường riêng. Xem [hướng dẫn và kết quả kiểm thử tiền cọc](docs/DAT_COC.md).

H2 chỉ có scope test, không phải database vận hành và không được đóng gói trong JAR. Không tuyên bố bộ test H2 thay thế các partial unique index hoặc hành vi khóa của PostgreSQL.

## 2. Mở dự án trên MacBook

1. Giải nén ZIP vào một thư mục mới, ví dụ `~/Downloads/QuanLyPhongTro_Work`. Không giải nén đè lên `~/IdeaProjects/QuanLyPhongTro` đang dùng.
2. Trong IntelliJ: File → Open → chọn thư mục `QuanLyPhongTro` vừa giải nén hoặc `pom.xml` bên trong. Chờ Maven tải dependencies.
3. Project SDK, Maven runner JRE và Run Configuration cùng chọn **JDK 21**. Package vẫn là `com.quanlyphongtro`.
4. Mở Terminal tại thư mục chứa `pom.xml` rồi chạy:

```bash
chmod +x mvnw
./mvnw verify
```

Bộ test mặc định chạy H2 in-memory, không kết nối database PostgreSQL trên máy. Cần Internet lần đầu để tải Maven/dependencies. Giữ bản dự án gốc để đối chiếu. Không cần tự đổi parent Boot hoặc nâng toàn bộ dependency.

## 3. Chạy demo PostgreSQL riêng

Database hiện tại `quanlyphongtro` chưa được đọc schema ở môi trường phát triển này. Vì vậy **chạy demo bằng database mới `quanlyphongtro_demo`**, không sửa database cũ.

Chỉ khi bạn đã chọn tạo database demo, thực hiện trong Terminal có PostgreSQL CLI:

```bash
createdb -h localhost -U postgres quanlyphongtro_demo
```

Lệnh này tạo DB mới, không xóa/đổi mật khẩu DB cũ. Nếu tên đã tồn tại, kiểm tra nội dung trước; không drop hoặc recreate. Có thể tạo DB riêng bằng pgAdmin thay vì CLI.

Trong IntelliJ → Run → Edit Configurations → chọn `QuanLyPhongTroApplication` → Environment variables, điền:

| Biến | Giá trị cần cấu hình |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `demo` |
| `DEMO_DB_URL` | `jdbc:postgresql://localhost:5432/quanlyphongtro_demo` |
| `DB_USERNAME` | `postgres` hoặc tài khoản app đã được cấp |
| `DB_PASSWORD` | Mật khẩu PostgreSQL thật, chỉ đặt ở cấu hình local |
| `DEMO_SEED` | `true` cho lần tạo dữ liệu demo |
| `DEMO_ADMIN_PASSWORD` | Mật khẩu demo quản trị do bạn chọn |
| `DEMO_USER_PASSWORD` | Mật khẩu demo các tài khoản còn lại do bạn chọn |
| `UPLOAD_DIR` | Thư mục local có quyền ghi, ví dụ `/Users/hiep/QuanLyPhongTroUploads` |
| `APP_BASE_URL` | `http://localhost:8080` |

Hai mật khẩu demo cần 10–64 ký tự, không quá 72 byte UTF-8. Không dùng lại mật khẩu PostgreSQL. Không đặt giá trị thật vào source, `.env.example`, Git hoặc ZIP gửi người khác.

Nhấn Run, mở http://localhost:8080. Profile demo bật Flyway và chỉ cho chạy migration trên tên database kết thúc `_demo`. Flyway không clean hoặc tự baseline DB đã có dữ liệu. Seeder tạo dữ liệu khi bảng accounts trống; nếu dữ liệu đã có, seeder chỉ backfill tọa độ minh họa còn thiếu trên các phòng demo nhận diện được, không đổi mật khẩu hay dữ liệu phòng khác. Sau khi khởi tạo/backfill có thể đặt `DEMO_SEED=false`.

Nếu chạy Terminal, đặt các biến môi trường bằng cách local phù hợp rồi dùng:

```bash
./mvnw spring-boot:run
```

Không tự đổi cấu hình toàn hệ thống Java/PostgreSQL. Trong IntelliJ hãy cấu hình JDK cho riêng dự án này.

### Tài khoản demo

| Vai trò | Email | Mật khẩu |
|---|---|---|
| Quản trị viên | `admin@tro.demo` | Giá trị `DEMO_ADMIN_PASSWORD` bạn đã chọn lúc seed |
| Chủ trọ | `chutro1@tro.demo`, `chutro2@tro.demo` | Giá trị `DEMO_USER_PASSWORD` lúc seed |
| Người thuê | `nguoithue1@tro.demo` đến `nguoithue5@tro.demo` | Giá trị `DEMO_USER_PASSWORD` lúc seed |

Seed có 14 phòng, 3 loại phòng, 6 tiện ích, một yêu cầu đang chờ, hồ sơ giữ phòng/đang thuê/đã kết thúc và một đánh giá hợp lệ. Địa chỉ, danh tính và ảnh đều minh họa. Các phòng có tọa độ cụm minh họa quanh Hà Nội/Phú Thọ để thử lọc bán kính; các tọa độ này **không định vị chính xác địa chỉ demo**. Ảnh minh họa được tạo bằng Java và lưu vào `UPLOAD_DIR`, không lấy ảnh cá nhân. Nếu database demo đã được seed trước khi có tọa độ, đặt `DEMO_SEED=true` rồi khởi động ứng dụng một lần: seeder chỉ bổ sung tọa độ minh họa còn thiếu cho đúng các phòng demo P101–P114; tọa độ đã có và phòng người dùng không bị thay đổi. Sau đó có thể đặt lại `DEMO_SEED=false`.

## 4. Tìm phòng theo địa điểm

Mục “Tìm quanh địa điểm” dùng dịch vụ geocoding Geoapify để đổi nội dung người dùng nhập thành danh sách địa điểm và tọa độ. Người dùng phải chọn một gợi ý để xác nhận trước khi lọc; ứng dụng không tự suy tọa độ từ chuỗi địa chỉ. Dịch vụ chỉ được gọi từ máy chủ, API key không gửi xuống trình duyệt.

Tạo API key trên tài khoản Geoapify rồi đặt các biến sau trong Environment variables của Run Configuration hoặc shell local:

| Biến | Giá trị |
|---|---|
| `GEOCODING_ENDPOINT` | `https://api.geoapify.com/v1/geocode/search` (mặc định) |
| `GEOCODING_API_KEY` | API key Geoapify của bạn |

Giữ key trong cấu hình local/secret manager, không điền vào `.env.example`, Git hoặc ZIP. Không có key thì tìm kiếm phòng hiện tại vẫn hoạt động; tính năng gợi ý địa điểm báo chưa được cấu hình. Máy chủ cần kết nối Internet tới endpoint đã chọn. Bán kính hỗ trợ từ 1 đến 200 km. Phòng không có đủ cả vĩ độ và kinh độ bị loại khỏi kết quả khi bật bán kính.

Trong biểu mẫu phòng, bấm **Chọn vị trí trên bản đồ** để ghim vị trí và điền vĩ độ, kinh độ. Bản đồ dùng Leaflet và OpenStreetMap. Bạn cũng có thể nhập tay cả hai tọa độ. Dữ liệu seed dùng tọa độ mô phỏng.

Mã phòng mới do máy chủ tự cấp khi lưu. Migration `V14__room_code_sequence.sql` tạo bộ đếm cấp mã và giữ nguyên mã của phòng đã có. Profile demo tự chạy Flyway khi khởi động.

## 5. Các quy trình sử dụng

- **Khách/người thuê:** tìm phòng → xem chi phí, ảnh, tiện ích → đăng ký TENANT → lưu yêu thích/gửi yêu cầu → xem phản hồi. Khi chủ xác nhận nhận phòng, có thể đánh giá tại Hồ sơ thuê.
- **Nhắn tin trực tiếp:** người thuê đăng nhập mở một phòng đang công khai rồi chọn “Nhắn tin cho chủ trọ”. Khách được đưa tới đăng nhập. Hộp thư nằm ở mục “Tin nhắn” trong menu người thuê và chủ trọ; mỗi người thuê chỉ có một cuộc trò chuyện với chủ của mỗi phòng. Hai bên tiếp tục đọc và trả lời lịch sử khi phòng bị ẩn/ngừng hiển thị. Bài bị chặn hoặc lưu trữ chỉ cho xem lịch sử. Tin nhắn văn bản tối đa 2.000 ký tự; trang trò chuyện tự cập nhật khoảng 8 giây/lần khi tab đang mở. Bản này chưa hỗ trợ tệp đính kèm hoặc email.
- **Chủ trọ:** thêm phòng → thêm ảnh JPEG/PNG → gửi duyệt → quản trị duyệt → chủ chọn hiện bài → xử lý yêu cầu → thu cọc và ký hợp đồng nếu có cọc, hoặc xác nhận nhận phòng → kết thúc thuê. Sau kết thúc, bài được ẩn để cập nhật trước khi mở lại.
- **Quản trị:** quản lý tài khoản, duyệt/từ chối/chặn bài có lý do, quản lý danh mục, ẩn/khôi phục đánh giá, thống kê theo khoảng ngày và xuất CSV.
- **Hủy thuê:** Người thuê có thể hủy khi chờ duyệt hoặc còn chờ trả cọc trong hạn. Sau ACCEPTED, chủ hủy giữ phòng trong Hồ sơ thuê nếu người thuê chưa nhận phòng. ACTIVE dùng quy trình kết thúc thuê, không hủy giữ.
- **Sửa/xóa:** sửa nội dung bài đã duyệt cần duyệt lại và hủy yêu cầu đang chờ với lý do. Xóa phòng trên phạm vi bản này là lưu trữ, không xóa lịch sử thuê.

### Tiền cọc phòng

Chủ trọ đặt số tiền, thời hạn và điều khoản tại biểu mẫu phòng. Nhập 0 ₫ để tiếp tục luồng thuê cũ. Với tin có cọc dương, yêu cầu thuê mới đồng thời là yêu cầu cọc. Mở **Tiền cọc** trên thanh điều hướng để duyệt, theo dõi hạn, thanh toán hoặc quyết toán. Người thuê có thể trả trực tiếp hoặc quét VietQR của chủ trọ đã xác minh. Khi cả hai ký, phòng chuyển sang đang thuê.

Trước khi chạy bản mới, kiểm tra và áp dụng Flyway đến V11 trên database phù hợp. Đọc [quy trình, cấu hình, xử lý tiền đến muộn và danh sách tệp](docs/DAT_COC.md). Hệ thống chỉ ghi sổ khoản hoàn sau khi chủ trọ xác nhận đã hoàn thủ công.

### Bảng kê tiền thuê theo tháng

Chủ trọ mở **Bảng kê tiền thuê** để tạo bản nháp cho hồ sơ ACTIVE, nhập kỳ tháng cùng chỉ số điện/nước đầu và cuối kỳ, rồi kiểm tra phép tính trước khi phát hành. Chỉ số cuối không được thấp hơn đầu; mỗi hồ sơ thuê chỉ có một bảng kê cho mỗi tháng. Nước dùng đơn giá theo m³ hoặc theo người tùy phương thức của bài đăng; với cách tính theo người, chỉ số nước vẫn được lưu để đối chiếu. Tiền phòng dùng giá đã chốt trong hồ sơ thuê.

Lúc phát hành, ứng dụng chụp đơn giá, tiền phòng, điện, nước, phí dịch vụ và tổng tiền vào bảng kê. Bảng kê đã phát hành không thể sửa. Chủ trọ có thể chọn hạn thanh toán trên bản nháp. Khi để trống, hạn là ngày 5 tháng sau nếu thu cùng kỳ, hoặc ngày 5 của kỳ bảng kê nếu thu đầu tháng. Trạng thái quá hạn bắt đầu từ ngày sau hạn nếu bảng kê chưa thanh toán. Chủ có thể ghi nhận tiền mặt khi đã thu đủ, kèm thời gian, số tiền và tài khoản xác nhận; xác nhận lần hai bị từ chối. Đây là chứng từ nội bộ, **không phải hóa đơn VAT**.

Chọn **Thu tiền phòng đầu tháng** để thu phòng, phí dịch vụ và nước theo người của tháng hiện tại cùng điện và nước theo đồng hồ của tháng trước. Điện đầu kỳ tự điền từ chỉ số cuối kỳ liền trước của cùng hồ sơ thuê và có thể sửa. Nếu chuyển cách thu sau khi điện nước đã có trong bảng kê phát hành, hệ thống bỏ khoản theo đồng hồ đã tính. Khi kết thúc thuê, mục **Điện nước khi trả phòng** hỗ trợ lập bảng kê cuối cho hồ sơ thu đầu tháng.

Chủ trọ lọc danh sách theo phòng, kỳ tháng và trạng thái đã thanh toán/chưa thanh toán/quá hạn. Hệ thống tạo thông báo trong tài khoản người thuê trước hạn theo số ngày cấu hình, đúng ngày đến hạn và sau hạn. Mỗi hóa đơn chỉ có một thông báo cho từng mốc; hóa đơn đã thanh toán không được nhắc tiếp. Lịch chạy mặc định lúc 09:00 mỗi ngày theo múi giờ `Asia/Ho_Chi_Minh`. Đặt `PAYMENT_REMINDER_BEFORE_DAYS` (mặc định `3`, từ `1` đến `365`) để chọn số ngày nhắc trước hạn; có thể đổi lịch bằng `PAYMENT_REMINDERS_CRON`.

Email nhắc thanh toán dùng cùng cấu hình mail ở mục **Khôi phục mật khẩu**: đặt `MAIL_MODE=smtp` và cấu hình `MAIL_FROM`, `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_AUTH`, `SMTP_TLS`. Khi SMTP tắt hoặc gửi lỗi, thông báo trong tài khoản vẫn được lưu. Lỗi được ghi trên thông báo và lần gửi sẽ được thử lại ở lượt chạy sau; một lượt chạy lặp trong cùng ngày không lặp lần thử đó. SMTP không được gọi trong profile demo/test dùng `MAIL_MODE=local`.

Migration `V4__monthly_billing_statements.sql` thêm bảng kê, ràng buộc duy nhất theo hồ sơ/kỳ tháng và kiểm tra chỉ số, snapshot, khoản thu. `V5__billing_rate_snapshots.sql` bổ sung snapshot đơn giá tháng cho tiền phòng và phí dịch vụ; các bảng kê đã phát hành trước V5 được backfill từ số tiền đã lưu. Người thuê chỉ xem được bảng kê đã phát hành thuộc hồ sơ của mình; chủ trọ chỉ thao tác với phòng do mình sở hữu.

Migration `V6__payment_reminders.sql` tạo thông báo thanh toán, khóa duy nhất theo bảng kê/mốc và trạng thái thử gửi email.

#### Thanh toán VNPAY Sandbox

Tích hợp theo tài liệu PAY hiện hành của VNPAY (API `2.1.0`) và chỉ dùng cổng Sandbox. Khi bật `VNPAY_ENABLED=true`, cấu hình `VNPAY_TMN_CODE` và `VNPAY_HASH_SECRET` bằng thông tin merchant Sandbox; giữ secret trong môi trường chạy hoặc secret manager, không đưa vào Git. Ứng dụng tạo mã tham chiếu duy nhất, lấy số tiền từ đơn phí dịch vụ trong database, lưu lần thử trước khi chuyển người thuê sang cổng Sandbox và ký tham số bằng HMAC-SHA512. Không thu thập hoặc lưu số thẻ/OTP.

Đặt `APP_BASE_URL` thành URL HTTPS công khai của ứng dụng. Đăng ký URL IPN `${APP_BASE_URL}/vnpay/ipn` trong cấu hình merchant VNPAY Sandbox; URL return cho phí dịch vụ là `${APP_BASE_URL}/landlord/services`. VNPAY yêu cầu IPN dùng HTTPS và GET. GET `/vnpay/ipn` xác thực chữ ký VNPAY. POST `/sepay/webhook/{bankId}` xác thực HMAC SePay và được miễn CSRF riêng. Return URL chỉ đọc trạng thái đã lưu.

Muốn thử end-to-end cần tài khoản merchant Sandbox và một IPN URL HTTPS có thể truy cập từ máy chủ VNPAY. Profile test dùng mã merchant/secret giả lập trong `application-test.properties` và không gọi cổng VNPAY thật. Migration `V7__vnpay_payment_attempts.sql` tạo bảng lần thử giao dịch và phân biệt phương thức CASH/VNPAY trên hóa đơn đã trả.

Tài liệu: [Kết nối Cổng thanh toán VNPAY — PAY](https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html).

### Hợp đồng xác nhận trong ứng dụng

Với hồ sơ thuê được chấp nhận đang giữ phòng hoặc đang thuê, chủ trọ có thể tạo bản nháp từ mã/địa chỉ phòng, thông tin hai bên, ngày dự kiến, tiền thuê và tiền cọc đã chốt trong hồ sơ. Chủ trọ có thể lưu nội dung đã chỉnh thành phiên bản mới; các phiên bản cũ và xác nhận ký cũ được giữ bất biến. Cả hai bên xem cùng nội dung và hash SHA-256 của phiên bản hiện tại.

Mỗi bên xác nhận riêng bằng tài khoản của mình, nhập lại mật khẩu hiện tại và chọn ô xác nhận đã đọc. Hệ thống lưu tài khoản, vai trò, thời điểm ký/xác thực, phiên bản và hash. Chỉ sau khi cả hai ký mới tải được bản cuối cùng dạng PDF kèm dấu vết xác nhận. Nội dung xác nhận trong ứng dụng **không phải chữ ký số được chứng thực**; chưa tích hợp nhà cung cấp chữ ký số.

Migration `V2__online_contracts.sql` tạo các bảng phiên bản và sự kiện ký append-only; `V3__contract_signer_identity_snapshots.sql` bổ sung snapshot tên/email người ký và chuẩn hóa kiểu cột hash. V2 được giữ nguyên checksum sau khi đã áp dụng; không chạy `flyway repair`. Các migration không tự tạo hợp đồng cho hồ sơ thuê cũ. Profile demo bật Flyway nên áp dụng migration khi khởi động. Với database hiện có ở profile mặc định, Flyway đang tắt: cần sao lưu, kiểm tra đúng schema rồi mới bật `MIGRATIONS_ENABLED=true` để áp dụng migration. Chủ trọ có thể bắt đầu hợp đồng cho hồ sơ cũ vẫn đang ở trạng thái được chấp nhận và đang giữ/đang thuê; hồ sơ đã kết thúc hoặc hủy vẫn giữ nguyên và không thể tạo hợp đồng mới. Hồ sơ không có giao dịch cọc giữ nguyên quy trình nhận phòng cũ.

### Hoàn cọc qua VietQR và gia hạn hợp đồng

- Người thuê vào **Chuyển khoản** để gửi tài khoản nhận hoàn cọc. Sau khi quản trị viên duyệt, chủ trọ có thể phát hành phiếu hoàn cọc trong **Tiền cọc** và chuyển tiền bằng ứng dụng ngân hàng. Phiếu giữ nguyên thông tin nhận tiền và giữ số dư tương ứng đến khi giải quyết. Người thuê xác nhận đã nhận hoặc báo chưa nhận để chủ trọ đối soát. Hoàn trực tiếp vẫn dùng thao tác ghi sổ cũ.
- Bản nháp mới dùng mẫu hợp đồng thuê phòng trọ và thông tin hồ sơ. Chủ trọ đặt ngày hết hạn khi lập bản nháp hoặc khi tạo phiên bản cho hợp đồng cũ chưa có ngày hết hạn. Ngày hết hạn được chốt khi hai bên xác nhận.
- Người thuê gửi đề nghị trong **Hồ sơ thuê → Hợp đồng**. Chủ trọ có thể duyệt kèm mức giá và cọc mới hoặc từ chối. Sau khi cả hai xác nhận phụ lục, giá mới áp dụng từ ngày bắt đầu kỳ gia hạn. Nếu đổi giá giữa tháng, bảng kê tính theo số ngày của từng mức giá. Chênh lệch cọc của hồ sơ đã có giao dịch cọc được xử lý trong **Tiền cọc** sau khi ký. Nhắc hạn qua email ở các mốc 30, 15 và 7 ngày khi bật SMTP.
- Migration V12 tạo cấu trúc gia hạn và hoàn cọc. Migration V13 bổ sung chênh lệch cọc khi gia hạn và bảng kê điện nước cuối kỳ.

## 6. Khôi phục mật khẩu

Profile demo dùng hộp thư local: gửi từ trang Quên mật khẩu rồi người trình diễn mở file mới trong `UPLOAD_DIR/mailbox` để đọc link. **Thư mục này không có endpoint web**, không nằm trong static và không được commit. Token hết hạn sau 15 phút, một lần; DB chỉ giữ hash. Đây là cách demo khi không có dịch vụ mail, không phải tính năng cho khách xem token.

Để dùng email thật, cấu hình `MAIL_MODE=smtp`, `MAIL_FROM`, `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_AUTH`, `SMTP_TLS` và `APP_BASE_URL` của ứng dụng. Không thay đổi SMTP/account email nếu chưa chủ động thiết lập. Nếu mail gửi thất bại, trang vẫn phản hồi chung, log không ghi token/password. SMTP thật chưa được kiểm thử trong bản bàn giao.

## 7. Chatbot AI

Chatbot ở góc phải các trang: khách hoặc người dùng đăng nhập có thể hỏi cách dùng và tìm phòng bằng tiếng Việt. Tạo API key tại [OpenAI Platform](https://platform.openai.com/api-keys), rồi đặt `OPENAI_API_KEY` vào biến môi trường của Run Configuration hoặc shell để bật. Không nhập khóa vào `.env.example`, Git hoặc trình duyệt. Không cấu hình khóa thì trang vẫn chạy, chatbot báo chưa sẵn sàng. Chatbot dùng OpenAI Responses API với model `gpt-4o-mini`; mỗi câu hỏi gọi API và có phát sinh chi phí. Gói ChatGPT và tín dụng API tính riêng.

Chatbot chỉ đọc tối đa **12 bài công khai mới nhất** (đã duyệt, đang hiện, phòng còn trống, chủ trọ hoạt động). Vì giới hạn này, gợi ý có thể không bao quát; dùng bộ lọc `/rooms` để tìm thêm. Hệ thống không gửi số điện thoại/tên chủ trọ hay hồ sơ thuê lên OpenAI. Câu hỏi và tối đa 8 lượt trò chuyện gần nhất được gửi từ tab trình duyệt tới server/OpenAI, không lưu vào DB; request đặt `store=false`. Đừng nhập mật khẩu hoặc dữ liệu nhạy cảm. Link phòng được server đối chiếu lại với danh sách công khai trước khi hiển thị. Gợi ý AI có thể sai, cần xem lại trang chi tiết và hỏi chủ trọ trước khi quyết định.

## 8. Nhắn tin trực tiếp

Người thuê đăng nhập, mở trang chi tiết của phòng đã duyệt và đang công khai, rồi bấm **Nhắn tin cho chủ trọ**. Chủ trọ mở **Tin nhắn** ở menu để xem các cuộc trò chuyện với người quan tâm. Danh sách hiển thị tin mới nhất và số tin chưa đọc; mở cuộc trò chuyện để xem lịch sử, gửi trả lời và nhận tin mới tự động. Nếu tab trình duyệt bị ẩn, việc polling tạm dừng cho tới khi tab hiện lại.

Mỗi cuộc trò chuyện gắn với một phòng, người thuê và chủ sở hữu của phòng. Cơ sở dữ liệu ngăn tạo hai cuộc trò chuyện cho cùng cặp phòng/người thuê; chỉ hai tài khoản tham gia xem được nội dung. Gửi tin và cập nhật trạng thái đã đọc cần CSRF. Nội dung được lưu dạng văn bản và hiển thị đã escape; tin rỗng, tin dài hơn 2.000 ký tự và gửi quá nhanh bị từ chối. Bài bị chặn hoặc lưu trữ giữ lịch sử ở chế độ chỉ đọc. Chức năng chỉ hỗ trợ văn bản, không gửi email hay tệp đính kèm.

Migration `V8__direct_tenant_landlord_messages.sql` tạo bảng cuộc trò chuyện/tin nhắn, ràng buộc duy nhất cho cặp phòng/người thuê và chỉ mục đọc hộp thư/lịch sử. `./mvnw verify` kiểm tra luồng nhắn tin trên H2 in-memory; profile H2 mặc định không chạy Flyway. Trong lần cập nhật này `TEST_DB_URL` chưa được cấu hình và kết nối `psql` cần mật khẩu, nên chưa chạy V8 trên PostgreSQL. Chỉ chạy kiểm tra migration/ràng buộc trên database test riêng tên kết thúc `_test` theo mục kế tiếp; không chạy trên database vận hành.

## 9. Kiểm thử PostgreSQL thật

Tạo một database test **riêng và mới**, ví dụ `quanlyphongtro_test`, bằng tài khoản đã có quyền. Cấu hình các biến `TEST_DB_URL`, `TEST_DB_USERNAME`, `TEST_DB_PASSWORD` tại môi trường Terminal/Run Configuration riêng. URL phải có tên DB kết thúc `_test`; test resolver từ chối tên khác.

```bash
./mvnw -Dintegration.profile=postgres-test -Dtest=PostgresConstraintsIT test
```

Lệnh này chạy migration và các test kế thừa luồng nghiệp vụ cộng kiểm tra chỉ mục/ràng buộc native. Không có drop/truncate trong bộ native, nhưng có tạo tài khoản/phòng và ghi dữ liệu fixture; cần quyền tạo bảng/index. Test H2 mặc định có `create-drop` chỉ trên DB in-memory.

Nếu test PostgreSQL thất bại, giữ log `target/surefire-reports`, không tự bật baseline hoặc sửa checksum để bỏ qua lỗi. Dùng database trống mới cho từng lần chạy để tránh trùng dữ liệu mẫu.

## 10. Cấu hình an toàn và giới hạn

- Profile mặc định: Flyway tắt, Hibernate `validate`. Muốn dùng DB hiện tại phải xem schema, sao lưu và thiết kế migration phù hợp trước. Không dùng `ddl-auto=update/create/create-drop` trên DB thật.
- Profile demo/test được tách biệt. H2 và các biến preview của môi trường kiểm thử không được đóng gói làm cấu hình vận hành.
- Ảnh tối đa 10/phòng, 5 MB/ảnh, 20 triệu pixel; chấp nhận JPEG/PNG, chuyển thành PNG; ảnh bài ẩn/chặn chỉ chủ sở hữu và ADMIN xem được.
- Password BCrypt, login session, CSRF, kiểm tra ownership, kiểm tra account bị khóa mỗi request; không dùng JWT vì đây là website server-render.
- Có lưu ngân hàng, số tài khoản và tên thụ hưởng để tạo VietQR. Không thu mật khẩu ngân hàng, OTP hay CCCD. Hợp đồng lưu xác nhận trong ứng dụng, không phải xác nhận pháp lý từ nhà cung cấp chữ ký số. Thống kê là hoạt động hệ thống, không phải doanh thu thực thu.
- Quy trình thuê một phòng vật lý có một người đại diện, không quản lý nhiều hợp đồng đang hoạt động hoặc nhiều đợt đặt trước cùng lúc.
- Email đăng nhập và role chưa cho tự đổi. Avatar là trường mở rộng chưa có màn upload. Bản đồ là liên kết mở bằng tọa độ tùy chọn.
- Kiểm thử browser hiện đã kiểm tra các luồng chính, không phải pentest hoặc kiểm thử tải. Quản lý danh sách dùng cách truy vấn đơn giản phù hợp quy mô đồ án; tối ưu khi dữ liệu lớn là bước sau.

## 11. Tài liệu trong gói

- `docs/THIET_KE_DA_DUYET.md`: thiết kế Giai đoạn 1.
- `docs/KIEN_TRUC_VA_NGHIEP_VU.md`: ánh xạ code và các điều chỉnh triển khai.
- `docs/KET_QUA_KIEM_THU.md`: bằng chứng build/test và giới hạn.
- `docs/KICH_BAN_BAO_VE.md`: thao tác trình diễn và câu hỏi kiến trúc.
- `docs/screenshots/`: ảnh giao diện chạy thực tế ở môi trường kiểm thử, gồm desktop/mobile và các vai trò.

Source không chứa mật khẩu PostgreSQL, SMTP hoặc mật khẩu demo cố định. Bản ZIP gốc được giữ nguyên; gói bàn giao này là bản làm việc riêng.
