package app.flickvpn

import android.content.Context
import java.util.Locale

fun Context.lang(): String = getSharedPreferences("ui", Context.MODE_PRIVATE).getString("lang", "")!!
    .ifEmpty { Locale.getDefault().language }

private val table = """
Firefox account and servers|حساب و سرورهای Firefox|Firefox hesabı ve sunucular|Аккаунт и серверы Firefox|Firefox 账户与服务器
Suggested names|نام‌های پیشنهادی|Önerilen adlar|Предлагаемые имена|推荐名称
Choose server|انتخاب سرور|Sunucu seç|Выбрать сервер|选择服务器
Region|منطقه|Bölge|Регион|地区
Bridge|پل (Bridge)|Köprü|Мост|网桥
None|هیچ|Yok|Нет|无
Custom bridges (split with ;)|پل‌های دلخواه (با ; جدا کنید)|Özel köprüler (; ile ayırın)|Свои мосты (через ;)|自定义网桥（用 ; 分隔）
About|درباره ما|Hakkında|О программе|关于
Project on GitHub|پروژه در گیت‌هاب|GitHub projesi|Проект на GitHub|GitHub 项目
Get updates|دریافت به‌روزرسانی|Güncellemeleri al|Получить обновления|获取更新
Testing servers…|در حال تست سرورها…|Sunucular test ediliyor…|Проверка серверов…|正在测试服务器…
No server answered.|هیچ سروری پاسخ نداد.|Hiçbir sunucu yanıt vermedi.|Ни один сервер не ответил.|没有服务器响应。
Subscription link|لینک اشتراک|Abonelik bağlantısı|Ссылка подписки|订阅链接
Sign in to your Firefox account first.|ابتدا وارد حساب Firefox شوید.|Önce Firefox hesabınıza giriş yapın.|Сначала войдите в аккаунт Firefox.|请先登录 Firefox 账户。
Settings|تنظیمات|Ayarlar|Настройки|设置
Back|بازگشت|Geri|Назад|返回
Cancel|انصراف|İptal|Отмена|取消
Sign in|ورود|Giriş yap|Войти|登录
Sign out|خروج از حساب|Çıkış yap|Выйти|退出登录
Use your Windscribe account.|با حساب Windscribe وارد شوید.|Windscribe hesabınızı kullanın.|Используйте аккаунт Windscribe.|使用 Windscribe 账户登录。
Username|نام کاربری|Kullanıcı adı|Имя пользователя|用户名
Password|رمز عبور|Parola|Пароль|密码
2FA code (if you use it)|کد دومرحله‌ای (اگر دارید)|2FA kodu (varsa)|Код 2FA (если есть)|两步验证码（如已启用）
Your password goes only to Windscribe.|رمز شما فقط به Windscribe فرستاده می‌شود.|Parolanız yalnızca Windscribe'a gider.|Пароль отправляется только в Windscribe.|密码仅发送给 Windscribe。
Protected|محافظت‌شده|Korunuyor|Защищено|已保护
Not Connected|متصل نیست|Bağlı değil|Не подключено|未连接
Connect|اتصال|Bağlan|Подключить|连接
Pick a server and connect through Windscribe.|سرور را انتخاب کنید و وصل شوید.|Bir sunucu seçip bağlanın.|Выберите сервер и подключитесь.|选择服务器并连接。
Cloudflare WARP, no account needed.|Cloudflare WARP، بدون حساب.|Cloudflare WARP, hesap gerekmez.|Cloudflare WARP, аккаунт не нужен.|Cloudflare WARP，无需账户。
Finding a gateway. This can take a minute.|در حال یافتن مسیر، کمی صبر کنید.|Ağ geçidi aranıyor, bekleyin.|Поиск шлюза, подождите.|正在寻找网关，请稍候。
Servers|سرورها|Sunucular|Серверы|服务器
Type to find a country or city|جستجوی کشور یا شهر|Ülke veya şehir ara|Поиск страны или города|搜索国家或城市
Loading servers…|در حال دریافت سرورها…|Sunucular yükleniyor…|Загрузка серверов…|正在加载服务器…
Accounts|حساب‌ها|Hesaplar|Аккаунты|账户
Add account|افزودن حساب|Hesap ekle|Добавить аккаунт|添加账户
Close|بستن|Kapat|Закрыть|关闭
Split tunneling|تونل تفکیکی|Bölünmüş tünel|Раздельное туннелирование|分应用代理
Choose apps|انتخاب برنامه‌ها|Uygulama seç|Выбор приложений|选择应用
Save|ذخیره|Kaydet|Сохранить|保存
Data usage: loading…|حجم مصرفی: در حال دریافت…|Veri kullanımı yükleniyor…|Трафик: загрузка…|流量：加载中…
Protocol|پروتکل|Protokol|Протокол|协议
Obfuscation (HTTP/3)|مبهم‌سازی (HTTP/3)|Gizleme (HTTP/3)|Обфускация (HTTP/3)|Obfuscation (HTTP/3)
Scan|اسکن|Tarama|Сканирование|扫描
Auto|خودکار|Otomatik|Авто|自动
App|برنامه|Uygulama|Приложение|应用
Language|زبان|Dil|Язык|语言
Theme|پوسته|Tema|Тема|主题
Dark|تیره|Koyu|Тёмная|深色
Light|روشن|Açık|Светлая|浅色
Sign in to your account first.|ابتدا باید وارد حساب شوید.|Önce hesabınıza giriş yapın.|Сначала войдите в аккаунт.|请先登录账户。
""".trim().lines().map { it.split("|") }.associateBy { it[0] }

fun Context.tr(s: String): String {
    val i = listOf("fa", "tr", "ru", "zh").indexOf(lang())
    return if (i < 0) s else table[s]?.get(i + 1) ?: s
}
