
package com.example.snapscanner

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class SnapAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        BarcodeStore.initialize(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val captureEnabled = getSharedPreferences(
            PREFS,
            MODE_PRIVATE
        ).getBoolean(KEY_CAPTURE, false)

        if (!captureEnabled) return

        // فقط رویدادهای Snapp Box Biker
        if (event.packageName?.toString() != SNAPPBOX_PACKAGE) return

        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) return

        val root = rootInActiveWindow ?: return

        if (root.packageName?.toString() != SNAPPBOX_PACKAGE) {
            return
        }

        val found = mutableListOf<Pair<Int, String>>()

        readNodes(root, found)

        // مرتب‌سازی از بالای صفحه به پایین صفحه
        val ordered = found
            .distinctBy { it.second }
            .sortedBy { it.first }

        for ((_, barcode) in ordered) {

            // بارکد تکراری شماره قبلی خودش را حفظ می‌کند
            if (BarcodeStore.getDestination(barcode) != null) {
                continue
            }

            // حداکثر ۴۰ بسته
            if (BarcodeStore.count() >= MAX_PACKAGES) {
                getSharedPreferences(PREFS, MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_CAPTURE, false)
                    .apply()
                break
            }

            BarcodeStore.assign(barcode)
        }

        if (BarcodeStore.count() >= MAX_PACKAGES) {
            getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_CAPTURE, false)
                .apply()
        }
    }

    private fun readNodes(
        node: AccessibilityNodeInfo,
        result: MutableList<Pair<Int, String>>
    ) {
        val candidates = listOfNotNull(
            node.text?.toString(),
            node.contentDescription?.toString()
        )

        val bounds = Rect()
        node.getBoundsInScreen(bounds)

        if (bounds.height() > 0 && bounds.top >= 0) {
            for (candidate in candidates) {

                val normalized = BarcodeStore.normalize(candidate)

                // استخراج رشته‌های عددی ۸ تا ۲۰ رقمی
                val matches = Regex("[0-9]{8,20}")
                    .findAll(normalized)

                for (match in matches) {
                    result.add(bounds.top to match.value)
                }
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue

            try {
                readNodes(child, result)
            } finally {
                child.recycle()
            }
        }
    }

    override fun onInterrupt() = Unit

    companion object {
        const val SNAPPBOX_PACKAGE = "com.snappbox.bikerapp"

        const val PREFS = "snap_destination_settings"
        const val KEY_CAPTURE = "capture_enabled"

        const val MAX_PACKAGES = 40
    }
}
