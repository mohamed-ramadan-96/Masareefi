package com.mohamedramadan.masareefi

import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mohamedramadan.masareefi.ui.MainViewModel
import com.mohamedramadan.masareefi.ui.LockGate
import com.mohamedramadan.masareefi.ui.MasareefiApp
import com.mohamedramadan.masareefi.ui.MasareefiTheme

// FragmentActivity: required by BiometricPrompt for the fingerprint lock.
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MasareefiTheme {
                // Arabic-first app: always RTL regardless of device locale.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    val viewModel: MainViewModel = viewModel()
                    LockGate { MasareefiApp(viewModel) }
                }
            }
        }
    }
}
