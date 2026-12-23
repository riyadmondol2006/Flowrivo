package com.riyadm.flowrivo.ui

import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.Project
import com.riyadm.flowrivo.core.Workspace
import com.riyadm.flowrivo.ui.widgets.Empty
import com.riyadm.flowrivo.ui.widgets.Page
import com.riyadm.flowrivo.ui.widgets.Wide
import kotlinx.coroutines.flow.MutableStateFlow

/** Projects that open only with a fingerprint or the phone's PIN, and close when you leave the app. Their flows keep running. */
object ProjectLock {
    val open = MutableStateFlow(emptySet<String>())
    fun shut(w: Workspace, id: String?) = id !in open.value && w.projects.any { it.id == id && it.locked }
    fun close() { open.value = emptySet() }
    fun possible(c: Context) = c.getSystemService(KeyguardManager::class.java).isDeviceSecure
    /** A phone without a screen lock has nothing to check, so nobody gets locked out of their own flows. */
    fun confirm(a: FragmentActivity, title: String, yes: () -> Unit) {
        if (!possible(a)) return yes()
        BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() { override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = yes() })
            .authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build())
    }
    fun ask(a: FragmentActivity?, p: Project, then: () -> Unit = {}) { if (a != null) confirm(a, "Unlock ${p.name}") { open.value += p.id; then() } }
}

@Composable fun lockHost(): FragmentActivity? = LocalActivity.current as? FragmentActivity

@Composable fun ProjectShut(p: Project) { val a = lockHost(); Empty(IconArt.vector("lock"), "${p.name} is locked", "Its flows keep running. Unlock it to look inside or change something.", Modifier.verticalScroll(rememberScrollState())) { Button({ ProjectLock.ask(a, p) }) { Text("Unlock") } } }

/** Shows [page] unless the project that [id] belongs to is locked. [id] is a flow, a task or a screen. */
@Composable fun Guarded(hub: Hub, id: String?, back: () -> Unit, page: @Composable () -> Unit) {
    val w by hub.store.flow.collectAsState(); val open by ProjectLock.open.collectAsState(); val at = w.flow(id)?.projectId ?: w.task(id)?.projectId ?: w.screens.firstOrNull { it.id == id }?.projectId
    val p = w.projects.firstOrNull { it.id == at && it.locked && it.id !in open }; if (p == null) page() else Page(p.name, back) { room -> Wide(room) { ProjectShut(p) } }
}
