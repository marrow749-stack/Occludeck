package com.occludeck

import android.app.Application
import com.occludeck.data.export.AnkiDroidExporter
import com.occludeck.data.image.ImageProcessor
import com.occludeck.data.storage.AssistantUnlockPreferences
import com.occludeck.data.storage.LocalProjectRepository

class AppContainer(application: Application) {
    val imageProcessor: ImageProcessor by lazy {
        ImageProcessor(application.applicationContext)
    }

    val projectRepository: LocalProjectRepository by lazy {
        LocalProjectRepository(
            context = application.applicationContext,
            imageProcessor = imageProcessor
        )
    }

    val ankiDroidExporter: AnkiDroidExporter by lazy {
        AnkiDroidExporter(
            context = application.applicationContext,
            imageProcessor = imageProcessor
        )
    }

    val assistantUnlockPreferences: AssistantUnlockPreferences by lazy {
        AssistantUnlockPreferences(application.applicationContext)
    }
}

class OccluDeckApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
