package app.flickvpn

import android.content.Context
import java.util.Locale

fun Context.lang(): String = getSharedPreferences("ui", Context.MODE_PRIVATE).getString("lang", "")!!
    .ifEmpty { Locale.getDefault().language }

private val table = """
Firefox account and servers|حساب و سرورهای Firefox|Firefox hesabı ve sunucular|Аккаунт и серверы Firefox
Suggested names|نام‌های پیشنهادی|Önerilen adlar|Предлагаемые имена
Choose server|انتخاب سرور|Sunucu seç|Выбрать сервер
Region|منطقه|Bölge|Регион
Bridge|پل (Bridge)|Köprü|Мост
None|هیچ|Yok|Нет
Custom bridges (split with ;)|پل‌های دلخواه (با ; جدا کنید)|Özel köprüler (; ile ayırın)|Свои мосты (через ;)
Settings|تنظیمات|Ayarlar|Настройки
Back|بازگشت|Geri|Назад
Cancel|انصراف|İptal|Отмена
Sign in|ورود|Giriş yap|Войти
Sign out|خروج از حساب|Çıkış yap|Выйти
Use your Windscribe account.|با حساب Windscribe وارد شوید.|Windscribe hesabınızı kullanın.|Используйте аккаунт Windscribe.
Username|نام کاربری|Kullanıcı adı|Имя пользователя
Password|رمز عبور|Parola|Пароль
2FA code (if you use it)|کد دومرحله‌ای (اگر دارید)|2FA kodu (varsa)|Код 2FA (если есть)
Your password goes only to Windscribe.|رمز شما فقط به Windscribe فرستاده می‌شود.|Parolanız yalnızca Windscribe'a gider.|Пароль отправляется только в Windscribe.
Protected|محافظت‌شده|Korunuyor|Защищено
Not Connected|متصل نیست|Bağlı değil|Не подключено
Connect|اتصال|Bağlan|Подключить
Pick a server and connect through Windscribe.|سرور را انتخاب کنید و وصل شوید.|Bir sunucu seçip bağlanın.|Выберите сервер и подключитесь.
Cloudflare WARP, no account needed.|Cloudflare WARP، بدون حساب.|Cloudflare WARP, hesap gerekmez.|Cloudflare WARP, аккаунт не нужен.
Finding a gateway. This can take a minute.|در حال یافتن مسیر، کمی صبر کنید.|Ağ geçidi aranıyor, bekleyin.|Поиск шлюза, подождите.
Servers|سرورها|Sunucular|Серверы
Type to find a country or city|جستجوی کشور یا شهر|Ülke veya şehir ara|Поиск страны или города
Loading servers…|در حال دریافت سرورها…|Sunucular yükleniyor…|Загрузка серверов…
Accounts|حساب‌ها|Hesaplar|Аккаунты
Add account|افزودن حساب|Hesap ekle|Добавить аккаунт
Close|بستن|Kapat|Закрыть
Split tunneling|تونل تفکیکی|Bölünmüş tünel|Раздельное туннелирование
Choose apps|انتخاب برنامه‌ها|Uygulama seç|Выбор приложений
Save|ذخیره|Kaydet|Сохранить
Data usage: loading…|حجم مصرفی: در حال دریافت…|Veri kullanımı yükleniyor…|Трафик: загрузка…
Protocol|پروتکل|Protokol|Протокол
Obfuscation (HTTP/3)|مبهم‌سازی (HTTP/3)|Gizleme (HTTP/3)|Обфускация (HTTP/3)
Scan|اسکن|Tarama|Сканирование
Auto|خودکار|Otomatik|Авто
App|برنامه|Uygulama|Приложение
Language|زبان|Dil|Язык
Theme|پوسته|Tema|Тема
Dark|تیره|Koyu|Тёмная
Light|روشن|Açık|Светлая
""".trim().lines().map { it.split("|") }.associateBy { it[0] }

fun Context.tr(s: String): String {
    val i = listOf("fa", "tr", "ru").indexOf(lang())
    return if (i < 0) s else table[s]?.get(i + 1) ?: s
}
