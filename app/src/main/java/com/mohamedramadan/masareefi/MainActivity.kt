package com.mohamedramadan.masareefi

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mohamedramadan.masareefi.backup.DriveBackupScheduler
import com.mohamedramadan.masareefi.ui.KEY_PENDING_RESTORE_MESSAGE
import com.mohamedramadan.masareefi.ui.MainViewModel
import com.mohamedramadan.masareefi.ui.MasareefiApp
import com.mohamedramadan.masareefi.ui.MasareefiTheme
import com.mohamedramadan.masareefi.ui.confirmSaved

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After a restore the process restarts to rebind to the restored
        // database; the result message was parked here to show now.
        val prefs = getSharedPreferences(DriveBackupScheduler.PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_PENDING_RESTORE_MESSAGE, null)?.let { message ->
            prefs.edit().remove(KEY_PENDING_RESTORE_MESSAGE).apply()
            confirmSaved(message)
        }
        setContent {
            MasareefiTheme {
                // Arabic-first app: always RTL regardless of device locale.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    val viewModel: MainViewModel = viewModel()
                    MasareefiApp(viewModel)
                }
            }
        }
    }
}
