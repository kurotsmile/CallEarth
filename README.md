# CallEarth

CallEarth là ứng dụng Android giúp tra cứu số điện thoại trên toàn thế giới, quản lý danh bạ trên thiết bị và thực hiện cuộc gọi. Người dùng có thể tra cứu danh bạ trực tuyến mà không cần đặt CallEarth làm ứng dụng điện thoại mặc định.

## Tính năng

| Tab | Chức năng |
| --- | --- |
| **Phone directory** | Tìm liên hệ, lọc theo quốc gia, xem chi tiết và gửi liên hệ mới để xét duyệt. |
| **My Contacts** | Xem và lưu liên hệ trong danh bạ của thiết bị. |
| **Call** | Nhập số hoặc chọn liên hệ để gọi. |
| **History** | Xem cuộc gọi đến, đi và bị nhỡ. Có thể xóa từng mục khỏi nhật ký của thiết bị. |
| **Menu** | Nhập liên hệ từ tệp vCard (.vcf), xuất toàn bộ danh bạ ra một tệp và quản lý tùy chọn điện thoại mặc định. |

## Chạy bản debug

Cần JDK 17, Android SDK Platform 36 và thiết bị hoặc máy ảo chạy Android 7.0 (API 24) trở lên. Dự án dùng Java, giao diện XML và Gradle Wrapper đi kèm. Cả `namespace` và `applicationId` đều là `com.carrot28.callearth`.

1. Mở thư mục gốc bằng Android Studio và đồng bộ Gradle. Nếu dùng dòng lệnh, đặt `ANDROID_HOME` trỏ đến Android SDK hoặc khai báo `sdk.dir` trong `local.properties`.
2. Từ thư mục gốc, chạy lệnh sau trên macOS hoặc Linux. Tham số `--project-cache-dir` giúp tránh lỗi khóa tệp khi dự án nằm trên ổ đĩa mạng.

   ```sh
   ./gradlew --project-cache-dir /tmp/callearth-gradle-project-cache assembleDebug
   ```

3. Cài APK debug tại `app/build/outputs/apk/debug/app-debug.apk` trên thiết bị đã kết nối hoặc máy ảo bằng Android SDK Platform-Tools.

   ```sh
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

Bản debug dùng ID quảng cáo thử nghiệm của Google và không cần tệp `admob_ads.txt`. Ứng dụng vẫn kết nối với danh bạ trực tuyến thật. Tránh gửi liên hệ thử nghiệm lên máy chủ.

## Quyền truy cập và cuộc gọi

- **Internet** dùng để tải danh bạ trực tuyến và ảnh đại diện.
- **Danh bạ** cần quyền đọc để hiển thị hoặc xuất liên hệ và quyền ghi để lưu liên hệ trên thiết bị.
- **Nhật ký cuộc gọi** cần quyền đọc để xem lịch sử và quyền ghi để xóa một mục.
- **Điện thoại** — Theo mặc định, CallEarth mở trình quay số hệ thống qua `ACTION_DIAL` để người dùng xác nhận. Khi người dùng chọn CallEarth làm ứng dụng điện thoại mặc định và cấp quyền `CALL_PHONE`, ứng dụng có thể gọi trực tiếp qua `TelecomManager`.

## API danh bạ

[DirectoryClient.java](app/src/main/java/com/carrot28/callearth/DirectoryClient.java) gọi API JSON tại `https://admin.carrot28.com/api_CallEarth.php`.

| Truy vấn | Dữ liệu |
| --- | --- |
| `?action=list&page=1&limit=30` | Mỗi liên hệ gồm `id`, `name`, `phone` và `country`. Ứng dụng tải tiếp khi người dùng cuộn gần cuối danh sách. |
| `?action=detail&id=<user_id>` | Chi tiết của một liên hệ. |
| `?action=countries` | Danh sách quốc gia cho bộ lọc. |

Phản hồi danh sách cần giữ các trường phân trang `total`, `page`, `per_page` và `has_more`. Khi thay đổi cấu trúc phản hồi, hãy cập nhật và kiểm tra cả ứng dụng Android lẫn `api_CallEarth.php` trong dự án CarrotAdmin.

- Giữ nguyên dấu `+`, mã quốc gia, định dạng số từ máy chủ và tên Unicode. Giao diện cần hỗ trợ cả văn bản từ phải sang trái.
- Cả máy chủ và ứng dụng phải loại bỏ mọi trường có tên chứa `password`.
- [UserDetailCache.java](app/src/main/java/com/carrot28/callearth/UserDetailCache.java) lưu chi tiết hợp lệ trong 24 giờ trước khi cần làm mới. Khi mở lại sau thời hạn này, ứng dụng yêu cầu dữ liệu mới. Phản hồi lỗi hoặc sai cấu trúc không được ghi đè dữ liệu hợp lệ.
- Không ghi thông tin liên hệ vào nhật ký hoặc chuyển dữ liệu liên hệ và cuộc gọi cho dịch vụ quảng cáo.

## AdMob và bản release

Tạo tệp `admob_ads.txt` ở thư mục gốc nếu chưa có. Tệp này được Git bỏ qua. Điền ID thật ở máy cục bộ và giữ nguyên các giá trị đã cấu hình.

```properties
ADMOB_APP_ID=ca-app-pub-XXXXXXXXXXXXXXXX~YYYYYYYYYY
ADMOB_INTERSTITIAL_ID=ca-app-pub-XXXXXXXXXXXXXXXX/YYYYYYYYYY
ADMOB_REWARDED_ID=
```

Bản release yêu cầu ID ứng dụng và ID quảng cáo xen kẽ hợp lệ. Để trống `ADMOB_REWARDED_ID` để tắt quảng cáo có thưởng hoặc điền ID riêng cho định dạng này. Khi tính năng được bật, người dùng có thể chọn xem quảng cáo ở bước gửi email để tạm ngừng quảng cáo xen kẽ trong 30 phút.

## Kiểm thử

Chạy kiểm thử đơn vị, Android Lint và tạo APK debug mà không cần ID quảng cáo thật.

```sh
./gradlew --project-cache-dir /tmp/callearth-gradle-project-cache testDebugUnitTest lintDebug assembleDebug
```

Khi đã cấu hình AdMob cho release, chạy kiểm thử đơn vị cho cả hai biến thể.

```sh
./gradlew --project-cache-dir /tmp/callearth-gradle-project-cache test lintDebug assembleDebug
```
