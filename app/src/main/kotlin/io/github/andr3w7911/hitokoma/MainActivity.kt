package io.github.andr3w7911.hitokoma

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.andr3w7911.hitokoma.ui.HitokomaTheme
import io.github.andr3w7911.hitokoma.ui.HomeScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            HitokomaTheme {
                HomeScreen()
            }
        }
    }
}
