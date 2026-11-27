package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ChatRoom
import com.example.data.ChatType
import com.example.data.EncryptedMessage
import com.example.data.MessageType
import com.example.data.UserProfile
import com.example.data.YaksirCatalog
import com.example.i18n.AppLanguage
import com.example.i18n.LocalStrings
import com.example.ui.DecryptedMessageItem
import com.example.ui.UiState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.util.MediaHelper
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatDetailScreen(
    chat: ChatRoom,
    currentUserId: String,
    profile: UserProfile?,
    messagesState: UiState<List<EncryptedMessage>>,
    currentTimeMillis: Long,
    currentPassphrase: String?,
    currentLanguage: AppLanguage,
    isBusy: Boolean,
    decryptMessage: (EncryptedMessage) -> DecryptedMessageItem,
    onBack: () -> Unit,
    onSendText: (String) -> Unit,
    onSendSticker: (String) -> Unit,
    onSendPhoto: (Uri) -> Unit,
    onSendFile: (Uri) -> Unit,
    onChangeTimer: (Long) -> Unit,
    onSetPassphrase: (String?) -> Unit,
    onPurgeExpired: (String) -> Unit
) {
    val strings = LocalStrings.current
    val context = LocalContext.current

    BackHandler(onBack = onBack)

    var messageText by remember { mutableStateOf("") }
    var showStickers by remember { mutableStateOf(false) }
    var showSecurityDialog by remember { mutableStateOf(false) }
    var showTimerDialog by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> uri?.let { onSendPhoto(it) } }
    )

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> uri?.let { onSendFile(it) } }
    )

    val unlockedPacks = profile?.unlockedPacks ?: listOf("pack_classic")
    val hasStealth10s = profile?.unlockedFeatures?.contains(YaksirCatalog.FEATURE_STEALTH_TIMER) == true

    val listState = rememberLazyListState()

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("chat_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.close)
                    }
                },
                title = {
                    Column {
                        Text(
                            text = chat.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = strings.encryptedBadge,
                                modifier = Modifier.size(12.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (chat.autoDeleteSeconds > 0) {
                                    "${strings.encryptedBadge} • ${chat.autoDeleteSeconds}s"
                                } else {
                                    strings.encryptedBadge
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showTimerDialog = true },
                        modifier = Modifier.testTag("btn_auto_delete_timer")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = strings.autoDeleteTitle,
                            tint = if (chat.autoDeleteSeconds > 0) MaterialTheme.colorScheme.secondary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { showSecurityDialog = true },
                        modifier = Modifier.testTag("btn_chat_security")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = strings.securityInfoTitle,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            if (chat.chatType == ChatType.GROUP.name) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${strings.inviteCodeLabel}: ${chat.inviteCode}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = JetBrainsMonoFamily
                        )
                        TextButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("invite", chat.inviteCode))
                                Toast.makeText(context, strings.copiedNotice, Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = strings.copyCode, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(strings.copyCode)
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (messagesState) {
                    is UiState.Loading -> {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }
                    is UiState.Error -> {
                        Text(
                            text = messagesState.message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.align(Alignment.Center).padding(16.dp)
                        )
                    }
                    is UiState.Success -> {
                        val visibleMessages by remember(messagesState.data, currentTimeMillis) {
                            derivedStateOf {
                                messagesState.data.filter { msg ->
                                    val exp = msg.expiresAtMillis ?: 0L
                                    exp == 0L || exp > currentTimeMillis
                                }
                            }
                        }

                        // Automatically purge expired messages from Firestore once per message
                        val purgedIds = remember { mutableSetOf<String>() }
                        LaunchedEffect(messagesState.data, currentTimeMillis) {
                            messagesState.data.forEach { msg ->
                                val exp = msg.expiresAtMillis ?: 0L
                                if (exp in 1..currentTimeMillis && purgedIds.add(msg.id)) {
                                    onPurgeExpired(msg.id)
                                }
                            }
                        }

                        LaunchedEffect(visibleMessages.size) {
                            if (visibleMessages.isNotEmpty()) {
                                listState.animateScrollToItem(visibleMessages.lastIndex)
                            }
                        }

                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(visibleMessages, key = { it.id }) { rawMsg ->
                                val item = remember(rawMsg, currentPassphrase) {
                                    decryptMessage(rawMsg)
                                }
                                MessageBubble(
                                    item = item,
                                    isMine = rawMsg.senderId == currentUserId,
                                    currentTimeMillis = currentTimeMillis,
                                    currentLanguage = currentLanguage
                                )
                            }
                        }
                    }
                }

                if (isBusy) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.padding(18.dp))
                    }
                }
            }

            AnimatedVisibility(visible = showStickers) {
                Surface(
                    tonalElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp)
                ) {
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(YaksirCatalog.stickerPacks.filter { it.id in unlockedPacks }, key = { it.id }) { pack ->
                            Column {
                                Text(
                                    text = if (currentLanguage == AppLanguage.AR) pack.titleAr else pack.titleEn,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pack.stickers.forEach { stk ->
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            modifier = Modifier
                                                .clickable {
                                                    onSendSticker(stk.id)
                                                    showStickers = false
                                                }
                                                .testTag("sticker_btn_${stk.id}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(stk.emoji, style = MaterialTheme.typography.titleMedium)
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = if (currentLanguage == AppLanguage.AR) stk.labelAr else stk.labelEn,
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Message Composer Bar
            Surface(
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { showStickers = !showStickers },
                        modifier = Modifier.testTag("btn_toggle_stickers")
                    ) {
                        Icon(
                            imageVector = Icons.Default.EmojiEmotions,
                            contentDescription = strings.stickers,
                            tint = if (showStickers) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("btn_attach_image")
                    ) {
                        Icon(Icons.Default.Image, contentDescription = strings.attachImage)
                    }
                    IconButton(
                        onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.testTag("btn_attach_file")
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = strings.attachFile)
                    }

                    OutlinedTextField(
                        value = messageText,
                        onValueChange = { messageText = it },
                        placeholder = { Text(strings.typeMessagePlaceholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        maxLines = 3,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("message_text_input")
                    )

                    Spacer(modifier = Modifier.width(6.dp))

                    IconButton(
                        onClick = {
                            if (messageText.isNotBlank()) {
                                onSendText(messageText)
                                messageText = ""
                            }
                        },
                        enabled = messageText.isNotBlank(),
                        modifier = Modifier.testTag("btn_send_message")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = strings.send,
                            tint = if (messageText.isNotBlank()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showTimerDialog) {
        val options = buildList {
            add(0L to strings.off)
            if (hasStealth10s) add(10L to strings.seconds10)
            add(30L to strings.seconds30)
            add(300L to strings.minutes5)
            add(3600L to strings.hour1)
            add(86400L to strings.hours24)
        }
        AlertDialog(
            onDismissRequest = { showTimerDialog = false },
            title = { Text(strings.autoDeleteTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(strings.autoDeleteDesc, style = MaterialTheme.typography.bodySmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        options.forEach { (sec, label) ->
                            FilterChip(
                                selected = chat.autoDeleteSeconds == sec,
                                onClick = {
                                    onChangeTimer(sec)
                                    showTimerDialog = false
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTimerDialog = false }) {
                    Text(strings.close)
                }
            }
        )
    }

    if (showSecurityDialog) {
        var passInput by remember { mutableStateOf(currentPassphrase.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showSecurityDialog = false },
            title = { Text(strings.securityInfoTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(strings.keyFingerprintLabel, style = MaterialTheme.typography.labelMedium)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = chat.encryptionFingerprint,
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Text(strings.customPassphraseLabel, style = MaterialTheme.typography.labelMedium)
                    OutlinedTextField(
                        value = passInput,
                        onValueChange = { passInput = it },
                        placeholder = { Text(strings.passphrasePlaceholder) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_passphrase_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetPassphrase(passInput.ifBlank { null })
                        showSecurityDialog = false
                    }
                ) {
                    Text(strings.savePassphrase)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        onSetPassphrase(null)
                        showSecurityDialog = false
                    }
                ) {
                    Text(strings.clearPassphrase)
                }
            }
        )
    }
}

@Composable
private fun MessageBubble(
    item: DecryptedMessageItem,
    isMine: Boolean,
    currentTimeMillis: Long,
    currentLanguage: AppLanguage
) {
    val strings = LocalStrings.current
    val msg = item.raw
    val msgType = MessageType.fromRaw(msg.messageType)

    if (msgType == MessageType.SYSTEM) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    text = if (item.isLockedWithPassphrase) strings.lockedMessageText else item.decryptedText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
        return
    }

    val bubbleColor = if (isMine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val textColor = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val align = if (isMine) Alignment.End else Alignment.Start

    val timeStr = remember(msg.createdAt) {
        msg.createdAt?.toDate()?.let {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(it)
        } ?: ""
    }

    val remainingSeconds = msg.expiresAtMillis?.let { exp ->
        if (exp > 0L) ((exp - currentTimeMillis) / 1000L).coerceAtLeast(0L) else null
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = align
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isMine) 18.dp else 4.dp,
                bottomEnd = if (isMine) 4.dp else 18.dp
            ),
            color = bubbleColor,
            modifier = Modifier.widthIn(max = 310.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                if (!isMine) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = msg.senderName,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (msg.senderVip) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("👑", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                }

                if (item.isLockedWithPassphrase) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, contentDescription = strings.lockedMessageText, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.lockedMessageText, style = MaterialTheme.typography.bodySmall, color = textColor)
                    }
                } else {
                    when (msgType) {
                        MessageType.STICKER -> {
                            val stk = msg.stickerId?.let { YaksirCatalog.allStickersById[it] }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = stk?.emoji ?: "✨",
                                    style = MaterialTheme.typography.displaySmall
                                )
                                Text(
                                    text = if (stk != null) {
                                        if (currentLanguage == AppLanguage.AR) stk.labelAr else stk.labelEn
                                    } else item.decryptedText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = textColor
                                )
                            }
                        }
                        MessageType.IMAGE -> {
                            val bmp = remember(item.imageBase64) {
                                item.imageBase64?.let { MediaHelper.decodeBitmapFromBase64(it) }
                            }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = strings.imageAttachmentLabel,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(170.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                            Text(
                                text = strings.imageAttachmentLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = textColor
                            )
                        }
                        MessageType.FILE -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                                    .padding(8.dp)
                            ) {
                                Icon(Icons.Default.AttachFile, contentDescription = strings.fileAttachmentLabel, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = item.fileName ?: msg.fileName ?: strings.fileAttachmentLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = textColor
                                    )
                                    val kb = ((msg.fileSizeBytes ?: 0L) / 1024L).coerceAtLeast(1L)
                                    Text("$kb KB • ${strings.encryptedBadge}", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        else -> {
                            Text(
                                text = item.decryptedText,
                                style = MaterialTheme.typography.bodyLarge,
                                color = textColor
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🔒 $timeStr",
                        style = MaterialTheme.typography.labelSmall,
                        color = textColor.copy(alpha = 0.72f)
                    )
                    if (remainingSeconds != null) {
                        Text(
                            text = "⏱ ${remainingSeconds}s",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
