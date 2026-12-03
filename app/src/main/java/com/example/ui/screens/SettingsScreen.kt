package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.data.local.LocalAriaPrefs
import com.example.domain.GreetingEngine
import com.example.firebase.FirebaseDiagnostics
import com.example.model.LanguageMode
import com.example.model.UserProfile
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    profile: UserProfile,
    localPrefs: LocalAriaPrefs,
    statusBanner: String?,
    onDismissStatusBanner: () -> Unit,
    onSaveProfile: (
        displayName: String,
        preferredLanguage: LanguageMode,
        timezoneId: String,
        ttsEnabled: Boolean,
        autoSpeakVoice: Boolean,
        speechRate: Double
    ) -> Unit,
    onVoiceAutoSendChanged: (Boolean) -> Unit,
    onThemeOverrideChanged: (Boolean?) -> Unit,
    onClearChatHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    var displayName by remember(profile.displayName) { mutableStateOf(profile.displayName) }
    var preferredLanguage by remember(profile.preferredLanguage) {
        mutableStateOf(profile.languageModeEnum())
    }
    var timezoneId by remember(profile.timezoneId) { mutableStateOf(profile.timezoneId) }
    var ttsEnabled by remember(profile.ttsEnabled) { mutableStateOf(profile.ttsEnabled) }
    var autoSpeakVoice by remember(profile.autoSpeakVoice) { mutableStateOf(profile.autoSpeakVoice) }
    var speechRate by remember(profile.speechRate) { mutableDoubleStateOf(profile.speechRate) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val clipboardManager = LocalClipboardManager.current
    val deviceTz = remember { TimeZone.getDefault().id }
    val firebaseDiag by FirebaseDiagnostics.state.collectAsStateWithLifecycle()

    LaunchedEffect(statusBanner) {
        if (!statusBanner.isNullOrBlank()) {
            snackbarHostState.showSnackbar(statusBanner)
            onDismissStatusBanner()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                title = {
                    Text(
                        text = "Settings • সেটিংস",
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 680.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("প্রোফাইল ও ভাষা / Profile & Language", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { if (it.length <= 80) displayName = it },
                            label = { Text("আপনার নাম / Display Name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_name_input")
                        )

                        Text("পছন্দের ভাষা / Preferred Language", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LanguageMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = preferredLanguage == mode,
                                    onClick = { preferredLanguage = mode },
                                    label = { Text(mode.labelEn) }
                                )
                            }
                        }
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("সময় অঞ্চল / Greeting Timezone", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = timezoneId == GreetingEngine.BANGLADESH_TIMEZONE_ID,
                                onClick = { timezoneId = GreetingEngine.BANGLADESH_TIMEZONE_ID },
                                label = { Text("Bangladesh (Asia/Dhaka)") }
                            )
                            if (deviceTz != GreetingEngine.BANGLADESH_TIMEZONE_ID) {
                                FilterChip(
                                    selected = timezoneId == deviceTz,
                                    onClick = { timezoneId = deviceTz },
                                    label = { Text("Device ($deviceTz)") }
                                )
                            }
                        }
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("ভয়েস ও থিম / Voice & Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }

                        SettingSwitchRow(
                            title = "ভয়েস আউটপুট (TTS)",
                            subtitle = "আরিয়ার উত্তর কণ্ঠে শোনার সুবিধা",
                            checked = ttsEnabled,
                            onCheckedChange = { ttsEnabled = it }
                        )

                        SettingSwitchRow(
                            title = "ভয়েস উত্তরে অটো-স্পিক",
                            subtitle = "মাইক্রোফোন দিয়ে বললে আরিয়া স্বয়ংক্রিয়ভাবে কণ্ঠে উত্তর দেবে",
                            checked = autoSpeakVoice,
                            onCheckedChange = { autoSpeakVoice = it }
                        )

                        SettingSwitchRow(
                            title = "রিয়েল-টাইম অটো-সেন্ড",
                            subtitle = "কথা বলা শেষ হলেই সাথে সাথে মেসেজ পাঠানো হবে",
                            checked = localPrefs.voiceAutoSend,
                            onCheckedChange = onVoiceAutoSendChanged
                        )

                        Column {
                            Text(
                                text = "কথার গতি / Speech Rate: ${String.format("%.2fx", speechRate)}",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Slider(
                                value = speechRate.toFloat(),
                                onValueChange = { speechRate = it.toDouble() },
                                valueRange = 0.6f..1.4f
                            )
                        }

                        Text("থিম / Theme", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = localPrefs.darkThemeOverride == null,
                                onClick = { onThemeOverrideChanged(null) },
                                label = { Text("System") }
                            )
                            FilterChip(
                                selected = localPrefs.darkThemeOverride == true,
                                onClick = { onThemeOverrideChanged(true) },
                                label = { Text("Midnight Dark") }
                            )
                            FilterChip(
                                selected = localPrefs.darkThemeOverride == false,
                                onClick = { onThemeOverrideChanged(false) },
                                label = { Text("Light") }
                            )
                        }
                    }
                }

                Button(
                    onClick = {
                        onSaveProfile(
                            displayName,
                            preferredLanguage,
                            timezoneId,
                            ttsEnabled,
                            autoSpeakVoice,
                            speechRate
                        )
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("save_settings_button")
                ) {
                    Text("সেটিংস সংরক্ষণ করুন / Save Settings")
                }

                OutlinedButton(
                    onClick = { showClearConfirm = true },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("clear_history_button")
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                    Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                    Text("চ্যাট হিস্ট্রি পরিষ্কার করুন / Clear Chat History")
                }

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("firebase_status_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = if (firebaseDiag.isDefaultAppInitialized) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                            Text(
                                "Firebase & Build Status",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = "Build: ${firebaseDiag.buildMode} • App ID: ${BuildConfig.APPLICATION_ID}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "FirebaseApp: ${if (firebaseDiag.isDefaultAppInitialized) "Initialized (${firebaseDiag.projectId ?: "unknown"})" else "Not initialized"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (firebaseDiag.isDefaultAppInitialized) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                        Text(
                            text = "App Check: ${firebaseDiag.appCheckProvider} (${firebaseDiag.appCheckTokenStatus})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (BuildConfig.DEBUG && !firebaseDiag.localDebugToken.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "ফোনে Debug APK চালালে এই Debug Token-টি Firebase Console → App Check → Manage debug tokens-এ যোগ করুন (অথবা Release APK ব্যবহার করুন):",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(firebaseDiag.localDebugToken.orEmpty()))
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("copy_debug_token_button")
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                                Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                                Text(
                                    text = "Copy Debug Token: ${firebaseDiag.localDebugToken}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                        if (!firebaseDiag.lastError.isNullOrBlank()) {
                            Text(
                                text = "Last error: ${firebaseDiag.lastError}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("চ্যাট হিস্ট্রি মুছে ফেলবেন?") },
            text = { Text("আপনার সংরক্ষিত মেমোরি ঠিক থাকবে, শুধু বর্তমান চ্যাট বার্তাগুলো পরিষ্কার করা হবে।") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearChatHistory()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("পরিষ্কার করুন")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("বাতিল")
                }
            }
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
