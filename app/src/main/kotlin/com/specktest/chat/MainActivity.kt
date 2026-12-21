package com.specktest.chat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.specktest.chat.ui.navigation.AppNavHost
import com.specktest.chat.ui.theme.SpeckTestTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as SpeckTestApplication).container
        setContent {
            SpeckTestTheme {
                AppNavHost(container = container)
            }
        }
    }
}
