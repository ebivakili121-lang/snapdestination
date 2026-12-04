
package com.example.snapscanner

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val bikerPackage = "com.snappbox.bikerapp"

    private lateinit var page: LinearLayout
    private lateinit var status: TextView
    private lateinit var countText: TextView

    private var previewView: PreviewView? = null
    private var lastBarcode = ""
    private var lastUpdateTime = 0L
    private var cameraStarted = false

    private val prefs by lazy {
        getSharedPreferences(
            SnapAccessibilityService.PREFS,
            MODE_PRIVATE
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        BarcodeStore.initialize(this)

        prefs.edit()
            .putBoolean(SnapAccessibilityService.KEY_CAPTURE, false)
            .apply()

        showHome()
    }

    override fun onResume() {
        super.onResume()

        if (::page.isInitialized && previewView == null) {
            updateCount()
        }
    }

    private fun showHome(message: String? = null) {
        previewView = null
        cameraStarted = false

        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
        }

        val title = TextView(this).apply {
            text = "اسکن و شماره‌گذاری بسته‌ها"
            textSize = 24f
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }

        status = TextView(this).apply {
            textSize = 16f
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            text = message ?: "ابتدا وارد فهرست بسته‌های اسنپ‌باکس شوید."
            setPadding(0, 24, 0, 16)
            setTextColor(Color.BLACK)
        }

        countText = TextView(this).apply {
            textSize = 18f
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }

        page.addView(title, matchWrap())
        page.addView(status, matchWrap())
        page.addView(countText, matchWrap())

        addButton("۱) فعال‌سازی تنظیمات دسترسی") {
            startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            )
        }

        addButton("۲) ورود به Snapp Box Biker") {
            openBiker()
        }

        addButton("۳) شروع ثبت بارکدها") {
            startCapture()
        }

        addButton("۴) اتمام اسکن فهرست") {
            stopCapture()
        }

        addButton("شروع اسکن بارکد بسته") {
            prefs.edit()
                .putBoolean(SnapAccessibilityService.KEY_CAPTURE, false)
                .apply()

            showCamera()
        }

        addButton("گزارش بسته‌های اسکن‌نشده") {
            showUnscannedReport()
        }

        addButton("شروع مجدد (پاک کردن اطلاعات قبلی)") {
            confirmRestart()
        }

        updateCount()
        setContentView(page)
    }

    private fun openBiker() {
        val launchIntent =
            packageManager.getLaunchIntentForPackage(bikerPackage)

        if (launchIntent == null) {
            status.text = "برنامه Snapp Box Biker پیدا نشد."
            return
        }

        try {
            startActivity(launchIntent)
            status.text = "اسنپ‌باکس باز شد. وارد لیست اقلام شوید."
        } catch (_: Exception) {
            status.text = "باز کردن اسنپ‌باکس ناموفق بود."
        }
    }

    private fun startCapture() {
        if (!isAccessibilityEnabled()) {
            status.text = "ابتدا دسترسی دسترس‌پذیری را فعال کنید."
            return
        }

        if (BarcodeStore.count() >= SnapAccessibilityService.MAX_PACKAGES) {
            status.text = "ظرفیت ۴۰ بسته تکمیل شده است."
            return
        }

        prefs.edit()
            .putBoolean(SnapAccessibilityService.KEY_CAPTURE, true)
            .apply()

        status.text =
            "ثبت فعال شد. به فهرست Snapp Box Biker برگردید و اسکرول کنید."

        updateCount()
    }

    private fun stopCapture() {
        prefs.edit()
            .putBoolean(SnapAccessibilityService.KEY_CAPTURE, false)
            .apply()

        showHome("ثبت بارکدها متوقف شد.")
    }

    private fun confirmRestart() {
        AlertDialog.Builder(this)
            .setTitle("شروع مجدد")
            .setMessage(
                "تمام بارکدها، شماره مقصدها و وضعیت اسکن دوره قبلی پاک می‌شوند. ادامه می‌دهید؟"
            )
            .setNegativeButton("انصراف", null)
            .setPositiveButton("بله، شروع مجدد") { _, _ ->

                prefs.edit()
                    .putBoolean(SnapAccessibilityService.KEY_CAPTURE, false)
                    .apply()

                BarcodeStore.clearAll()

                lastBarcode = ""
                lastUpdateTime = 0L

                showHome(
                    "اطلاعات قبلی پاک شد. آماده شروع دوره جدید هستید."
                )
            }
            .show()
    }

    private fun isAccessibilityEnabled(): Boolean {
        val manager =
            getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager

        val expected =
            ComponentName(this, SnapAccessibilityService::class.java)

        return manager.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_ALL_MASK
        ).any {
            it.resolveInfo.serviceInfo.let { info ->
                info.packageName == expected.packageName &&
                    info.name == expected.className
            }
        }
    }

    private fun addButton(
        label: String,
        action: () -> Unit
    ) {
        val button = Button(this).apply {
            text = label
            textSize = 16f
            setOnClickListener { action() }
        }

        page.addView(button, matchWrap())
    }

    private fun matchWrap() =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = 12
        }

    private fun updateCount() {
        if (::countText.isInitialized) {
            countText.text =
                "تعداد بسته‌های ثبت‌شده: ${BarcodeStore.count()} از ${SnapAccessibilityService.MAX_PACKAGES}"
        }
    }

    private fun showUnscannedReport() {
        val packages = BarcodeStore.getUnscanned()

        val reportLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        reportLayout.addView(
            TextView(this).apply {
                text = "گزارش بسته‌های اسکن‌نشده"
                textSize = 22f
                setTextColor(Color.BLACK)
                setPadding(0, 8, 0, 20)
            },
            matchWrap()
        )

        reportLayout.addView(
            TextView(this).apply {
                text = "تعداد بسته‌های اسکن‌نشده: ${packages.size}"
                textSize = 18f
                setTextColor(Color.RED)
                setPadding(0, 8, 0, 20)
            },
            matchWrap()
        )

        if (packages.isEmpty()) {
            reportLayout.addView(
                TextView(this).apply {
                    text = "همه بسته‌ها اسکن شده‌اند."
                    textSize = 18f
                    setTextColor(Color.rgb(0, 150, 0))
                },
                matchWrap()
            )
        } else {
            for (item in packages) {
                reportLayout.addView(
                    TextView(this).apply {
                        text = "مقصد ${item.destination}  |  ${item.barcode}"
                        textSize = 17f
                        setTextColor(Color.RED)
                        setPadding(0, 12, 0, 12)
                    },
                    matchWrap()
                )
            }
        }

        reportLayout.addView(
            Button(this).apply {
                text = "بازگشت به صفحه اصلی"
                setOnClickListener {
                    showHome()
                }
            },
            matchWrap()
        )

        val scrollView = ScrollView(this).apply {
            addView(reportLayout)
        }

        setContentView(scrollView)
    }

    private fun showCamera() {
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 24, 16, 16)
        }

        status = TextView(this).apply {
            text = "بارکد بسته را مقابل دوربین بگیرید"
            textSize = 26f
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setPadding(8, 16, 8, 16)
            setTextColor(Color.BLACK)
        }

        page.addView(status, matchWrap())

        val preview = PreviewView(this)
        previewView = preview

        page.addView(
            preview,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        page.addView(
            Button(this).apply {
                text = "بازگشت"
                setOnClickListener {
                    showHome()
                }
            },
            matchWrap()
        )

        setContentView(page)

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.CAMERA),
                100
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (
            requestCode == 100 &&
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else if (requestCode == 100) {
            status.text = "برای اسکن بسته‌ها اجازه دوربین لازم است."
            status.setTextColor(Color.RED)
        }
    }

    private fun startCamera() {
        if (cameraStarted) return
        cameraStarted = true

        val previewTarget = previewView ?: return
        val future = ProcessCameraProvider.getInstance(this)

        future.addListener({

            val provider = future.get()

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewTarget.surfaceProvider
            }

            val scanner = BarcodeScanning.getClient()

            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(
                    ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
                )
                .build()

            analysis.setAnalyzer(cameraExecutor) { proxy ->

                val media = proxy.image

                if (media == null) {
                    proxy.close()
                    return@setAnalyzer
                }

                scanner.process(
                    InputImage.fromMediaImage(
                        media,
                        proxy.imageInfo.rotationDegrees
                    )
                )
                    .addOnSuccessListener { codes ->

                        val code = codes.firstOrNull()?.rawValue

                        if (!code.isNullOrBlank()) {

                            val now = System.currentTimeMillis()

                            if (
                                code != lastBarcode ||
                                now - lastUpdateTime > 1500
                            ) {
                                lastBarcode = code
                                lastUpdateTime = now

                                val normalizedCode =
                                    BarcodeStore.normalize(code)

                                val destination =
                                    BarcodeStore.getDestination(normalizedCode)

                                if (destination != null) {
                                    BarcodeStore.markScanned(normalizedCode)
                                }

                                runOnUiThread {

                                    if (destination != null) {
                                        status.text =
                                            "مقصد شماره $destination"

                                        status.setTextColor(
                                            Color.rgb(0, 150, 0)
                                        )
                                    } else {
                                        status.text =
                                            "این بسته ثبت نشده است\nشناسه: $normalizedCode"

                                        status.setTextColor(Color.RED)
                                    }
                                }
                            }
                        }
                    }
                    .addOnFailureListener {
                        runOnUiThread {
                            status.text = "خطا در خواندن بارکد"
                            status.setTextColor(Color.RED)
                        }
                    }
                    .addOnCompleteListener {
                        proxy.close()
                    }
            }

            try {
                provider.unbindAll()

                provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )

            } catch (_: Exception) {
                status.text = "راه‌اندازی دوربین ناموفق بود."
                status.setTextColor(Color.RED)
            }

        }, ContextCompat.getMainExecutor(this))
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }
}
