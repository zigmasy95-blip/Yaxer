package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val coinBalance: Long = 100L,
    val unlockedPacks: List<String> = listOf("pack_classic"),
    val unlockedFeatures: List<String> = emptyList(),
    val claimedTasksDate: String = "",
    val claimedTaskIds: List<String> = emptyList(),
    val messagesSentToday: Long = 0L,
    val communityPostsToday: Long = 0L,
    val activeAccent: String = "EMERALD",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DirectoryEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val inviteHandle: String = "",
    val vipBadge: Boolean = false,
    val discoverable: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

enum class ChatType {
    DIRECT,
    GROUP
}

@Keep
@IgnoreExtraProperties
data class ChatRoom(
    @DocumentId val id: String = "",
    val title: String = "",
    val chatType: String = ChatType.DIRECT.name,
    val ownerId: String = "",
    val memberUids: List<String> = emptyList(),
    val inviteCode: String = "",
    val autoDeleteSeconds: Long = 0L,
    val encryptionFingerprint: String = "",
    val customPassphrase: Boolean = false,
    val lastMessagePreview: String = "",
    val lastMessageSenderName: String = "",
    @ServerTimestamp val lastMessageAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

enum class MessageType {
    TEXT,
    IMAGE,
    FILE,
    STICKER,
    SYSTEM;

    companion object {
        fun fromRaw(raw: String?): MessageType =
            entries.firstOrNull { it.name == raw } ?: TEXT
    }
}

@Keep
@IgnoreExtraProperties
data class EncryptedMessage(
    @DocumentId val id: String = "",
    val chatId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderVip: Boolean = false,
    val memberUids: List<String> = emptyList(),
    val messageType: String = MessageType.TEXT.name,
    val encryptedPayload: String = "",
    val ivBase64: String = "",
    val stickerId: String? = null,
    val fileName: String? = null,
    val fileSizeBytes: Long? = null,
    val expiresAtMillis: Long? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CommunityPost(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorVip: Boolean = false,
    val visibility: String = "COMMUNITY",
    val content: String = "",
    val stickerId: String? = null,
    val likesCount: Long = 0L,
    val likedByUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class EncryptedBackupRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val encryptedBlob: String = "",
    val saltBase64: String = "",
    val ivBase64: String = "",
    val messageCount: Long = 0L,
    val chatCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

// --- Stickers, Store & Daily Quests Catalog ---

data class YaksirSticker(
    val id: String,
    val packId: String,
    val emoji: String,
    val labelAr: String,
    val labelEn: String
)

data class StickerPack(
    val id: String,
    val titleAr: String,
    val titleEn: String,
    val priceCoins: Long,
    val stickers: List<YaksirSticker>
)

data class StoreFeatureItem(
    val id: String,
    val titleAr: String,
    val titleEn: String,
    val descAr: String,
    val descEn: String,
    val priceCoins: Long,
    val emoji: String
)

data class DailyTaskDef(
    val id: String,
    val titleAr: String,
    val titleEn: String,
    val rewardCoins: Long,
    val targetCount: Int
)

object YaksirCatalog {
    const val FEATURE_VIP_BADGE = "feature_vip_badge"
    const val FEATURE_STEALTH_TIMER = "feature_stealth_timer"
    const val FEATURE_ROYAL_GOLD_THEME = "feature_royal_gold_theme"

    val stickerPacks = listOf(
        StickerPack(
            id = "pack_classic",
            titleAr = "ملصقات البداية",
            titleEn = "Classic Pack",
            priceCoins = 0L,
            stickers = listOf(
                YaksirSticker("stk_hi", "pack_classic", "👋", "أهلاً!", "Hello!"),
                YaksirSticker("stk_lock", "pack_classic", "🔐", "مشفر بالكامل", "Encrypted!"),
                YaksirSticker("stk_thumbs", "pack_classic", "👍", "تمام", "Awesome"),
                YaksirSticker("stk_rocket", "pack_classic", "🚀", "انطلاق", "Let's Go!")
            )
        ),
        StickerPack(
            id = "pack_cyber",
            titleAr = "حزمة الدرع السيبراني",
            titleEn = "Cyber Shield Pack",
            priceCoins = 60L,
            stickers = listOf(
                YaksirSticker("stk_shield", "pack_cyber", "🛡️", "خصوصية 100%", "100% Private"),
                YaksirSticker("stk_ghost", "pack_cyber", "👻", "رسالة متلاشية", "Vanishing!"),
                YaksirSticker("stk_key", "pack_cyber", "🗝️", "مفتاح سري", "Secret Key"),
                YaksirSticker("stk_bolt", "pack_cyber", "⚡", "فائق السرعة", "Lightning Fast")
            )
        ),
        StickerPack(
            id = "pack_arabic_gold",
            titleAr = "حزمة نخبة ياكسر",
            titleEn = "Yaksir Elite Pack",
            priceCoins = 90L,
            stickers = listOf(
                YaksirSticker("stk_crown", "pack_arabic_gold", "👑", "كفو عليك!", "Legend!"),
                YaksirSticker("stk_hala", "pack_arabic_gold", "✨", "هلا والله", "Welcome!"),
                YaksirSticker("stk_coin", "pack_arabic_gold", "🪙", "مبروك العملات", "Coin Bonus!"),
                YaksirSticker("stk_fire", "pack_arabic_gold", "🔥", "رهيب ياكسر", "Pure Fire!")
            )
        ),
        StickerPack(
            id = "pack_neon",
            titleAr = "حزمة النيون المستقبلية",
            titleEn = "Neon Future Pack",
            priceCoins = 120L,
            stickers = listOf(
                YaksirSticker("stk_gem", "pack_neon", "💎", "ألماس ياكسر", "Diamond"),
                YaksirSticker("stk_alien", "pack_neon", "🛸", "تواصل عالمي", "Global Sync"),
                YaksirSticker("stk_star", "pack_neon", "🌟", "نجم المجتمع", "Community Star"),
                YaksirSticker("stk_confetti", "pack_neon", "🎉", "احتفال", "Celebrate!")
            )
        )
    )

    val allStickersById: Map<String, YaksirSticker> =
        stickerPacks.flatMap { it.stickers }.associateBy { it.id }

    val features = listOf(
        StoreFeatureItem(
            id = FEATURE_STEALTH_TIMER,
            titleAr = "مؤقت التخفي الفائق (10 ثوانٍ)",
            titleEn = "Stealth 10s Auto-Delete",
            descAr = "يفتح خيار حذف الرسائل تلقائياً خلال 10 ثوانٍ فقط.",
            descEn = "Unlocks ultra-fast 10-second disappearing message timer.",
            priceCoins = 80L,
            emoji = "⏱️"
        ),
        StoreFeatureItem(
            id = FEATURE_ROYAL_GOLD_THEME,
            titleAr = "ثيم الذهب الملكي",
            titleEn = "Royal Gold Accent Theme",
            descAr = "يفتح مظهر الذهب الملكي الفاخر للتطبيق.",
            descEn = "Unlocks the exclusive Royal Gold Material 3 color theme.",
            priceCoins = 100L,
            emoji = "🎨"
        ),
        StoreFeatureItem(
            id = FEATURE_VIP_BADGE,
            titleAr = "شارة VIP الموثقة",
            titleEn = "Verified VIP Shield Badge",
            descAr = "تظهر شارة ذهبية بجانب اسمك في المحادثات والمجتمع.",
            descEn = "Displays a golden shield badge beside your name everywhere.",
            priceCoins = 150L,
            emoji = "👑"
        )
    )

    val dailyTasks = listOf(
        DailyTaskDef(
            id = "task_daily_checkin",
            titleAr = "تسجيل الحضور اليومي في ياكسر",
            titleEn = "Daily Yaksir Check-In",
            rewardCoins = 25L,
            targetCount = 1
        ),
        DailyTaskDef(
            id = "task_send_messages",
            titleAr = "أرسل 3 رسائل مشفرة اليوم",
            titleEn = "Send 3 encrypted messages today",
            rewardCoins = 40L,
            targetCount = 3
        ),
        DailyTaskDef(
            id = "task_community_interact",
            titleAr = "تفاعل أو انشر في المجتمع اليوم",
            titleEn = "Post or react in Community today",
            rewardCoins = 35L,
            targetCount = 1
        )
    )
}
