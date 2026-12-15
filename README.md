# Đấu Thú Auto Form (Android APK)

Ứng dụng Android độc lập hỗ trợ tự động tra cứu và xếp đội hình **5×5** theo dữ liệu từ [Critter Formations](https://critterformations.com) (`qaz6209031/clash-critters-formations`) cho game **Chiến Thú Hỗn Chiến (Clash of Critters)**. Chạy được trên **điện thoại Android thật** (Android 9+) và **giả lập PC** (LDPlayer, BlueStacks, MuMu) mà không cần máy tính hay root.

## Tính năng chính

- **Tự động nhận diện số ải (OCR offline)** bằng Google ML Kit (ví dụ `17-6`, `8-6`).
- **Tải & lưu cache đội hình 5×5** trực tiếp từ `critterformations.com` (Chương 1–79), hỗ trợ **xoay vòng nhiều đội hình** (Form 1 → Form 2 → Form 3) khi thua ải.
- **Lọc 2 tầng (`Vai trò × Nguyên tố`)** để chọn Tatari không cần cuộn danh sách, nhận diện đa bậc tiến hóa (`T1–T4`) bằng thuật toán pure-Kotlin (tương thích cả ARM64 lẫn giả lập x86/x86_64).
- **Chạy thông suốt:** giữ nguyên chế độ Tự Động Chiến Đấu sẵn có của game; chỉ tự đổi đội hình khi **Thất Bại** hoặc khi game dừng ở bản đồ / màn Boss tròn (`10, 20, 30...`).
- **Thanh điều khiển nổi trên màn hình game:**
  - `▶ / ⏸` Bật/tắt tự động đi map.
  - `⚡` Xếp đội hình ải hiện tại ngay (1 lần).
  - `⊞` Bật/tắt khung lưới căn chỉnh 5×5 & khay thẻ trực quan.
  - `✕` Ẩn thanh điều khiển nổi.

## Hướng dẫn cài đặt & sử dụng

1. Cài file `app/build/outputs/apk/debug/app-debug.apk` lên điện thoại Android hoặc kéo thả vào giả lập PC.
2. Mở app **Đấu Thú Auto Form** và cấp đủ 3 quyền ở mục 1:
   - Hiển thị trên ứng dụng khác (Overlay)
   - Dịch vụ Trợ năng (`Đấu Thú Auto - Điều khiển cảm ứng`)
   - Chụp màn hình (MediaProjection)
3. Bấm **Bật thanh điều khiển nổi**, sau đó mở game **Chiến Thú Hỗn Chiến**.
4. *(Khuyên dùng lần đầu trên giả lập)* Vào **Màn hình Xếp Tatari**, mở nút mũi tên `^` hiện 2 hàng lọc, rồi bấm `⊞` trên thanh nổi để kiểm tra khung xanh 5×5 và khung xanh dương khay thẻ. Nếu lệch trên màn hình tỷ lệ lạ, chỉnh thanh trượt **Dịch dọc Lưới / Khay thẻ** trong app.
5. Bấm `⚡` để test xếp 1 lần hoặc bấm `▶` để treo đi map tự động.

## Build lại APK từ mã nguồn

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat testDebugUnitTest assembleDebug
```
