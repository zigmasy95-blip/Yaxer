package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.ui.YaksirApp
import com.example.util.YaksirNotificationHelper

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        YaksirNotificationHelper.ensureChannel(this)
        val initialChatId = intent?.getStringExtra("chatId")
        setContent {
            YaksirApp(initialChatId = initialChatId)
        }
    }
}
