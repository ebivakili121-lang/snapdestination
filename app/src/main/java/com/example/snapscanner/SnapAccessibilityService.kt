package com.example.snapscanner

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class SnapAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        BarcodeStore.initialize(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (!getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_CAPTURE, false)) return
        if (event.packageName?.toString() != SNAPPBOX_PACKAGE) return

        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) return

        val root = rootInActiveWindow ?: return
        val found = mutableListOf<Pair<Int, String>>()
        readNodes(root, found)

        // Visible rows are processed from top to bottom. Already saved barcodes keep their number.
        for ((_, barcode) in found.distinctBy { it.second }.sortedBy { it.first }) {
            if (BarcodeStore.count() >= MAX_PACKAGES) break
            BarcodeStore.assign(barcode)
        }
    }

    private fun readNodes(node: AccessibilityNodeInfo, result: MutableList<Pair<Int, String>>) {
        val candidates = listOfNotNull(
            node.text?.toString(),
            node.contentDescription?.toString()
        )
        for (candidate in candidates) {
            val normalized = BarcodeStore.normalize(candidate)
            if (normalized.length in 6..20 && normalized.all { it.isDigit() }) {
                val bounds = android.graphics.Rect()
                node.getBoundsInScreen(bounds)
                result.add(bounds.top to normalized)
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            readNodes(child, result)
            child.recycle()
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
