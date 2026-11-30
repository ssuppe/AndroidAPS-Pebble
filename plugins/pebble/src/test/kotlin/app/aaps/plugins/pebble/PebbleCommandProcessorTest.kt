package app.aaps.plugins.pebble

import app.aaps.core.data.iob.CobInfo
import app.aaps.core.data.model.GlucoseUnit
import app.aaps.core.data.model.TT
import app.aaps.core.data.pump.defs.PumpDescription
import app.aaps.core.data.pump.defs.PumpType
import app.aaps.core.data.ue.ValueWithUnit
import app.aaps.core.interfaces.constraints.ConstraintsChecker
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.UserEntryLogger
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.profile.EffectiveProfile
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.profile.ProfileUtil
import app.aaps.core.interfaces.pump.DetailedBolusInfo
import app.aaps.core.interfaces.pump.PumpEnactResult
import app.aaps.core.interfaces.pump.PumpWithConcentration
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.resources.ResourceHelper
import app.aaps.core.interfaces.ui.UiInteraction
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.interfaces.utils.DecimalFormatter
import app.aaps.core.keys.StringNonKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.objects.constraints.ConstraintObject
import app.aaps.core.objects.wizard.BolusWizard
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.UUID

class PebbleCommandProcessorTest {

    private val bolusWizard: BolusWizard = mock()
    private val constraintChecker: ConstraintsChecker = mock()
    private val activePlugin: ActivePlugin = mock()
    private val pumpPlugin: PumpWithConcentration = mock()
    private val pumpDescription: PumpDescription = mock()
    private val persistenceLayer: PersistenceLayer = mock()
    private val profileFunction: ProfileFunction = mock()
    private val profileUtil: ProfileUtil = mock()
    private val profile: EffectiveProfile = mock()
    private val preferences: Preferences = mock()
    private val uiInteraction: UiInteraction = mock()
    private val uel: UserEntryLogger = mock()
    private val commandQueue: CommandQueue = mock()
    private val rh: ResourceHelper = mock()
    private val decimalFormatter: DecimalFormatter = mock()
    private val aapsLogger: AAPSLogger = mock()
    private val transport: IPebbleTransport = mock()
    private val dateUtil: DateUtil = mock()
    private val iobCobCalculator: IobCobCalculator = mock()

    private lateinit var processor: PebbleCommandProcessor

    private fun intItem(v: Int) = PebbleDictionaryItem.Int32(v)
    private fun Map<UInt, PebbleDictionaryItem>.intVal(key: Int): Int? =
        (this[key.toUInt()] as? PebbleDictionaryItem.Int32)?.value
    private fun Map<UInt, PebbleDictionaryItem>.strVal(key: Int): String? =
        (this[key.toUInt()] as? PebbleDictionaryItem.Text)?.value

    @BeforeEach
    fun setUp(): Unit = runBlocking {
        whenever(profileFunction.getProfileName()).thenReturn("Default")
        whenever(
            bolusWizard.doCalc(
                anyOrNull(), anyOrNull(), anyOrNull(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), anyOrNull(), any(),
                any(), any(), any(), any()
            )
        ).thenReturn(bolusWizard)
        whenever(bolusWizard.insulinAfterConstraints).thenReturn(1.5)
        whenever(bolusWizard.calculatedTotalInsulin).thenReturn(1.5)
        whenever(bolusWizard.percentageCorrection).thenReturn(100)

        whenever(pumpPlugin.isInitialized()).thenReturn(true)
        whenever(pumpDescription.pumpType).thenReturn(PumpType.GENERIC_AAPS)
        whenever(pumpPlugin.pumpDescription).thenReturn(pumpDescription)
        whenever(activePlugin.activePump).thenReturn(pumpPlugin)

        whenever(profileFunction.getProfile()).thenReturn(profile)
        whenever(profileFunction.getUnits()).thenReturn(GlucoseUnit.MGDL)
        whenever(decimalFormatter.to2Decimal(any())).thenAnswer { String.format(java.util.Locale.US, "%.2f", it.getArgument<Double>(0)) }
        whenever(rh.gs(any<Int>())).thenReturn("Success")
        whenever(dateUtil.now()).thenReturn(1000000L)

        val cobInfo = mock<CobInfo>()
        whenever(cobInfo.displayCob).thenReturn(0.0)
        whenever(iobCobCalculator.getCobInfo(any())).thenReturn(cobInfo)

        val ads = mock<app.aaps.core.interfaces.aps.AutosensDataStore>()
        val lastBg = mock<app.aaps.core.data.iob.InMemoryGlucoseValue>()
        whenever(ads.actualBg()).thenReturn(lastBg)
        whenever(iobCobCalculator.ads).thenReturn(ads)

        whenever(constraintChecker.applyBolusConstraints(any())).thenAnswer { invocation ->
            invocation.getArgument(0) as ConstraintObject<Double>
        }
        whenever(constraintChecker.applyCarbsConstraints(any())).thenAnswer { invocation ->
            invocation.getArgument(0) as ConstraintObject<Int>
        }
        whenever(persistenceLayer.insertAndCancelCurrentTemporaryTarget(any(), any(), any(), anyOrNull(), any())).thenReturn(mock())
        whenever(persistenceLayer.cancelCurrentTemporaryTargetIfAny(any(), any(), any(), anyOrNull(), any())).thenReturn(mock())
        val defaultBolusResult = mock<PumpEnactResult>()
        whenever(defaultBolusResult.success).thenReturn(true)
        whenever(commandQueue.bolus(any())).thenReturn(defaultBolusResult)
        whenever(commandQueue.bolusInQueue()).thenReturn(false)

        processor = PebbleCommandProcessor(
            { bolusWizard },
            constraintChecker,
            activePlugin,
            persistenceLayer,
            profileFunction,
            profileUtil,
            preferences,
            uiInteraction,
            uel,
            commandQueue,
            rh,
            decimalFormatter,
            aapsLogger,
            transport,
            dateUtil,
            iobCobCalculator
        )
    }

    @Test
    fun testCalculateBolus_convertsMmolInputToMmolUserUnits() = runTest {
        whenever(profileFunction.getUnits()).thenReturn(GlucoseUnit.MMOL)
        whenever(bolusWizard.calculatedTotalInsulin).thenReturn(1.5)
        whenever(bolusWizard.insulinAfterConstraints).thenReturn(1.5)

        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(1),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(202),
            PebbleKeys.KEY_CARBS.toUInt() to intItem(30),
            PebbleKeys.KEY_BG.toUInt() to intItem(6)
        )

        processor.processCommand(controllerUuid, dict)

        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(1, captor.firstValue.intVal(PebbleKeys.KEY_STATUS_CODE))
        assertEquals(150, captor.firstValue.intVal(PebbleKeys.KEY_CALC_RESULT))
        assertEquals(202, captor.firstValue.intVal(PebbleKeys.KEY_TRANS_ID))
    }

    @Test
    fun testCalculateBolus_returnsPercentageInResponse() = runTest {
        whenever(bolusWizard.calculatedTotalInsulin).thenReturn(2.0)
        whenever(bolusWizard.insulinAfterConstraints).thenReturn(2.0)
        whenever(bolusWizard.percentageCorrection).thenReturn(75)

        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(1),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(203),
            PebbleKeys.KEY_CARBS.toUInt() to intItem(45),
            PebbleKeys.KEY_PERCENTAGE.toUInt() to intItem(75)
        )

        processor.processCommand(controllerUuid, dict)

        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(75, captor.firstValue.intVal(PebbleKeys.KEY_PERCENTAGE))
    }

    @Test
    fun testCalculateBolus_usesInsulinAfterConstraintsForCalcResult() = runTest {
        whenever(bolusWizard.calculatedTotalInsulin).thenReturn(3.5)
        whenever(bolusWizard.insulinAfterConstraints).thenReturn(2.0)
        whenever(bolusWizard.percentageCorrection).thenReturn(100)

        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(1),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(205),
            PebbleKeys.KEY_CARBS.toUInt() to intItem(50)
        )

        processor.processCommand(controllerUuid, dict)

        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(200, captor.firstValue.intVal(PebbleKeys.KEY_CALC_RESULT))
        assertEquals("Calculated: 2.00 U", captor.firstValue.strVal(PebbleKeys.KEY_MESSAGE))
    }

    @Test
    fun testConfirmBolus_allowsPumpStepRoundingDelta() = runTest {
        whenever(pumpDescription.bolusStep).thenReturn(0.05)
        whenever(constraintChecker.applyBolusConstraints(any())).thenAnswer {
            ConstraintObject(1.40, aapsLogger)
        }

        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(2),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(301),
            PebbleKeys.KEY_INSULIN_AMOUNT.toUInt() to intItem(143),
            PebbleKeys.KEY_CARBS.toUInt() to intItem(30)
        )

        processor.processCommand(controllerUuid, dict)

        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(0, captor.firstValue.intVal(PebbleKeys.KEY_STATUS_CODE))
        assertEquals("Bolus 1.40 U Sent", captor.firstValue.strVal(PebbleKeys.KEY_MESSAGE))
    }

    @Test
    fun testConfirmBolus_returnsSpecificConstraintCommentOnError() = runTest {
        whenever(pumpDescription.bolusStep).thenReturn(0.05)
        whenever(constraintChecker.applyBolusConstraints(any())).thenAnswer { invocation ->
            val obj = invocation.getArgument(0) as ConstraintObject<Double>
            obj.setIfSmaller(0.0, "Max Bolus 2.00 U Exceeded", this@PebbleCommandProcessorTest)
            obj
        }

        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(2),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(302),
            PebbleKeys.KEY_INSULIN_AMOUNT.toUInt() to intItem(400),
            PebbleKeys.KEY_CARBS.toUInt() to intItem(50)
        )

        processor.processCommand(controllerUuid, dict)

        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(2, captor.firstValue.intVal(PebbleKeys.KEY_STATUS_CODE))
        assertEquals("PebbleCommandProcessorTest: Max Bolus 2.00 U Exceeded", captor.firstValue.strVal(PebbleKeys.KEY_MESSAGE))
    }

    @Test
    fun testConfirmBolus_respondsImmediately_whenPumpDeliverySuspendsLong() = runTest {
        val hangingDeferred = kotlinx.coroutines.CompletableDeferred<PumpEnactResult>()
        val hangingQueue = mock<CommandQueue>()
        val customProcessor = PebbleCommandProcessor(
            { bolusWizard },
            constraintChecker,
            activePlugin,
            persistenceLayer,
            profileFunction,
            profileUtil,
            preferences,
            uiInteraction,
            uel,
            object : CommandQueue by hangingQueue {
                override fun bolusInQueue(): Boolean = false
                override suspend fun bolus(detailedBolusInfo: DetailedBolusInfo): PumpEnactResult = hangingDeferred.await()
            },
            rh,
            decimalFormatter,
            aapsLogger,
            transport,
            dateUtil,
            iobCobCalculator
        )

        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(2),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(303),
            PebbleKeys.KEY_INSULIN_AMOUNT.toUInt() to intItem(200),
            PebbleKeys.KEY_CARBS.toUInt() to intItem(20)
        )

        kotlinx.coroutines.withTimeout(3000L) {
            customProcessor.processCommand(controllerUuid, dict)
        }

        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(0, captor.firstValue.intVal(PebbleKeys.KEY_STATUS_CODE))
        assertEquals("Bolus 2.00 U Sent", captor.firstValue.strVal(PebbleKeys.KEY_MESSAGE))
        hangingDeferred.cancel()
    }

    @Test
    fun testConfirmBolus_returnsError_whenAnotherBolusInQueue() = runTest {
        whenever(commandQueue.bolusInQueue()).thenReturn(true)

        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(2),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(304),
            PebbleKeys.KEY_INSULIN_AMOUNT.toUInt() to intItem(150),
            PebbleKeys.KEY_CARBS.toUInt() to intItem(0)
        )

        processor.processCommand(controllerUuid, dict)

        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(2, captor.firstValue.intVal(PebbleKeys.KEY_STATUS_CODE))
        assertEquals("Another bolus in queue", captor.firstValue.strVal(PebbleKeys.KEY_MESSAGE))
        org.mockito.kotlin.verify(commandQueue, org.mockito.kotlin.never()).bolus(any())
    }

    @Test
    fun testConfirmBolus_returnsError_whenPumpImmediatelyRejects() = runTest {
        val rejectedResult = mock<PumpEnactResult>()
        whenever(rejectedResult.success).thenReturn(false)
        whenever(rejectedResult.comment).thenReturn("SMB being delivered")
        whenever(commandQueue.bolus(any())).thenReturn(rejectedResult)

        val testProcessor = PebbleCommandProcessor(
            { bolusWizard },
            constraintChecker,
            activePlugin,
            persistenceLayer,
            profileFunction,
            profileUtil,
            preferences,
            uiInteraction,
            uel,
            commandQueue,
            rh,
            decimalFormatter,
            aapsLogger,
            transport,
            dateUtil,
            iobCobCalculator,
            kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)
        )

        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(2),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(305),
            PebbleKeys.KEY_INSULIN_AMOUNT.toUInt() to intItem(150),
            PebbleKeys.KEY_CARBS.toUInt() to intItem(0)
        )

        testProcessor.processCommand(controllerUuid, dict)

        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(2, captor.firstValue.intVal(PebbleKeys.KEY_STATUS_CODE))
        assertEquals("SMB being delivered", captor.firstValue.strVal(PebbleKeys.KEY_MESSAGE))
    }

    @Test
    fun testCalculateBolus_returnsErrorStatus_whenConstrainedToZero() = runTest {
        whenever(bolusWizard.calculatedTotalInsulin).thenReturn(2.5)
        whenever(bolusWizard.insulinAfterConstraints).thenReturn(0.0)
        whenever(constraintChecker.applyBolusConstraints(any())).thenAnswer { invocation ->
            val obj = invocation.getArgument(0) as ConstraintObject<Double>
            obj.setIfSmaller(0.0, "Pump is suspended", this@PebbleCommandProcessorTest)
            obj
        }

        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(1),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(207),
            PebbleKeys.KEY_CARBS.toUInt() to intItem(40)
        )

        processor.processCommand(controllerUuid, dict)

        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(2, captor.firstValue.intVal(PebbleKeys.KEY_STATUS_CODE))
        assertEquals("PebbleCommandProcessorTest: Pump is suspended", captor.firstValue.strVal(PebbleKeys.KEY_MESSAGE))
    }

    @Test
    fun testSnoozeAlarm_callsUiInteraction() = runTest {
        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(5),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(123)
        )

        processor.processCommand(controllerUuid, dict)

        verify(uiInteraction).stopAlarm("Muted from Pebble")
        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(0, captor.firstValue.intVal(PebbleKeys.KEY_STATUS_CODE))
    }

    @Test
    fun testCancelActiveBolus_callsStopBolusDelivering() = runTest {
        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(6),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(456)
        )

        processor.processCommand(controllerUuid, dict)

        verify(pumpPlugin).stopBolusDelivering()
        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(0, captor.firstValue.intVal(PebbleKeys.KEY_STATUS_CODE))
    }

    @Test
    fun testCancelActiveTempTarget_callsPersistenceLayer() = runTest {
        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(4),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(789)
        )

        processor.processCommand(controllerUuid, dict)

        verify(persistenceLayer).cancelCurrentTemporaryTargetIfAny(any(), any(), any(), anyOrNull(), any())
        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(0, captor.firstValue.intVal(PebbleKeys.KEY_STATUS_CODE))
    }

    @Test
    fun testSetTempTarget_mgdlTargetWithMmolProfile_usesDetectAndLogsInProfileUnits() = runTest {
        val controllerUuid = UUID.randomUUID()
        whenever(profileFunction.getUnits()).thenReturn(GlucoseUnit.MMOL)
        whenever(preferences.get(eq(StringNonKey.TempTargetPresets))).thenReturn(
            """[{"id":"eatingsoon","reason":"Eating Soon","targetValue":90.0,"duration":2700000,"isDeletable":false}]"""
        )
        whenever(profileUtil.convertToMgdlDetect(90.0)).thenReturn(90.0)
        whenever(profileUtil.fromMgdlToUnits(90.0, GlucoseUnit.MMOL)).thenReturn(5.0)

        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(3),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(102),
            PebbleKeys.KEY_PRESET_TYPE.toUInt() to intItem(1)
        )

        processor.processCommand(controllerUuid, dict)

        verify(profileUtil).convertToMgdlDetect(90.0)
        val ttCaptor = argumentCaptor<TT>()
        val listCaptor = argumentCaptor<List<ValueWithUnit>>()
        verify(persistenceLayer).insertAndCancelCurrentTemporaryTarget(
            ttCaptor.capture(), any(), any(), anyOrNull(), listCaptor.capture()
        )
        assertEquals(90.0, ttCaptor.firstValue.lowTarget)
        assertEquals(90.0, ttCaptor.firstValue.highTarget)
        assertEquals(ValueWithUnit.Mmoll(5.0), listCaptor.firstValue[1])
    }

    @Test
    fun testSetECarbs_logsECarbsViaSuspendCommandQueue() = runTest {
        val controllerUuid = UUID.randomUUID()
        val dict = mapOf(
            PebbleKeys.KEY_CMD_TYPE.toUInt() to intItem(7),
            PebbleKeys.KEY_TRANS_ID.toUInt() to intItem(501),
            PebbleKeys.KEY_CARBS.toUInt() to intItem(35),
            PebbleKeys.KEY_DURATION.toUInt() to intItem(2),
            PebbleKeys.KEY_CARB_TIME_OFFSET.toUInt() to intItem(15)
        )

        processor.processCommand(controllerUuid, dict)

        val bolusCaptor = argumentCaptor<DetailedBolusInfo>()
        verify(commandQueue).bolus(bolusCaptor.capture())
        assertEquals(35.0, bolusCaptor.firstValue.carbs)
        assertEquals(2 * 3600000L, bolusCaptor.firstValue.carbsDuration)
        assertEquals(1000000L + 15 * 60000L, bolusCaptor.firstValue.carbsTimestamp)

        val captor = argumentCaptor<Map<UInt, PebbleDictionaryItem>>()
        verify(transport).sendData(eq(controllerUuid), captor.capture())
        assertEquals(0, captor.firstValue.intVal(PebbleKeys.KEY_STATUS_CODE))
    }
}
