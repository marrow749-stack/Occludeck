package com.occludeck

import android.app.Application
import com.occludeck.data.export.AnkiDroidExporter
import com.occludeck.data.image.ImageProcessor
import com.occludeck.data.storage.LocalProjectRepository
import com.occludeck.data.subscription.EntitlementRepository
import com.occludeck.data.subscription.PlayBillingManager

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

    val entitlementRepository: EntitlementRepository by lazy {
        EntitlementRepository(application.applicationContext)
    }

    val playBillingManager: PlayBillingManager by lazy {
        PlayBillingManager(
            context = application.applicationContext,
            entitlementRepository = entitlementRepository
        )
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
