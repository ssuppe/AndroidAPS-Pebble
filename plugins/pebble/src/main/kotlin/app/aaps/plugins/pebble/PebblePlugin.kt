package app.aaps.plugins.pebble

import android.content.SharedPreferences
import app.aaps.core.data.configuration.Constants
import app.aaps.core.data.model.GlucoseUnit
import app.aaps.core.data.model.TrendArrow
import app.aaps.core.data.plugin.PluginType
import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.db.ProcessedTbrEbData
import app.aaps.core.interfaces.iob.GlucoseStatusProvider
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.notifications.NotificationManager
import app.aaps.core.interfaces.plugin.PluginBase
import app.aaps.core.interfaces.plugin.PluginDescription
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.profile.ProfileUtil
import app.aaps.core.interfaces.resources.ResourceHelper
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.core.interfaces.rx.collectResilient
import app.aaps.core.interfaces.rx.events.EventLoopUpdateGui
import app.aaps.core.interfaces.utils.DecimalFormatter
import app.aaps.core.interfaces.utils.fabric.FabricPrivacy
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.keys.interfaces.TextRef
import app.aaps.core.objects.extensions.round
import app.aaps.core.ui.extensions.generateCOBString
import app.aaps.core.ui.extensions.toStringShort
import app.aaps.plugins.pebble.data.EnrichedData
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.abs
import dev.zacsweers.metro.IntKey as MetroIntKey

@SingleIn(AppScope::class)
@ContributesIntoMap(AppScope::class, binding = binding<PluginBase>())
@MetroIntKey(380)
class PebblePlugin(
    aapsLogger: AAPSLogger,
    override val rh: ResourceHelper,
    notificationManager: NotificationManager,
    private val rxBus: RxBus,
    private val iobCobCalculator: IobCobCalculator,
    private val glucoseStatusProvider: GlucoseStatusProvider,
    private val transport: IPebbleTransport,
    private val uuidProvider: TargetUuidProvider,
    private val mapper: PebbleDataMapper,
    private val fabricPrivacy: FabricPrivacy,
    private val profileFunction: ProfileFunction,
    private val profileUtil: ProfileUtil,
    private val preferences: Preferences,
    private val processedTbrEbData: ProcessedTbrEbData,
    private val config: Config,
    private val decimalFormatter: DecimalFormatter,
    private val commandProcessor: PebbleCommandProcessor,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : PluginBase(
    PluginDescription()
        .mainType(PluginType.SYNC)
        .composeContent { PebbleComposeContent(uuidProvider, rh, aapsLogger) }
        .pluginName(TextRef.AndroidRes(R.string.pebble))
        .description(TextRef.AndroidRes(R.string.pebble_description)),
    aapsLogger, rh, notificationManager
) {

    @Inject
    constructor(
        aapsLogger: AAPSLogger,
        rh: ResourceHelper,
        notificationManager: NotificationManager,
        rxBus: RxBus,
        iobCobCalculator: IobCobCalculator,
        glucoseStatusProvider: GlucoseStatusProvider,
        transport: IPebbleTransport,
        uuidProvider: TargetUuidProvider,
        mapper: PebbleDataMapper,
        fabricPrivacy: FabricPrivacy,
        profileFunction: ProfileFunction,
        profileUtil: ProfileUtil,
        preferences: Preferences,
        processedTbrEbData: ProcessedTbrEbData,
        config: Config,
        decimalFormatter: DecimalFormatter,
        commandProcessor: PebbleCommandProcessor
    ) : this(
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
        ioDispatcher = Dispatchers.IO
    )

    private var scope: CoroutineScope? = null

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (
            key == TargetUuidProvider.PREF_PEBBLE_UUID ||
            key == TargetUuidProvider.PREF_PEBBLE_CONTROLLER_UUID ||
            key == TargetUuidProvider.PREF_PEBBLE_QUICK_BOLUS_INCREMENT
        ) {
            aapsLogger.info(LTag.PEBBLE, "PebblePlugin: Pebble preference changed ({}). Pushing fresh telemetry/settings.", key)
            scope?.launch { sendData() }
        }
    }

    override suspend fun onStart() {
        super.onStart()
        aapsLogger.debug(LTag.PEBBLE, "PebblePlugin onStart: Subscribing to EventLoopUpdateGui")
        val newScope = CoroutineScope(ioDispatcher + SupervisorJob())
        scope = newScope
        uuidProvider.registerOnUuidChangeListener(preferenceListener)
        rxBus.toFlow(EventLoopUpdateGui::class)
            .collectResilient(newScope, aapsLogger, LTag.PEBBLE, start = CoroutineStart.UNDISPATCHED) {
                aapsLogger.debug(LTag.PEBBLE, "PebblePlugin: Received EventLoopUpdateGui")
                sendData()
            }

        sendData()
    }

    override suspend fun onStop() {
        aapsLogger.debug(LTag.PEBBLE, "PebblePlugin onStop: Cancelling scope")
        uuidProvider.unregisterOnUuidChangeListener(preferenceListener)
        scope?.cancel()
        scope = null
        super.onStop()
    }

    fun onWatchMessage(watchappUuid: UUID, data: Map<UInt, PebbleDictionaryItem>): Boolean {
        if (!isEnabled()) {
            aapsLogger.debug(LTag.PEBBLE, "PebblePlugin: Ignoring watch message while plugin is disabled")
            return false
        }
        val controllerUuid = uuidProvider.getControllerUuid()
        if (watchappUuid != controllerUuid) {
            aapsLogger.debug(LTag.PEBBLE, "PebblePlugin: Ignoring message for non-controller UUID $watchappUuid")
            return false
        }
        val activeScope = scope ?: return false
        activeScope.launch {
            try {
                commandProcessor.processCommand(controllerUuid, data)
            } catch (e: Exception) {
                aapsLogger.error(LTag.PEBBLE, "PebblePlugin: Error processing watch command", e)
                fabricPrivacy.logException(e)
            }
        }
        return true
    }

    fun onWatchAppOpened(watchappUuid: UUID) {
        if (!isEnabled()) {
            aapsLogger.debug(LTag.PEBBLE, "PebblePlugin: Ignoring onWatchAppOpened while plugin is disabled")
            return
        }
        val watchfaceUuid = uuidProvider.getTargetUuid()
        val controllerUuid = uuidProvider.getControllerUuid()
        if (watchappUuid == watchfaceUuid || watchappUuid == controllerUuid) {
            aapsLogger.info(LTag.PEBBLE, "PebblePlugin: Watchapp $watchappUuid opened; pushing fresh telemetry/settings")
            scope?.launch {
                sendData(targetOverride = watchappUuid)
            }
        }
    }

    private suspend fun sendData(targetOverride: UUID? = null) {
        try {
            aapsLogger.debug(LTag.PEBBLE, "PebblePlugin: Preparing data to send")
            val bgStatus = glucoseStatusProvider.getGlucoseStatusData()
            val lastBg = iobCobCalculator.ads.lastBg()
            val trendOrdinal = lastBg?.trendArrow?.ordinal ?: TrendArrow.NONE.ordinal

            val profile = profileFunction.getProfile()
            var iobSum: String? = null
            var iobDetail: String? = null
            var cobString: String? = null
            var currentBasal: String? = null
            var delta: String? = null
            var avgDelta: String? = null
            var lowLine = 70
            var highLine = 180
            val units = profileFunction.getUnits()
            val unitsValue = if (units == GlucoseUnit.MGDL) 0 else 1

            if (config.appInitialized && profile != null) {
                val bolusIob = iobCobCalculator.calculateIobFromBolus().round()
                val basalIob = iobCobCalculator.calculateIobFromTempBasalsIncludingConvertedExtended().round()
                iobSum = decimalFormatter.to2Decimal(bolusIob.iob + basalIob.basaliob) + " U"
                iobDetail = "(${decimalFormatter.to2Decimal(bolusIob.iob)}|${decimalFormatter.to2Decimal(basalIob.basaliob)})"

                cobString = iobCobCalculator.getCobInfo("WatcherUpdaterService").generateCOBString(decimalFormatter)

                currentBasal = processedTbrEbData.getTempBasalIncludingConvertedExtended(System.currentTimeMillis())?.toStringShort(rh)
                    ?: decimalFormatter.to2Decimal(profile.getBasal())

                lowLine = profileUtil.convertToMgdl(preferences.get(UnitDoubleKey.OverviewLowMark), units).toInt()
                highLine = profileUtil.convertToMgdl(preferences.get(UnitDoubleKey.OverviewHighMark), units).toInt()

                val glucoseStatus = glucoseStatusProvider.getGlucoseStatusData(true)
                if (glucoseStatus != null) {
                    delta = deltaString(glucoseStatus.delta, glucoseStatus.delta * Constants.MGDL_TO_MMOLL, units)
                    avgDelta = deltaString(glucoseStatus.shortAvgDelta, glucoseStatus.shortAvgDelta * Constants.MGDL_TO_MMOLL, units)
                }
            }

            val readings = iobCobCalculator.ads.getBgReadingsDataTableCopy()
            val sortedReadings = readings.filter { it.isValid }.sortedByDescending { it.timestamp }

            val historySize = minOf(sortedReadings.size, 36)
            val historyBytes = ByteArray(36) { 0.toByte() }

            for (i in 0 until historySize) {
                val reading = sortedReadings[i]
                val targetIndex = 36 - 1 - i
                val scaledValue = (reading.value / 2).toInt().coerceIn(0, 255)
                historyBytes[targetIndex] = scaledValue.toByte()
            }

            val data = EnrichedData(
                bg = bgStatus?.glucose,
                trend = trendOrdinal,
                time = System.currentTimeMillis(),
                iob = iobSum,
                cob = cobString,
                basal = currentBasal,
                iobDetail = iobDetail,
                delta = delta,
                avgDelta = avgDelta,
                history = historyBytes,
                lowTarget = lowLine,
                highTarget = highLine,
                units = unitsValue,
                bolusPercentage = preferences.get(IntKey.OverviewBolusPercentage),
                quickBolusIncrement = uuidProvider.getQuickBolusIncrementTenths()
            )

            val dict = mapper.map(data)
            if (targetOverride != null) {
                transport.sendData(targetOverride, dict)
            } else {
                val watchfaceUuid = uuidProvider.getTargetUuid()
                transport.sendData(watchfaceUuid, dict)

                val controllerUuid = uuidProvider.getControllerUuid()
                if (controllerUuid != watchfaceUuid) {
                    transport.sendData(controllerUuid, dict)
                }
            }
        } catch (e: Exception) {
            aapsLogger.error(LTag.PEBBLE, "PebblePlugin: Failed to send data", e)
            fabricPrivacy.logException(e)
        }
    }

    private fun deltaString(deltaMGDL: Double, deltaMMOL: Double, units: GlucoseUnit): String {
        var deltaStr = if (deltaMGDL >= 0) "+" else "-"
        deltaStr += if (units == GlucoseUnit.MGDL) {
            decimalFormatter.to0Decimal(abs(deltaMGDL))
        } else {
            decimalFormatter.to1Decimal(abs(deltaMMOL))
        }
        return deltaStr
    }
}
