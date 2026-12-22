# Koko VPN 2.0

نسخهٔ ارتقایافته و بهینه‌شدهٔ **Koko VPN** برای اندروید (API 29 تا API 36) با هستهٔ Tor، پل‌های `Snowflake` / `obfs4` و `hev-socks5-tunnel`.

## تغییرات و بهینه‌سازی‌های نسخه ۲.۰

- **شروع هوشمند و ذخیرهٔ دائمی مسیر موفق (`KokoPrefs`):** مسیر سالم در `SharedPreferences` ذخیره می‌شود و به‌طور پیش‌فرض از `Snowflake` شروع می‌کند تا روی شبکه‌های محدود معطلی ۵۵ ثانیه‌ای روی اتصال مستقیم حذف شود.
- **تایم‌اوت هوشمند و تشخیص فوری خطای پل (`RoutePolicy` و `BridgeRoutes`):** هنگام تغییر مسیر، شبکهٔ Tor با `DisableNetwork 1/0` ریست می‌شود و خطاهای `IPtProxy` پس از ۴ ثانیه باعث تعویض سریع مسیر می‌شوند.
- **پشتیبانی از پل شخصی (`Custom Bridge`):** امکان انتخاب دستی مسیر و وارد کردن پل‌های `obfs4`، `snowflake` یا `webtunnel` مستقیم از داخل برنامه.
- **استثنا کردن برنامه‌ها (`Split Tunneling`):** امکان انتخاب برنامه‌های داخلی یا بانکی برای عبور مستقیم از اینترنت عادی بدون VPN.
- **حذف تأخیر QUIC/UDP در مرورگرها:** تنظیم `udp-new-timeout: 250` و `connect-timeout: 30000` در `hev-socks5-tunnel`.
- **پایداری هنگام تغییر Wi-Fi و دیتای موبایل:** استفاده از `NetworkCallback` مدرن همراه با `setUnderlyingNetworks` و سیگنال `NEWNYM`.
- **رفع قفل شدن قطع اتصال:** انتقال عملیات `end()` به ترد اختصاصی `koko-stop` و به‌روزرسانی امن نوتیفیکیشن با `NotificationManager.notify`.
- **پشتیبانی از Always-On VPN و اندروید ۱۳ تا ۱۶:** افزودن `POST_NOTIFICATIONS` و فعال‌سازی `SUPPORTS_ALWAYS_ON`.

## بیلد پروژه

```sh
./gradlew :app:testReleaseUnitTest :app:assembleDebug
```

یا با آپلود مستقیم این پوشه در GitHub، ورک‌فلو `.github/workflows/build-apk.yml` به‌صورت خودکار فایل APK را می‌سازد.
