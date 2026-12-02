package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.model.DecideSearchUiState
import com.example.model.DecisionRecord
import com.example.model.DocAudioAnalysisUiState
import com.example.model.ImageStudioUiState
import com.example.model.LiveSessionMode
import com.example.model.LiveVoiceUiState
import com.example.model.StudioToolTab

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(
    selectedTab: StudioToolTab,
    onSelectTab: (StudioToolTab) -> Unit,
    liveVoiceUiState: LiveVoiceUiState,
    onSelectLiveMode: (LiveSessionMode) -> Unit,
    onStartLiveSession: () -> Unit,
    onStopLiveSession: () -> Unit,
    onClearLiveTranscripts: () -> Unit,
    imageStudioState: ImageStudioUiState,
    onImagePromptChange: (String) -> Unit,
    onImageAspectRatioChange: (String) -> Unit,
    onSourceImageSelected: (android.graphics.Bitmap?) -> Unit,
    onGenerateOrEditImage: () -> Unit,
    docAudioState: DocAudioAnalysisUiState,
    onSetAnalysisAudioMode: (Boolean) -> Unit,
    onAnalysisFilePicked: (fileName: String, mimeType: String, bytes: ByteArray) -> Unit,
    onDocInstructionChanged: (String) -> Unit,
    onAudioActionModeChanged: (String) -> Unit,
    onRunDocOrAudioAnalysis: () -> Unit,
    decideSearchState: DecideSearchUiState,
    savedDecisions: List<DecisionRecord>,
    onDecisionTopicChange: (String) -> Unit,
    onDecisionContextChange: (String) -> Unit,
    onEvaluateDecision: () -> Unit,
    onDeleteDecision: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRunSmartSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "AI Studio • আরিয়া স্টুডিও",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StudioToolTab.entries.forEach { tab ->
                        val icon = when (tab) {
                            StudioToolTab.LIVE -> Icons.Rounded.GraphicEq
                            StudioToolTab.IMAGE -> Icons.Rounded.Image
                            StudioToolTab.DOCS_AUDIO -> Icons.Rounded.Description
                            StudioToolTab.DECIDE_SEARCH -> Icons.Rounded.Psychology
                        }
                        FilterChip(
                            selected = selectedTab == tab,
                            onClick = { onSelectTab(tab) },
                            leadingIcon = {
                                Icon(icon, contentDescription = tab.label, modifier = Modifier.size(18.dp))
                            },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag("studio_tab_${tab.name.lowercase()}")
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (selectedTab) {
                    StudioToolTab.LIVE -> LiveVoiceSection(
                        state = liveVoiceUiState,
                        onSelectMode = onSelectLiveMode,
                        onStart = onStartLiveSession,
                        onStop = onStopLiveSession,
                        onClear = onClearLiveTranscripts
                    )
                    StudioToolTab.IMAGE -> ImageStudioSection(
                        state = imageStudioState,
                        onPromptChange = onImagePromptChange,
                        onAspectRatioChange = onImageAspectRatioChange,
                        onSourceImageSelected = onSourceImageSelected,
                        onGenerateClick = onGenerateOrEditImage
                    )
                    StudioToolTab.DOCS_AUDIO -> DocAudioSection(
                        state = docAudioState,
                        onSetAudioMode = onSetAnalysisAudioMode,
                        onFilePicked = onAnalysisFilePicked,
                        onInstructionChanged = onDocInstructionChanged,
                        onAudioActionModeChanged = onAudioActionModeChanged,
                        onAnalyzeClick = onRunDocOrAudioAnalysis
                    )
                    StudioToolTab.DECIDE_SEARCH -> DecideSearchSection(
                        state = decideSearchState,
                        savedDecisions = savedDecisions,
                        onTopicChange = onDecisionTopicChange,
                        onContextChange = onDecisionContextChange,
                        onEvaluateClick = onEvaluateDecision,
                        onDeleteDecision = onDeleteDecision,
                        onSearchQueryChange = onSearchQueryChange,
                        onSmartSearchClick = onRunSmartSearch
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun LiveVoiceSection(
    state: LiveVoiceUiState,
    onSelectMode: (LiveSessionMode) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onClear: () -> Unit
) {
    val context = LocalContext.current
    var permissionError by remember { mutableStateOf(false) }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            permissionError = false
            onStart()
        } else {
            permissionError = true
        }
    }

    fun requestAndStart() {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            permissionError = false
            onStart()
        } else {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Gemini Live Voice & Translator",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (state.mode == LiveSessionMode.CONVERSATION) {
                    "রিয়েল-টাইমে আরিয়ার সাথে সরাসরি কথা বলুন। / Natural two-way voice conversation."
                } else {
                    "বাংলা বললে ইংরেজিতে, আর ইংরেজি বললে বাংলায় তাৎক্ষণিক ভয়েস অনুবাদ শুনুন। / Live speech-to-speech BN ↔ EN interpreter."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                LiveSessionMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.mode == mode,
                        enabled = !state.isActive && !state.isConnecting,
                        onClick = { onSelectMode(mode) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (mode == LiveSessionMode.CONVERSATION) {
                                    Icons.Rounded.Mic
                                } else {
                                    Icons.Rounded.Translate
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(mode.titleEn) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            val pulseTransition = rememberInfiniteTransition(label = "live_pulse")
            val pulseScale by pulseTransition.animateFloat(
                initialValue = 1.0f,
                targetValue = if (state.isActive) 1.15f else 1.0f,
                animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
                label = "pulse_scale"
            )

            Box(
                modifier = Modifier
                    .size(104.dp)
                    .scale(pulseScale)
                    .clip(CircleShape)
                    .background(
                        if (state.isActive) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (state.isConnecting) {
                    CircularProgressIndicator(modifier = Modifier.size(36.dp))
                } else {
                    Icon(
                        imageVector = if (state.mode == LiveSessionMode.TRANSLATE_BN_EN) {
                            Icons.Rounded.Translate
                        } else {
                            Icons.Rounded.GraphicEq
                        },
                        contentDescription = "Live voice status",
                        tint = if (state.isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(46.dp)
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { if (state.isActive) onStop() else requestAndStart() },
                    enabled = !state.isConnecting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isActive) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("live_voice_toggle_button")
                ) {
                    Icon(
                        imageVector = if (state.isActive) Icons.Rounded.CallEnd else Icons.Rounded.Mic,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when {
                            state.isConnecting -> "সংযোগ হচ্ছে... / Connecting..."
                            state.isActive -> "কল শেষ করুন / End Live"
                            else -> "লাইভ শুরু করুন / Start Live"
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (state.transcriptTurns.isNotEmpty() && !state.isActive) {
                    OutlinedButton(
                        onClick = onClear,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear transcripts")
                    }
                }
            }

            AnimatedVisibility(visible = permissionError || !state.errorMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = if (permissionError) {
                                "লাইভ ভয়েসের জন্য মাইক্রোফোন অনুমতি দিন। / Microphone permission is required."
                            } else {
                                state.errorMessage.orEmpty()
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }

    if (state.transcriptTurns.isNotEmpty()) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Live Transcript • লাইভ কথোপকথন",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                state.transcriptTurns.forEach { turn ->
                    Surface(
                        color = if (turn.speaker == "You") {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = turn.speaker,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = turn.text,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }
    }
}
