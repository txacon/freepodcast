package com.freepodcast

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.freepodcast.ui.screens.PodcastListScreen
import com.freepodcast.ui.theme.FreePodcastTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FreePodcastTheme {
                PodcastListScreen()
            }
        }
    }
}
