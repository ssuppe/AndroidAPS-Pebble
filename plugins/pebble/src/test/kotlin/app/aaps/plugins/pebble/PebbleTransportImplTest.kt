package app.aaps.plugins.pebble

import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import io.rebble.pebblekit2.client.PebbleSender
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import io.rebble.pebblekit2.common.model.TransmissionResult
import io.rebble.pebblekit2.common.model.WatchIdentifier
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.UUID

class PebbleTransportImplTest {

    private val aapsLogger: AAPSLogger = mock()
    private val sender: PebbleSender = mock()

    @Test
    fun testSendData_delegatesToPebbleKit2Sender() = runTest {
        val uuid = UUID.randomUUID()
        val data = mapOf(PebbleKeys.BG.toUInt() to PebbleDictionaryItem.Int32(120))
        whenever(sender.sendDataToPebble(eq(uuid), eq(data), anyOrNull()))
            .thenReturn(mapOf(WatchIdentifier("test") to TransmissionResult.Success))

        val transport = PebbleTransportImpl(aapsLogger, sender)
        transport.sendData(uuid, data)

        verify(sender).sendDataToPebble(eq(uuid), eq(data), anyOrNull())
    }

    @Test
    fun testSendData_handlesSenderExceptionGracefully() = runTest {
        val uuid = UUID.randomUUID()
        val data = mapOf(PebbleKeys.BG.toUInt() to PebbleDictionaryItem.Int32(120))
        whenever(sender.sendDataToPebble(any(), any(), anyOrNull()))
            .thenThrow(RuntimeException("Binder failed"))

        val transport = PebbleTransportImpl(aapsLogger, sender)
        transport.sendData(uuid, data)

        verify(aapsLogger).error(eq(LTag.PEBBLE), any<String>(), any<Throwable>())
    }
}
