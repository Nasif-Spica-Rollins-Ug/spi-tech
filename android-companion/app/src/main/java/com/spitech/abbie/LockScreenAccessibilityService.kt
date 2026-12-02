package com.spitech.abbie

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

/**
 * Handles only an explicit, one-shot unlock request. It does not continuously
 * unlock the phone whenever the screen is locked.
 */
class LockScreenAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        activeService = this
    }

    override fun onDestroy() {
        if (activeService === this) activeService = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val keyguard = getSystemService(android.content.Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        if (!keyguard.isKeyguardLocked) return

        val credential = LockCredentialStore.takePendingCredential(this) ?: return
        val root = rootInActiveWindow
        if (root == null) {
            LockCredentialStore.setLastResult(this, "Android did not expose the lock-screen controls to Accessibility.")
            return
        }

        try {
            val editField = findEditable(root)
            val entered = if (editField != null) {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, credential)
                }
                val accepted = editField.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                if (accepted) clickSubmit(root)
                accepted
            } else {
                enterOnNumericKeypad(root, credential)
            }
            LockCredentialStore.setLastResult(
                this,
                if (entered) "Abbie submitted one unlock attempt. Android still decides whether the credential is valid."
                else "This lock screen did not expose an input method Abbie can safely use. Unlock manually."
            )
        } catch (_: Exception) {
            LockCredentialStore.setLastResult(this, "Android rejected the automated lock-screen interaction. Unlock manually.")
        } finally {
            credential.toCharArray().fill('\u0000')
        }
    }

    private fun findEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = findEditable(child)
            if (found != null) return found
        }
        return null
    }

    private fun clickSubmit(root: AccessibilityNodeInfo) {
        val labels = setOf("enter", "ok", "done", "unlock", "submit")
        val button = findClickable(root) { node ->
            val label = (node.text?.toString() ?: node.contentDescription?.toString()).orEmpty().lowercase(Locale.ROOT)
            labels.any { label == it || label.contains(it) }
        }
        button?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun enterOnNumericKeypad(root: AccessibilityNodeInfo, credential: String): Boolean {
        val digits = mutableListOf<AccessibilityNodeInfo>()
        collectDigitButtons(root, digits)
        if (digits.isEmpty()) return false
        for (digit in credential) {
            val button = digits.firstOrNull { node ->
                val label = (node.text?.toString() ?: node.contentDescription?.toString()).orEmpty().trim()
                label == digit.toString()
            } ?: return false
            if (!button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return false
        }
        val enter = findClickable(root) { node ->
            val label = (node.text?.toString() ?: node.contentDescription?.toString()).orEmpty().lowercase(Locale.ROOT)
            label.contains("enter") || label == "ok" || label == "done"
        }
        enter?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return true
    }

    private fun collectDigitButtons(node: AccessibilityNodeInfo, output: MutableList<AccessibilityNodeInfo>) {
        val label = (node.text?.toString() ?: node.contentDescription?.toString()).orEmpty().trim()
        if (node.isClickable && label.length == 1 && label[0].isDigit()) output.add(node)
        for (index in 0 until node.childCount) node.getChild(index)?.let { collectDigitButtons(it, output) }
    }

    private fun findClickable(node: AccessibilityNodeInfo, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (node.isClickable && predicate(node)) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = findClickable(child, predicate)
            if (found != null) return found
        }
        return null
    }

    override fun onInterrupt() { }

    companion object {
        @Volatile private var activeService: LockScreenAccessibilityService? = null

        /** Locks the screen through Android's documented Accessibility global action. */
        fun lockNow(): Boolean {
            if (android.os.Build.VERSION.SDK_INT < 28) return false
            return try { activeService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) == true }
            catch (_: Exception) { false }
        }

        /** Wakes the display through Android's documented Accessibility global action. */
        fun wakeScreen(): Boolean {
            if (android.os.Build.VERSION.SDK_INT < 28) return false
            return try { activeService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_WAKE_UP) == true }
            catch (_: Exception) { false }
        }
    }
}
