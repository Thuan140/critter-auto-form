# Đấu Thú Auto Form (Android APK)

Ứng dụng Android độc lập hỗ trợ tự động phân tích khắc hệ 5 làn, tối ưu đội hình **5×5** theo **Kho Tatari cá nhân** và dự phòng dữ liệu từ [Critter Formations](https://critterformations.com) (`qaz6209031/clash-critters-formations`) cho game **Chiến Thú Hỗn Chiến (Clash of Critters)**. Chạy trực tiếp trên **điện thoại Android thật** (Android 9+) và **giả lập PC** (LDPlayer, BlueStacks, MuMu) mà không cần máy tính hay root.

## Tính năng chính (v1.5.0)

- **Giao diện Tactical Esports 4 tab (`Chạy Auto` • `Đội hình` • `Kho thú` • `Cài đặt`):**
  - Avatar Tatari thật theo bậc tiến hóa (`T1–T4`) trên dàn Chủ lực, lưới 2 cột Kho thú, Bottom Sheet chỉnh sửa và bàn cờ 5×5 (chạm vào ô bất kỳ để xem chi tiết).
  - Bảng lọc 2 hàng × 7 cột chuẩn icon trong game (6 icon Vai trò + 5 icon Hệ nguyên tố) — hiển thị đầy đủ không cần cuộn ngang.
- **Bộ giải đội hình thông minh (`SmartFormationSolver`):**
  - Đọc trực tiếp **5 làn địch × 3 Zobo + hệ nguyên tố** ngay trên màn hình Xếp Tatari.
  - Tính toán 3 biến thể chiến thuật (**Cân bằng AoE**, **Dày Tank + Hồi máu**, **Khắc hệ tối đa + Chặn sớm**) kết hợp tối ưu vị trí 2-Opt, synergy cận kề (Thỏ điện buff 8 ô, Bướm nước T3+ kẹp Carry, Tank tuyến đầu chắn cho Support/Healer).
  - **Tự học đắp làn khi thua (`BattleLaneAnalyzer`):** Theo dõi thanh máu và độ thủng 5 làn trong trận để tự động tăng cường làn bị thủng và rút bớt quân thừa ở làn thắng đậm.
- **Quản lý Kho Tatari cá nhân (`Kho Tatari`):**
  - Chỉnh bậc tiến hóa (`T1–T4`), mức ưu tiên (`★ Chủ lực`), đặc tính vị trí (`TacticalTrait`), tìm kiếm nhanh theo tên và lọc theo Hệ/Vai trò.
  - Hỗ trợ **quét tự động dàn Tatari mạnh nhất** trực tiếp từ khay thẻ trong game bằng nút `🔍` và **Sao lưu / Khôi phục JSON** qua bộ nhớ tạm.
- **Tra cứu & dự phòng Critter Formations:**
  - Tự động nhận diện số ải (OCR offline Google ML Kit, ví dụ `17-6`, `8-6`).
  - Tải & lưu cache đội hình 5×5 (Chương 1–79), cho phép chọn 4 chế độ ưu tiên (`Tự tính trước → Web`, `Chỉ Tự tính`, `Web trước → Tự tính`, `Chỉ Web`).
- **Chụp màn hình nhẹ trên Android 11+:**
  - Dùng API chụp ảnh gốc của Dịch vụ Trợ năng — **chỉ cần 2 quyền**, không hiện icon quay màn hình (Android 9–10 tự động fallback sang MediaProjection).
- **Lọc 2 tầng (`Vai trò × Nguyên tố`) & bù quân theo tuyến:**
  - Nhận diện đa bậc tiến hóa (`T1–T4`) bằng pure-Kotlin (chạy mượt cả ARM64 lẫn giả lập x86/x86_64), tự kiểm tra dấu tích sau khi kéo thả và bù con dự bị cùng tuyến khi thiếu.
- **Thanh điều khiển nổi gọn nhẹ & chống kẹt trận:**
  - `▶ / ⏸` Bật/tắt tự động đi map (tự vào trận từ Trại / Bản đồ / màn Boss tròn, tự đổi form & đắp làn khi Thất Bại, tự cảnh báo/dừng an toàn khi kẹt màn hình lạ).
  - `⚡` Xếp Form 1 cho ải hiện tại ngay (1 lần).
  - `⏭` Nhảy sang Form kế tiếp (Form 2, 3, Web...).
  - `🔍` Tự quét ~20 con mạnh nhất từ khay game vào Kho Tatari.
  - `⊞` Bật/tắt khung lưới căn chỉnh 5×5, khay thẻ & 5 làn địch trực quan (cập nhật trực tiếp khi kéo thanh trượt căn chỉnh; tự ẩn khi chụp ảnh).
  - `🎯` Tự căn chỉnh 1 chạm cụm trên/dưới theo màn Xếp Tatari thực tế (hiện khi đang bật `⊞`).
  - `◂ / ▸` Thu gọn / mở rộng thanh điều khiển nổi trên màn hình nhỏ.
  - `✕` Tắt thanh điều khiển nổi.

## Hướng dẫn cài đặt & sử dụng

1. Cài file `app/build/outputs/apk/debug/app-debug.apk` lên điện thoại Android hoặc kéo thả vào giả lập PC.
2. Mở app **Đấu Thú Auto Form** và cấp quyền ở mục 1:
   - **Android 11+ (2 quyền):** Hiển thị trên ứng dụng khác (Overlay) + Dịch vụ Trợ năng (`Đấu Thú Auto - Điều khiển cảm ứng`).
   - **Android 9–10 (3 quyền):** Thêm quyền Chụp màn hình (MediaProjection).
3. Bấm **Bật thanh điều khiển nổi**, sau đó mở game **Chiến Thú Hỗn Chiến**.
4. Vào **Màn hình Xếp Tatari**:
   - *(Lần đầu)* Bấm `🔍` trên thanh nổi để tự quét dàn Tatari mạnh nhất của tài khoản vào **Kho Tatari** (hoặc chỉnh tay trong tab **Kho Tatari**).
   - *(Nếu dùng máy tỷ lệ lạ)* Vào màn Xếp Tatari rồi bấm `⊞` → bấm `🎯` để tự căn chỉnh 1 chạm (hoặc tinh chỉnh thêm thanh trượt **Dịch dọc Cụm trên / Cụm dưới / Lưới 5×5** trong tab **Cài đặt**).
5. Bấm `⚡` để xếp thử 1 lần, `⏭` để thử form tiếp theo, hoặc bấm `▶` để treo đi map tự động.

## Build lại APK từ mã nguồn

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat testDebugUnitTest assembleDebug
```
