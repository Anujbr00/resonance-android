package app.resonance

import android.app.Application
import app.resonance.data.ResonanceServer
import app.resonance.data.SecureStore

/** Loads the saved instance address before any background API call runs. */
class ResonanceApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ResonanceServer.baseUrl = SecureStore(this).baseUrl()
    }
}
