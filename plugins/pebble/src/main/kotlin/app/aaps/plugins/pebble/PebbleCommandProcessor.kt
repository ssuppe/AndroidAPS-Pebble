package app.aaps.plugins.pebble

import app.aaps.core.data.configuration.Constants
import app.aaps.core.data.model.GlucoseUnit
import app.aaps.core.data.model.TT
import app.aaps.core.data.time.T
import app.aaps.core.data.ue.Action
import app.aaps.core.data.ue.Sources
import app.aaps.core.data.ue.ValueWithUnit
import app.aaps.core.interfaces.constraints.ConstraintsChecker
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.logging.UserEntryLogger
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.profile.ProfileUtil
import app.aaps.core.interfaces.pump.DetailedBolusInfo
import app.aaps.core.interfaces.pump.PumpEnactResult
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.resources.ResourceHelper
import app.aaps.core.interfaces.tempTargets.ttDurationMinutes
import app.aaps.core.interfaces.tempTargets.ttTargetMgdl
import app.aaps.core.interfaces.ui.UiInteraction
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.interfaces.utils.DecimalFormatter
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.objects.constraints.ConstraintObject
import app.aaps.core.objects.extensions.valueToUnits
import app.aaps.core.objects.wizard.BolusWizard
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@SingleIn(AppScope::class)
class PebbleCommandProcessor(
    private val bolusWizardProvider: () -> BolusWizard,
    private val constraintChecker: ConstraintsChecker,
    private val activePlugin: ActivePlugin,
    private val persistenceLayer: PersistenceLayer,
    private val profileFunction: ProfileFunction,
    private val profileUtil: ProfileUtil,
    private val preferences: Preferences,
    private val uiInteraction: UiInteraction,
    private val uel: UserEntryLogger,
    private val commandQueue: CommandQueue,
    private val rh: ResourceHelper,
    private val decimalFormatter: DecimalFormatter,
    private val aapsLogger: AAPSLogger,
    private val transport: IPebbleTransport,
    private val dateUtil: DateUtil,
    private val iobCobCalculator: IobCobCalculator,
    bolusDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    @Inject
    constructor(
        bolusWizardProvider: () -> BolusWizard,
        constraintChecker: ConstraintsChecker,
        activePlugin: ActivePlugin,
        persistenceLayer: PersistenceLayer,
        profileFunction: ProfileFunction,
        profileUtil: ProfileUtil,
        preferences: Preferences,
        uiInteraction: UiInteraction,
        uel: UserEntryLogger,
        commandQueue: CommandQueue,
        rh: ResourceHelper,
        decimalFormatter: DecimalFormatter,
        aapsLogger: AAPSLogger,
        transport: IPebbleTransport,
        dateUtil: DateUtil,
        iobCobCalculator: IobCobCalculator
    ) : this(
        bolusWizardProvider = bolusWizardProvider,
        constraintChecker = constraintChecker,
        activePlugin = activePlugin,
        persistenceLayer = persistenceLayer,
        profileFunction = profileFunction,
        profileUtil = profileUtil,
        preferences = preferences,
        uiInteraction = uiInteraction,
        uel = uel,
        commandQueue = commandQueue,
        rh = rh,
        decimalFormatter = decimalFormatter,
        aapsLogger = aapsLogger,
        transport = transport,
        dateUtil = dateUtil,
        iobCobCalculator = iobCobCalculator,
        bolusDispatcher = Dispatchers.IO
    )

    private val bolusScope = CoroutineScope(bolusDispatcher + SupervisorJob())
    private var lastBolusWizard: BolusWizard? = null
    private var lastTransId: Int = -1

    companion object {
        private const val EARLY_BOLUS_RESULT_TIMEOUT_MS = 500L
    }

    private fun Map<UInt, PebbleDictionaryItem>.getInt(key: Int): Int? = when (val item = this[key.toUInt()]) {
        is PebbleDictionaryItem.Int32  -> item.value
        is PebbleDictionaryItem.Int16  -> item.value.toInt()
        is PebbleDictionaryItem.Int8   -> item.value.toInt()
        is PebbleDictionaryItem.UInt32 -> item.value.toInt()
        is PebbleDictionaryItem.UInt16 -> item.value.toInt()
        is PebbleDictionaryItem.UInt8  -> item.value.toInt()
        else                           -> null
    }

    suspend fun processCommand(controllerUuid: UUID, dict: Map<UInt, PebbleDictionaryItem>) {
        val cmdTypeInt = dict.getInt(PebbleKeys.KEY_CMD_TYPE) ?: return
        val transactionId = dict.getInt(PebbleKeys.KEY_TRANS_ID) ?: 0
        aapsLogger.debug(LTag.PEBBLE, "PebbleCommandProcessor: Received command code: $cmdTypeInt for transId: $transactionId")

        when (cmdTypeInt) {
            1 -> handleCalculateBolus(controllerUuid, transactionId, dict)
            2 -> handleConfirmBolus(controllerUuid, transactionId, dict)
            3 -> handleSetTempTarget(controllerUuid, transactionId, dict)
            4 -> handleCancelTempTarget(controllerUuid, transactionId)
            5 -> handleSnoozeAlarm(controllerUuid, transactionId)
            6 -> handleCancelActiveBolus(controllerUuid, transactionId)
            7 -> handleSetECarbs(controllerUuid, transactionId, dict)
            else -> aapsLogger.warn(LTag.PEBBLE, "PebbleCommandProcessor: Unknown command type {}", cmdTypeInt)
        }
    }

    private suspend fun handleCalculateBolus(controllerUuid: UUID, transactionId: Int, dict: Map<UInt, PebbleDictionaryItem>) {
        if (!activePlugin.activePump.isInitialized()) {
            sendErrorResponse(controllerUuid, transactionId, 1, "Pump not available")
            return
        }

        val carbsInput = dict.getInt(PebbleKeys.KEY_CARBS) ?: 0
        val percentage = dict.getInt(PebbleKeys.KEY_PERCENTAGE) ?: 100
        val rawBgInput = dict.getInt(PebbleKeys.KEY_BG)?.toDouble()

        val profile = profileFunction.getProfile() ?: run {
            sendErrorResponse(controllerUuid, transactionId, 1, "No active profile")
            return
        }

        val carbsAfterConstraints = constraintChecker.applyCarbsConstraints(ConstraintObject(carbsInput, aapsLogger)).value()
        val bgValue = if (rawBgInput != null) {
            if (profileFunction.getUnits() == GlucoseUnit.MMOL) {
                if (rawBgInput >= 35) rawBgInput * Constants.MGDL_TO_MMOLL else rawBgInput
            } else {
                if (rawBgInput < 35) rawBgInput * Constants.MMOLL_TO_MGDL else rawBgInput
            }
        } else {
            iobCobCalculator.ads.actualBg()?.valueToUnits(profileFunction.getUnits()) ?: 100.0
        }

        val cobInfo = iobCobCalculator.getCobInfo("PebbleCommandProcessor")
        val cob = cobInfo.displayCob ?: 0.0

        val wizard = bolusWizardProvider().doCalc(
            profile = profile,
            profileName = profileFunction.getProfileName(),
            tempTarget = persistenceLayer.getTemporaryTargetActiveAt(dateUtil.now()),
            carbs = carbsAfterConstraints,
            cob = cob,
            bg = bgValue,
            correction = 0.0,
            percentageCorrection = percentage,
            useBg = true,
            useCob = true,
            includeBolusIOB = true,
            includeBasalIOB = true,
            useSuperBolus = false,
            useTT = true,
            useTrend = true,
            useAlarm = false
        )

        lastBolusWizard = wizard
        lastTransId = transactionId

        val response = mutableMapOf<UInt, PebbleDictionaryItem>(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to PebbleDictionaryItem.Int32(1),
            PebbleKeys.KEY_TRANS_ID.toUInt() to PebbleDictionaryItem.Int32(transactionId)
        )
        if (wizard.insulinAfterConstraints <= 0.0 && wizard.calculatedTotalInsulin > 0.0) {
            val constraintObject = ConstraintObject(wizard.calculatedTotalInsulin, aapsLogger)
            constraintChecker.applyBolusConstraints(constraintObject)
            val reasons = constraintObject.getMostLimitedReasons()
            response[PebbleKeys.KEY_STATUS_CODE.toUInt()] = PebbleDictionaryItem.Int32(2) // ERROR
            response[PebbleKeys.KEY_MESSAGE.toUInt()] = PebbleDictionaryItem.Text(if (reasons.isNotBlank()) reasons else "Bolus constrained to 0 U")
        } else {
            response[PebbleKeys.KEY_STATUS_CODE.toUInt()] = PebbleDictionaryItem.Int32(1) // PENDING_CONFIRMATION
            response[PebbleKeys.KEY_CALC_RESULT.toUInt()] = PebbleDictionaryItem.Int32(kotlin.math.round(wizard.insulinAfterConstraints * 100.0).toInt())
            response[PebbleKeys.KEY_PERCENTAGE.toUInt()] = PebbleDictionaryItem.Int32(wizard.percentageCorrection)
            response[PebbleKeys.KEY_MESSAGE.toUInt()] = PebbleDictionaryItem.Text("Calculated: " + decimalFormatter.to2Decimal(wizard.insulinAfterConstraints) + " U")
        }

        transport.sendData(controllerUuid, response)
    }

    private suspend fun handleConfirmBolus(controllerUuid: UUID, transactionId: Int, dict: Map<UInt, PebbleDictionaryItem>) {
        if (!activePlugin.activePump.isInitialized()) {
            sendErrorResponse(controllerUuid, transactionId, 2, "Pump not available")
            return
        }

        val insulinRaw = dict.getInt(PebbleKeys.KEY_INSULIN_AMOUNT)?.toDouble() ?: 0.0

        val amount = insulinRaw / 100.0
        val carbs = dict.getInt(PebbleKeys.KEY_CARBS) ?: 0
        val carbTimeOffset = dict.getInt(PebbleKeys.KEY_CARB_TIME_OFFSET) ?: 0

        val bolusStep = activePlugin.activePump.pumpDescription.bolusStep
        val constraintObject = ConstraintObject(amount, aapsLogger)
        val insulinAfterConstraints = constraintChecker.applyBolusConstraints(constraintObject).value()
        val delta = abs(insulinAfterConstraints - amount)

        val maxAllowedDelta = if (bolusStep > 0) bolusStep + 0.001 else 0.001
        if (insulinAfterConstraints <= 0.0 || delta > maxAllowedDelta) {
            val reasons = constraintObject.getMostLimitedReasons()
            val errorMsg = if (reasons.isNotBlank()) reasons else "Bolus constraint error"
            sendErrorResponse(controllerUuid, transactionId, 2, errorMsg)
            return
        }

        if (commandQueue.bolusInQueue()) {
            sendErrorResponse(controllerUuid, transactionId, 2, "Another bolus in queue")
            return
        }

        val deliverAmount = insulinAfterConstraints
        val carbsTime = dateUtil.now() + (carbTimeOffset * 60000L)
        val earlyResult = doBolus(deliverAmount, carbs, carbsTime)
        if (earlyResult != null && !earlyResult.success) {
            val errorMsg = earlyResult.comment.ifBlank { "Bolus rejected by pump" }
            sendErrorResponse(controllerUuid, transactionId, 2, errorMsg)
            return
        }

        lastBolusWizard = null

        val response = mapOf<UInt, PebbleDictionaryItem>(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to PebbleDictionaryItem.Int32(2),
            PebbleKeys.KEY_TRANS_ID.toUInt() to PebbleDictionaryItem.Int32(transactionId),
            PebbleKeys.KEY_STATUS_CODE.toUInt() to PebbleDictionaryItem.Int32(0),
            PebbleKeys.KEY_MESSAGE.toUInt() to PebbleDictionaryItem.Text("Bolus " + decimalFormatter.to2Decimal(deliverAmount) + " U Sent")
        )

        transport.sendData(controllerUuid, response)
    }

    private suspend fun handleSetTempTarget(controllerUuid: UUID, transactionId: Int, dict: Map<UInt, PebbleDictionaryItem>) {
        val presetType = dict.getInt(PebbleKeys.KEY_PRESET_TYPE) ?: 0
        var duration = 0
        var targetBg = 100.0

        when (presetType) {
            1 -> { // EATING_SOON
                duration = preferences.ttDurationMinutes(TT.Reason.EATING_SOON)
                targetBg = preferences.ttTargetMgdl(TT.Reason.EATING_SOON)
            }
            2 -> { // ACTIVITY
                duration = preferences.ttDurationMinutes(TT.Reason.ACTIVITY)
                targetBg = preferences.ttTargetMgdl(TT.Reason.ACTIVITY)
            }
            3 -> { // HYPO
                duration = preferences.ttDurationMinutes(TT.Reason.HYPOGLYCEMIA)
                targetBg = preferences.ttTargetMgdl(TT.Reason.HYPOGLYCEMIA)
            }
            4 -> { // CANCEL
                cancelTempTarget()
                sendSuccessResponse(controllerUuid, transactionId, 3, "Temp Target Cancelled")
                return
            }
            else -> { // MANUAL
                duration = dict.getInt(PebbleKeys.KEY_DURATION) ?: 30
                targetBg = dict.getInt(PebbleKeys.KEY_TEMP_TARGET_BG)?.toDouble() ?: 100.0
            }
        }

        val units = profileFunction.getUnits()
        val lowMgdl = profileUtil.convertToMgdlDetect(targetBg)
        val highMgdl = lowMgdl
        val displayTarget = profileUtil.fromMgdlToUnits(lowMgdl, units)
        val durationMs = TimeUnit.MINUTES.toMillis(duration.toLong())

        persistenceLayer.insertAndCancelCurrentTemporaryTarget(
            temporaryTarget = TT(
                timestamp = dateUtil.now(),
                duration = durationMs,
                reason = TT.Reason.WEAR,
                lowTarget = lowMgdl,
                highTarget = highMgdl
            ),
            action = Action.TT,
            source = Sources.Wear,
            note = null,
            listValues = listOfNotNull(
                ValueWithUnit.TETTReason(TT.Reason.WEAR),
                ValueWithUnit.fromGlucoseUnit(displayTarget, units),
                ValueWithUnit.Minute(duration)
            )
        )

        sendSuccessResponse(controllerUuid, transactionId, 3, "Temp Target Set")
    }

    private suspend fun handleCancelTempTarget(controllerUuid: UUID, transactionId: Int) {
        cancelTempTarget()
        sendSuccessResponse(controllerUuid, transactionId, 4, "Temp Target Cancelled")
    }

    private suspend fun cancelTempTarget() {
        persistenceLayer.cancelCurrentTemporaryTargetIfAny(
            timestamp = dateUtil.now(),
            action = Action.CANCEL_TT,
            source = Sources.Wear,
            note = null,
            listValues = listOf(ValueWithUnit.TETTReason(TT.Reason.WEAR))
        )
    }

    private suspend fun handleSnoozeAlarm(controllerUuid: UUID, transactionId: Int) {
        uiInteraction.stopAlarm("Muted from Pebble")
        sendSuccessResponse(controllerUuid, transactionId, 5, "Alarm Muted")
    }

    private suspend fun handleCancelActiveBolus(controllerUuid: UUID, transactionId: Int) {
        activePlugin.activePump.stopBolusDelivering()
        sendSuccessResponse(controllerUuid, transactionId, 6, "Bolus Stopped")
    }

    private suspend fun handleSetECarbs(controllerUuid: UUID, transactionId: Int, dict: Map<UInt, PebbleDictionaryItem>) {
        val carbs = dict.getInt(PebbleKeys.KEY_CARBS) ?: 0
        val durationHours = dict.getInt(PebbleKeys.KEY_DURATION) ?: 3
        val timeOffsetMins = dict.getInt(PebbleKeys.KEY_CARB_TIME_OFFSET) ?: 0
        val eventTime = dateUtil.now() + (timeOffsetMins * 60000L)

        val detailedBolusInfo = DetailedBolusInfo().apply {
            this.carbs = carbs.toDouble()
            this.carbsDuration = T.hours(durationHours.toLong()).msecs()
            this.carbsTimestamp = eventTime
        }

        commandQueue.bolus(detailedBolusInfo)
        sendSuccessResponse(controllerUuid, transactionId, 7, "eCarbs Logged")
    }

    private suspend fun doBolus(amount: Double, carbs: Int, carbsTime: Long): PumpEnactResult? {
        val detailedBolusInfo = DetailedBolusInfo().apply {
            this.insulin = amount
            this.carbs = carbs.toDouble()
            this.carbsTimestamp = carbsTime
        }
        uel.log(
            action = Action.TREATMENT,
            source = Sources.Wear,
            listValues = listOfNotNull(
                ValueWithUnit.Insulin(amount).takeIf { amount != 0.0 },
                ValueWithUnit.Gram(carbs).takeIf { carbs != 0 }
            )
        )
        val bolusDeferred = bolusScope.async {
            try {
                commandQueue.bolus(detailedBolusInfo)
            } catch (e: Exception) {
                aapsLogger.error(LTag.PEBBLE, "PebbleCommandProcessor: Error during background bolus delivery", e)
                null
            }
        }
        return withTimeoutOrNull(EARLY_BOLUS_RESULT_TIMEOUT_MS) {
            bolusDeferred.await()
        }
    }

    private suspend fun sendSuccessResponse(controllerUuid: UUID, transactionId: Int, cmdType: Int, message: String) {
        val response = mapOf<UInt, PebbleDictionaryItem>(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to PebbleDictionaryItem.Int32(cmdType),
            PebbleKeys.KEY_TRANS_ID.toUInt() to PebbleDictionaryItem.Int32(transactionId),
            PebbleKeys.KEY_STATUS_CODE.toUInt() to PebbleDictionaryItem.Int32(0),
            PebbleKeys.KEY_MESSAGE.toUInt() to PebbleDictionaryItem.Text(message)
        )
        transport.sendData(controllerUuid, response)
    }

    private suspend fun sendErrorResponse(controllerUuid: UUID, transactionId: Int, cmdType: Int, errorMessage: String) {
        val response = mapOf<UInt, PebbleDictionaryItem>(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to PebbleDictionaryItem.Int32(cmdType),
            PebbleKeys.KEY_TRANS_ID.toUInt() to PebbleDictionaryItem.Int32(transactionId),
            PebbleKeys.KEY_STATUS_CODE.toUInt() to PebbleDictionaryItem.Int32(2),
            PebbleKeys.KEY_MESSAGE.toUInt() to PebbleDictionaryItem.Text(errorMessage)
        )
        transport.sendData(controllerUuid, response)
    }
}
