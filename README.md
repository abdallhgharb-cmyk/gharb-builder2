# Media Player Pro
مشغل وسائط Android باللغة العربية، مبني باستخدام Kotlin وJetpack Compose وAndroidX Media3.

## الميزات
- فهرسة ملفات الصوت والفيديو المتاحة عبر MediaStore.
- بحث وتصفية حسب النوع والاسم والمجلد.
- تشغيل الصوت والفيديو بواسطة ExoPlayer.
- خدمة MediaSession لتشغيل الوسائط في الخلفية وعناصر تحكم النظام.
- واجهة عربية داكنة بلمسات برتقالية.

## البناء
يتطلب JDK 17 وAndroid SDK 35 وGradle 8.9:
`gradle assembleDebug`

ملف APK الناتج: `app/build/outputs/apk/debug/app-debug.apk`.
