# إغاثة — Android (WebView shell)

تطبيق طوارئ تجريبي: `com.eslam.eghatha`، الإصدار 1.0.0، يفتح
https://eghatha-app.pages.dev/ مباشرة بدون Splash/شاشة فارغة.

- Java بدون Gradle: `bash build.sh` (JDK 17 + Android SDK في
  `$ANDROID_HOME` أو `~/android-sdk`) → `Eghatha.apk`.
- صلاحيات: INTERNET + ACCESS_FINE/COARSE_LOCATION (طلب runtime عند الفتح
  وGeolocation permission للصفحة).
- روابط `tel:`/`sms:`/`geo:` والخرائط الخارجية (Google Maps/OSM/Waze)
  وواتساب/تيليجرام تفتح خارجياً؛ باقي الويب داخل الـWebView.
- شريط إصدار أسفل «إغاثة v1.0.0» (الضغط عليه فحص تحديث يدوي).
- تحديث إجباري: فحص `eslamfifty40-byte/Eghatha` releases/latest عند الفتح؛
  نسخة أحدث = حوار إجباري ينزّل الـAPK داخل التطبيق ثم يفتح المثبّت،
  نفس النسخة = لا شيء يظهر.
- الأيقونة مولّدة برمجياً: `python3 make_icon.py` (PIL).
- CI: `.github/workflows/build-apk.yml` في جذر الريبو؛ tag `v*` يرفق
  الـAPK بالـRelease.

⚠️ حد التوقيع: بدون secret كل بناء CI يولّد keystore جديداً، فالتثبيت فوق
النسخة القديمة قد يفشل لاختلاف التوقيع (إلغاء تثبيت أولاً). الحل الدائم:
keystore واحد base64 في GitHub secret — لا يوضع مفتاح خاص في ريبو public.
