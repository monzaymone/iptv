package com.streambox.tv

import android.app.Application
import android.content.Context
import androidx.room.Room
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.streambox.tv.data.db.AppDatabase
import com.streambox.tv.data.repo.EpgRepository
import com.streambox.tv.data.repo.FavoritesRepository
import com.streambox.tv.data.repo.LibraryRepository
import com.streambox.tv.data.repo.PlaylistRepository
import com.streambox.tv.data.repo.ProfileRepository
import com.streambox.tv.data.repo.ProgressRepository
import com.streambox.tv.data.repo.SettingsStore
import com.streambox.tv.data.sync.CloudAuthStore
import com.streambox.tv.data.sync.CloudSyncManager
import com.streambox.tv.data.sync.FirestoreRestClient
import com.streambox.tv.data.xtream.XtreamClient
import com.streambox.tv.player.PlaybackSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Simple manual dependency container. */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    val db: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "streambox.db")
        .fallbackToDestructiveMigration()
        .build()

    val settings = SettingsStore(context)
    val xtream = XtreamClient(http)
    val profiles = ProfileRepository(db)
    val favorites = FavoritesRepository(db, profiles)
    val progress = ProgressRepository(db, profiles)
    val library = LibraryRepository(db, xtream)
    val playlists = PlaylistRepository(context, db, http, xtream, settings)
    val epg = EpgRepository(db, http)
    val playback = PlaybackSession()
    val cloudAuth = CloudAuthStore(context, http)
    val firestoreRest = FirestoreRestClient(http)
    val cloudSync = CloudSyncManager(appScope, cloudAuth, firestoreRest, profiles, favorites, progress)
}

class StreamBoxApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(container.http)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.15).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(150L * 1024 * 1024).build() }
        .crossfade(true)
        .build()
}

val Context.appContainer: AppContainer get() = (applicationContext as StreamBoxApp).container
