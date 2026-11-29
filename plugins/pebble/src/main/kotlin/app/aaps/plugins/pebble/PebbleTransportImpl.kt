package app.aaps.plugins.pebble

import android.content.Context
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import io.rebble.pebblekit2.client.DefaultPebbleSender
import io.rebble.pebblekit2.client.PebbleSender
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import java.util.UUID

@ContributesBinding(AppScope::class, binding = binding<IPebbleTransport>())
@SingleIn(AppScope::class)
class PebbleTransportImpl(
    private val aapsLogger: AAPSLogger,
    private val sender: PebbleSender
) : IPebbleTransport {

    @Inject
    constructor(
        context: Context,
        aapsLogger: AAPSLogger
    ) : this(aapsLogger, DefaultPebbleSender(context))

    override suspend fun sendData(uuid: UUID, data: Map<UInt, PebbleDictionaryItem>) {
        aapsLogger.debug(LTag.PEBBLE, "PebbleTransportImpl: Sending PebbleKit 2 data to UUID: {} ({} keys)", uuid, data.size)
        try {
            val results = sender.sendDataToPebble(uuid, data)
            aapsLogger.debug(LTag.PEBBLE, "PebbleTransportImpl: PebbleKit 2 sendDataToPebble results: {}", results)
        } catch (e: Exception) {
            aapsLogger.error(LTag.PEBBLE, "PebbleTransportImpl: Error calling PebbleKit 2 sendDataToPebble", e)
        }
    }
}
