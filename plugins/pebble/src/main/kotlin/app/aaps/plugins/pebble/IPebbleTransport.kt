package app.aaps.plugins.pebble

import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import java.util.UUID

interface IPebbleTransport {
    suspend fun sendData(uuid: UUID, data: Map<UInt, PebbleDictionaryItem>)
}
