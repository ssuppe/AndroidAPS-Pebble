package app.aaps.plugins.pebble

import android.content.BroadcastReceiver
import android.content.Context
import app.aaps.core.data.model.GlucoseUnit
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
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.Preferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class PebblePluginAckTest {

    private val aapsLogger: AAPSLogger = mock()
    private val rh: ResourceHelper = mock()
    private val notificationManager: NotificationManager = mock()
    private val rxBus: RxBus = mock()
    private val context: Context = mock()
    private val iobCobCalculator: IobCobCalculator = mock()
    private val glucoseStatusProvider: GlucoseStatusProvider = mock()
    private val transport: IPebbleTransport = mock()
    private val uuidProvider: TargetUuidProvider = mock()
    private val mapper: PebbleDataMapper = mock()
    private val fabricPrivacy: FabricPrivacy = mock()
    private val profileFunction = mock<ProfileFunction>()
    private val profileUtil = mock<ProfileUtil>()
    private val preferences = mock<Preferences>()
    private val processedTbrEbData = mock<ProcessedTbrEbData>()
    private val config = mock<Config>()
    private val decimalFormatter = mock<DecimalFormatter>()
    private val commandProcessor = mock<PebbleCommandProcessor>()

    @BeforeEach
    fun setUp(): Unit = runBlocking {
        whenever(uuidProvider.getTargetUuid()).thenReturn(UUID.randomUUID())
        whenever(uuidProvider.getControllerUuid()).thenReturn(UUID.randomUUID())
        whenever(rxBus.toFlow(EventLoopUpdateGui::class)).thenReturn(emptyFlow())

        whenever(transport.registerAckHandler(any(), any(), any())).thenReturn(mock<BroadcastReceiver>())
        whenever(transport.registerNackHandler(any(), any(), any())).thenReturn(mock<BroadcastReceiver>())
        whenever(transport.registerDataHandler(any(), any(), any())).thenReturn(mock<BroadcastReceiver>())
        whenever(transport.isWatchConnected(any())).thenReturn(false)

        whenever(config.appInitialized).thenReturn(true)
        val profile = mock<EffectiveProfile>()
        whenever(profile.getBasal()).thenReturn(0.90)
        whenever(profileFunction.getProfile()).thenReturn(profile)
        whenever(profileFunction.getUnits()).thenReturn(GlucoseUnit.MGDL)
        whenever(preferences.get(any<UnitDoubleKey>())).thenReturn(70.0)
    }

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

    @Test
    fun testOnStart_registersAckAndNackHandlers() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        plugin.onStart()

        verify(transport).registerAckHandler(any(), any(), any())
        verify(transport).registerNackHandler(any(), any(), any())
        verify(transport).registerDataHandler(any(), any(), any())
        plugin.onStop()
    }

    @Test
    fun testOnStop_unregistersHandlers() = runTest {
        val plugin = createPlugin(UnconfinedTestDispatcher(testScheduler))
        plugin.onStart()
        plugin.onStop()

        verify(transport, times(3)).unregisterReceiver(any(), any())
    }
}
