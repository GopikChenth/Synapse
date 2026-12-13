package com.arcadelabs.synapse

import android.app.Application
import com.arcadelabs.synapse.core.network.managedApiKey
import com.arcadelabs.synapse.core.network.usesManagedEngine
import com.arcadelabs.synapse.core.prefs.PreferencesHelper
import com.arcadelabs.synapse.core.di.coreDiModule
import com.arcadelabs.synapse.di.appDiModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.module

class SynapseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        
        val application = startKoin {
            androidContext(this@SynapseApp)
            modules(
                coreDiModule, 
                appDiModule,
                module {
                    single<com.arcadelabs.synapse.core.network.ApiKeyProvider> {
                        com.arcadelabs.synapse.core.network.AndroidApiKeyProvider(get(), get())
                    }
                }
            )
        }
        // Replace the previous fixed credential before either HTTP client is used.
        val prefs = application.koin.get<PreferencesHelper>()
        if (prefs.usesManagedEngine(this)) prefs.apiKey = managedApiKey(this)
    }
}
