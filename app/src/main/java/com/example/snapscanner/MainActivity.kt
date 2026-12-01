
package com.example.snapscanner

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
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
        getSharedPreferences(SnapAccessibilityService.PREFS, MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BarcodeStore.initialize(this)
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
            text = message ?: "برای شروع، اسنپ‌باکس رانندگان را باز کنید."
            setPadding(0, 24, 0, 16)
        }

        countText = TextView(this).apply {
            textSize = 18f
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }

        page.addView(title, matchWrap())
        page.addView(status, matchWrap())
        page.addView(countText, matchWrap())

        addButton("۱) تنظیمات دسترسی") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        addButton("۲) ورود به Snapp Box Biker") {
            openBiker()
        }

        addButton("۳) اتمام اسکن فهرست") {
            prefs.edit()
                .putBoolean(SnapAccessibilityService.KEY_CAPTURE, false)
                .apply()

            showHome("ثبت فهرست متوقف شد.")
        }

        addButton("شروع اسکن بارکد بسته") {
            prefs.edit()
                .putBoolean(SnapAccessibilityService.KEY_CAPTURE, false)
                .apply()

            showCamera()
        }

        updateCount()
        setContentView(page)
    }

    private fun openBiker() {
        // تا زمان اصلاح و محدودسازی سرویس، جمع‌آوری اطلاعات غیرفعال می‌ماند.
        prefs.edit()
            .putBoolean(SnapAccessibilityService.KEY_CAPTURE, false)
            .apply()

        val launchIntent =
            packageManager.getLaunchIntentForPackage(bikerPackage)

        if (launchIntent == null) {
            status.text =
                "برنامه Snapp Box Biker پیدا نشد. نصب بودن نسخه رانندگان را بررسی کنید."
            return
        }

        try {
            startActivity(launchIntent)
            status.text =
                "Snapp Box Biker باز شد. ثبت خودکار هنوز فعال نشده است."
        } catch (e: Exception) {
            status.text = "باز کردن Snapp Box Biker ناموفق بود."
        }
    }

    private fun addButton(label: String, action: () -> Unit) {
        val button = Button(this).apply {
            text = label
            textSize = 16f
            setOnClickListener { action() }
        }

        page.addView(button, matchWrap())
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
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

        val back = Button(this).apply {
            text = "بازگشت"
            setOnClickListener { showHome() }
        }

        page.addView(back, matchWrap())
        setContentView(page)

        if (ContextCompat.checkSelfPermission(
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

        if (requestCode == 100 &&
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else if (requestCode == 100) {
            status.text = "برای اسکن بسته‌ها اجازه دوربین لازم است."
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

                            if (code != lastBarcode ||
                                now - lastUpdateTime > 1500
                            ) {
                                lastBarcode = code
                                lastUpdateTime = now

                                val destination =
                                    BarcodeStore.getDestination(code)

                                runOnUiThread {
                                    status.text =
                                        destination?.let {
                                            "مقصد شماره $it"
                                        } ?: "این بارکد در فهرست ثبت نشده است"
                                }
                            }
                        }
                    }
                    .addOnFailureListener {
                        runOnUiThread {
                            status.text = "خطا در خواندن بارکد"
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
            }

        }, ContextCompat.getMainExecutor(this))
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }
}
