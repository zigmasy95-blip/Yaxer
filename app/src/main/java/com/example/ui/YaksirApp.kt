package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.auth.GoogleAuthHelper
import com.example.data.LocalAppSettings
import com.example.data.YaksirPreferences
import com.example.data.YaksirRepository
import com.example.i18n.AppLanguage
import com.example.i18n.LocalStrings
import com.example.i18n.stringsFor
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.ChatsListScreen
import com.example.ui.screens.CommunityScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StoreScreen
import com.example.ui.theme.AccentStyle
import com.example.ui.theme.YaksirTheme
import com.example.util.YaksirNotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

@Composable
fun YaksirApp(initialChatId: String? = null) {
    val context = LocalContext.current
    val preferences = remember(context) { YaksirPreferences(context.applicationContext) }
    val localSettings by preferences.settingsFlow.collectAsStateWithLifecycle(initialValue = LocalAppSettings())
    val coroutineScope = rememberCoroutineScope()
    val isFirebaseReady = remember(context) {
        FirebaseApp.getApps(context.applicationContext).isNotEmpty()
    }

    val strings = remember(localSettings.language) { stringsFor(localSettings.language) }
    val layoutDirection = if (localSettings.language == AppLanguage.AR) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(
        LocalStrings provides strings,
        LocalLayoutDirection provides layoutDirection
    ) {
        if (!isFirebaseReady) {
            YaksirTheme(themePreference = localSettings.themePreference) {
                MissingFirebaseConfigScreen(
                    currentLanguage = localSettings.language,
                    onToggleLanguage = {
                        val next = if (localSettings.language == AppLanguage.AR) AppLanguage.EN else AppLanguage.AR
                        coroutineScope.launch { preferences.setLanguage(next) }
                    }
                )
            }
        } else {
            FirebaseBackedYaksirApp(
                initialChatId = initialChatId,
                preferences = preferences,
                localSettings = localSettings
            )
        }
    }
}

@Composable
private fun MissingFirebaseConfigScreen(
    currentLanguage: AppLanguage,
    onToggleLanguage: () -> Unit
) {
    val isArabic = currentLanguage == AppLanguage.AR
    Box(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 4.dp,
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = if (isArabic) "إعدادات Firebase غير مكتملة" else "Firebase Configuration Missing",
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = if (isArabic) {
                        "تم بناء هذا الملف بدون google-services.json. أضف GOOGLE_SERVICES_JSON و DEBUG_KEYSTORE_BASE64 في أسرار GitHub ثم أعد بناء التطبيق."
                    } else {
                        "This APK was built without google-services.json. Add GOOGLE_SERVICES_JSON and DEBUG_KEYSTORE_BASE64 to GitHub Actions secrets and rebuild."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                FilledTonalButton(onClick = onToggleLanguage) {
                    Text(if (isArabic) "English" else "العربية")
                }
            }
        }
    }
}

@Composable
private fun FirebaseBackedYaksirApp(
    initialChatId: String?,
    preferences: YaksirPreferences,
    localSettings: LocalAppSettings
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val strings = LocalStrings.current

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var isRestoringSavedSession by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    // Save the signed-in Google account on first login and keep it persisted while installed
    LaunchedEffect(currentUser?.uid) {
        val u = currentUser
        if (u != null) {
            isRestoringSavedSession = false
            preferences.saveSignedInAccount(
                uid = u.uid,
                email = u.email.orEmpty(),
                displayName = u.displayName.orEmpty()
            )
        }
    }

    // If user previously signed in and hasn't signed out, silently restore session on launch
    LaunchedEffect(localSettings.keepSignedIn, currentUser?.uid) {
        if (currentUser == null && localSettings.keepSignedIn) {
            isRestoringSavedSession = true
            val cm = CredentialManager.create(context)
            GoogleAuthHelper.attemptAutoSignIn(
                context = context,
                credentialManager = cm,
                onAuthSuccess = {
                    currentUser = Firebase.auth.currentUser
                    isRestoringSavedSession = false
                },
                onUnauthenticated = {
                    isRestoringSavedSession = false
                },
                scope = coroutineScope
            )
        }
    }

    val user = currentUser
    if (user == null && isRestoringSavedSession) {
        YaksirTheme(themePreference = localSettings.themePreference) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(strings.restoringSession)
                }
            }
        }
    } else if (user == null) {
        YaksirTheme(themePreference = localSettings.themePreference) {
            AuthScreen(
                currentLanguage = localSettings.language,
                savedAccount = localSettings.savedAccount,
                onChangeLanguage = { lang ->
                    coroutineScope.launch { preferences.setLanguage(lang) }
                },
                onAuthSuccess = { currentUser = Firebase.auth.currentUser }
            )
        }
    } else {
        val uid = user.uid
        androidx.compose.runtime.key(uid) {
            AuthenticatedYaksirShell(
                currentUserId = uid,
                displayName = user.displayName,
                email = user.email,
                initialChatId = initialChatId,
                preferences = preferences
            )
        }
    }
}

@Composable
private fun AuthenticatedYaksirShell(
    currentUserId: String,
    displayName: String?,
    email: String?,
    initialChatId: String?,
    preferences: YaksirPreferences
) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val vm: YaksirViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                YaksirViewModel(
                    repository = YaksirRepository(db),
                    preferences = preferences,
                    currentUserId = currentUserId,
                    userDisplayName = displayName,
                    userEmail = email
                )
            }
        }
    )

    val settings by vm.settings.collectAsStateWithLifecycle()
    val profileState by vm.profileState.collectAsStateWithLifecycle()
    val chatsState by vm.chatsState.collectAsStateWithLifecycle()
    val directoryState by vm.directoryState.collectAsStateWithLifecycle()
    val communityState by vm.communityState.collectAsStateWithLifecycle()
    val backupState by vm.backupState.collectAsStateWithLifecycle()
    val messagesState by vm.messagesState.collectAsStateWithLifecycle()
    val selectedChatId by vm.selectedChatId.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val bannerMessage by vm.bannerMessage.collectAsStateWithLifecycle()
    val restoredBackupPreview by vm.restoredBackupPreview.collectAsStateWithLifecycle()
    val currentTimeMillis by vm.currentTimeMillis.collectAsStateWithLifecycle()
    val isBusy by vm.isBusy.collectAsStateWithLifecycle()

    val profile = (profileState as? UiState.Success)?.data
    val accentStyle = if (profile?.activeAccent == "ROYAL_GOLD") AccentStyle.ROYAL_GOLD else AccentStyle.EMERALD

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.clearBanner()
        }
    }

    LaunchedEffect(initialChatId) {
        if (!initialChatId.isNullOrBlank()) {
            vm.selectChat(initialChatId)
        }
    }

    // Instant Notification Monitor for incoming encrypted messages
    val lastKnownMessageTimes = remember { mutableStateMapOf<String, Long>() }
    var initialSyncComplete by remember { mutableStateOf(false) }
    LaunchedEffect(chatsState, settings.notificationsEnabled) {
        val chats = (chatsState as? UiState.Success)?.data ?: return@LaunchedEffect
        if (!initialSyncComplete) {
            chats.forEach { chat ->
                lastKnownMessageTimes[chat.id] = chat.lastMessageAt?.toDate()?.time ?: 0L
            }
            initialSyncComplete = true
        } else if (settings.notificationsEnabled) {
            val myName = profile?.displayName ?: displayName ?: ""
            chats.forEach { chat ->
                val newTime = chat.lastMessageAt?.toDate()?.time ?: 0L
                val oldTime = lastKnownMessageTimes[chat.id] ?: 0L
                if (newTime > oldTime && chat.lastMessageSenderName != myName && chat.id != selectedChatId) {
                    YaksirNotificationHelper.showIncomingMessageNotification(
                        context = context,
                        chatId = chat.id,
                        chatTitle = chat.title,
                        senderName = chat.lastMessageSenderName,
                        preview = chat.lastMessagePreview
                    )
                }
                lastKnownMessageTimes[chat.id] = newTime
            }
        }
    }

    YaksirTheme(
        themePreference = settings.themePreference,
        accentStyle = accentStyle
    ) {
        val activeChats = (chatsState as? UiState.Success)?.data ?: emptyList()
        val activeChat = activeChats.firstOrNull { it.id == selectedChatId }

        if (activeChat != null) {
            ChatDetailScreen(
                chat = activeChat,
                currentUserId = currentUserId,
                profile = profile,
                messagesState = messagesState,
                currentTimeMillis = currentTimeMillis,
                currentPassphrase = settings.chatPassphrases[activeChat.id],
                currentLanguage = settings.language,
                isBusy = isBusy,
                decryptMessage = { msg -> vm.decryptMessage(msg, settings.chatPassphrases) },
                onBack = { vm.selectChat(null) },
                onSendText = { txt -> vm.sendTextMessage(activeChat, txt) },
                onSendSticker = { stkId -> vm.sendStickerMessage(activeChat, stkId) },
                onSendPhoto = { uri -> vm.sendPhotoAttachment(context, activeChat, uri) },
                onSendFile = { uri -> vm.sendFileAttachment(context, activeChat, uri) },
                onChangeTimer = { sec -> vm.setAutoDeleteTimer(activeChat.id, sec) },
                onSetPassphrase = { pass -> vm.setChatPassphrase(activeChat.id, pass) },
                onPurgeExpired = { msgId -> vm.purgeExpiredMessage(activeChat.id, msgId) }
            )
            return@YaksirTheme
        }

        var selectedTab by rememberSaveable { mutableIntStateOf(0) }

        val tabs = listOf(
            Triple(strings.tabChats, Icons.Filled.ChatBubble, Icons.Outlined.ChatBubbleOutline),
            Triple(strings.tabCommunity, Icons.Filled.Forum, Icons.Outlined.Forum),
            Triple(strings.tabStore, Icons.Filled.Storefront, Icons.Outlined.Storefront),
            Triple(strings.tabSettings, Icons.Filled.Settings, Icons.Outlined.Settings)
        )

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!useNavRail) {
                        NavigationBar {
                            tabs.forEachIndexed { idx, (label, filled, outlined) ->
                                NavigationBarItem(
                                    selected = selectedTab == idx,
                                    onClick = { selectedTab = idx },
                                    icon = { Icon(if (selectedTab == idx) filled else outlined, contentDescription = label) },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("nav_tab_$idx")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavRail) {
                        NavigationRail {
                            tabs.forEachIndexed { idx, (label, filled, outlined) ->
                                NavigationRailItem(
                                    selected = selectedTab == idx,
                                    onClick = { selectedTab = idx },
                                    icon = { Icon(if (selectedTab == idx) filled else outlined, contentDescription = label) },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("nav_rail_$idx")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        when (selectedTab) {
                            0 -> ChatsListScreen(
                                chatsState = chatsState,
                                directoryState = directoryState,
                                profile = profile,
                                searchQuery = searchQuery,
                                onSearchChange = vm::updateSearchQuery,
                                onOpenChat = vm::selectChat,
                                onCreateDirectChat = vm::createDirectChat,
                                onCreateGroupChat = vm::createGroupChat,
                                onJoinGroupByCode = vm::joinGroupByCode
                            )
                            1 -> CommunityScreen(
                                communityState = communityState,
                                profile = profile,
                                currentUserId = currentUserId,
                                currentLanguage = settings.language,
                                isBusy = isBusy,
                                onCreatePost = vm::createCommunityPost,
                                onToggleLike = vm::toggleLikePost
                            )
                            2 -> StoreScreen(
                                profile = profile,
                                currentLanguage = settings.language,
                                onClaimTask = vm::claimDailyTask,
                                onPurchasePack = { pack -> vm.purchaseStickerPack(pack, strings.notEnoughCoins) },
                                onPurchaseFeature = { feat -> vm.purchaseFeature(feat, strings.notEnoughCoins) },
                                onToggleRoyalGoldAccent = vm::toggleRoyalGoldAccent
                            )
                            3 -> SettingsScreen(
                                settings = settings,
                                profile = profile,
                                backupState = backupState,
                                restoredBackupPreview = restoredBackupPreview,
                                isBusy = isBusy,
                                onSetTheme = vm::setThemePreference,
                                onSetLanguage = vm::setLanguage,
                                onToggleNotifications = vm::setNotificationsEnabled,
                                onBackupToCloud = { pwd -> vm.createEncryptedCloudBackup(pwd, strings.backupSuccessMsg) },
                                onRestoreFromCloud = { pwd -> vm.restoreEncryptedCloudBackup(pwd, strings.restoreErrorMsg) },
                                onExportEncryptedFile = { uri, pwd -> vm.exportEncryptedBackupToUri(context, uri, pwd, strings.backupSuccessMsg) },
                                onImportEncryptedFile = { uri, pwd -> vm.importEncryptedBackupFromUri(context, uri, pwd, strings.restoreErrorMsg) },
                                onDismissRestoredPreview = vm::clearRestoredPreview,
                                onSignOut = {
                                    scope.launch {
                                        preferences.clearSavedAccount()
                                        GoogleAuthHelper.signOut(credentialManager, scope)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
