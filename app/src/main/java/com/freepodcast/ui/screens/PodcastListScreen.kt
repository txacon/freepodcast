package com.freepodcast.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.freepodcast.data.FakePodcastRepository
import com.freepodcast.data.Podcast

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastListScreen(
    modifier: Modifier = Modifier,
    repository: FakePodcastRepository = remember { FakePodcastRepository() },
    onPodcastClick: (Podcast) -> Unit = {}
) {
    val podcasts by repository.getPodcasts().collectAsState(initial = emptyList())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("FreePodcast") }
            )
        },
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(podcasts) { podcast ->
                PodcastItemCard(podcast = podcast, onClick = { onPodcastClick(podcast) })
            }
        }
    }
}

@Composable
fun PodcastItemCard(
    podcast: Podcast,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = podcast.title,
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = podcast.description,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2
            )
        }
    }
}
