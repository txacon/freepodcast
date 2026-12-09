package com.freepodcast.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

data class Podcast(
    val id: String,
    val title: String,
    val description: String,
    val audioUrl: String,
    val imageUrl: String
)

interface PodcastRepository {
    fun getPodcasts(): Flow<List<Podcast>>
}

class FakePodcastRepository : PodcastRepository {
    override fun getPodcasts(): Flow<List<Podcast>> = flow {
        emit(
            listOf(
                Podcast(
                    id = "1",
                    title = "Kotlin & Android En Profundidad",
                    description = "Hablamos sobre las últimas novedades de Kotlin, Jetpack Compose y buenas prácticas en desarrollo Android.",
                    audioUrl = "https://example.com/audio1.mp3",
                    imageUrl = ""
                ),
                Podcast(
                    id = "2",
                    title = "Arquitectura Limpia en Móviles",
                    description = "Cómo estructurar tus aplicaciones Android usando Clean Architecture, MVVM y casos de uso.",
                    audioUrl = "https://example.com/audio2.mp3",
                    imageUrl = ""
                ),
                Podcast(
                    id = "3",
                    title = "El Futuro del Podcast Abierto",
                    description = "Debate sobre RSS, sindicación abierta, podcasts independientes y libertad en la red.",
                    audioUrl = "https://example.com/audio3.mp3",
                    imageUrl = ""
                )
            )
        )
    }
}
