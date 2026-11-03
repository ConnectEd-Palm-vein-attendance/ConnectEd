package com.connected.palm

import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.connected.palm.ui.ConnectEdApp
import com.connected.palm.ui.theme.ConnectEdPalmTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The palette is always light (ConnectEdPalmTheme), so force dark system-bar icons even on
        // a dark-mode phone rather than letting them follow the system theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        setContent {
            ConnectEdPalmTheme {
                ConnectEdApp()
            }
        }
    }
}
