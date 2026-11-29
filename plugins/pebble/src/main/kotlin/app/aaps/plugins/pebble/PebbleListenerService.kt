package app.aaps.plugins.pebble

import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.di.injectMetroMembers
import dev.zacsweers.metro.Inject
import io.rebble.pebblekit2.client.BasePebbleListenerService
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import io.rebble.pebblekit2.common.model.ReceiveResult
import io.rebble.pebblekit2.common.model.WatchIdentifier
import kotlinx.coroutines.launch
import java.util.UUID

class PebbleListenerService : BasePebbleListenerService() {

    @Inject lateinit var pebblePlugin: PebblePlugin
    @Inject lateinit var aapsLogger: AAPSLogger

    override fun onCreate() {
        injectMetroMembers(this)
        super.onCreate()
        aapsLogger.debug(LTag.PEBBLE, "PebbleListenerService: onCreate")
    }

    override suspend fun onMessageReceived(
        watchappUUID: UUID,
        data: Map<UInt, PebbleDictionaryItem>,
        watch: WatchIdentifier
    ): ReceiveResult {
        aapsLogger.info(LTag.PEBBLE, "PebbleListenerService: onMessageReceived for UUID {} from watch {}", watchappUUID, watch)
        pebblePlugin.onWatchMessage(watchappUUID, data)
        return ReceiveResult.Ack
    }

    override fun onAppOpened(watchappUUID: UUID, watch: WatchIdentifier) {
        aapsLogger.info(LTag.PEBBLE, "PebbleListenerService: onAppOpened for UUID {} on watch {}", watchappUUID, watch)
        coroutineScope.launch {
            pebblePlugin.onWatchAppOpened(watchappUUID)
        }
    }

    override fun onAppClosed(watchappUUID: UUID, watch: WatchIdentifier) {
        aapsLogger.debug(LTag.PEBBLE, "PebbleListenerService: onAppClosed for UUID {} on watch {}", watchappUUID, watch)
    }
}
