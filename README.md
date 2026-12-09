<div align="center">

# 🏆 WiNNER TChat

**پیام‌رسان ترمینالی برای گفتگوی خصوصی و گروهی، با پنل مدیریت**

</div>

> **وضعیت: نمونهٔ آزمایشی و در حال توسعه**
> این پروژه هنوز ممیزی امنیتی مستقل و زیرساخت عمومی پایدار ندارد؛ برای گفتگوهای حساس یا انتشار عمومی آماده نیست.

## مدل حریم خصوصی — حتماً بخوانید

در نسخهٔ نظارت مدیریتی، پیام‌ها به‌صورت متن به سرور ارسال و در پایگاه داده ذخیره می‌شوند. مدیران دارای دسترسی می‌توانند محتوای گفتگوهای خصوصی و گروهی را مشاهده کنند. بنابراین این نسخه **رمزنگاری سرتاسری (E2EE) ندارد** و نباید به‌عنوان پیام‌رسان محرمانه از دید مدیر معرفی شود. کاربران پیش از تکمیل ورود باید این موضوع را صریحاً بپذیرند.

## کلاینت ترمینالی

- اجرای کلاینت از طریق Termux یا Python در ترمینال دسکتاپ
- نام نمایشی یکتا برای هر کاربر
- اتاق‌های خصوصی و گروهی با کد دعوت یک‌بارمصرف
- پیام زنده و تاریخچهٔ ذخیره‌شده
- پنل مدیریت برای مشاهدهٔ کاربران، گفتگوها و پیام‌ها؛ اخراج، مسدودسازی و ثبت گزارش اقدامات مدیر

### نصب در Termux

~~~bash
pkg install -y curl && curl -fsSL https://raw.githubusercontent.com/Amirngoygol0000/WiNNER-TChat/main/scripts/install-termux.sh | bash
tchat
~~~

### اجرا در Windows / Linux با Python

~~~bash
python -m pip install -r requirements-termux.txt
python -m client.termux
~~~

برای ورود، آدرس HTTPS سرور لازم است. نصب کلاینت به‌تنهایی سرور عمومی ایجاد نمی‌کند؛ سرور باید جداگانه روی میزبان همیشه‌روشن راه‌اندازی شده باشد.

## پنل مدیریت

پس از ورود، گزینهٔ `7` پنل مدیریت را باز می‌کند. مدیر اولیه باید با `ADMIN_BOOTSTRAP_TOKEN` که فقط در محیط امن سرور تنظیم شده، دسترسی را یک‌بار فعال کند. راهنمای کامل در [ADMIN-MODE.md](docs/ADMIN-MODE.md) است. هرگز کلید راه‌اندازی مدیر را در مخزن یا برای کاربران ارسال نکنید.

## محدودیت‌های فعلی

- نسخهٔ ترمینالی جدید از پروتکل متن آشکار استفاده می‌کند؛ کلاینت‌های قدیمی Android و کلاینت‌های رمزنگاری‌شدهٔ قبلی با این سرور سازگار نیستند.
- حضور کاربران در حافظهٔ یک پردازه نگهداری می‌شود؛ برای MVP فقط یک worker سرور اجرا کنید.
- سیاست حذف خودکار پیام‌ها هنوز وجود ندارد؛ پیام‌های حذف‌شده از تاریخچهٔ عادی پنهان می‌شوند، اما نسخهٔ اصلی ممکن است در پایگاه داده باقی بماند.
- محدودیت نرخ، گزارش تخلف، صف پیام آفلاین، اعلان‌ها و تماس صوتی کامل نشده‌اند.
- قبل از استفادهٔ عمومی، سیاست نگهداری داده، امنیت پشتیبان‌ها، دسترسی مدیر و پاسخ به رخداد باید بازبینی شوند.

## مستندات

- [مدل نظارت مدیر و راه‌اندازی اولیه](docs/ADMIN-MODE.md)
- [وضعیت امنیتی](SECURITY.md)
- [استقرار Linux](deploy/ORACLE_FREE_VM.md)

## دستیار هوش مصنوعی (/ai)

- از منوی اصلی گزینهٔ `8` یا دستور `/ai` را انتخاب کنید.
- سرور از OpenRouter Chat Completions استفاده می‌کند؛ مدل پیش‌فرض `openrouter/free` است و با `OPENROUTER_MODEL` قابل تغییر است.
- کلید مشترک فقط در متغیر محیطی سرور با نام `OPENROUTER_API_KEY` قرار می‌گیرد؛ هرگز آن را در کلاینت، ترمینال عمومی یا GitHub قرار ندهید.
- محدودیت پیش‌فرض هر حساب: ۱۰ درخواست در دقیقه و ۸۰ درخواست در روز. برای کنترل هزینه، روی کلید OpenRouter سقف مصرف تنظیم کنید.
- پیام‌های AI برای تولید پاسخ به OpenRouter فرستاده می‌شوند؛ WiNNER TChat تاریخچهٔ AI را در پایگاه دادهٔ خود ذخیره نمی‌کند و تاریخچهٔ نشست فقط در حافظهٔ کلاینت است.
- کاربران نباید اطلاعات حساس را در گفتگو با AI وارد کنند.

### تنظیم کلید در میزبان Termux

پس از ساخت یک کلید تازه در OpenRouter، در Termux این کد را اجرا کنید. کلید هنگام ورود نمایش داده نمی‌شود و در تاریخچهٔ دستورات قرار نمی‌گیرد:

~~~bash
python - <<'PY'
from pathlib import Path
import getpass, os
p = Path.home() / ".config/winner-tchat/server.env"
p.parent.mkdir(parents=True, exist_ok=True)
key = getpass.getpass("OpenRouter API key: ").strip()
if not key:
    raise SystemExit("No key entered")
lines = p.read_text().splitlines() if p.exists() else []
lines = [line for line in lines if not line.startswith("OPENROUTER_API_KEY=")]
lines.append("OPENROUTER_API_KEY=" + key)
p.write_text("\n".join(lines) + "\n")
os.chmod(p, 0o600)
print("OpenRouter key saved privately.")
PY
tchat-host restart
~~~


## WINNER AI — private admin dashboard

The WINNER AI backend now includes a private owner-only web console at `/admin`. Configure the server-only secrets described in [the admin panel guide](docs/WINNER-AI-ADMIN-PANEL.md) before deployment. Never place admin passwords or shared provider API keys in the public APK or repository.
