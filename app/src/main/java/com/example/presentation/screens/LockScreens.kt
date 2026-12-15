package com.example.presentation.screens

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.data.local.LockCredentialsState
import com.example.domain.model.AppSettings
import com.example.presentation.components.PastelScreenBackdrop
import com.example.ui.theme.LocalTxtPadColors
import kotlinx.coroutines.launch

@Composable
fun LockAuthenticationScreen(
    documentTitle: String,
    biometricEnabled: Boolean,
    onVerifyPin: suspend (String) -> Boolean,
    onBiometricSuccess: suspend () -> Unit,
    onAuthenticated: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pinInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val canUseBiometrics = remember(context, biometricEnabled) {
        if (!biometricEnabled) false
        else {
            val manager = BiometricManager.from(context)
            manager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            ) == BiometricManager.BIOMETRIC_SUCCESS
        }
    }

    PastelScreenBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = colors.cardSurface,
                border = BorderStroke(1.dp, colors.border),
                shadowElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.primaryText)
                        }
                        Text("Protected Document", style = MaterialTheme.typography.titleMedium, color = colors.primaryText)
                    }

                    Spacer(Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(colors.purpleCard),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Lock, null, tint = colors.primaryText, modifier = Modifier.size(34.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = documentTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.primaryText
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Enter your PIN or password to decrypt this file.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryText
                    )
                    Spacer(Modifier.height(18.dp))

                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = {
                            pinInput = it
                            errorMessage = null
                        },
                        label = { Text("PIN / Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        isError = errorMessage != null,
                        supportingText = errorMessage?.let { msg -> { Text(msg) } },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("lock_auth_input")
                    )

                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                val ok = onVerifyPin(pinInput)
                                if (ok) {
                                    onAuthenticated()
                                } else {
                                    errorMessage = "Incorrect PIN or password. Try again."
                                }
                            }
                        },
                        enabled = pinInput.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("lock_auth_submit"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.ctaNavy)
                    ) {
                        Text("Unlock Document", color = Color.White)
                    }

                    if (canUseBiometrics) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = {
                                val activity = context as? FragmentActivity
                                if (activity != null) {
                                    val executor = ContextCompat.getMainExecutor(context)
                                    val prompt = BiometricPrompt(
                                        activity,
                                        executor,
                                        object : BiometricPrompt.AuthenticationCallback() {
                                            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                                scope.launch {
                                                    onBiometricSuccess()
                                                    onAuthenticated()
                                                }
                                            }

                                            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                                errorMessage = errString.toString()
                                            }
                                        }
                                    )
                                    val info = BiometricPrompt.PromptInfo.Builder()
                                        .setTitle("Unlock $documentTitle")
                                        .setSubtitle("Authenticate to decrypt AES-256-GCM note")
                                        .setNegativeButtonText("Use PIN")
                                        .build()
                                    prompt.authenticate(info)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("lock_auth_biometric"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Filled.Fingerprint, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Use Biometrics")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LockConfigurationScreen(
    lockCredentials: LockCredentialsState,
    settings: AppSettings,
    onVerifyExistingPin: suspend (String) -> Boolean,
    onSaveNewPin: (String) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    val scope = rememberCoroutineScope()
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }

    PastelScreenBackdrop {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.primaryText)
                    }
                    Text("Text Lock Security", style = MaterialTheme.typography.headlineMedium, color = colors.primaryText)
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = colors.yellowCard
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Filled.Security, null, tint = colors.primaryText)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                "Internal Encryption vs. Plaintext Export",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = colors.primaryText
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Locked documents are encrypted inside TxtPad using Android Keystore AES-256-GCM. If you explicitly export a decrypted .txt copy to Android shared storage, that external file is unencrypted plain text so other apps can open it.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.cardSurface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = if (lockCredentials.hasPinConfigured) "Change PIN / Password" else "Set Security PIN / Password",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primaryText
                        )

                        if (lockCredentials.hasPinConfigured) {
                            OutlinedTextField(
                                value = currentPin,
                                onValueChange = { currentPin = it; feedback = null },
                                label = { Text("Current PIN / Password") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        OutlinedTextField(
                            value = newPin,
                            onValueChange = { newPin = it; feedback = null },
                            label = { Text("New PIN / Password (min 4 chars)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lock_config_new_pin")
                        )

                        OutlinedTextField(
                            value = confirmPin,
                            onValueChange = { confirmPin = it; feedback = null },
                            label = { Text("Confirm New PIN / Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lock_config_confirm_pin")
                        )

                        feedback?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.bodySmall, color = colors.accent)
                        }

                        Button(
                            onClick = {
                                if (newPin.length < 4) {
                                    feedback = "PIN or password must be at least 4 characters."
                                    return@Button
                                }
                                if (newPin != confirmPin) {
                                    feedback = "Confirmation does not match."
                                    return@Button
                                }
                                scope.launch {
                                    if (lockCredentials.hasPinConfigured && !onVerifyExistingPin(currentPin)) {
                                        feedback = "Current PIN or password is incorrect."
                                        return@launch
                                    }
                                    onSaveNewPin(newPin)
                                    currentPin = ""
                                    newPin = ""
                                    confirmPin = ""
                                    feedback = "PIN saved securely using PBKDF2."
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("lock_config_save_pin"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.ctaNavy)
                        ) {
                            Text("Save PIN / Password", color = Color.White)
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.cardSurface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Biometric Unlock", style = MaterialTheme.typography.titleSmall)
                                Text("Use fingerprint or face unlock when available", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                            }
                            Switch(
                                checked = settings.biometricEnabled,
                                onCheckedChange = { enabled -> onUpdateSettings { it.copy(biometricEnabled = enabled) } }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Lock New Documents by Default", style = MaterialTheme.typography.titleSmall)
                                Text("Encrypt newly created drafts automatically", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                            }
                            Switch(
                                checked = settings.lockNewByDefault,
                                onCheckedChange = { enabled -> onUpdateSettings { it.copy(lockNewByDefault = enabled) } }
                            )
                        }

                        Text("Auto-Lock Timeout", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                0 to "Immediate",
                                30 to "30 sec",
                                60 to "1 min",
                                300 to "5 min"
                            ).forEach { (sec, label) ->
                                FilterChip(
                                    selected = settings.autoLockTimeoutSeconds == sec,
                                    onClick = { onUpdateSettings { it.copy(autoLockTimeoutSeconds = sec) } },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
