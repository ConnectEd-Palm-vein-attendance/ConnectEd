package com.connected.palm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.connected.palm.ui.ConnectEdApp
import com.connected.palm.ui.theme.ConnectEdPalmTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ConnectEdPalmTheme {
                ConnectEdApp()
            }
        }
    }
}
