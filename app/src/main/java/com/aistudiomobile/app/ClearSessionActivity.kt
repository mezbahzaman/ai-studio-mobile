package com.aistudiomobile.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import java.util.UUID

/**
 * Private trampoline for the launcher Sign out shortcut. The activity is not
 * exported, so other apps cannot start it. The system shortcut service can
 * still launch it, then it hands MainActivity a one-time token.
 */
class ClearSessionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val token = UUID.randomUUID().toString()
        getSharedPreferences(MainActivity.SESSION_PREFS, MODE_PRIVATE)
            .edit()
            .putString(MainActivity.KEY_CLEAR_SESSION_TOKEN, token)
            .commit()
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                action = MainActivity.ACTION_CLEAR_SESSION
                putExtra(MainActivity.EXTRA_CLEAR_SESSION_TOKEN, token)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        )
        finish()
    }
}
