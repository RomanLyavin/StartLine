package com.startline.app

import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.startline.app.data.SupabaseAuth
import com.startline.app.ui.StartLineApp
import com.startline.app.ui.StartLineTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    /** Подтверждение личности владельца устройства (PIN/графический ключ/биометрия). */
    private val lockLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) vm.unlockApp()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        // Флаг recovery из письма Supabase выставляется ДО создания ViewModel,
        // иначе загруженная из хранилища сессия перезапишет сценарий сброса пароля.
        intent?.let { SupabaseAuth.prepare(it) }
        handleIncoming(intent)
        setContent {
            StartLineTheme {
                StartLineApp(vm, onUnlockRequest = { requestUnlock() })
            }
        }
    }

    /** Deep-link ответы: OAuth часов (startline://oauth/watch) и Supabase Auth (com.startline.app://auth). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        SupabaseAuth.prepare(intent)
        handleIncoming(intent)
    }

    private fun handleIncoming(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme.equals(SupabaseAuth.SCHEME, ignoreCase = true) &&
            uri.host.equals(SupabaseAuth.HOST, ignoreCase = true)
        ) {
            vm.handleAuthIntent(intent)
        } else {
            vm.handleWatchCallback(uri)
        }
    }

    private fun requestUnlock() {
        val manager = getSystemService(KeyguardManager::class.java)
        if (manager == null || !manager.isDeviceSecure) {
            vm.unlockApp()
            return
        }
        @Suppress("DEPRECATION")
        val intent = manager.createConfirmDeviceCredentialIntent(
            "StartLine",
            "Подтвердите личность, чтобы открыть приложение",
        )
        if (intent == null) {
            vm.unlockApp()
        } else {
            runCatching { lockLauncher.launch(intent) }
        }
    }
}
