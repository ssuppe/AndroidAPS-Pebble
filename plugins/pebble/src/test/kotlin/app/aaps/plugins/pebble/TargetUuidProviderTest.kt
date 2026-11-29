package app.aaps.plugins.pebble

import android.content.SharedPreferences
import app.aaps.core.interfaces.logging.AAPSLogger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.UUID

class TargetUuidProviderTest {

    private val prefs: SharedPreferences = mock()
    private val editor: SharedPreferences.Editor = mock()
    private val logger: AAPSLogger = mock()
    private val provider = TargetUuidProvider(prefs, logger)

    @Test
    fun testDefaultUuid_isReturned_whenPreferenceEmpty() {
        whenever(prefs.getString(any(), any())).thenReturn("54D3008F-E144-4712-B201-24BC515C40BA")

        val uuid = provider.getTargetUuid()

        assertEquals(UUID.fromString("54D3008F-E144-4712-B201-24BC515C40BA"), uuid)
    }

    @Test
    fun testParsedUuid_isReturned_whenValid() {
        val validUuid = UUID.randomUUID().toString()
        whenever(prefs.getString(any(), any())).thenReturn(validUuid)

        val uuid = provider.getTargetUuid()

        assertEquals(UUID.fromString(validUuid), uuid)
    }

    @Test
    fun testDefaultUuid_isReturned_whenInvalid() {
        whenever(prefs.getString(any(), any())).thenReturn("invalid-uuid")

        val uuid = provider.getTargetUuid()

        assertEquals(UUID.fromString("54D3008F-E144-4712-B201-24BC515C40BA"), uuid)
    }

    @Test
    fun testDefaultControllerUuid_isReturned_whenPreferenceEmpty() {
        whenever(prefs.getString(eq("pebble_controller_uuid"), any())).thenReturn("61649763-1EEE-4B93-B838-A87522F90923")

        val uuid = provider.getControllerUuid()

        assertEquals(UUID.fromString("61649763-1EEE-4B93-B838-A87522F90923"), uuid)
    }

    @Test
    fun testCustomControllerUuid_isReturned_whenValid() {
        val validUuid = UUID.randomUUID().toString()
        whenever(prefs.getString(eq("pebble_controller_uuid"), any())).thenReturn(validUuid)

        val uuid = provider.getControllerUuid()

        assertEquals(UUID.fromString(validUuid), uuid)
    }

    @Test
    fun testDefaultControllerUuid_isReturned_whenInvalid() {
        whenever(prefs.getString(eq("pebble_controller_uuid"), any())).thenReturn("invalid-controller-uuid")

        val uuid = provider.getControllerUuid()

        assertEquals(UUID.fromString("61649763-1EEE-4B93-B838-A87522F90923"), uuid)
    }

    @Test
    fun testQuickBolusIncrement_returnsDefaultAndClampsRange() {
        whenever(prefs.getInt(eq(TargetUuidProvider.PREF_PEBBLE_QUICK_BOLUS_INCREMENT), eq(5))).thenReturn(5)
        assertEquals(5, provider.getQuickBolusIncrementTenths())

        whenever(prefs.getInt(eq(TargetUuidProvider.PREF_PEBBLE_QUICK_BOLUS_INCREMENT), eq(5))).thenReturn(0)
        assertEquals(1, provider.getQuickBolusIncrementTenths())

        whenever(prefs.getInt(eq(TargetUuidProvider.PREF_PEBBLE_QUICK_BOLUS_INCREMENT), eq(5))).thenReturn(20)
        assertEquals(10, provider.getQuickBolusIncrementTenths())
    }

    @Test
    fun testSaveQuickBolusIncrement_clampsAndPersists() {
        whenever(prefs.edit()).thenReturn(editor)
        whenever(editor.putInt(any(), any())).thenReturn(editor)

        provider.saveQuickBolusIncrementTenths(3)
        verify(editor).putInt(TargetUuidProvider.PREF_PEBBLE_QUICK_BOLUS_INCREMENT, 3)
        verify(editor).apply()
    }
}
