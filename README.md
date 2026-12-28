# KaliLauncher (PRoot + Shizuku)

یک پروژه آماده اندروید (Kotlin + Jetpack Compose + Material 3) برای اجرای **Kali Linux Rootless** روی گوشی اندرویدی بدون روت، با پشتیبانی از **Shizuku** برای غیرفعال کردن محدودیت `Phantom Process Killer` در اندروید ۱۲ به بالا.

## امکانات موجود در پروژه
- **اتصال به Shizuku (`ShizukuHelper.kt`):** بررسی وضعیت، درخواست مجوز و اجرای دستورات `device_config` برای جلوگیری از بسته شدن پروسس‌های کالی در پس‌زمینه.
- **اکسترکت فایل‌های rootfs (`RootfsExtractor.kt`):** انتخاب فایل `.tar.xz` / `.tar.gz` / `.tar` با Storage Access Framework و استخراج با حفظ symlinkها و دسترسی‌های اجرایی.
- **اجرای کالی با PRoot (`ProotRunner.kt`):** اجرای شل `/bin/bash` با `--link2symlink`، تنظیم DNS پیش‌فرض و مانت اختیاری `/sdcard`.
- **ترمینال داخلی ساده (`MainActivity.kt`):** نمایش زنده خروجی دستورات و ارسال دستور به سشن کالی.

## دو قدم برای گرفتن خروجی APK در Android Studio
1. **افزودن باینری `proot` (معماری ARM64):**
   فایل اجرایی `proot` سازگار با اندروید ARM64 را داخل مسیر زیر قرار دهید و نامش را به `libproot.so` تغییر دهید:
   ```
   app/src/main/jniLibs/arm64-v8a/libproot.so
   ```
   (این کار باعث می‌شود اندروید آن را در پوشه اجرایی `nativeLibraryDir` قرار دهد و محدودیت اجرای فایل در اندروید ۱۰ به بالا را دور بزند.)
2. **باز کردن و بیلد پروژه:**
   پوشه `KaliLauncher` را در Android Studio باز کنید، Sync Gradle را بزنید و خروجی APK بگیرید.

## دریافت فایل rootfs کالی لینوکس
فایل رسمی `rootfs` نسخه **ARM64** کالی (Kali NetHunter Rootless) را دانلود کنید و از داخل اپ با دکمه **Import rootfs** انتخاب کنید.

> نکته: اگر فایل `.tar.xz` را از منابع رسمی می‌گیرید، حتماً نسخه `arm64` متناسب با پردازنده گوشی را انتخاب کنید.

## بیلد گرفتن از روی گوشی با GitHub Actions
1. پوشه `KaliLauncher` (شامل پوشه مخفی `.github`) را داخل یک مخزن جدید (Repository) در گیت‌هاب آپلود کن.
2. (اختیاری برای اجرای کالی، الزامی برای اجرا نه برای بیلد) فایل `libproot.so` معماری ARM64 را داخل `app/src/main/jniLibs/arm64-v8a/` آپلود کن.
3. از تب **Actions** در گیت‌هاب روی **Build Debug APK** بزن و گزینه **Run workflow** را انتخاب کن (با هر Push روی `main`/`master` هم خودکار اجرا می‌شود).
4. پس از اتمام، از بخش **Artifacts** فایل `KaliLauncher-debug-apk` را دانلود و روی گوشی نصب کن.
