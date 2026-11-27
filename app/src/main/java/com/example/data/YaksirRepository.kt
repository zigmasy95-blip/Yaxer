package com.example.data

import android.content.Context
import com.example.R
import com.example.crypto.YaksirCrypto
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class YaksirRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun todayString(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    private fun generateShortCode(prefix: String): String {
        val raw = UUID.randomUUID().toString().replace("-", "").uppercase(Locale.US).take(6)
        return "$prefix-$raw"
    }

    private fun <T> Flow<T>.logAndRethrowFirestoreErrors(
        uid: String,
        operationType: OperationType,
        path: String
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }

    suspend fun ensureUserInitialized(displayName: String?, email: String?): Result<Unit> {
        var path = "users"
        return try {
            val uid = requireUserId()
            val cleanName = displayName?.trim()?.takeIf { it.isNotBlank() }?.take(80)
                ?: email?.substringBefore("@")?.take(40)
                ?: "مستخدم ياكسر"
            val cleanEmail = email?.trim()?.take(120) ?: ""
            val today = todayString()

            val userRef = db.collection("users").document(uid)
            path = userRef.path
            val userSnap = userRef.get().await()
            if (!userSnap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to cleanName,
                    "email" to cleanEmail,
                    "coinBalance" to 100L,
                    "unlockedPacks" to listOf("pack_classic"),
                    "unlockedFeatures" to emptyList<String>(),
                    "claimedTasksDate" to today,
                    "claimedTaskIds" to emptyList<String>(),
                    "messagesSentToday" to 0L,
                    "communityPostsToday" to 0L,
                    "activeAccent" to "EMERALD",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                userRef.set(payload).await()
            } else {
                val existingDate = userSnap.getString("claimedTasksDate") ?: ""
                if (existingDate != today) {
                    userRef.update(
                        mapOf(
                            "claimedTasksDate" to today,
                            "claimedTaskIds" to emptyList<String>(),
                            "messagesSentToday" to 0L,
                            "communityPostsToday" to 0L,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            val dirRef = db.collection("directory").document(uid)
            path = dirRef.path
            val dirSnap = dirRef.get().await()
            if (!dirSnap.exists()) {
                val handle = "YK-${uid.take(6).uppercase(Locale.US)}"
                dirRef.set(
                    mapOf(
                        "userId" to uid,
                        "displayName" to cleanName,
                        "inviteHandle" to handle,
                        "vipBadge" to false,
                        "discoverable" to true,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            // Ensure the user has at least a welcome encrypted personal vault chat on first launch
            val existingChats = db.collection("chats")
                .whereArrayContains("memberUids", uid)
                .limit(1)
                .get()
                .await()
            if (existingChats.isEmpty) {
                createChatRoom(
                    title = "ملاحظاتي المشفرة • Encrypted Vault",
                    chatType = ChatType.DIRECT,
                    otherMemberUids = emptyList(),
                    autoDeleteSeconds = 0L
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Refusing cross-user profile observation" }
        val docRef = db.collection("users").document(userId)
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        UserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.GET, docRef.path)
        )
    }

    fun observeChats(userId: String): Flow<List<ChatRoom>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Refusing cross-user chat list observation" }
        val query = db.collection("chats")
            .whereArrayContains("memberUids", userId)
        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatRoom::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: it.createdAt }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, "chats")
        )
    }

    fun observeDirectory(currentUserId: String): Flow<List<DirectoryEntry>> = flow {
        val uid = requireUserId()
        val query = db.collection("directory")
            .whereEqualTo("discoverable", true)
        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DirectoryEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).filter { it.userId != currentUserId }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, "directory")
        )
    }

    fun observeMessages(chatId: String, currentUserId: String): Flow<List<EncryptedMessage>> = flow {
        val uid = requireUserId()
        check(uid == currentUserId) { "Refusing cross-user message observation" }
        val path = "chats/$chatId/messages"
        val query = db.collection("chats").document(chatId)
            .collection("messages")
            .whereArrayContains("memberUids", currentUserId)
        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        EncryptedMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeCommunityPosts(): Flow<List<CommunityPost>> = flow {
        val uid = requireUserId()
        val query = db.collection("community_posts")
            .whereEqualTo("visibility", "COMMUNITY")
        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CommunityPost::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, "community_posts")
        )
    }

    fun observeLatestCloudBackup(userId: String): Flow<EncryptedBackupRecord?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Refusing cross-user backup observation" }
        val docRef = db.collection("users").document(userId).collection("backups").document("latest")
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        EncryptedBackupRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.GET, docRef.path)
        )
    }

    suspend fun createChatRoom(
        title: String,
        chatType: ChatType,
        otherMemberUids: List<String>,
        autoDeleteSeconds: Long = 0L
    ): Result<String> {
        var path = "chats"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().take(80).ifBlank { "محادثة مشفرة" }
            val members = (listOf(uid) + otherMemberUids).distinct().take(50)
            val chatRef = db.collection("chats").document()
            val chatId = chatRef.id
            path = chatRef.path
            val inviteCode = generateShortCode("YK")
            val fingerprint = YaksirCrypto.computeKeyFingerprint(chatId)
            val senderName = auth.currentUser?.displayName?.take(80) ?: "User"

            val chatPayload = mapOf(
                "title" to cleanTitle,
                "chatType" to chatType.name,
                "ownerId" to uid,
                "memberUids" to members,
                "inviteCode" to inviteCode,
                "autoDeleteSeconds" to autoDeleteSeconds,
                "encryptionFingerprint" to fingerprint,
                "customPassphrase" to false,
                "lastMessagePreview" to "🔐 AES-256",
                "lastMessageSenderName" to senderName,
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            chatRef.set(chatPayload).await()

            if (chatType == ChatType.GROUP) {
                val inviteRef = db.collection("chat_invites").document(inviteCode)
                inviteRef.set(
                    mapOf(
                        "chatId" to chatId,
                        "title" to cleanTitle,
                        "ownerId" to uid,
                        "active" to true,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            // Send initial encrypted welcome system message
            val encryptedWelcome = YaksirCrypto.encryptText(
                plaintext = "🔐 تم تفعيل التشفير الشامل لهذه المحادثة (AES-256-GCM).",
                chatId = chatId
            )
            val msgRef = chatRef.collection("messages").document()
            msgRef.set(
                mapOf(
                    "chatId" to chatId,
                    "senderId" to uid,
                    "senderName" to senderName,
                    "senderVip" to false,
                    "memberUids" to members,
                    "messageType" to MessageType.SYSTEM.name,
                    "encryptedPayload" to encryptedWelcome.ciphertextBase64,
                    "ivBase64" to encryptedWelcome.ivBase64,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun joinGroupByInviteCode(rawCode: String): Result<String> {
        val code = rawCode.trim().uppercase(Locale.US)
        var path = "chat_invites/$code"
        return try {
            val uid = requireUserId()
            require(code.matches(Regex("^[a-zA-Z0-9_\\-]{4,24}$"))) { "Invalid invite code format" }
            val inviteSnap = db.collection("chat_invites").document(code).get().await()
            if (!inviteSnap.exists()) {
                return Result.failure(IllegalArgumentException("Invite code not found"))
            }
            val chatId = inviteSnap.getString("chatId")
                ?: return Result.failure(IllegalStateException("Invalid invite record"))
            val chatRef = db.collection("chats").document(chatId)
            path = chatRef.path
            chatRef.update(
                mapOf(
                    "memberUids" to FieldValue.arrayUnion(uid),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateChatAutoDelete(chatId: String, seconds: Long): Result<Unit> {
        val path = "chats/$chatId"
        return try {
            requireUserId()
            require(seconds in listOf(0L, 10L, 30L, 300L, 3600L, 86400L)) { "Unsupported timer" }
            db.collection("chats").document(chatId).update(
                mapOf(
                    "autoDeleteSeconds" to seconds,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateChatCustomPassphraseState(
        chatId: String,
        enabled: Boolean,
        newFingerprint: String
    ): Result<Unit> {
        val path = "chats/$chatId"
        return try {
            requireUserId()
            db.collection("chats").document(chatId).update(
                mapOf(
                    "customPassphrase" to enabled,
                    "encryptionFingerprint" to newFingerprint.take(64),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendEncryptedMessage(
        chat: ChatRoom,
        senderName: String,
        senderVip: Boolean,
        messageType: MessageType,
        plaintextPayload: String,
        customPassphrase: String?,
        stickerId: String? = null,
        fileName: String? = null,
        fileSizeBytes: Long? = null,
        previewLabel: String
    ): Result<Unit> {
        val path = "chats/${chat.id}/messages"
        return try {
            val uid = requireUserId()
            val encrypted = YaksirCrypto.encryptText(
                plaintext = plaintextPayload,
                chatId = chat.id,
                customPassphrase = customPassphrase
            )
            require(encrypted.ciphertextBase64.length <= 345_000) { "Attachment exceeds max encrypted size" }

            val expiresAtMillis = if (chat.autoDeleteSeconds > 0L) {
                System.currentTimeMillis() + (chat.autoDeleteSeconds * 1000L)
            } else {
                null
            }

            val msgRef = db.collection("chats").document(chat.id).collection("messages").document()
            val msgPayload = mapOf(
                "chatId" to chat.id,
                "senderId" to uid,
                "senderName" to senderName.take(80).ifBlank { "User" },
                "senderVip" to senderVip,
                "memberUids" to chat.memberUids,
                "messageType" to messageType.name,
                "encryptedPayload" to encrypted.ciphertextBase64,
                "ivBase64" to encrypted.ivBase64,
                "stickerId" to stickerId?.take(60),
                "fileName" to fileName?.take(120),
                "fileSizeBytes" to fileSizeBytes,
                "expiresAtMillis" to expiresAtMillis,
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            msgRef.set(msgPayload).await()

            db.collection("chats").document(chat.id).update(
                mapOf(
                    "lastMessagePreview" to previewLabel.take(200),
                    "lastMessageSenderName" to senderName.take(80).ifBlank { "User" },
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            // Increment daily message counter for daily task progress
            db.collection("users").document(uid).update(
                mapOf(
                    "messagesSentToday" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(chatId: String, messageId: String): Result<Unit> {
        val path = "chats/$chatId/messages/$messageId"
        return try {
            requireUserId()
            db.collection("chats").document(chatId)
                .collection("messages").document(messageId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun createCommunityPost(
        authorName: String,
        authorVip: Boolean,
        content: String,
        stickerId: String? = null
    ): Result<Unit> {
        var path = "community_posts"
        return try {
            val uid = requireUserId()
            val cleanContent = content.trim().take(500)
            require(cleanContent.isNotEmpty()) { "Post content cannot be empty" }

            val postRef = db.collection("community_posts").document()
            path = postRef.path
            val payload = mapOf(
                "authorId" to uid,
                "authorName" to authorName.take(80).ifBlank { "User" },
                "authorVip" to authorVip,
                "visibility" to "COMMUNITY",
                "content" to cleanContent,
                "stickerId" to stickerId?.take(60),
                "likesCount" to 0L,
                "likedByUids" to emptyList<String>(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            postRef.set(payload).await()

            // Reward +15 Yaksir Coins for community post and increment today's community counter
            db.collection("users").document(uid).update(
                mapOf(
                    "coinBalance" to FieldValue.increment(15L),
                    "communityPostsToday" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleLikeCommunityPost(post: CommunityPost): Result<Unit> {
        val path = "community_posts/${post.id}"
        return try {
            val uid = requireUserId()
            val alreadyLiked = uid in post.likedByUids
            val updatedLikes = if (alreadyLiked) {
                (post.likesCount - 1L).coerceAtLeast(0L)
            } else {
                post.likesCount + 1L
            }
            val updatedUids = if (alreadyLiked) {
                post.likedByUids - uid
            } else {
                (post.likedByUids + uid).distinct().take(200)
            }

            db.collection("community_posts").document(post.id).update(
                mapOf(
                    "likesCount" to updatedLikes,
                    "likedByUids" to updatedUids,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            if (!alreadyLiked) {
                db.collection("users").document(uid).update(
                    mapOf(
                        "coinBalance" to FieldValue.increment(5L),
                        "communityPostsToday" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun claimDailyTask(task: DailyTaskDef, currentProfile: UserProfile): Result<Unit> {
        var path = "users"
        return try {
            val uid = requireUserId()
            check(uid == currentProfile.userId) { "Profile mismatch" }
            val today = todayString()
            val baseClaimed = if (currentProfile.claimedTasksDate == today) {
                currentProfile.claimedTaskIds
            } else {
                emptyList()
            }
            if (task.id in baseClaimed) {
                return Result.success(Unit)
            }
            val userRef = db.collection("users").document(uid)
            path = userRef.path
            val updatedClaimed = (baseClaimed + task.id).distinct().take(20)
            userRef.update(
                mapOf(
                    "coinBalance" to FieldValue.increment(task.rewardCoins),
                    "claimedTaskIds" to updatedClaimed,
                    "claimedTasksDate" to today,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun purchaseStickerPack(pack: StickerPack, profile: UserProfile): Result<Unit> {
        val path = "users/${profile.userId}"
        return try {
            val uid = requireUserId()
            check(uid == profile.userId)
            if (pack.id in profile.unlockedPacks) return Result.success(Unit)
            if (profile.coinBalance < pack.priceCoins) {
                return Result.failure(IllegalStateException("Insufficient coins"))
            }
            val updatedPacks = (profile.unlockedPacks + pack.id).distinct().take(20)
            db.collection("users").document(uid).update(
                mapOf(
                    "coinBalance" to (profile.coinBalance - pack.priceCoins),
                    "unlockedPacks" to updatedPacks,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun purchaseFeature(feature: StoreFeatureItem, profile: UserProfile): Result<Unit> {
        val path = "users/${profile.userId}"
        return try {
            val uid = requireUserId()
            check(uid == profile.userId)
            if (feature.id in profile.unlockedFeatures) return Result.success(Unit)
            if (profile.coinBalance < feature.priceCoins) {
                return Result.failure(IllegalStateException("Insufficient coins"))
            }
            val updatedFeatures = (profile.unlockedFeatures + feature.id).distinct().take(20)
            db.collection("users").document(uid).update(
                mapOf(
                    "coinBalance" to (profile.coinBalance - feature.priceCoins),
                    "unlockedFeatures" to updatedFeatures,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            if (feature.id == YaksirCatalog.FEATURE_VIP_BADGE) {
                db.collection("directory").document(uid).update(
                    mapOf(
                        "vipBadge" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun setActiveAccent(accentName: String): Result<Unit> {
        var path = "users"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
            path = ref.path
            ref.update(
                mapOf(
                    "activeAccent" to accentName.take(40),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveEncryptedCloudBackup(
        vaultBackup: YaksirCrypto.EncryptedVaultBackup,
        chatCount: Long,
        messageCount: Long
    ): Result<Unit> {
        var path = "users/backups/latest"
        return try {
            val uid = requireUserId()
            val backupRef = db.collection("users").document(uid).collection("backups").document("latest")
            path = backupRef.path
            val snap = backupRef.get().await()
            if (!snap.exists()) {
                backupRef.set(
                    mapOf(
                        "userId" to uid,
                        "encryptedBlob" to vaultBackup.encryptedBlob.take(495_000),
                        "saltBase64" to vaultBackup.saltBase64,
                        "ivBase64" to vaultBackup.ivBase64,
                        "messageCount" to messageCount,
                        "chatCount" to chatCount,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                backupRef.update(
                    mapOf(
                        "encryptedBlob" to vaultBackup.encryptedBlob.take(495_000),
                        "saltBase64" to vaultBackup.saltBase64,
                        "ivBase64" to vaultBackup.ivBase64,
                        "messageCount" to messageCount,
                        "chatCount" to chatCount,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun fetchRecentMessagesForBackup(chats: List<ChatRoom>, passphrases: Map<String, String>): List<Map<String, String>> {
        val uid = requireUserId()
        val result = mutableListOf<Map<String, String>>()
        for (chat in chats.take(15)) {
            val msgs = db.collection("chats").document(chat.id)
                .collection("messages")
                .whereArrayContains("memberUids", uid)
                .limit(30)
                .get()
                .await()
                .toObjects(EncryptedMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            for (m in msgs) {
                val decoded = YaksirCrypto.decryptText(
                    ciphertextBase64 = m.encryptedPayload,
                    ivBase64 = m.ivBase64,
                    chatId = m.chatId,
                    customPassphrase = passphrases[m.chatId]
                ) ?: "[Encrypted]"
                result.add(
                    mapOf(
                        "chatId" to m.chatId,
                        "senderName" to m.senderName,
                        "type" to m.messageType,
                        "content" to decoded.take(300)
                    )
                )
            }
        }
        return result
    }
}
