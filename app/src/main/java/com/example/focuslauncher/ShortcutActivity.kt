package com.example.focuslauncher

import android.app.Activity
import android.os.Bundle

/** ด่านหน้า: ถามก่อนเปิดแอปจริง ตอนแตะไอคอนทางลัด */
class ShortcutActivity : Activity() {
    companion object { const val EXTRA_PKG = "pkg" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(EXTRA_PKG) ?: run { finish(); return }

        if (!FocusPrefs.isBlocked(this, pkg)) {
            launch(pkg); return
        }
        val label = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) { pkg }

        FocusDialog.show(
            this, label, timeUp = false, pkg = pkg,
            onUseFiveMinutes = {
                FocusPrefs.grantGrace(this, pkg)
                launch(pkg)
            },
            onOk = { finish() }
        )
    }

    private fun launch(pkg: String) {
        packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
        finish()
    }
}
