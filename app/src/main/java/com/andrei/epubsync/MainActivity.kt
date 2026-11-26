package com.andrei.epubsync

import android.app.Application
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.ui.diagnostics.DiagnosticsScreen
import com.andrei.epubsync.ui.library.LibraryScreen
import com.andrei.epubsync.ui.library.LibraryViewModel
import com.andrei.epubsync.ui.reader.ReaderScreen

private sealed interface AppRoute {
    data object Library : AppRoute
    data class Reader(val book: BookEntity) : AppRoute
    data object Diagnostics : AppRoute
}

class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as EpubSyncApplication).container

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    EpubSyncApp(container = container)
                }
            }
        }
    }
}

@Composable
private fun EpubSyncApp(container: AppContainer) {
    val context = LocalContext.current
    val application = context.applicationContext as Application

    var currentRoute by remember { mutableStateOf<AppRoute>(AppRoute.Library) }

    val allBooks by container.database.libraryDao()
        .observeAllBooks()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val allSessions by container.database.libraryDao()
        .observeAllSessions()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val libraryFactory = remember(application, container) {
        LibraryViewModel.Factory(
            application = application,
            libraryDao = container.database.libraryDao(),
            scanner = container.libraryScanner
        )
    }

    when (val route = currentRoute) {
        is AppRoute.Library -> {
            val libraryVm: LibraryViewModel = viewModel(factory = libraryFactory)
            LibraryScreen(
                onOpenBook = { book -> currentRoute = AppRoute.Reader(book) },
                onOpenDiagnostics = { currentRoute = AppRoute.Diagnostics },
                viewModel = libraryVm
            )
        }

        is AppRoute.Reader -> {
            BackHandler { currentRoute = AppRoute.Library }
            val latestBook = allBooks.find { it.bookHash == route.book.bookHash } ?: route.book
            ReaderScreen(
                book = latestBook,
                libraryDao = container.database.libraryDao(),
                positionRepo = container.positionRepository,
                paceTracker = container.paceTracker,
                onBack = { currentRoute = AppRoute.Library }
            )
        }

        is AppRoute.Diagnostics -> {
            BackHandler { currentRoute = AppRoute.Library }
            DiagnosticsScreen(
                deviceLabel = container.deviceLabel,
                deviceId = container.deviceId,
                bookCount = allBooks.size,
                sessionCount = allSessions.size,
                onBack = { currentRoute = AppRoute.Library }
            )
        }
    }
}
