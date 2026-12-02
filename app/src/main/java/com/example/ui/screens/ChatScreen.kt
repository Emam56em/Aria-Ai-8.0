package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.model.AiChatModelOption
import com.example.model.ChatMessage
import com.example.model.ChatUiState
import com.example.model.GroundingSource
import com.example.model.LanguageMode
import com.example.model.MessageRole
import com.example.model.ResourceState
import com.example.model.UserProfile
import com.example.model.VoiceRecognitionLocale
import com.example.model.VoiceUiState
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    profile: UserProfile,
    messagesState: ResourceState<List<ChatMessage>>,
    chatUiState: ChatUiState,
    voiceUiState: VoiceUiState,
    onInputChanged: (String) -> Unit,
    onSendClicked: () -> Unit,
    onQuickPromptClicked: (String) -> Unit,
    onRetryClicked: () -> Unit,
    onDismissError: () -> Unit,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onCancelListening: () -> Unit,
    onToggleVoiceLocale: () -> Unit,
    onDismissVoiceError: () -> Unit,
    onSpeakMessage: (String, String) -> Unit,
    onCycleLanguageMode: (LanguageMode) -> Unit,
    onSelectChatModel: (AiChatModelOption) -> Unit = {},
    onToggleSearchGrounding: () -> Unit = {},
    onToggleMapsGrounding: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val listState = rememberLazyListState()
    var permissionDeniedNotice by remember { mutableStateOf(false) }

    val isListeningLatest by rememberUpdatedState(voiceUiState.isListening)
    val cancelListeningLatest by rememberUpdatedState(onCancelListening)

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && isListeningLatest) {
                cancelListeningLatest()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            permissionDeniedNotice = false
            onStartListening()
        } else {
            permissionDeniedNotice = true
        }
    }

    val messages = (messagesState as? ResourceState.Success)?.data.orEmpty()

    LaunchedEffect(messages.size, chatUiState.streamingReply.length, chatUiState.isSending, chatUiState.errorMessage) {
        val extraItem = if (chatUiState.isSending || chatUiState.errorMessage != null) 1 else 0
        val total = messages.size + extraItem
        if (total > 0) {
            listState.animateScrollToItem(total)
        }
    }

    val currentMode = profile.languageModeEnum()
    val greeting = chatUiState.greeting

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding()
    ) {
        // Aria Toolbar
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                titleContentColor = MaterialTheme.colorScheme.onSurface
            ),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_aria_avatar),
                        contentDescription = stringResource(R.string.cd_aria_avatar),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (greeting != null) {
                            Text(
                                text = "${greeting.badgeFor(currentMode)} • ${greeting.formattedLocalTime}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            actions = {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .clip(RoundedCornerShape(50.dp))
                        .clickable {
                            val nextMode = when (currentMode) {
                                LanguageMode.AUTO -> LanguageMode.BN
                                LanguageMode.BN -> LanguageMode.EN
                                LanguageMode.EN -> LanguageMode.AUTO
                            }
                            onCycleLanguageMode(nextMode)
                        }
                        .minimumInteractiveComponentSize()
                        .testTag("language_mode_toggle")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Translate,
                            contentDescription = "Switch Language Mode",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = when (currentMode) {
                                LanguageMode.AUTO -> "Auto"
                                LanguageMode.BN -> "বাংলা"
                                LanguageMode.EN -> "EN"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        )

        // Grounding Tools & Model Selector Strip
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = chatUiState.useSearchGrounding,
                    onClick = onToggleSearchGrounding,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = "Google Search Grounding",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Search", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.testTag("toggle_search_grounding")
                )
                FilterChip(
                    selected = chatUiState.useMapsGrounding,
                    onClick = onToggleMapsGrounding,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Place,
                            contentDescription = "Google Maps Grounding",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Maps", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.testTag("toggle_maps_grounding")
                )
                AiChatModelOption.entries.forEach { option ->
                    FilterChip(
                        selected = chatUiState.selectedModel == option,
                        onClick = { onSelectChatModel(option) },
                        label = { Text(option.shortLabel, style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.testTag("model_chip_${option.name.lowercase()}")
                    )
                }
            }
        }

        // Error or Voice Notice Banners
        AnimatedVisibility(visible = chatUiState.errorMessage != null) {
            ErrorBanner(
                message = chatUiState.errorMessage.orEmpty(),
                showRetry = chatUiState.lastFailedPrompt != null,
                onRetry = onRetryClicked,
                onDismiss = onDismissError
            )
        }

        AnimatedVisibility(visible = voiceUiState.voiceError != null || permissionDeniedNotice) {
            val msg = if (permissionDeniedNotice) {
                "ভয়েস ইনপুটের জন্য মাইক্রোফোন অনুমতি দিন। / Microphone permission is required for voice input."
            } else {
                voiceUiState.voiceError.orEmpty()
            }
            ErrorBanner(
                message = msg,
                showRetry = false,
                onRetry = {},
                onDismiss = {
                    permissionDeniedNotice = false
                    onDismissVoiceError()
                }
            )
        }

        // Message List
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            when (messagesState) {
                is ResourceState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }

                is ResourceState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = messagesState.message,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                is ResourceState.Success -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .widthIn(max = 760.dp)
                            .fillMaxSize()
                            .testTag("chat_message_list")
                    ) {
                        item(key = "time_aware_greeting_header") {
                            if (greeting != null) {
                                TimeAwareGreetingBanner(
                                    greetingText = greeting.textFor(currentMode),
                                    badge = greeting.badgeFor(currentMode),
                                    timeLabel = "${greeting.formattedLocalTime} • ${greeting.timezoneLabel}",
                                    onQuickPrompt = onQuickPromptClicked
                                )
                            }
                        }

                        items(
                            items = messages,
                            key = { it.id.ifBlank { "${it.role}_${it.createdAtMillis}_${it.content.hashCode()}" } }
                        ) { msg ->
                            MessageBubble(
                                message = msg,
                                ttsEnabled = profile.ttsEnabled,
                                isSpeakingThis = voiceUiState.isSpeaking && voiceUiState.speakingMessageId == msg.id,
                                onSpeakClick = { onSpeakMessage(msg.id, msg.content) },
                                onCopyClick = {
                                    copyToClipboard(context, msg.content)
                                }
                            )
                        }

                        if (chatUiState.isSending) {
                            item(key = "streaming_assistant_bubble") {
                                StreamingBubble(streamingText = chatUiState.streamingReply)
                            }
                        } else if (chatUiState.errorMessage != null) {
                            item(key = "inline_reply_error_card") {
                                InlineReplyErrorBubble(
                                    message = chatUiState.errorMessage,
                                    showRetry = chatUiState.lastFailedPrompt != null,
                                    onRetry = onRetryClicked
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live Voice Listening Waveform Overlay
        AnimatedVisibility(visible = voiceUiState.isListening) {
            VoiceListeningBar(
                voiceUiState = voiceUiState,
                onToggleVoiceLocale = onToggleVoiceLocale,
                onStopListening = onStopListening,
                onCancelListening = onCancelListening
            )
        }

        // Bottom Horizontal Message Input Area (EditText + Mic + Send)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                OutlinedTextField(
                    value = chatUiState.inputText,
                    onValueChange = onInputChanged,
                    placeholder = {
                        Text(
                            text = if (currentMode == LanguageMode.EN) {
                                stringResource(R.string.chat_input_hint_en)
                            } else {
                                stringResource(R.string.chat_input_hint_bn)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    maxLines = 4,
                    shape = RoundedCornerShape(22.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (!chatUiState.isSending && chatUiState.inputText.isNotBlank()) {
                            onSendClicked()
                        }
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("message_input_field")
                )

                FilledIconButton(
                    onClick = {
                        if (voiceUiState.isListening) {
                            onStopListening()
                        } else {
                            val hasPerm = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasPerm) {
                                onStartListening()
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (voiceUiState.isListening) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = if (voiceUiState.isListening) {
                            MaterialTheme.colorScheme.onError
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        }
                    ),
                    modifier = Modifier
                        .size(50.dp)
                        .testTag("voice_mic_button")
                ) {
                    Icon(
                        imageVector = if (voiceUiState.isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (voiceUiState.isListening) {
                            stringResource(R.string.cd_stop_voice)
                        } else {
                            stringResource(R.string.cd_voice_input)
                        }
                    )
                }

                FilledIconButton(
                    onClick = onSendClicked,
                    enabled = !chatUiState.isSending && chatUiState.inputText.isNotBlank(),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .size(50.dp)
                        .testTag("send_message_button")
                ) {
                    if (chatUiState.isSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = stringResource(R.string.cd_send_message)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeAwareGreetingBanner(
    greetingText: String,
    badge: String,
    timeLabel: String,
    onQuickPrompt: (String) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("time_aware_greeting_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(50.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = greetingText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                val quickPrompts = listOf(
                    "আজকের কাজ গুছিয়ে দিন",
                    "Ajke amar mood bhalo na",
                    "Help me plan my day"
                )
                quickPrompts.forEach { prompt ->
                    AssistChip(
                        onClick = { onQuickPrompt(prompt) },
                        label = {
                            Text(
                                text = prompt,
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageBubble(
    message: ChatMessage,
    ttsEnabled: Boolean,
    isSpeakingThis: Boolean,
    onSpeakClick: () -> Unit,
    onCopyClick: () -> Unit
) {
    val isUser = message.roleEnum() == MessageRole.USER
    val timeText = remember(message.createdAtMillis) {
        if (message.createdAtMillis > 0L) {
            SimpleDateFormat("hh:mm a", Locale.US).format(java.util.Date(message.createdAtMillis))
        } else {
            ""
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (isUser) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (isUser) 20.dp else 6.dp,
                bottomEnd = if (isUser) 6.dp else 20.dp
            ),
            tonalElevation = if (isUser) 2.dp else 1.dp,
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isUser) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )

                if (!isUser && message.sources.isNotEmpty()) {
                    val linkContext = LocalContext.current
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        message.sources.forEach { source: GroundingSource ->
                            AssistChip(
                                onClick = {
                                    runCatching {
                                        linkContext.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(source.uri))
                                        )
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (source.sourceType == "MAPS") {
                                            Icons.Rounded.Place
                                        } else {
                                            Icons.Rounded.Public
                                        },
                                        contentDescription = source.sourceType,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = source.title,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isUser) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!isUser && ttsEnabled) {
                            IconButton(
                                onClick = onSpeakClick,
                                modifier = Modifier
                                    .size(34.dp)
                                    .minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = if (isSpeakingThis) {
                                        Icons.Rounded.VolumeOff
                                    } else {
                                        Icons.AutoMirrored.Rounded.VolumeUp
                                    },
                                    contentDescription = if (isSpeakingThis) {
                                        stringResource(R.string.cd_stop_speaking)
                                    } else {
                                        stringResource(R.string.cd_speak_reply)
                                    },
                                    tint = if (isSpeakingThis) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = onCopyClick,
                            modifier = Modifier
                                .size(34.dp)
                                .minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = stringResource(R.string.cd_copy_message),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingBubble(streamingText: String) {
    val infiniteTransition = rememberInfiniteTransition(label = "typing")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(650),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = 6.dp,
                bottomEnd = 20.dp
            ),
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = pulse))
                    )
                    Text(
                        text = if (streamingText.isBlank()) "আরিয়া ভাবছে... / Aria is thinking..."
                        else "আরিয়া লিখছে...",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (streamingText.isNotBlank()) {
                    Text(
                        text = streamingText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineReplyErrorBubble(
    message: String,
    showRetry: Boolean,
    onRetry: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        Surface(
            color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = 6.dp,
                bottomEnd = 20.dp
            ),
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (showRetry) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .clickable(onClick = onRetry)
                            .minimumInteractiveComponentSize()
                            .testTag("inline_retry_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.retry),
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.retry),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceListeningBar(
    voiceUiState: VoiceUiState,
    onToggleVoiceLocale: () -> Unit,
    onStopListening: () -> Unit,
    onCancelListening: () -> Unit
) {
    val normalizedLevel = (voiceUiState.rmsDb / 10f).coerceIn(0.12f, 1f)
    val barMultipliers = listOf(0.55f, 0.85f, 1.0f, 0.78f, 0.48f)
    val isEnglish = voiceUiState.voiceLocale == VoiceRecognitionLocale.ENGLISH
    val statusPrompt = when {
        !voiceUiState.isSpeechReady ->
            if (isEnglish) "Preparing microphone..." else "মাইক্রোফোন প্রস্তুত হচ্ছে..."
        isEnglish -> "Listening (English)... Speak now"
        else -> "শুনছি (বাংলা)... এখন বলুন"
    }

    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("voice_listening_bar")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Animated voice level waveform + active status
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.height(24.dp)
                    ) {
                        barMultipliers.forEachIndexed { index, factor ->
                            val targetFraction = (normalizedLevel * factor).coerceIn(0.2f, 1f)
                            val animatedFraction by animateFloatAsState(
                                targetValue = targetFraction,
                                animationSpec = tween(durationMillis = 120),
                                label = "voice_bar_$index"
                            )
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height((22f * animatedFraction).dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }

                    Text(
                        text = statusPrompt,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Voice recognition language switcher pill (বাংলা <-> EN)
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50.dp))
                        .clickable(onClick = onToggleVoiceLocale)
                        .minimumInteractiveComponentSize()
                        .testTag("voice_locale_toggle")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Translate,
                            contentDescription = stringResource(R.string.cd_switch_voice_language),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = voiceUiState.voiceLocale.shortLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Real-time partial transcript display
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = voiceUiState.partialTranscript.ifBlank {
                                if (isEnglish) "Live transcript will appear here..."
                                else "আপনার কথা এখানে রিয়েল-টাইমে দেখা যাবে..."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (voiceUiState.partialTranscript.isBlank()) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (voiceUiState.isVoiceAutoSend) {
                                if (isEnglish) "Auto-send enabled" else "কথা শেষে স্বয়ংক্রিয়ভাবে পাঠানো হবে"
                            } else {
                                if (isEnglish) "Drafts into message box" else "কথা টেক্সট বক্সে যোগ হবে"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(
                    onClick = onCancelListening,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("voice_cancel_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_cancel_voice),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }

                FilledIconButton(
                    onClick = onStopListening,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("voice_stop_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.cd_stop_voice)
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    showRetry: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            if (showRetry) {
                IconButton(
                    onClick = onRetry,
                    modifier = Modifier.testTag("retry_message_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.retry),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("Aria Message", text))
    Toast.makeText(context, "কপি করা হয়েছে / Copied", Toast.LENGTH_SHORT).show()
}
