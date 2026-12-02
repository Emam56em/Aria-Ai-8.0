package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.AriaDatabase
import com.example.data.local.AriaPreferencesStore
import com.example.data.local.LocalAriaPrefs
import com.example.data.repository.AriaRepository
import com.example.firebase.FirebaseAuthManager
import com.example.firebase.configureAppCheck
import com.example.model.StudioToolTab
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.theme.AriaTheme
import com.example.ui.viewmodel.AriaViewModel
import com.example.voice.AriaVoiceManager
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.launch

private const val ROUTE_HOME = "home"
private const val ROUTE_CHAT = "chat"
private const val ROUTE_STUDIO = "studio"
private const val ROUTE_MEMORY = "memory"
private const val ROUTE_SETTINGS = "settings"

private data class AriaNavItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or Firebase AI operations.
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            val activityContext = LocalContext.current
            val scope = rememberCoroutineScope()
            val prefsStore = remember { AriaPreferencesStore(activityContext.applicationContext) }
            val authManager = remember { FirebaseAuthManager(activityContext.applicationContext) }
            val localPrefs by prefsStore.prefsFlow.collectAsStateWithLifecycle(
                initialValue = LocalAriaPrefs()
            )
            val currentUser by authManager.authUserFlow.collectAsStateWithLifecycle(
                initialValue = authManager.auth.currentUser
            )

            var isSigningIn by remember { mutableStateOf(false) }
            var authError by remember { mutableStateOf<String?>(null) }

            val useDarkTheme = localPrefs.darkThemeOverride ?: true

            AriaTheme(darkTheme = useDarkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val user = currentUser
                    if (user == null) {
                        AuthScreen(
                            isSigningIn = isSigningIn,
                            errorMessage = authError,
                            onAttemptAutoSignIn = {
                                scope.launch {
                                    authManager.attemptAutoSignIn(activityContext)
                                }
                            },
                            onGoogleSignInClick = {
                                if (!isSigningIn) {
                                    isSigningIn = true
                                    authError = null
                                    scope.launch {
                                        val res = authManager.signInWithGoogle(activityContext)
                                        isSigningIn = false
                                        res.onFailure { err ->
                                            authError = err.localizedMessage
                                        }
                                    }
                                }
                            },
                            onDismissError = { authError = null }
                        )
                    } else {
                        key(user.uid) {
                            AriaAppShell(
                                user = user,
                                authManager = authManager,
                                prefsStore = prefsStore,
                                onSignOut = {
                                    scope.launch {
                                        authManager.signOut(activityContext)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasExtra("FIREBASE_APPCHECK_DEBUG_TOKEN")) {
            configureAppCheck(this, intent)
        }
    }
}

@Composable
private fun AriaAppShell(
    user: FirebaseUser,
    authManager: FirebaseAuthManager,
    prefsStore: AriaPreferencesStore,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val viewModel: AriaViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val roomDb = AriaDatabase.getInstance(app)
                val repository = AriaRepository(
                    userId = user.uid,
                    firestore = authManager.firestore,
                    auth = authManager.auth,
                    localDb = roomDb,
                    prefsStore = prefsStore,
                    appContext = app.applicationContext
                )
                val voiceManager = AriaVoiceManager(app)
                AriaViewModel(
                    repository = repository,
                    prefsStore = prefsStore,
                    voiceManager = voiceManager,
                    initialDisplayName = user.displayName
                )
            }
        }
    )

    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val localPrefs by viewModel.localPrefs.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val memoriesState by viewModel.memoriesState.collectAsStateWithLifecycle()
    val decisionsState by viewModel.decisionsState.collectAsStateWithLifecycle()
    val chatUiState by viewModel.chatUiState.collectAsStateWithLifecycle()
    val voiceUiState by viewModel.voiceUiState.collectAsStateWithLifecycle()
    val liveVoiceUiState by viewModel.liveVoiceUiState.collectAsStateWithLifecycle()
    val imageStudioState by viewModel.imageStudioState.collectAsStateWithLifecycle()
    val docAudioState by viewModel.docAudioState.collectAsStateWithLifecycle()
    val decideSearchState by viewModel.decideSearchState.collectAsStateWithLifecycle()
    val memoryActionMessage by viewModel.memoryActionMessage.collectAsStateWithLifecycle()

    var selectedStudioTab by remember { mutableStateOf(StudioToolTab.LIVE) }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { /* External camera app handles capture */ }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.startVoiceListening()
    }
    fun startVoiceAssistant() {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            viewModel.startVoiceListening()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val navItems = remember {
        listOf(
            AriaNavItem(
                route = ROUTE_HOME,
                labelRes = R.string.nav_home,
                selectedIcon = Icons.Rounded.Home,
                unselectedIcon = Icons.Outlined.Home,
                testTag = "nav_home_tab"
            ),
            AriaNavItem(
                route = ROUTE_CHAT,
                labelRes = R.string.nav_chat,
                selectedIcon = Icons.Rounded.ChatBubble,
                unselectedIcon = Icons.Outlined.ChatBubbleOutline,
                testTag = "nav_chat_tab"
            ),
            AriaNavItem(
                route = ROUTE_STUDIO,
                labelRes = R.string.nav_studio,
                selectedIcon = Icons.Rounded.AutoAwesome,
                unselectedIcon = Icons.Outlined.AutoAwesome,
                testTag = "nav_studio_tab"
            ),
            AriaNavItem(
                route = ROUTE_MEMORY,
                labelRes = R.string.nav_memory,
                selectedIcon = Icons.Rounded.Psychology,
                unselectedIcon = Icons.Outlined.Psychology,
                testTag = "nav_memory_tab"
            ),
            AriaNavItem(
                route = ROUTE_SETTINGS,
                labelRes = R.string.nav_settings,
                selectedIcon = Icons.Rounded.Settings,
                unselectedIcon = Icons.Outlined.Settings,
                testTag = "nav_settings_tab"
            )
        )
    }

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        navItems.forEach { item ->
                            val selected = currentDestination?.hierarchy?.any { it.route == item.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(item.labelRes),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier.fillMaxSize().padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        navItems.forEach { item ->
                            val selected = currentDestination?.hierarchy?.any { it.route == item.route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(item.labelRes),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_HOME,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(ROUTE_HOME) {
                        DashboardScreen(
                            onOpenChat = { navigateTo(ROUTE_CHAT) },
                            onOpenMemory = { navigateTo(ROUTE_MEMORY) },
                            onOpenSettings = { navigateTo(ROUTE_SETTINGS) },
                            onStartVoice = ::startVoiceAssistant,
                            onOpenCamera = {
                                cameraLauncher.launch(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
                            },
                            onOpenPhoneSettings = {
                                context.startActivity(Intent(AndroidSettings.ACTION_SETTINGS))
                            },
                            onOpenStudioTab = { tab ->
                                selectedStudioTab = tab
                                navigateTo(ROUTE_STUDIO)
                            }
                        )
                    }

                    composable(ROUTE_CHAT) {
                        ChatScreen(
                            profile = profile,
                            messagesState = messagesState,
                            chatUiState = chatUiState,
                            voiceUiState = voiceUiState,
                            onInputChanged = viewModel::onInputTextChanged,
                            onSendClicked = { viewModel.sendMessage() },
                            onQuickPromptClicked = { prompt ->
                                viewModel.sendMessage(overrideText = prompt)
                            },
                            onRetryClicked = viewModel::retryLastFailedMessage,
                            onDismissError = viewModel::dismissError,
                            onStartListening = viewModel::startVoiceListening,
                            onStopListening = viewModel::stopVoiceListening,
                            onCancelListening = viewModel::cancelVoiceListening,
                            onToggleVoiceLocale = viewModel::toggleVoiceLocale,
                            onDismissVoiceError = viewModel::dismissVoiceError,
                            onSpeakMessage = viewModel::speakMessage,
                            onCycleLanguageMode = viewModel::setLanguageMode,
                            onSelectChatModel = viewModel::selectChatModel,
                            onToggleSearchGrounding = viewModel::toggleSearchGrounding,
                            onToggleMapsGrounding = viewModel::toggleMapsGrounding
                        )
                    }

                    composable(ROUTE_STUDIO) {
                        StudioScreen(
                            selectedTab = selectedStudioTab,
                            onSelectTab = { selectedStudioTab = it },
                            liveVoiceUiState = liveVoiceUiState,
                            onSelectLiveMode = viewModel::setLiveSessionMode,
                            onStartLiveSession = viewModel::startLiveVoiceSession,
                            onStopLiveSession = viewModel::stopLiveVoiceSession,
                            onClearLiveTranscripts = viewModel::clearLiveTranscripts,
                            imageStudioState = imageStudioState,
                            onImagePromptChange = viewModel::onImagePromptChange,
                            onImageAspectRatioChange = viewModel::onImageAspectRatioChange,
                            onSourceImageSelected = viewModel::onSourceImageSelected,
                            onGenerateOrEditImage = viewModel::generateOrEditImage,
                            docAudioState = docAudioState,
                            onSetAnalysisAudioMode = viewModel::setAnalysisAudioMode,
                            onAnalysisFilePicked = viewModel::onAnalysisFilePicked,
                            onDocInstructionChanged = viewModel::onDocInstructionChanged,
                            onAudioActionModeChanged = viewModel::onAudioActionModeChanged,
                            onRunDocOrAudioAnalysis = viewModel::runDocOrAudioAnalysis,
                            decideSearchState = decideSearchState,
                            savedDecisions = decisionsState,
                            onDecisionTopicChange = viewModel::onDecisionTopicChange,
                            onDecisionContextChange = viewModel::onDecisionContextChange,
                            onEvaluateDecision = viewModel::evaluateDecision,
                            onDeleteDecision = viewModel::deleteDecision,
                            onSearchQueryChange = viewModel::onSearchQueryChange,
                            onRunSmartSearch = viewModel::runSmartSearch
                        )
                    }

                    composable(ROUTE_MEMORY) {
                        MemoryScreen(
                            memoriesState = memoriesState,
                            actionMessage = memoryActionMessage,
                            onDismissActionMessage = viewModel::dismissMemoryActionMessage,
                            onAddMemory = viewModel::addMemory,
                            onUpdateMemory = viewModel::updateMemory,
                            onTogglePin = viewModel::toggleMemoryPin,
                            onDeleteMemory = viewModel::deleteMemory
                        )
                    }

                    composable(ROUTE_SETTINGS) {
                        SettingsScreen(
                            profile = profile,
                            localPrefs = localPrefs,
                            statusBanner = chatUiState.statusBanner,
                            onDismissStatusBanner = viewModel::clearStatusBanner,
                            onSaveProfile = viewModel::updateSettings,
                            onVoiceAutoSendChanged = viewModel::setVoiceAutoSend,
                            onThemeOverrideChanged = viewModel::setThemeOverride,
                            onClearChatHistory = viewModel::clearChatHistory,
                            accountEmail = user.email,
                            onSignOut = onSignOut
                        )
                    }
                }
            }
        }
    }
}
