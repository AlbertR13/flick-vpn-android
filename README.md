# Flick VPN

<div dir="rtl">

کلاینت اندروید متن‌باز و غیررسمی برای چند سرویس عبور از فیلتر، مناسب گوشی، تبلت و Android TV.

**دانلود و به‌روزرسانی:** [صفحه‌ی Releases](https://github.com/AlbertR13/flick-vpn-android/releases/latest)

## امکانات

- شش روش اتصال: Windscribe، WARP (موتور Aether)، Firefox VPN، Opera، Tor و V2Ray (کانفیگ‌های عمومی، مرتب بر اساس پینگ)
- چند حساب Windscribe با جابه‌جایی بین آن‌ها، و نمایش حجم مصرفی
- سرورهای مورد علاقه، پینگ و جستجو
- تونل تفکیکی برای برنامه‌ها
- تنظیمات WARP ‏(SNI، Endpoint، پروتکل، اسکن، MTU) و پل‌های Tor
- فارسی، انگلیسی، ترکی، روسی و چینی
- تم روشن و تیره و چیدمان جدا برای صفحه‌های عریض

## نحوه‌ی کار

برنامه با VpnService اندروید و موتور sing-box ترافیک دستگاه را می‌گیرد. در Windscribe آن را به پروکسی سرور انتخابی می‌فرستد. در بقیه‌ی روش‌ها یک موتور جداگانه روی خود دستگاه یک پروکسی محلی (SOCKS5) می‌سازد و ترافیک از آن رد می‌شود. ترافیک UDP (به‌جز DNS) عبور داده نمی‌شود.

## ساخت

۱. این ریپو را در حساب GitHub خود داشته باشید. با هر push، ‏GitHub Actions برنامه را می‌سازد.
۲. از تب Actions فایل `flickvpn-apk` را دانلود کنید (نسخه‌ی تستی).
۳. برای انتشار، با `keytool` یک کلید با alias به نام `flickvpn` بسازید و Secretهای `KEYSTORE_BASE64` و `KEYSTORE_PASSWORD` را تنظیم کنید.
۴. `versionCode` و `versionName` را در `app/build.gradle.kts` بالا ببرید و یک Release با تگی مثل `v1.0` منتشر کنید.

پشتیبانی: arm64 و armv7 برای همه‌ی روش‌ها (اگر مرحله‌های ساخت موتورها موفق باشند)؛ x86_64 فقط Windscribe و WARP.

## وابسته نیستیم

Flick VPN به Windscribe، ‏Cloudflare، ‏Mozilla، ‏Opera، پروژه‌ی Tor یا هیچ سرویس دیگری **وابسته نیست** و مورد تأیید آن‌ها هم نیست. نام‌ها و لوگوها متعلق به صاحبانشان است. این کلاینت‌ها غیررسمی‌اند و استفاده از آن‌ها ممکن است خلاف قوانین سرویس باشد یا حساب شما محدود شود. هیچ سرور اختصاصی نداریم، تضمینی برای امنیت یا ناشناسی نمی‌دهیم و مسئولیت استفاده با خود شماست.

## منابع و الهام‌ها

</div>

- [windbro-android](https://github.com/rasool-mrr/windbro-android): Flick VPN is based on its code, modified in December 2026.
- [arman-vpn-client](https://github.com/armanlife/arman-vpn-client): source of `firefox-core/` (modified: name, icon, links, Android build, tests removed) and the WARP engine setup.
- [access](https://github.com/acylicide/access): interface inspiration and the Geist font setup.
- [x-vpn](https://github.com/amirh00sain/x-vpn): idea for combining several protocols.
- [V2ray-Config](https://github.com/barry-far/V2ray-Config) (public server list) and [v2rayNG](https://github.com/2dust/v2rayNG) (inspiration)
- [sing-box](https://github.com/SagerNet/sing-box), [Aether](https://github.com/CluvexStudio/Aether), [opera-proxy](https://github.com/Snawoot/opera-proxy), [Tor](https://www.torproject.org/)

## License

GPL-3.0-or-later (see `LICENSE`). Geist font: SIL OFL (`app/src/main/assets/Geist-OFL.txt`).
