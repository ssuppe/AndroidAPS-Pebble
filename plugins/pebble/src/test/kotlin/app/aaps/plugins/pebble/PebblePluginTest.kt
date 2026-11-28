package app.aaps.plugins.pebble

import android.content.BroadcastReceiver
import android.content.Context
import android.content.SharedPreferences
import app.aaps.core.data.iob.CobInfo
import app.aaps.core.data.iob.InMemoryGlucoseValue
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.GlucoseUnit
import app.aaps.core.data.model.SourceSensor
import app.aaps.core.data.model.TrendArrow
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
import com.getpebble.android.kit.util.PebbleDictionary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class PebblePluginTest {

    private val aapsLogger = mock<AAPSLogger>()
    private val rh = mock<ResourceHelper>()
    private val notificationManager = mock<NotificationManager>()
    private val rxBus = mock<RxBus>()
    private val context = mock<Context>()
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

    private fun createPlugin(dispatcher: kotlinx.coroutines.CoroutineDispatcher) = PebblePlugin(
        aapsLogger = aapsLogger,
        rh = rh,
        notificationManager = notificationManager,
        rxBus = rxBus,
        context = context,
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
        whenever(transport.registerAckHandler(any(), any(), any())).thenReturn(mock<BroadcastReceiver>())
        whenever(transport.registerNackHandler(any(), any(), any())).thenReturn(mock<BroadcastReceiver>())
        whenever(transport.registerDataHandler(any(), any(), any())).thenReturn(mock<BroadcastReceiver>())
        whenever(transport.isWatchConnected(any())).thenReturn(true)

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

        val dict = PebbleDictionary()
        whenever(mapper.map(any())).thenReturn(dict)

        plugin.onStart()
        events.emit(EventLoopUpdateGui())

        val captor = argumentCaptor<EnrichedData>()
        verify(mapper, atLeastOnce()).map(captor.capture())
        val capturedData = captor.firstValue
        assertEquals(120.0, capturedData.bg)
        assertEquals(TrendArrow.SINGLE_UP.ordinal, capturedData.trend)

        verify(transport, atLeastOnce()).sendData(eq(context), eq(uuid), any())
        plugin.onStop()
    }

    @Test
    fun testOnStart_sendsDataImmediatelyOnStartup() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val uuid = UUID.randomUUID()
        whenever(uuidProvider.getTargetUuid()).thenReturn(uuid)
        whenever(mapper.map(any())).thenReturn(PebbleDictionary())

        plugin.onStart()

        verify(transport, atLeastOnce()).sendData(eq(context), eq(uuid), any())
        plugin.onStop()
    }

    @Test
    fun testOnEvent_skipsSend_whenWatchDisconnected() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        whenever(transport.isWatchConnected(any())).thenReturn(false)

        val events = MutableSharedFlow<EventLoopUpdateGui>()
        whenever(rxBus.toFlow(EventLoopUpdateGui::class)).thenReturn(events)

        plugin.onStart()
        events.emit(EventLoopUpdateGui())

        verify(mapper, never()).map(any())
        verify(transport, never()).sendData(any(), any(), any())
        plugin.onStop()
    }

    @Test
    fun testOnEvent_handlesExceptions_gracefully() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val events = MutableSharedFlow<EventLoopUpdateGui>()
        whenever(rxBus.toFlow(EventLoopUpdateGui::class)).thenReturn(events)
        whenever(uuidProvider.getTargetUuid()).thenThrow(RuntimeException("Test Error"))

        plugin.onStart()
        events.emit(EventLoopUpdateGui())

        verify(fabricPrivacy, atLeastOnce()).logException(any())
        plugin.onStop()
    }

    @Test
    fun testUuidChange_unregistersAndReRegistersHandlers() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val listenerCaptor = argumentCaptor<SharedPreferences.OnSharedPreferenceChangeListener>()

        plugin.onStart()

        verify(uuidProvider).registerOnUuidChangeListener(listenerCaptor.capture())
        val listener = listenerCaptor.firstValue

        val newUuid = UUID.randomUUID()
        whenever(uuidProvider.getTargetUuid()).thenReturn(newUuid)

        listener.onSharedPreferenceChanged(mock(), "pebble_app_uuid")

        verify(transport, times(2)).registerAckHandler(any(), any(), any())
        verify(transport, times(2)).registerNackHandler(any(), any(), any())
        verify(transport, times(2)).registerDataHandler(any(), any(), any())
        verify(transport, times(3)).unregisterReceiver(any(), any())

        plugin.onStop()

        verify(uuidProvider).unregisterOnUuidChangeListener(eq(listener))
        verify(transport, times(6)).unregisterReceiver(any(), any())
    }

    @Test
    fun testCommandReceiver_dispatchesProcessCommandOnScope() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val controllerUuid = UUID.randomUUID()
        whenever(uuidProvider.getControllerUuid()).thenReturn(controllerUuid)
        val callbackCaptor = argumentCaptor<(Int, PebbleDictionary) -> Unit>()

        plugin.onStart()

        verify(transport).registerDataHandler(eq(context), eq(controllerUuid), callbackCaptor.capture())
        val dict = PebbleDictionary().apply { addInt32(PebbleKeys.KEY_CMD_TYPE, 5) }
        callbackCaptor.firstValue.invoke(42, dict)

        verify(commandProcessor).processCommand(eq(context), eq(controllerUuid), eq(42), eq(dict))
        plugin.onStop()
    }

    @Test
    fun testSendData_extractsAndSendsAllEnrichedMetrics() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val profile = mock<EffectiveProfile>()
        whenever(profile.getBasal()).thenReturn(0.90)
        whenever(profileFunction.getProfile()).thenReturn(profile)
        whenever(profileFunction.getUnits()).thenReturn(GlucoseUnit.MGDL)

        whenever(preferences.get(eq(UnitDoubleKey.OverviewLowMark))).thenReturn(70.0)
        whenever(preferences.get(eq(UnitDoubleKey.OverviewHighMark))).thenReturn(180.0)
        whenever(profileUtil.convertToMgdl(70.0, GlucoseUnit.MGDL)).thenReturn(70.0)
        whenever(profileUtil.convertToMgdl(180.0, GlucoseUnit.MGDL)).thenReturn(180.0)

        val bolusIob = IobTotal(time = 0, iob = 0.02)
        val basalIob = IobTotal(time = 0, basaliob = 0.31)
        whenever(iobCobCalculator.calculateIobFromBolus()).thenReturn(bolusIob)
        whenever(iobCobCalculator.calculateIobFromTempBasalsIncludingConvertedExtended()).thenReturn(basalIob)
        whenever(decimalFormatter.to2Decimal(0.02 + 0.31)).thenReturn("0.33")
        whenever(decimalFormatter.to2Decimal(0.02)).thenReturn("0.02")
        whenever(decimalFormatter.to2Decimal(0.31)).thenReturn("0.31")

        val cobInfo = CobInfo(timestamp = 0, displayCob = 15.0, futureCarbs = 0.0)
        whenever(iobCobCalculator.getCobInfo(any())).thenReturn(cobInfo)
        whenever(decimalFormatter.to0Decimal(15.0)).thenReturn("15")

        whenever(processedTbrEbData.getTempBasalIncludingConvertedExtended(any())).thenReturn(null)
        whenever(decimalFormatter.to2Decimal(0.90)).thenReturn("0.90")

        val glucoseStatus = mock<GlucoseStatus>()
        whenever(glucoseStatus.glucose).thenReturn(120.0)
        whenever(glucoseStatus.delta).thenReturn(3.0)
        whenever(glucoseStatus.shortAvgDelta).thenReturn(5.0)
        whenever(glucoseStatusProvider.getGlucoseStatusData()).thenReturn(glucoseStatus)
        whenever(glucoseStatusProvider.getGlucoseStatusData(true)).thenReturn(glucoseStatus)
        whenever(decimalFormatter.to0Decimal(3.0)).thenReturn("3")
        whenever(decimalFormatter.to0Decimal(5.0)).thenReturn("5")

        val ads = mock<AutosensDataStore>()
        val lastBg = mock<InMemoryGlucoseValue>()
        whenever(lastBg.trendArrow).thenReturn(TrendArrow.SINGLE_UP)
        whenever(ads.lastBg()).thenReturn(lastBg)

        val testReading = GV(
            timestamp = System.currentTimeMillis() - 5000,
            value = 120.0,
            trendArrow = TrendArrow.SINGLE_UP,
            raw = 120.0,
            noise = 0.0,
            sourceSensor = SourceSensor.DEXCOM_G6
        )
        whenever(ads.getBgReadingsDataTableCopy()).thenReturn(listOf(testReading))
        whenever(iobCobCalculator.ads).thenReturn(ads)

        whenever(mapper.map(any())).thenReturn(PebbleDictionary())

        plugin.onStart()

        val captor = argumentCaptor<EnrichedData>()
        verify(mapper, atLeastOnce()).map(captor.capture())
        val capturedData = captor.firstValue

        assertEquals(120.0, capturedData.bg)
        assertEquals(TrendArrow.SINGLE_UP.ordinal, capturedData.trend)
        assertEquals("0.33 U", capturedData.iob)
        assertEquals("(0.02|0.31)", capturedData.iobDetail)
        assertEquals("15g", capturedData.cob)
        assertEquals("0.90", capturedData.basal)
        assertEquals(70, capturedData.lowTarget)
        assertEquals(180, capturedData.highTarget)
        assertEquals("+3", capturedData.delta)
        assertEquals("+5", capturedData.avgDelta)
        assertEquals(0, capturedData.units)
        assertEquals(75, capturedData.bolusPercentage)
        assertNotNull(capturedData.history)
        assertEquals(60.toByte(), capturedData.history!![35])
        plugin.onStop()
    }

    @Test
    fun testGlucoseHistorySerialization_correctlyAlignsAndScales() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        val profile = mock<EffectiveProfile>()
        whenever(profile.getBasal()).thenReturn(0.90)
        whenever(profileFunction.getProfile()).thenReturn(profile)
        whenever(profileFunction.getUnits()).thenReturn(GlucoseUnit.MGDL)

        val bolusIob = IobTotal(time = 0)
        val basalIob = IobTotal(time = 0)
        whenever(iobCobCalculator.calculateIobFromBolus()).thenReturn(bolusIob)
        whenever(iobCobCalculator.calculateIobFromTempBasalsIncludingConvertedExtended()).thenReturn(basalIob)
        whenever(decimalFormatter.to2Decimal(any())).thenReturn("0.00")

        val cobInfo = CobInfo(timestamp = 0, displayCob = 0.0, futureCarbs = 0.0)
        whenever(iobCobCalculator.getCobInfo(any())).thenReturn(cobInfo)
        whenever(processedTbrEbData.getTempBasalIncludingConvertedExtended(any())).thenReturn(null)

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
        whenever(mapper.map(any())).thenReturn(PebbleDictionary())

        plugin.onStart()

        val captor = argumentCaptor<EnrichedData>()
        verify(mapper, atLeastOnce()).map(captor.capture())
        val capturedData = captor.firstValue

        assertNotNull(capturedData.history)
        val history = capturedData.history!!
        assertEquals(36, history.size)
        assertEquals(50.toByte(), history[35])
        assertEquals(55.toByte(), history[34])
        assertEquals(60.toByte(), history[33])
        for (i in 0 until 33) {
            assertEquals(0.toByte(), history[i])
        }
        plugin.onStop()
    }
}
