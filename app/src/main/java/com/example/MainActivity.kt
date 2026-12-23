package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.search.util.GlobalCrashGuard
import com.example.ui.CleanSearchApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GlobalCrashGuard.install(this)
        enableEdgeToEdge()
        setContent {
            CleanSearchApp()
        }
    }
}
