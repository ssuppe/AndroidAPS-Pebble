package app.aaps.plugins.pebble

import android.content.SharedPreferences
import app.aaps.core.data.iob.CobInfo
import app.aaps.core.data.iob.InMemoryGlucoseValue
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.GlucoseUnit
import app.aaps.core.data.model.SourceSensor
import app.aaps.core.data.model.TrendArrow
import app.aaps.core.data.plugin.PluginType
import app.aaps.core.interfaces.aps.AutosensDataStore
import app.aaps.core.interfaces.aps.GlucoseStatus
import app.aaps.core.interfaces.aps.IobTotal
import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.db.ProcessedTbrEbData
import app.aaps.core.interfaces.iob.GlucoseStatusProvider
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.notifications.NotificationManager
import app.aaps.core.interfaces.profile.EffectiveProfile
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.profile.ProfileUtil
import app.aaps.core.interfaces.resources.ResourceHelper
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.core.interfaces.rx.events.EventLoopUpdateGui
import app.aaps.core.interfaces.utils.DecimalFormatter
import app.aaps.core.interfaces.utils.fabric.FabricPrivacy
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.plugins.pebble.data.EnrichedData
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class PebblePluginTest {

    private val aapsLogger = mock<AAPSLogger>()
    private val rh = mock<ResourceHelper>()
    private val notificationManager = mock<NotificationManager>()
    private val rxBus = mock<RxBus>()
    private val iobCobCalculator = mock<IobCobCalculator>()
    private val glucoseStatusProvider = mock<GlucoseStatusProvider>()
    private val transport = mock<IPebbleTransport>()
    private val uuidProvider = mock<TargetUuidProvider>()
    private val mapper = mock<PebbleDataMapper>()
    private val fabricPrivacy = mock<FabricPrivacy>()
    private val profileFunction = mock<ProfileFunction>()
    private val profileUtil = mock<ProfileUtil>()
    private val preferences = mock<Preferences>()
    private val processedTbrEbData = mock<ProcessedTbrEbData>()
    private val config = mock<Config>()
    private val decimalFormatter = mock<DecimalFormatter>()
    private val commandProcessor = mock<PebbleCommandProcessor>()

    private fun createPlugin(dispatcher: CoroutineDispatcher) = PebblePlugin(
        aapsLogger = aapsLogger,
        rh = rh,
        notificationManager = notificationManager,
        rxBus = rxBus,
        iobCobCalculator = iobCobCalculator,
        glucoseStatusProvider = glucoseStatusProvider,
        transport = transport,
        uuidProvider = uuidProvider,
        mapper = mapper,
        fabricPrivacy = fabricPrivacy,
        profileFunction = profileFunction,
        profileUtil = profileUtil,
        preferences = preferences,
        processedTbrEbData = processedTbrEbData,
        config = config,
        decimalFormatter = decimalFormatter,
        commandProcessor = commandProcessor,
        ioDispatcher = dispatcher
    )

    @BeforeEach
    fun setUp(): Unit = runBlocking {
        whenever(rxBus.toFlow(EventLoopUpdateGui::class)).thenReturn(emptyFlow())
        whenever(uuidProvider.getTargetUuid()).thenReturn(UUID.randomUUID())
        whenever(uuidProvider.getControllerUuid()).thenReturn(UUID.randomUUID())
        whenever(uuidProvider.getQuickBolusIncrementTenths()).thenReturn(5)

        whenever(config.appInitialized).thenReturn(true)
        val profile = mock<EffectiveProfile>()
        whenever(profile.getBasal()).thenReturn(0.90)
        whenever(profileFunction.getProfile()).thenReturn(profile)
        whenever(profileFunction.getUnits()).thenReturn(GlucoseUnit.MGDL)
        whenever(preferences.get(any<UnitDoubleKey>())).thenReturn(70.0)
        whenever(preferences.get(eq(IntKey.OverviewBolusPercentage))).thenReturn(75)

        val defaultIob = IobTotal(time = 0)
        whenever(iobCobCalculator.calculateIobFromBolus()).thenReturn(defaultIob)
        whenever(iobCobCalculator.calculateIobFromTempBasalsIncludingConvertedExtended()).thenReturn(defaultIob)

        val defaultCob = CobInfo(timestamp = 0, displayCob = 0.0, futureCarbs = 0.0)
        whenever(iobCobCalculator.getCobInfo(any())).thenReturn(defaultCob)

        val ads = mock<AutosensDataStore>()
        whenever(iobCobCalculator.ads).thenReturn(ads)

        whenever(decimalFormatter.to2Decimal(any())).thenReturn("0.00")
        whenever(decimalFormatter.to0Decimal(any())).thenReturn("0")
        whenever(decimalFormatter.to1Decimal(any())).thenReturn("0.0")
        whenever(mapper.map(any())).thenReturn(emptyMap())
    }

    @Test
    fun testOnEvent_mapsData_andSendsToTransport() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val events = MutableSharedFlow<EventLoopUpdateGui>()
        whenever(rxBus.toFlow(EventLoopUpdateGui::class)).thenReturn(events)

        val uuid = UUID.randomUUID()
        whenever(uuidProvider.getTargetUuid()).thenReturn(uuid)

        val glucoseStatus = mock<GlucoseStatus>()
        whenever(glucoseStatus.glucose).thenReturn(120.0)
        whenever(glucoseStatusProvider.getGlucoseStatusData(any())).thenReturn(glucoseStatus)

        val lastBg = mock<InMemoryGlucoseValue>()
        whenever(lastBg.trendArrow).thenReturn(TrendArrow.SINGLE_UP)
        val ads = mock<AutosensDataStore>()
        whenever(ads.lastBg()).thenReturn(lastBg)
        whenever(iobCobCalculator.ads).thenReturn(ads)

        plugin.onStart()
        events.emit(EventLoopUpdateGui())

        val captor = argumentCaptor<EnrichedData>()
        verify(mapper, atLeastOnce()).map(captor.capture())
        assertEquals(120.0, captor.firstValue.bg)
        assertEquals(TrendArrow.SINGLE_UP.ordinal, captor.firstValue.trend)
        assertEquals(5, captor.firstValue.quickBolusIncrement)

        verify(transport, atLeastOnce()).sendData(eq(uuid), any())
        plugin.onStop()
    }

    @Test
    fun testOnWatchMessage_routesControllerUuidToCommandProcessor() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val controllerUuid = UUID.randomUUID()
        whenever(uuidProvider.getControllerUuid()).thenReturn(controllerUuid)
        val dict = mapOf(PebbleKeys.KEY_CMD_TYPE.toUInt() to PebbleDictionaryItem.Int32(5))

        plugin.setPluginEnabledBlocking(PluginType.SYNC, true)
        val accepted = plugin.onWatchMessage(controllerUuid, dict)

        assertTrue(accepted)
        verify(commandProcessor).processCommand(eq(controllerUuid), eq(dict))
        plugin.setPluginEnabledBlocking(PluginType.SYNC, false)
    }

    @Test
    fun testOnWatchMessage_ignoresUnrecognizedUuid() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val dict = mapOf(PebbleKeys.KEY_CMD_TYPE.toUInt() to PebbleDictionaryItem.Int32(5))

        plugin.setPluginEnabledBlocking(PluginType.SYNC, true)
        val accepted = plugin.onWatchMessage(UUID.randomUUID(), dict)

        assertFalse(accepted)
        verify(commandProcessor, never()).processCommand(any(), any())
        plugin.setPluginEnabledBlocking(PluginType.SYNC, false)
    }

    @Test
    fun testOnWatchMessage_returnsFalseAndIgnoresWhenPluginDisabled() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val controllerUuid = UUID.randomUUID()
        whenever(uuidProvider.getControllerUuid()).thenReturn(controllerUuid)
        val dict = mapOf(PebbleKeys.KEY_CMD_TYPE.toUInt() to PebbleDictionaryItem.Int32(5))

        val accepted = plugin.onWatchMessage(controllerUuid, dict)

        assertFalse(accepted)
        verify(commandProcessor, never()).processCommand(any(), any())
    }

    @Test
    fun testOnWatchMessage_dispatchesOnIoDispatcher() = runTest {
        val delegate = StandardTestDispatcher(testScheduler)
        var dispatchCount = 0
        val trackingDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                dispatchCount++
                delegate.dispatch(context, block)
            }
        }
        val plugin = createPlugin(trackingDispatcher)
        val controllerUuid = UUID.randomUUID()
        whenever(uuidProvider.getControllerUuid()).thenReturn(controllerUuid)
        val dict = mapOf(PebbleKeys.KEY_CMD_TYPE.toUInt() to PebbleDictionaryItem.Int32(5))

        plugin.setPluginEnabledBlocking(PluginType.SYNC, true)
        testScheduler.advanceUntilIdle()
        val countBefore = dispatchCount
        val accepted = plugin.onWatchMessage(controllerUuid, dict)

        assertTrue(accepted)
        testScheduler.advanceUntilIdle()
        assertTrue(dispatchCount > countBefore, "Expected onWatchMessage to dispatch on ioDispatcher")
        verify(commandProcessor).processCommand(eq(controllerUuid), eq(dict))
        plugin.setPluginEnabledBlocking(PluginType.SYNC, false)
    }

    @Test
    fun testOnWatchAppOpened_sendsTelemetryToOpenedControllerApp() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val controllerUuid = UUID.randomUUID()
        whenever(uuidProvider.getControllerUuid()).thenReturn(controllerUuid)

        plugin.setPluginEnabledBlocking(PluginType.SYNC, true)
        plugin.onWatchAppOpened(controllerUuid)

        verify(transport, atLeastOnce()).sendData(eq(controllerUuid), any())
        plugin.setPluginEnabledBlocking(PluginType.SYNC, false)
    }

    @Test
    fun testOnWatchAppOpened_ignoresWhenPluginDisabled() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val controllerUuid = UUID.randomUUID()
        whenever(uuidProvider.getControllerUuid()).thenReturn(controllerUuid)

        plugin.onWatchAppOpened(controllerUuid)

        verify(transport, never()).sendData(any(), any())
    }

    @Test
    fun testOnWatchAppOpened_dispatchesOnIoDispatcher() = runTest {
        val delegate = StandardTestDispatcher(testScheduler)
        var dispatchCount = 0
        val trackingDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                dispatchCount++
                delegate.dispatch(context, block)
            }
        }
        val plugin = createPlugin(trackingDispatcher)
        val controllerUuid = UUID.randomUUID()
        whenever(uuidProvider.getControllerUuid()).thenReturn(controllerUuid)

        plugin.setPluginEnabledBlocking(PluginType.SYNC, true)
        testScheduler.advanceUntilIdle()
        val countBefore = dispatchCount
        plugin.onWatchAppOpened(controllerUuid)
        testScheduler.advanceUntilIdle()

        assertTrue(dispatchCount > countBefore, "Expected onWatchAppOpened to dispatch on ioDispatcher")
        verify(transport, atLeastOnce()).sendData(eq(controllerUuid), any())
        plugin.setPluginEnabledBlocking(PluginType.SYNC, false)
    }

    @Test
    fun testPreferenceChange_quickBolusIncrementTriggersResend() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val listenerCaptor = argumentCaptor<SharedPreferences.OnSharedPreferenceChangeListener>()
        val controllerUuid = UUID.randomUUID()
        whenever(uuidProvider.getControllerUuid()).thenReturn(controllerUuid)

        plugin.onStart()
        verify(uuidProvider).registerOnUuidChangeListener(listenerCaptor.capture())

        whenever(uuidProvider.getQuickBolusIncrementTenths()).thenReturn(3)
        listenerCaptor.firstValue.onSharedPreferenceChanged(mock(), TargetUuidProvider.PREF_PEBBLE_QUICK_BOLUS_INCREMENT)

        val captor = argumentCaptor<EnrichedData>()
        verify(mapper, atLeastOnce()).map(captor.capture())
        assertEquals(3, captor.lastValue.quickBolusIncrement)
        plugin.onStop()
    }

    @Test
    fun testGlucoseHistorySerialization_correctlyAlignsAndScales() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val ads = mock<AutosensDataStore>()
        val lastBg = mock<InMemoryGlucoseValue>()
        whenever(lastBg.trendArrow).thenReturn(TrendArrow.NONE)
        whenever(ads.lastBg()).thenReturn(lastBg)

        val t0 = System.currentTimeMillis()
        val readingsList = listOf(
            GV(timestamp = t0, value = 100.0, trendArrow = TrendArrow.NONE, raw = null, noise = null, sourceSensor = SourceSensor.DEXCOM_G6),
            GV(timestamp = t0 - 300000, value = 110.0, trendArrow = TrendArrow.NONE, raw = null, noise = null, sourceSensor = SourceSensor.DEXCOM_G6),
            GV(timestamp = t0 - 600000, value = 120.0, trendArrow = TrendArrow.NONE, raw = null, noise = null, sourceSensor = SourceSensor.DEXCOM_G6)
        )
        whenever(ads.getBgReadingsDataTableCopy()).thenReturn(readingsList)
        whenever(iobCobCalculator.ads).thenReturn(ads)

        plugin.onStart()

        val captor = argumentCaptor<EnrichedData>()
        verify(mapper, atLeastOnce()).map(captor.capture())
        val history = captor.firstValue.history
        assertNotNull(history)
        assertEquals(36, history!!.size)
        assertEquals(50.toByte(), history[35])
        assertEquals(55.toByte(), history[34])
        assertEquals(60.toByte(), history[33])
        plugin.onStop()
    }
}
