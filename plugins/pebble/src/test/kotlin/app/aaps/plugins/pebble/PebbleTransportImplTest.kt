package app.aaps.plugins.pebble

import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import app.aaps.core.interfaces.logging.AAPSLogger
import com.getpebble.android.kit.Constants
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import java.util.UUID

class PebbleTransportImplTest {

    private val aapsLogger: AAPSLogger = mock()
    private val context: Context = mock()

    private data class Registration(
        val context: Context,
        val receiver: BroadcastReceiver,
        val action: String,
        val flags: Int
    )

    @Test
    fun testRegisterDataHandler_usesExportedFlagForAndroid14Compatibility() {
        val registrations = mutableListOf<Registration>()
        val transport = PebbleTransportImpl(aapsLogger) { ctx, receiver, action, flags ->
            registrations += Registration(ctx, receiver, action, flags)
        }

        val receiver = transport.registerDataHandler(context, UUID.randomUUID()) { _, _ -> }

        assertEquals(1, registrations.size)
        assertSame(context, registrations[0].context)
        assertSame(receiver, registrations[0].receiver)
        assertEquals(Constants.INTENT_APP_RECEIVE, registrations[0].action)
        assertEquals(ContextCompat.RECEIVER_EXPORTED, registrations[0].flags)
        verify(context, never()).registerReceiver(any(), any<IntentFilter>())
    }

    @Test
    fun testRegisterAckHandler_usesExportedFlagForAndroid14Compatibility() {
        val registrations = mutableListOf<Registration>()
        val transport = PebbleTransportImpl(aapsLogger) { ctx, receiver, action, flags ->
            registrations += Registration(ctx, receiver, action, flags)
        }

        val receiver = transport.registerAckHandler(context, UUID.randomUUID()) { _ -> }

        assertEquals(1, registrations.size)
        assertSame(receiver, registrations[0].receiver)
        assertEquals(Constants.INTENT_APP_RECEIVE_ACK, registrations[0].action)
        assertEquals(ContextCompat.RECEIVER_EXPORTED, registrations[0].flags)
        verify(context, never()).registerReceiver(any(), any<IntentFilter>())
    }

    @Test
    fun testRegisterNackHandler_usesExportedFlagForAndroid14Compatibility() {
        val registrations = mutableListOf<Registration>()
        val transport = PebbleTransportImpl(aapsLogger) { ctx, receiver, action, flags ->
            registrations += Registration(ctx, receiver, action, flags)
        }

        val receiver = transport.registerNackHandler(context, UUID.randomUUID()) { _ -> }

        assertEquals(1, registrations.size)
        assertSame(receiver, registrations[0].receiver)
        assertEquals(Constants.INTENT_APP_RECEIVE_NACK, registrations[0].action)
        assertEquals(ContextCompat.RECEIVER_EXPORTED, registrations[0].flags)
        verify(context, never()).registerReceiver(any(), any<IntentFilter>())
    }
}
