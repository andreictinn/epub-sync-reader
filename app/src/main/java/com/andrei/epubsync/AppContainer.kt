package com.andrei.epubsync

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.room.Room
import com.andrei.epubsync.analytics.ReadingPaceTracker
import com.andrei.epubsync.data.db.AppDatabase
import com.andrei.epubsync.data.scanner.LibraryScanner
import com.andrei.epubsync.reader.ReaderPositionRepository
import java.util.UUID

class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("epub_sync_prefs", Context.MODE_PRIVATE)

    val deviceId: String = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString("device_id", it).apply()
    }

    val deviceLabel: String = prefs.getString("device_label", null)
        ?: "${Build.MANUFACTURER.replaceFirstChar { c -> c.uppercase() }} ${Build.MODEL}"

    val database: AppDatabase = Room.databaseBuilder(
        appContext,
        AppDatabase::class.java,
        "epub_sync.db"
    ).build()

    val libraryScanner = LibraryScanner(
        context = appContext,
        libraryDao = database.libraryDao()
    )

    val positionRepository = ReaderPositionRepository(
        libraryDao = database.libraryDao(),
        deviceId = deviceId,
        deviceLabel = deviceLabel
    )

    val paceTracker = ReadingPaceTracker(
        libraryDao = database.libraryDao(),
        deviceId = deviceId,
        deviceLabel = deviceLabel
    )
}

class EpubSyncApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
