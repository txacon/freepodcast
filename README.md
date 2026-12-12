# FreePodcast

Aplicación Android nativa (Kotlin + Jetpack Compose + Media3) de **Podcasts, Radio en directo y Audiolibros de dominio público**, diseñada bajo tres pilares: **máxima ligereza y ahorro de batería en segundo plano**, **privacidad real (cero telemetría)** y **experiencia simple y sofisticada**.

> **Estado actual de referencia:** Android 16 (**API 36**) · APK Release **3.05 MiB** (R8 Full Mode + resource shrinking + 16 KB ELF) · **Room v8** (`8.json` exportado) · **217 tests JVM en 21 suites** · **12 idiomas** (`385` claves validadas por idioma).

---

## 1. Premisas de Diseño (No Negociables)

1. **Eficiencia extrema en segundo plano:**
   - Un único `ExoPlayer` persistente dentro de `MediaLibraryService` (sin recrear hilos ni codecs al cambiar entre archivo local y streaming).
   - Cero *polling* cuando la UI está en segundo plano (`LifecycleResumeEffect` detiene el ticker de progreso y el muestreo de descargas).
   - `WakeLock` en `C.WAKE_MODE_NONE` al pausar/parar; temporizador de sueño con una sola alarma `ELAPSED_REALTIME_WAKEUP` (sin despertar la CPU cada segundo); acelerómetro de *shake-to-extend* activo únicamente en los últimos 30 s.
   - Skip Outro sin *polling* mediante un único `ExoPlayer.createMessage(...)` programado en `STATE_READY`.
   - Parseo RSS y JSON en *streaming* con tuberías *Producer–Consumer* acotadas (`Channel(capacity = 4)`, lotes de 64 episodios, recorte de HTML a 30 KB y tope de 2 KB en metadatos).
2. **Cero bloat y cero dependencias superfluas:**
   - Sin librerías externas de XML/JSON (se usa `XmlPullParser` nativo + `kotlinx-serialization-json` con `decodeFromStream`/`encodeToStream`).
   - Iconografía vectorial ligera en `StudioIcons.kt` (evitando `material-icons-extended`).
   - Preferencias en `SharedPreferences` + `StateFlow` (sin sobrecoste de DataStore ni reflexión).
3. **Coherencia visual y UX sin ruido:**
   - Lenguaje visual unificado **OLED Black** + **Warm Studio Light** (y modo Sistema), adaptado a vertical y horizontal (incluyendo `displayCutout`).
   - Las acciones expertas y secundarias se agrupan en menús `⋮` coherentes en toda la app; elementos condicionales como *Seguir escuchando* ocupan `0 dp` cuando están vacíos.
   - Todos los ajustes incluyen texto de ayuda claro orientado a cualquier público.
4. **Privacidad y seguridad por defecto:**
   - Cero analíticas, cero SDKs de rastreo, cero `WebView`.
   - Credenciales de feeds privados cifradas con Android Keystore **AES-256-GCM** (fail-closed, solo HTTPS, aisladas por origen y prefijo de ruta).
   - Feeds privados (`isPrivate = true`) excluidos por defecto de backups automáticos/manuales, exportación OPML y navegadores externos de `MediaLibraryService`.
5. **Política estricta de testing (TDD):**
   - Antes de refactorizar o añadir reglas de negocio, extraer políticas puras sin dependencias de Android y fijar el comportamiento con tests JVM.
   - Todo cambio debe pasar `./gradlew testDebugUnitTest assembleDebug` y `./gradlew assembleRelease` (en orden secuencial cuando se genera un nuevo esquema Room).

---

## 2. Mapa de Funcionalidades

### Biblioteca e Inicio (`HomeScreen`)
- **Suscripciones unificadas:** Podcasts, Radios en directo y Audiolibros con filtros rápidos (*Todos, Favoritos, Radios, Podcasts, Audiolibros*).
- **Vistas adaptables y orden personal:** Cuadrícula, Cuadrícula compacta y Lista; orden personalizado por arrastre (*drag & drop* con asa dedicada), alfabético, favoritos primero o recientes.
- **Franja condicional "Seguir escuchando":** Carrusel horizontal compacto integrado en el scroll (visible solo si hay episodios con `>= 30 s` de progreso no completados; oculto en filtro Radios y en modo reordenar).
- **Búsqueda instantánea offline:** Lupa en la cabecera que busca en `< 5 ms` en suscripciones (en memoria) y episodios sincronizados (SQLite `LIKE ... ESCAPE '\'`, sin red).
- **Accesos rápidos:** *Nuevos episodios* (paginado), *Historial* (hasta 100 entradas con fecha relativa y borrado individual) y *Descargas* (espacio ocupado, progreso/velocidad en vivo, cancelación, limpiar reproducidos/todo).
- **Gestión por episodio:** Reproducir, *Reproducir siguiente*, *Añadir a la cola*, *Marcar como reproducido / no reproducido* (con auto-limpieza y retirada de cola), *Descargar* y *Usar como alarma*.
- **Ajustes por programa:** *Auto-limpieza*, *Auto-descarga*, velocidad preferida guardada por show y *Saltar intro / final* (`0..600 s` con presets y pasos `±5 s`, actualizable en caliente mientras suena).

### Explorar y Fuentes Abiertas (`ExploreScreen` + `UnifiedDirectoryRepository`)
- **Fuentes integradas sin registro:**
  - **Podcasts:** iTunes Search API, Podcast Index (si configurado), Fyyd, Apple RSS Charts y feeds RSS manuales/privados (HTTP Basic, Bearer, token URL).
  - **Radios:** Radio-Browser (descubrimiento dinámico DNS `all.api.radio-browser.info` + mirrors de respaldo) y SomaFM (`channels.json` multi-host), con filtros por país/género y calidad perceptual.
  - **Audiolibros de dominio público:** LibriVox + Internet Archive (parseo en streaming).
- **Carga progresiva + caché en disco de 6 h:** Muestra catálogo cacheado al instante y actualiza fuentes en paralelo indicando progreso real.
- **Paginación *pull-up overscroll*:** Al llegar al final y arrastrar hacia arriba (umbral `72 dp`), carga más páginas con feedback visual y deduplicación canónica; los episodios en vista previa también son ampliables (`30 → 90`).
- **Calidad perceptual de radio (`RadioAudioQuality`):** Pondera códec y tasa de bits con factores psicoacústicos (`FLAC`, `Opus/AAC+ 2.0x`, `AAC 1.5x`, `OGG 1.35x`, `MP3 1.0x`, `HLS`).
- **Idiomas de contenido:** Filtro multi-idioma configurable (incluyendo español, inglés, catalán, gallego, euskera, etc.) aplicado a podcasts/audiolibros y únicamente a radios habladas/noticias (respetando radios musicales de cualquier país).
- **Vista previa sin suscribirse:** Permite inspeccionar episodios y reproducir uno de prueba antes de suscribirse.
- **Herramientas avanzadas en `⋮`:** Añadir RSS manual (público o privado), añadir radio manual, importar/exportar OPML (Descargas, SAF o compartir, excluyendo privados por defecto).

### Reproductor, Audio DSP y Ecosistema Android (`playback/`)
- **Reproductor completo y MiniPlayer:** Carátula con halo dinámico (`drawWithCache`), barra de progreso, saltos configurables (`-15s/+30s`), velocidad por programa (`0.5x..2.5x`), *Omitir silencios* y *Realce de voz* (`LoudnessEnhancer` + `Equalizer` de 5 bandas).
- **Cola de podcasts separada de radios en vivo:** Las radios son streams infinitos y no corrompen ni vacían la cola persistente de episodios.
- **Reanudación inteligente en radios en vivo (`LiveStreamPausePolicy`):** Tras pausa prolongada (umbral ligado al perfil de buffer: `LOW_DATA`, `BATTERY_SAVER`, `LOW_COVERAGE`), libera socket/codec y al reanudar reconecta al directo real sin saltos de buffer obsoleto.
- **Smart Rewind unificado (`SmartRewindPolicy`):**
  - Pausa manual: `>= 3 min → -5 s`, `>= 15 min → -10 s`.
  - Interrupción transitoria de foco (GPS / notificaciones en voz): Media3 pausa automáticamente (`AUDIO_CONTENT_TYPE_SPEECH`) y al retomar retrocede `-2 s`; las radios musicales hacen *ducking*.
- **Temporizador de sueño (`SleepTimerController`):** Presets, *Fin del episodio*, recuerdo de última duración usada, activación/cancelación rápida por pulsación larga, `+5 min` acumulativo, *fade-out* de 10 s y agitar para extender (`+10 min`).
- **Pestaña de Información unificada:** Notas HTML (enlaces filtrados estrictamente a `http`/`https` y timestamps clicables), capítulos (JSON Podcasting 2.0 e ID3 `CHAP`), marcadores con nota propia, y metadatos ICY/técnicos en directo para radios.
- **Integración Android:** `MediaLibraryService` (Android Auto, Asistente/Gemini, controles de sistema / Dynamic Island con temporizador y metadatos ICY), Widget de escritorio, App Shortcuts, exportación guiada de episodios descargados como tono de alarma del reloj (`AlarmAudioExporter`), detección de restricciones OEM de batería (`OemBatteryGuard`) e informe diagnóstico anonimizado (`DiagnosticLogBuffer`).

### Copia de Seguridad y Configuración (`SettingsSheet` + `FullBackupManager`)
- **Backup local y automático Android (`AutoBackupWorker`):** JSON completo (suscripciones públicas, progreso, marcadores y ajustes) con deduplicación SHA-256, frecuencia configurable (Desactivado / Semanal / Diario) e indicador de último respaldo.
- **Perfiles de red y batería:** Solo Wi-Fi para descargas/sync, bloqueo de streaming en datos móviles, perfiles de buffer explicados, *Audio Offload* por hardware, limpieza automática global, tema visual e idioma de contenidos.

---

## 3. Arquitectura y Mapa de Paquetes

```text
app/src/main/java/com/freepodcast/
├── core/
│   ├── backup/         FullBackupManager.kt (streaming JSON, SHA-256, exclusión privados)
│   ├── device/         DeviceMemoryProfile.kt (presupuesto de buffer según RAM del terminal)
│   ├── diagnostics/    DiagnosticLogBuffer.kt (sanitización de URLs/tokens), UserErrorMapper.kt
│   ├── network/        OkHttpFactory.kt (HTTPS-only auth, cache HTTP), BoundedInputStream.kt
│   ├── security/       CryptoHash.kt (SHA-256 HW), PrivateFeedAuthStore.kt, AuthHeaderScopePolicy.kt
│   ├── settings/       AppSettingsRepository.kt (SharedPreferences + StateFlow)
│   ├── stats/          ListeningStatsRepository.kt (tiempo escuchado/ahorrado)
│   ├── system/         AlarmAudioExporter.kt, OemBatteryGuard.kt
│   └── util/           DeepLinkParser.kt, DownloadSpeedTracker.kt, LocalSearchQuerySanitizer.kt
├── data/
│   ├── local/db/       FreePodcastDatabase.kt (Room v8, WAL, MIGRATION_1_2..7_8)
│   │   ├── entity/     SubscriptionEntity, EpisodeEntity, DownloadEntity,
│   │   │               PlaybackQueueEntity, ListeningHistoryEntity, BookmarkEntity
│   │   └── dao/        6 DAOs con proyecciones ligeras (sin description_html en listados)
│   ├── remote/
│   │   ├── directory/  UnifiedDirectoryRepository, DirectoryApiServices, DirectoryRanker,
│   │   │               ContentLanguageFilter, ArchiveMetadataStreamParser
│   │   └── rss/        RssFeedParser (streaming), OpmlParser (acotado), ParsedFeed
│   ├── repository/     LibraryRepository.kt, ChapterRepository.kt
│   └── worker/         FeedSyncWorker.kt, AutoBackupWorker.kt
├── domain/model/       SubscriptionCatalog, DownloadedLibrary, ChapterTimeline, DirectoryModels
├── playback/           FreePodcastMediaService, MediaLibraryTreeProvider, PlayerControllerHolder,
│                       PlaybackEngineFactory, PlaybackLoadControlFactory, HardwareFirstMediaCodecSelector,
│                       SleepTimerController, ShakeToExtendDetector,
│                       LiveStreamPausePolicy, SmartRewindPolicy, EpisodePlaybackBoundsPolicy,
│                       SleepTimerPreferencePolicy, MediaSessionAccessPolicy
├── ui/
│   ├── FreePodcastRoot.kt
│   ├── components/     StudioComponents, StudioFormatters, StudioIcons, ContentLanguagesDialog
│   ├── screens/        HomeScreen, ExploreScreen, PlayerComponents, SettingsSheet
│   ├── state/          FreePodcastViewModel.kt
│   └── theme/          Theme.kt (OLED Black + Warm Studio Light)
└── widget/             FreePodcastWidgetProvider.kt
```

---

## 4. Decisiones de Ingeniería (ADRs Clave)

| Área | Decisión adoptada | Alternativa descartada y por qué |
|---|---|---|
| **Parseo RSS / JSON** | `XmlPullParser` nativo en streaming + `kotlinx-serialization` `decodeFromStream`/`encodeToStream` | Moshi/Jackson/Woodstox: añaden ~2–3 MB al APK sin ventaja real frente a streaming nativo con ventanas acotadas. |
| **Skip Outro** | Un único `ExoPlayer.createMessage(...)` al alcanzar `STATE_READY` (y `saveEpisodeProgress` periódico al 95% si el usuario busca el outro a mano) | Polling cada 1 s (rompe Deep Sleep / Audio Offload) o `ClippingConfiguration` (falla con MP3 VBR y descuadra capítulos). |
| **Búsqueda local** | SQLite `LIKE :pattern ESCAPE '\'` con `LocalSearchQuerySanitizer` (sin leer `description_html`) | FTS4/FTS5: con poda a 250 ep/podcast, `LIKE` tarda `< 5 ms` con 0 KB extra y 0 triggers en cada sync RSS. |
| **Base de datos e índices** | Room v8 WAL + `PRAGMA wal_checkpoint(TRUNCATE)` con `.moveToFirst()`; índice mixto `(subscription_id ASC, is_played ASC, published_at DESC, id DESC)` y cubriente `(status, system_download_id)` | Índices genéricos o redundantes (`is_favorite` solo): causaban `TEMP B-TREE` en *No reproducidos primero* y `SCAN downloads` en descargas activas. |
| **Estructuras de dominio** | Snapshots inmutables `SubscriptionCatalog`, `DownloadedLibrary`, `ChapterTimeline` (`List` + `Map`) | `TreeMap` / `LongSparseArray`: peor ergonomía JVM y sin mejora real para volúmenes `N < 500` en Compose. |
| **Seguridad `MediaLibraryService`** | `MediaSessionAccessPolicy`: privilegios completos solo a nuestra app; acceso público (sin `isPrivate` ni URIs arbitrarias) a SystemUI, Android Auto, Companion, Asistente y Bluetooth; rechazo a apps desconocidas | `onConnect` abierto a cualquiera: exponía feeds privados y permitía inyectar URIs `file://`/`http://` arbitrarias. |
| **Credenciales privadas** | Keystore AES-256-GCM (fail-closed) + `AuthHeaderScopePolicy` (solo HTTPS, origen+prefijo de ruta, fallback de origen solo si hay una única credencial) | Fallback Base64 en claro (`r1:`) o lookup global por host: riesgo de fuga por HTTP o en plataformas multi-tenant. |
| **Deep links `BROWSABLE`** | Validación estricta en `DeepLinkParser` (sin `userInfo` ni IPs privadas/loopback) + apertura en **Vista Previa** para confirmación del usuario | Suscripción silenciosa inmediata: riesgo de abuso y peor control para el usuario. |
| **Radios e idioma** | Filtro de idioma aplicado solo a radios habladas/noticias; radios musicales libres por calidad perceptual | Filtrar toda radio por idioma: ocultaba emisoras musicales excelentes sin motivo. |
| **Hashes internos** | `CryptoHash.sha256Hex` (acelerado por hardware ARMv8); SHA-1 aislado exclusivamente en `podcastIndexLegacyApiV1AuthSha1` por protocolo externo | `String.hashCode()` (32 bits, colisiones) o SHA-1 para uso interno. |

---

## 5. Comandos de Desarrollo y Verificación

El entorno gestiona Java 21, Android SDK 36 y Gradle mediante [mise.toml](mise.toml):

```bash
# Ejecutar toda la suite JVM (217 tests)
./gradlew testDebugUnitTest

# Compilar APK Debug y exportar esquema Room (SIEMPRE antes de assembleRelease tras subir versión de DB)
./gradlew testDebugUnitTest assembleDebug

# Compilar APK Release (R8 Full Mode + shrinkResources + lintVitalRelease)
./gradlew assembleRelease

# Emulador y ejecución directa con mise
mise run setup-sdk
mise run run
```

> **Nota importante sobre Room + KSP:** cuando se incremente la versión de `FreePodcastDatabase`, ejecutar `./gradlew testDebugUnitTest assembleDebug` y `./gradlew assembleRelease` en **invocaciones separadas** (nunca en el mismo comando) para evitar escrituras concurrentes de `kspDebugKotlin` y `kspReleaseKotlin` sobre `schemas/.../<version>.json`.

---

## 6. Guía Rápida para Retomar en Cualquier Sesión

1. **Comprobar estado del repo:** `git status`, `git log -n 5 --oneline` y rama activa.
2. **Antes de refactorizar:** escribir o ampliar tests JVM sobre políticas puras (`app/src/test/java/com/freepodcast/...`) y pasar `./gradlew testDebugUnitTest`.
3. **Si cambias tablas o índices en Room:**
   - Incrementar `version` en `FreePodcastDatabase.kt` y escribir `MIGRATION_X_Y`.
   - Ejecutar `./gradlew testDebugUnitTest assembleDebug` para exportar `<Y>.json`.
   - Verificar con `sqlite3` / `EXPLAIN QUERY PLAN` que las consultas calientes no introducen `SCAN` ni `TEMP B-TREE`.
4. **Si añades o eliminas textos UI:** mantener sincronizados los **12 archivos** `app/src/main/res/values*/strings.xml` (`en, es, pt, fr, de, it, pl, tr, id, hi, ja, ar`) y validar con un script XML que los 12 tienen el mismo conjunto exacto de claves y placeholders (`%1$s`, `%1$d`, etc.).
5. **Antes de cerrar o subir PR:** pasar `./gradlew testDebugUnitTest assembleDebug`, luego `./gradlew assembleRelease`, comprobar que el APK Release se mantiene alrededor de `~3 MB` y que no hay avisos de compilación ni lint.
