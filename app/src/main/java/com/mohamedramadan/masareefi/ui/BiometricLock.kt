package com.mohamedramadan.masareefi.ui

import android.content.Context
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Optional fingerprint lock. The on/off choice lives in SharedPreferences,
 * NOT in the database, so restoring a backup never changes it.
 *
 * Unlock accepts biometrics OR the device credential (PIN/pattern/password),
 * so removing fingerprints can never lock the user out of his own data.
 * The app relocks after [RELOCK_AFTER_MS] in the background; shorter trips
 * (Drive sign-in, file picker, installer) don't force a re-unlock.
 * While the lock is enabled FLAG_SECURE is set, so the recents snapshot
 * and screenshots never show amounts.
 */
object AppLock {
    private const val PREFS = "app_lock"
    private const val KEY_ENABLED = "fingerprint_lock_enabled"
    const val RELOCK_AFTER_MS = 60_000L

    private val authenticators =
        BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

    private val _enabledFlow = MutableStateFlow(false)

    /** Live toggle state, so the gate and settings stay in sync. */
    val enabledFlow: StateFlow<Boolean> = _enabledFlow.asStateFlow()

    /** Pure read, no side effects — safe to call during composition. */
    fun isEnabledStored(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    /** Re-reads the stored toggle into [enabledFlow]. Call from effects/lifecycle, not composition. */
    fun isEnabled(context: Context): Boolean =
        isEnabledStored(context).also { _enabledFlow.value = it }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
        _enabledFlow.value = enabled
    }

    /** True when a biometric or a device credential is ready to use. */
    fun canAuthenticate(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(authenticators) ==
            BiometricManager.BIOMETRIC_SUCCESS

    fun authenticate(
        activity: FragmentActivity,
        title: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: BiometricPrompt.AuthenticationResult
                ) = onSuccess()

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // User backing out is not an error worth shouting about.
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        onError(errString.toString())
                    }
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle("استخدم بصمتك أو رمز قفل الموبايل")
            .setAllowedAuthenticators(authenticators)
            .build()
        // authenticate() commits a fragment; if the activity state was
        // already saved it throws IllegalStateException. Never let the
        // lock screen crash the app — surface it as an error instead.
        runCatching { prompt.authenticate(info) }
            .onFailure { onError(it.message ?: "تعذر فتح قفل البصمة.") }
    }
}

/** Wraps the app: shows a lock screen instead of [content] while locked. */
@Composable
fun LockGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val flowEnabled by AppLock.enabledFlow.collectAsStateWithLifecycle()
    // Until the shared flow is synced (in an effect, not during
    // composition), trust the stored value so a locked app never flashes
    // its content on the first frame.
    val storedEnabled = remember { AppLock.isEnabledStored(context) }
    var synced by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        AppLock.isEnabled(context)
        synced = true
    }
    val enabled = if (synced) flowEnabled else storedEnabled
    var locked by remember { mutableStateOf(storedEnabled) }
    var backgroundedAt by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }

    // Re-read the toggle when returning to the foreground (settings may
    // have changed it), and relock after a minute in the background.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> backgroundedAt = System.currentTimeMillis()
                Lifecycle.Event.ON_START -> {
                    val nowEnabled = AppLock.isEnabled(context)
                    if (nowEnabled && backgroundedAt > 0 &&
                        System.currentTimeMillis() - backgroundedAt >= AppLock.RELOCK_AFTER_MS
                    ) {
                        locked = true
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // No recents snapshot / screenshots of amounts while the lock is on.
    DisposableEffect(enabled) {
        val window = activity?.window
        if (enabled) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose { }
    }

    if (!enabled || !locked || activity == null) {
        content()
        return
    }

    // If every authenticator was removed after enabling (no fingerprint
    // and no PIN), the device itself is unlocked — don't trap the user:
    // offer turning the lock off right here.
    val canAuth = AppLock.canAuthenticate(context)

    fun unlock() {
        AppLock.authenticate(
            activity,
            title = "مصاريفي مقفول",
            onSuccess = { locked = false; error = null },
            onError = { error = it }
        )
    }

    LaunchedEffect(Unit) { if (canAuth) unlock() }

    // Surface paints the themed background: without it the lock screen
    // showed the light window background even in dark mode.
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                "مصاريفي مقفول",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            if (canAuth) {
                Text("افتح ببصمتك أو رمز قفل الموبايل.")
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = { unlock() }) {
                    Icon(Icons.Filled.Fingerprint, contentDescription = null)
                    Text("افتح القفل")
                }
            } else {
                Text(
                    "مفيش بصمة ولا رمز قفل متسجلين على الموبايل، " +
                        "فمش هنقدر نفتح بالبصمة. اقفل الخاصية وادخل."
                )
                Button(onClick = {
                    AppLock.setEnabled(context, false)
                    locked = false
                }) { Text("إيقاف القفل والدخول") }
            }
        }
    }
    }
}

/** Settings card: «القفل بالبصمة» toggle. Enabling/disabling both authenticate. */
@Composable
fun LockSettingsCard() {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val enabled by AppLock.enabledFlow.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<String?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "القفل بالبصمة",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "التطبيق يطلب بصمتك (أو رمز قفل الموبايل) عند الفتح، " +
                            "وبعد دقيقة في الخلفية. وبيمنع لقطات الشاشة طول ما هو شغال.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { want ->
                        message = null
                        if (activity == null) return@Switch
                        if (want && !AppLock.canAuthenticate(context)) {
                            message = "سجّل بصمة أو رمز قفل على الموبايل الأول، " +
                                "وبعدين فعّل القفل من هنا."
                            return@Switch
                        }
                        AppLock.authenticate(
                            activity,
                            title = if (want) "تفعيل القفل بالبصمة" else "إيقاف القفل بالبصمة",
                            onSuccess = {
                                AppLock.setEnabled(context, want)
                                context.confirmSaved()
                            },
                            onError = { message = it }
                        )
                    }
                )
            }
            message?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
