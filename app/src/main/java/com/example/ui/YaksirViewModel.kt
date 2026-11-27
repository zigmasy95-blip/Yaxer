package com.example.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.YaksirCrypto
import com.example.data.ChatRoom
import com.example.data.ChatType
import com.example.data.CommunityPost
import com.example.data.DailyTaskDef
import com.example.data.DirectoryEntry
import com.example.data.EncryptedBackupRecord
import com.example.data.EncryptedMessage
import com.example.data.LocalAppSettings
import com.example.data.MessageType
import com.example.data.StickerPack
import com.example.data.StoreFeatureItem
import com.example.data.UserProfile
import com.example.data.YaksirCatalog
import com.example.data.YaksirPreferences
import com.example.data.YaksirRepository
import com.example.i18n.AppLanguage
import com.example.ui.theme.ThemePreference
import com.example.util.MediaHelper
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class DecryptedMessageItem(
    val raw: EncryptedMessage,
    val decryptedText: String,
    val isLockedWithPassphrase: Boolean,
    val fileName: String? = null,
    val fileMime: String? = null,
    val imageBase64: String? = null
)

class YaksirViewModel(
    private val repository: YaksirRepository,
    private val preferences: YaksirPreferences,
    private val currentUserId: String,
    private val userDisplayName: String?,
    private val userEmail: String?
) : ViewModel() {

    private val _selectedChatId = MutableStateFlow<String?>(null)
    val selectedChatId: StateFlow<String?> = _selectedChatId.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _restoredBackupPreview = MutableStateFlow<String?>(null)
    val restoredBackupPreview: StateFlow<String?> = _restoredBackupPreview.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    // Live 1-second ticker for disappearing message countdowns
    val currentTimeMillis: StateFlow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1000L)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = System.currentTimeMillis()
    )

    val settings: StateFlow<LocalAppSettings> = preferences.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = LocalAppSettings()
        )

    private fun <T> Flow<T>.asUiState(tag: String): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Stream error in $tag", rootError)
                emit(UiState.Error(rootError.localizedMessage ?: "Failed to load $tag"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val profileState: StateFlow<UiState<UserProfile?>> =
        repository.observeUserProfile(currentUserId).asUiState("profile")

    val chatsState: StateFlow<UiState<List<ChatRoom>>> =
        repository.observeChats(currentUserId).asUiState("chats")

    val directoryState: StateFlow<UiState<List<DirectoryEntry>>> =
        repository.observeDirectory(currentUserId).asUiState("directory")

    val communityState: StateFlow<UiState<List<CommunityPost>>> =
        repository.observeCommunityPosts().asUiState("community")

    val backupState: StateFlow<UiState<EncryptedBackupRecord?>> =
        repository.observeLatestCloudBackup(currentUserId).asUiState("backup")

    @OptIn(ExperimentalCoroutinesApi::class)
    val messagesState: StateFlow<UiState<List<EncryptedMessage>>> = _selectedChatId
        .flatMapLatest { chatId ->
            if (chatId.isNullOrBlank()) {
                flowOf(emptyList())
            } else {
                repository.observeMessages(chatId, currentUserId)
            }
        }
        .asUiState("messages")

    init {
        viewModelScope.launch {
            repository.ensureUserInitialized(userDisplayName, userEmail)
        }
    }

    fun selectChat(chatId: String?) {
        _selectedChatId.value = chatId
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun clearRestoredPreview() {
        _restoredBackupPreview.value = null
    }

    fun setThemePreference(theme: ThemePreference) {
        viewModelScope.launch { preferences.setThemePreference(theme) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { preferences.setLanguage(language) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setNotificationsEnabled(enabled) }
    }

    fun setChatPassphrase(chatId: String, passphrase: String?) {
        viewModelScope.launch {
            preferences.setChatPassphrase(chatId, passphrase)
            val newFingerprint = YaksirCrypto.computeKeyFingerprint(chatId, passphrase)
            repository.updateChatCustomPassphraseState(
                chatId = chatId,
                enabled = !passphrase.isNullOrBlank(),
                newFingerprint = newFingerprint
            )
        }
    }

    fun createDirectChat(peer: DirectoryEntry) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.createChatRoom(
                title = peer.displayName,
                chatType = ChatType.DIRECT,
                otherMemberUids = listOf(peer.userId),
                autoDeleteSeconds = 0L
            )
            _isBusy.value = false
            res.onSuccess { chatId -> _selectedChatId.value = chatId }
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun createGroupChat(title: String, selectedMemberUids: List<String>) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.createChatRoom(
                title = title,
                chatType = ChatType.GROUP,
                otherMemberUids = selectedMemberUids,
                autoDeleteSeconds = 0L
            )
            _isBusy.value = false
            res.onSuccess { chatId -> _selectedChatId.value = chatId }
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun joinGroupByCode(code: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.joinGroupByInviteCode(code)
            _isBusy.value = false
            res.onSuccess { chatId -> _selectedChatId.value = chatId }
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun setAutoDeleteTimer(chatId: String, seconds: Long) {
        viewModelScope.launch {
            val res = repository.updateChatAutoDelete(chatId, seconds)
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun sendTextMessage(chat: ChatRoom, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val profile = (profileState.value as? UiState.Success)?.data
        val senderName = profile?.displayName ?: userDisplayName ?: "User"
        val isVip = profile?.unlockedFeatures?.contains(YaksirCatalog.FEATURE_VIP_BADGE) == true
        val passphrase = settings.value.chatPassphrases[chat.id]

        viewModelScope.launch {
            val res = repository.sendEncryptedMessage(
                chat = chat,
                senderName = senderName,
                senderVip = isVip,
                messageType = MessageType.TEXT,
                plaintextPayload = clean,
                customPassphrase = passphrase,
                previewLabel = "🔒 ${clean.take(40)}"
            )
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun sendStickerMessage(chat: ChatRoom, stickerId: String) {
        val sticker = YaksirCatalog.allStickersById[stickerId] ?: return
        val profile = (profileState.value as? UiState.Success)?.data
        val senderName = profile?.displayName ?: userDisplayName ?: "User"
        val isVip = profile?.unlockedFeatures?.contains(YaksirCatalog.FEATURE_VIP_BADGE) == true
        val passphrase = settings.value.chatPassphrases[chat.id]

        viewModelScope.launch {
            val res = repository.sendEncryptedMessage(
                chat = chat,
                senderName = senderName,
                senderVip = isVip,
                messageType = MessageType.STICKER,
                plaintextPayload = "${sticker.emoji} ${sticker.labelAr}",
                customPassphrase = passphrase,
                stickerId = sticker.id,
                previewLabel = "${sticker.emoji} ${sticker.labelAr}"
            )
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun sendPhotoAttachment(context: Context, chat: ChatRoom, uri: Uri) {
        val profile = (profileState.value as? UiState.Success)?.data
        val senderName = profile?.displayName ?: userDisplayName ?: "User"
        val isVip = profile?.unlockedFeatures?.contains(YaksirCatalog.FEATURE_VIP_BADGE) == true
        val passphrase = settings.value.chatPassphrases[chat.id]

        viewModelScope.launch {
            _isBusy.value = true
            val prepared = MediaHelper.compressImageToBase64(context, uri)
            if (prepared == null) {
                _isBusy.value = false
                _bannerMessage.value = "Failed to process image"
                return@launch
            }
            val envelope = YaksirCrypto.packageFileEnvelope(
                fileName = "photo_${System.currentTimeMillis()}.jpg",
                mimeType = "image/jpeg",
                base64Preview = prepared.base64Jpeg
            )
            val res = repository.sendEncryptedMessage(
                chat = chat,
                senderName = senderName,
                senderVip = isVip,
                messageType = MessageType.IMAGE,
                plaintextPayload = envelope,
                customPassphrase = passphrase,
                fileName = "photo.jpg",
                fileSizeBytes = prepared.byteSize,
                previewLabel = "📷 صورة مشفرة"
            )
            _isBusy.value = false
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun sendFileAttachment(context: Context, chat: ChatRoom, uri: Uri) {
        val profile = (profileState.value as? UiState.Success)?.data
        val senderName = profile?.displayName ?: userDisplayName ?: "User"
        val isVip = profile?.unlockedFeatures?.contains(YaksirCatalog.FEATURE_VIP_BADGE) == true
        val passphrase = settings.value.chatPassphrases[chat.id]

        viewModelScope.launch {
            _isBusy.value = true
            val prepared = MediaHelper.readFileMetadataAndSmallPayload(context, uri)
            if (prepared == null) {
                _isBusy.value = false
                _bannerMessage.value = "Failed to read file"
                return@launch
            }
            val envelope = YaksirCrypto.packageFileEnvelope(
                fileName = prepared.fileName,
                mimeType = prepared.mimeType,
                base64Preview = prepared.base64Content
            )
            val res = repository.sendEncryptedMessage(
                chat = chat,
                senderName = senderName,
                senderVip = isVip,
                messageType = MessageType.FILE,
                plaintextPayload = envelope,
                customPassphrase = passphrase,
                fileName = prepared.fileName,
                fileSizeBytes = prepared.sizeBytes,
                previewLabel = "📎 ${prepared.fileName}"
            )
            _isBusy.value = false
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun purgeExpiredMessage(chatId: String, messageId: String) {
        viewModelScope.launch {
            repository.deleteMessage(chatId, messageId)
        }
    }

    fun decryptMessage(msg: EncryptedMessage, passphrases: Map<String, String>): DecryptedMessageItem {
        val decoded = YaksirCrypto.decryptText(
            ciphertextBase64 = msg.encryptedPayload,
            ivBase64 = msg.ivBase64,
            chatId = msg.chatId,
            customPassphrase = passphrases[msg.chatId]
        )
        if (decoded == null) {
            return DecryptedMessageItem(
                raw = msg,
                decryptedText = "",
                isLockedWithPassphrase = true
            )
        }
        val type = MessageType.fromRaw(msg.messageType)
        if (type == MessageType.IMAGE || type == MessageType.FILE) {
            val unpacked = YaksirCrypto.unpackFileEnvelope(decoded)
            if (unpacked != null) {
                return DecryptedMessageItem(
                    raw = msg,
                    decryptedText = unpacked.first,
                    isLockedWithPassphrase = false,
                    fileName = unpacked.first,
                    fileMime = unpacked.second,
                    imageBase64 = if (type == MessageType.IMAGE) unpacked.third else null
                )
            }
        }
        return DecryptedMessageItem(
            raw = msg,
            decryptedText = decoded,
            isLockedWithPassphrase = false
        )
    }

    fun createCommunityPost(content: String, stickerId: String?) {
        val profile = (profileState.value as? UiState.Success)?.data
        val authorName = profile?.displayName ?: userDisplayName ?: "User"
        val isVip = profile?.unlockedFeatures?.contains(YaksirCatalog.FEATURE_VIP_BADGE) == true
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.createCommunityPost(authorName, isVip, content, stickerId)
            _isBusy.value = false
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun toggleLikePost(post: CommunityPost) {
        viewModelScope.launch {
            val res = repository.toggleLikeCommunityPost(post)
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun claimDailyTask(task: DailyTaskDef) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            val res = repository.claimDailyTask(task, profile)
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun purchaseStickerPack(pack: StickerPack, notEnoughMsg: String) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        if (profile.coinBalance < pack.priceCoins) {
            _bannerMessage.value = notEnoughMsg
            return
        }
        viewModelScope.launch {
            val res = repository.purchaseStickerPack(pack, profile)
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun purchaseFeature(feature: StoreFeatureItem, notEnoughMsg: String) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        if (profile.coinBalance < feature.priceCoins) {
            _bannerMessage.value = notEnoughMsg
            return
        }
        viewModelScope.launch {
            val res = repository.purchaseFeature(feature, profile)
            res.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun toggleRoyalGoldAccent(enable: Boolean) {
        viewModelScope.launch {
            repository.setActiveAccent(if (enable) "ROYAL_GOLD" else "EMERALD")
        }
    }

    fun createEncryptedCloudBackup(password: String, successMsg: String) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        val chats = (chatsState.value as? UiState.Success)?.data ?: emptyList()
        val passphrases = settings.value.chatPassphrases

        viewModelScope.launch {
            _isBusy.value = true
            val result = runCatching {
                val recentMessages = repository.fetchRecentMessagesForBackup(chats, passphrases)
                val vault = withContext(Dispatchers.Default) {
                    val json = YaksirCrypto.buildBackupBundleJson(
                        userId = profile.userId,
                        displayName = profile.displayName,
                        coinBalance = profile.coinBalance,
                        unlockedPacks = profile.unlockedPacks,
                        unlockedFeatures = profile.unlockedFeatures,
                        chatSummaries = chats.map { it.id to it.title },
                        decryptedMessages = recentMessages
                    )
                    YaksirCrypto.encryptBackupJson(json, password)
                }
                repository.saveEncryptedCloudBackup(
                    vaultBackup = vault,
                    chatCount = chats.size.toLong(),
                    messageCount = recentMessages.size.toLong()
                ).getOrThrow()
            }
            _isBusy.value = false
            result.onSuccess { _bannerMessage.value = successMsg }
            result.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun restoreEncryptedCloudBackup(password: String, errorMsg: String) {
        val backup = (backupState.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            _isBusy.value = true
            val decrypted = withContext(Dispatchers.Default) {
                YaksirCrypto.decryptBackupJson(
                    encryptedBlob = backup.encryptedBlob,
                    saltBase64 = backup.saltBase64,
                    ivBase64 = backup.ivBase64,
                    password = password
                )
            }
            _isBusy.value = false
            if (decrypted == null) {
                _bannerMessage.value = errorMsg
            } else {
                _restoredBackupPreview.value = formatRestoredSummary(decrypted)
            }
        }
    }

    fun exportEncryptedBackupToUri(context: Context, uri: Uri, password: String, successMsg: String) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        val chats = (chatsState.value as? UiState.Success)?.data ?: emptyList()
        val passphrases = settings.value.chatPassphrases

        viewModelScope.launch {
            _isBusy.value = true
            val result = runCatching {
                val recentMessages = repository.fetchRecentMessagesForBackup(chats, passphrases)
                val encryptedJson = withContext(Dispatchers.Default) {
                    val rawJson = YaksirCrypto.buildBackupBundleJson(
                        userId = profile.userId,
                        displayName = profile.displayName,
                        coinBalance = profile.coinBalance,
                        unlockedPacks = profile.unlockedPacks,
                        unlockedFeatures = profile.unlockedFeatures,
                        chatSummaries = chats.map { it.id to it.title },
                        decryptedMessages = recentMessages
                    )
                    val vault = YaksirCrypto.encryptBackupJson(rawJson, password)
                    JSONObject().apply {
                        put("format", "YAKS_E2EE_V1")
                        put("salt", vault.saltBase64)
                        put("iv", vault.ivBase64)
                        put("blob", vault.encryptedBlob)
                    }.toString()
                }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(encryptedJson.toByteArray(Charsets.UTF_8))
                    } ?: error("Cannot open destination file")
                }
            }
            _isBusy.value = false
            result.onSuccess { _bannerMessage.value = successMsg }
            result.onFailure { _bannerMessage.value = it.localizedMessage }
        }
    }

    fun importEncryptedBackupFromUri(context: Context, uri: Uri, password: String, errorMsg: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val decrypted = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.use { it.readText() } ?: return@runCatching null
                    val obj = JSONObject(text)
                    YaksirCrypto.decryptBackupJson(
                        encryptedBlob = obj.getString("blob"),
                        saltBase64 = obj.getString("salt"),
                        ivBase64 = obj.getString("iv"),
                        password = password
                    )
                }.getOrNull()
            }
            _isBusy.value = false
            if (decrypted == null) {
                _bannerMessage.value = errorMsg
            } else {
                _restoredBackupPreview.value = formatRestoredSummary(decrypted)
            }
        }
    }

    private fun formatRestoredSummary(jsonStr: String): String {
        return try {
            val obj = JSONObject(jsonStr)
            val name = obj.optString("displayName", "User")
            val coins = obj.optLong("coinBalance", 0L)
            val chats = obj.optJSONArray("chats")?.length() ?: 0
            val msgs = obj.optJSONArray("messages")?.length() ?: 0
            "👤 $name\n🪙 $coins\n💬 Chats: $chats • Messages: $msgs"
        } catch (_: Exception) {
            jsonStr.take(300)
        }
    }

    private companion object {
        const val TAG = "YaksirVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
