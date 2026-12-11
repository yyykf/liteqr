package site.code4j.liteqr

import android.app.Application
import site.code4j.liteqr.history.HistoryRepository

class LiteQrApplication : Application() {
    // Lazily initialized on first background IO use; zero heavy work on cold start
    val historyRepository: HistoryRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        HistoryRepository(this)
    }
}
