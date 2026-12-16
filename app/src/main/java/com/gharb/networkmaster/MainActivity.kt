package com.gharb.networkmaster

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var infoText: TextView
    private lateinit var permissionText: TextView
    private val teal = Color.rgb(14, 159, 138)
    private val dark = Color.rgb(9, 45, 58)
    private val ink = Color.rgb(28, 43, 52)
    private val muted = Color.rgb(95, 112, 120)

    data class Mode(val name: String, val detail: String)
    private val modes = listOf(
        Mode("GSM Only", "2G فقط"), Mode("GSM / WCDMA", "2G + 3G"),
        Mode("WCDMA Only", "3G فقط"), Mode("CDMA / EVDO", "شبكات CDMA القديمة"),
        Mode("LTE Only", "4G فقط"), Mode("LTE / WCDMA / GSM", "2G + 3G + 4G"),
        Mode("NR Only", "5G فقط"), Mode("NR / LTE", "5G + 4G"),
        Mode("NR / LTE / WCDMA", "5G + 4G + 3G"), Mode("Global / Auto", "اختيار تلقائي")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        requestPhonePermissionIfNeeded()
        refreshInfo()
    }

    override fun onResume() {
        super.onResume()
        if (::infoText.isInitialized) refreshInfo()
    }

    private fun buildUi() {
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
            setBackgroundColor(Color.rgb(245, 248, 249))
        }
        scroll.addView(root)
        setContentView(scroll)

        val header = TextView(this).apply {
            text = "NETWORK MODE MASTER\nمدير أوضاع الشبكة"
            textSize = 23f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(24), dp(16), dp(24))
            setBackgroundColor(dark)
            typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(header, matchWrap())
        addText("إدارة وفحص الشبكات الخلوية", 16f, ink, true, 18)
        addText("يعمل محلياً دون اتصال بالإنترنت • Android 5 إلى 17", 13f, muted, false, 8)

        addSection("معلومات الجهاز والشبكة")
        infoText = addPanel("جارٍ قراءة معلومات الهاتف...")
        permissionText = addPanel("حالة الصلاحيات: جارٍ الفحص")
        addButton("تحديث معلومات الشبكة", teal) { refreshInfo() }
        addButton("طلب صلاحية معلومات الهاتف", dark) { requestPhonePermissionIfNeeded(force = true) }

        addSection("أوضاع الشبكة المتاحة حسب الجهاز")
        addText("اختر الوضع المطلوب لفتح شاشة معلومات الراديو/اختيار نوع الشبكة المخفية إذا كانت الشركة المصنّعة تسمح بها. في هذه الشاشة اختر Preferred network type يدوياً. بعض الهواتف لا تعرضها للتطبيقات الخارجية، وعندها نفتح إعدادات الشبكة المعتادة.", 13f, muted, false, 10)
        modes.forEach { mode ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(9), dp(12), dp(9))
                setBackgroundColor(Color.WHITE)
            }
            val label = TextView(this).apply {
                text = "${mode.name}\n${mode.detail}"
                textSize = 15f
                setTextColor(ink)
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(label)
            val button = Button(this).apply {
                text = "اختيار"
                textSize = 12f
                setOnClickListener { openNetworkSettings(mode.name) }
            }
            row.addView(button)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = dp(7)
            root.addView(row, lp)
        }

        addSection("أدوات النظام")
        addButton("فتح إعدادات الشبكة والشرائح", teal) { openNetworkSettings("عام") }
        addButton("فتح معلومات التطبيق والصلاحيات", dark) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        addText("ملاحظات التوافق", 16f, ink, true, 8)
        addText("• الحد الأدنى Android 5.0 (API 21).\n• قراءة نوع الشبكة تعتمد على دعم الجهاز وإصدار النظام.\n• 5G NR يحتاج مودماً وشريحة وشبكة تدعمه.\n• CDMA/EVDO قد لا يكون موجوداً في الهواتف الحديثة.\n• UMTS هو الاسم التقني المستخدم لشبكات 3G من عائلة WCDMA.\n• لا توجد صلاحية عادية تسمح للتطبيق بتغيير preferred network type على كل الأجهزة.", 13f, muted, false, 12)
        addText("Network Mode Master • Gharb Labs", 12f, muted, false, 22)
    }

    private fun refreshInfo() {
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val permission = Build.VERSION.SDK_INT < 23 ||
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        val version = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        val network = if (permission) runCatching { networkName(if (Build.VERSION.SDK_INT >= 24) tm.dataNetworkType else tm.networkType) }.getOrDefault("غير متاح") else "يتطلب إذن قراءة حالة الهاتف"
        val operator = if (permission) runCatching { tm.networkOperatorName.ifBlank { "غير معروف" } }.getOrDefault("غير متاح") else "مقيد بالصلاحية"
        val sim = if (permission) runCatching { simStateName(tm.simState) }.getOrDefault("غير متاح") else "مقيد بالصلاحية"
        val phone = if (packageManager.hasSystemFeature("android.hardware.telephony")) "يدعم الاتصال الخلوي" else "لا توجد ميزة اتصال خلوي معلنة"
        infoText.text = "إصدار النظام: $version\nالشركة المصنّعة: ${Build.MANUFACTURER}\nالجهاز: ${Build.MODEL}\nحالة الاتصال: $phone\nنوع شبكة البيانات: $network\nمشغل الشبكة: $operator\nحالة SIM: $sim"
        permissionText.text = "READ_PHONE_STATE: ${if (permission) "ممنوحة" else "غير ممنوحة"}\nالروت: لا يتم افتراض وجوده أو استخدامه\nتغيير وضع الشبكة مباشرة: يعتمد على صلاحيات النظام والشركة المصنّعة"
    }

    private fun requestPhonePermissionIfNeeded(force: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 23 &&
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 44)
        } else if (force) {
            Toast.makeText(this, "الصلاحية ممنوحة بالفعل أو غير مطلوبة", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 44) {
            refreshInfo()
            Toast.makeText(this, if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) "تم منح الصلاحية" else "لم يتم منح الصلاحية", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openNetworkSettings(mode: String) {
        // Many Play Store network-mode utilities do not change the modem directly:
        // they launch the manufacturer's hidden RadioInfo/testing screen when exported.
        val hiddenScreens = listOf(
            Intent(Intent.ACTION_MAIN).setClassName("com.android.settings", "com.android.settings.RadioInfo"),
            Intent(Intent.ACTION_MAIN).setClassName("com.android.phone", "com.android.phone.settings.RadioInfo"),
            Intent(Intent.ACTION_MAIN).setClassName("com.android.settings", "com.android.settings.TestingSettings")
        )
        for (candidate in hiddenScreens) {
            try {
                candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(candidate)
                Toast.makeText(this, "اختر Preferred network type ثم حدد $mode", Toast.LENGTH_LONG).show()
                return
            } catch (_: Exception) {
                // The activity may be absent or protected on this manufacturer.
            }
        }

        val fallbacks = listOf(
            Intent("android.settings.NETWORK_OPERATOR_SETTINGS"),
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (candidate in fallbacks) {
            try {
                if (candidate.resolveActivity(packageManager) != null) {
                    startActivity(candidate)
                    Toast.makeText(this, "لم يسمح الهاتف بفتح القائمة المتقدمة. ابحث عن نوع الشبكة المفضل واختر $mode إذا كان متاحاً.", Toast.LENGTH_LONG).show()
                    return
                }
            } catch (_: Exception) {
                // Try the next system settings screen.
            }
        }
        Toast.makeText(this, "إعدادات الشبكة غير متاحة على هذا الجهاز", Toast.LENGTH_LONG).show()
    }

    private fun networkName(type: Int): String = when (type) {
        TelephonyManager.NETWORK_TYPE_UNKNOWN -> "غير معروف"
        TelephonyManager.NETWORK_TYPE_GPRS, TelephonyManager.NETWORK_TYPE_EDGE,
        TelephonyManager.NETWORK_TYPE_CDMA, TelephonyManager.NETWORK_TYPE_1xRTT,
        TelephonyManager.NETWORK_TYPE_IDEN -> "2G / قديم"
        TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_EVDO_0,
        TelephonyManager.NETWORK_TYPE_EVDO_A, TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA, TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_EVDO_B, TelephonyManager.NETWORK_TYPE_EHRPD,
        TelephonyManager.NETWORK_TYPE_HSPAP -> "3G / WCDMA أو CDMA"
        TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
        else -> if (Build.VERSION.SDK_INT >= 29 && type == TelephonyManager.NETWORK_TYPE_NR) "5G NR" else "نوع شبكة آخر (الرمز $type)"
    }

    private fun simStateName(state: Int): String = when (state) {
        TelephonyManager.SIM_STATE_READY -> "جاهزة"
        TelephonyManager.SIM_STATE_ABSENT -> "غير موجودة"
        TelephonyManager.SIM_STATE_PIN_REQUIRED -> "تتطلب PIN"
        TelephonyManager.SIM_STATE_PUK_REQUIRED -> "تتطلب PUK"
        TelephonyManager.SIM_STATE_NETWORK_LOCKED -> "مقفلة على الشبكة"
        else -> "غير معروفة ($state)"
    }

    private fun addSection(title: String) { addText(title, 18f, dark, true, 16) }

    private fun addText(value: String, size: Float, color: Int, bold: Boolean, top: Int) {
        val v = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            gravity = Gravity.RIGHT
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setPadding(dp(2), dp(top), dp(2), dp(8))
        }
        root.addView(v, matchWrap())
    }

    private fun addPanel(value: String): TextView {
        val v = TextView(this).apply {
            text = value
            textSize = 14f
            setTextColor(ink)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(Color.WHITE)
            gravity = Gravity.RIGHT
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(8)
        root.addView(v, lp)
        return v
    }

    private fun addButton(label: String, color: Int, action: () -> Unit) {
        val b = Button(this).apply {
            text = label
            textSize = 14f
            setTextColor(Color.WHITE)
            setBackgroundColor(color)
            setOnClickListener { action() }
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
        lp.bottomMargin = dp(8)
        root.addView(b, lp)
    }

    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}