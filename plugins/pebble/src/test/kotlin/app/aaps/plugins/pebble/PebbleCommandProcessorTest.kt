package app.aaps.plugins.pebble

import android.content.Context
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
import app.aaps.core.interfaces.profile.Profile
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.profile.ProfileUtil
import app.aaps.core.interfaces.pump.Pump
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.resources.ResourceHelper
import app.aaps.core.interfaces.ui.UiInteraction
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.interfaces.utils.DecimalFormatter
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.objects.constraints.ConstraintObject
import app.aaps.core.objects.wizard.BolusWizard
import com.getpebble.android.kit.util.PebbleDictionary
import io.reactivex.rxjava3.core.Single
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
import javax.inject.Provider

class PebbleCommandProcessorTest {

    private val bolusWizardProvider: Provider<BolusWizard> = mock()
    private val bolusWizard: BolusWizard = mock()
    private val constraintChecker: ConstraintsChecker = mock()
    private val activePlugin: ActivePlugin = mock()
    private val pumpPlugin: Pump = mock()
    private val pumpDescription: PumpDescription = mock()
    private val persistenceLayer: PersistenceLayer = mock()
    private val profileFunction: ProfileFunction = mock()
    private val profileUtil: ProfileUtil = mock()
    private val profile: Profile = mock()
    private val preferences: Preferences = mock()
    private val uiInteraction: UiInteraction = mock()
    private val uel: UserEntryLogger = mock()
    private val commandQueue: CommandQueue = mock()
    private val rh: ResourceHelper = mock()
    private val decimalFormatter: DecimalFormatter = mock()
    private val aapsLogger: AAPSLogger = mock()
    private val transport: IPebbleTransport = mock()
    private val dateUtil: DateUtil = mock()
    private val context: Context = mock()
    private val iobCobCalculator: IobCobCalculator = mock()

    private lateinit var processor: PebbleCommandProcessor

    @BeforeEach
    fun setUp() {
        whenever(profileFunction.getProfileName()).thenReturn("Default")
        whenever(bolusWizard.doCalc(anyOrNull(), anyOrNull(), anyOrNull(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyOrNull(), any(), any(), any(), any(), any())).thenReturn(bolusWizard)
        whenever(bolusWizardProvider.get()).thenReturn(bolusWizard)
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
        whenever(rh.gs(any())).thenReturn("Success")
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
        whenever(persistenceLayer.insertAndCancelCurrentTemporaryTarget(any(), any(), any(), anyOrNull(), any())).thenReturn(Single.just(mock()))
        whenever(persistenceLayer.cancelCurrentTemporaryTargetIfAny(any(), any(), any(), anyOrNull(), any())).thenReturn(Single.just(mock()))





        processor = PebbleCommandProcessor(
            bolusWizardProvider,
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
    fun testCalculateBolus_convertsMmolInputToMmolUserUnits() {
        whenever(profileFunction.getUnits()).thenReturn(GlucoseUnit.MMOL)
        whenever(bolusWizard.calculatedTotalInsulin).thenReturn(1.5)
        whenever(bolusWizard.insulinAfterConstraints).thenReturn(1.5)

        val controllerUuid = UUID.randomUUID()
        val dict = PebbleDictionary().apply {
            addInt32(PebbleKeys.KEY_CMD_TYPE, 1) // CALCULATE_BOLUS
            addInt32(PebbleKeys.KEY_TRANS_ID, 202)
            addInt32(PebbleKeys.KEY_CARBS, 30)
            addInt32(PebbleKeys.KEY_BG, 6) // 6.0 mmol/L (< 35)
        }

        processor.processCommand(context, controllerUuid, 202, dict)

        val captor = argumentCaptor<PebbleDictionary>()
        verify(transport).sendData(eq(context), eq(controllerUuid), captor.capture())
        assertEquals(1, captor.firstValue.getInteger(PebbleKeys.KEY_STATUS_CODE)?.toInt()) // PENDING_CONFIRMATION
        assertEquals(150, captor.firstValue.getInteger(PebbleKeys.KEY_CALC_RESULT)?.toInt())
    }

    @Test
    fun testCalculateBolus_returnsPercentageInResponse() {
        whenever(bolusWizard.calculatedTotalInsulin).thenReturn(2.0)
        whenever(bolusWizard.insulinAfterConstraints).thenReturn(2.0)
        whenever(bolusWizard.percentageCorrection).thenReturn(75)

        val controllerUuid = UUID.randomUUID()
        val dict = PebbleDictionary().apply {
            addInt32(PebbleKeys.KEY_CMD_TYPE, 1) // CALCULATE_BOLUS
            addInt32(PebbleKeys.KEY_TRANS_ID, 203)
            addInt32(PebbleKeys.KEY_CARBS, 45)
            addInt32(PebbleKeys.KEY_PERCENTAGE, 75)
        }

        processor.processCommand(context, controllerUuid, 203, dict)

        val captor = argumentCaptor<PebbleDictionary>()
        verify(transport).sendData(eq(context), eq(controllerUuid), captor.capture())
        assertEquals(75, captor.firstValue.getInteger(PebbleKeys.KEY_PERCENTAGE)?.toInt())
    }

    @Test
    fun testCalculateBolus_usesRequestedPercentageFromWatch() {
        whenever(bolusWizard.calculatedTotalInsulin).thenReturn(2.0)
        whenever(bolusWizard.insulinAfterConstraints).thenReturn(2.0)
        whenever(bolusWizard.percentageCorrection).thenReturn(100)

        val controllerUuid = UUID.randomUUID()
        val dict = PebbleDictionary().apply {
            addInt32(PebbleKeys.KEY_CMD_TYPE, 1) // CALCULATE_BOLUS
            addInt32(PebbleKeys.KEY_TRANS_ID, 204)
            addInt32(PebbleKeys.KEY_CARBS, 45)
            addInt32(PebbleKeys.KEY_PERCENTAGE, 100)
        }

        processor.processCommand(context, controllerUuid, 204, dict)

        val captor = argumentCaptor<PebbleDictionary>()
        verify(transport).sendData(eq(context), eq(controllerUuid), captor.capture())
        assertEquals(100, captor.firstValue.getInteger(PebbleKeys.KEY_PERCENTAGE)?.toInt())
    }

    @Test
    fun testCalculateBolus_usesInsulinAfterConstraintsForCalcResult() {
        whenever(bolusWizard.calculatedTotalInsulin).thenReturn(3.5)
        whenever(bolusWizard.insulinAfterConstraints).thenReturn(2.0)
        whenever(bolusWizard.percentageCorrection).thenReturn(100)

        val controllerUuid = UUID.randomUUID()
        val dict = PebbleDictionary().apply {
            addInt32(PebbleKeys.KEY_CMD_TYPE, 1) // CALCULATE_BOLUS
            addInt32(PebbleKeys.KEY_TRANS_ID, 205)
            addInt32(PebbleKeys.KEY_CARBS, 50)
        }

        processor.processCommand(context, controllerUuid, 205, dict)

        val captor = argumentCaptor<PebbleDictionary>()
        verify(transport).sendData(eq(context), eq(controllerUuid), captor.capture())
        assertEquals(200, captor.firstValue.getInteger(PebbleKeys.KEY_CALC_RESULT)?.toInt())
        assertEquals("Calculated: 2.00 U", captor.firstValue.getString(PebbleKeys.KEY_MESSAGE))
    }

    @Test
    fun testConfirmBolus_allowsPumpStepRoundingDelta() {
        whenever(pumpDescription.bolusStep).thenReturn(0.05)
        whenever(constraintChecker.applyBolusConstraints(any())).thenAnswer {
            ConstraintObject(1.40, aapsLogger)
        }

        val controllerUuid = UUID.randomUUID()
        val dict = PebbleDictionary().apply {
            addInt32(PebbleKeys.KEY_CMD_TYPE, 2) // CONFIRM_AND_DELIVER_BOLUS
            addInt32(PebbleKeys.KEY_TRANS_ID, 301)
            addInt32(PebbleKeys.KEY_INSULIN_AMOUNT, 143) // 1.43 U
            addInt32(PebbleKeys.KEY_CARBS, 30)
        }

        processor.processCommand(context, controllerUuid, 301, dict)

        val captor = argumentCaptor<PebbleDictionary>()
        verify(transport).sendData(eq(context), eq(controllerUuid), captor.capture())
        assertEquals(0, captor.firstValue.getInteger(PebbleKeys.KEY_STATUS_CODE)?.toInt()) // SUCCESS
        assertEquals("Bolus 1.40 U Sent", captor.firstValue.getString(PebbleKeys.KEY_MESSAGE))
    }

    @Test
    fun testConfirmBolus_returnsSpecificConstraintCommentOnError() {
        whenever(pumpDescription.bolusStep).thenReturn(0.05)
        whenever(constraintChecker.applyBolusConstraints(any())).thenAnswer { invocation ->
            val obj = invocation.getArgument(0) as ConstraintObject<Double>
            obj.setIfSmaller(0.0, "Max Bolus 2.00 U Exceeded", this)
            obj
        }

        val controllerUuid = UUID.randomUUID()
        val dict = PebbleDictionary().apply {
            addInt32(PebbleKeys.KEY_CMD_TYPE, 2) // CONFIRM_AND_DELIVER_BOLUS
            addInt32(PebbleKeys.KEY_TRANS_ID, 302)
            addInt32(PebbleKeys.KEY_INSULIN_AMOUNT, 400) // 4.00 U > 2.00 U max
            addInt32(PebbleKeys.KEY_CARBS, 50)
        }

        processor.processCommand(context, controllerUuid, 302, dict)

        val captor = argumentCaptor<PebbleDictionary>()
        verify(transport).sendData(eq(context), eq(controllerUuid), captor.capture())
        assertEquals(2, captor.firstValue.getInteger(PebbleKeys.KEY_STATUS_CODE)?.toInt()) // ERROR
        assertEquals("PebbleCommandProcessorTest: Max Bolus 2.00 U Exceeded", captor.firstValue.getString(PebbleKeys.KEY_MESSAGE))
    }

    @Test
    fun testCalculateBolus_roundsInsulinToNearestCent() {
        whenever(bolusWizard.insulinAfterConstraints).thenReturn(1.45)
        whenever(bolusWizard.percentageCorrection).thenReturn(100)

        val controllerUuid = UUID.randomUUID()
        val dict = PebbleDictionary().apply {
            addInt32(PebbleKeys.KEY_CMD_TYPE, 1) // CALCULATE_BOLUS
            addInt32(PebbleKeys.KEY_TRANS_ID, 206)
            addInt32(PebbleKeys.KEY_CARBS, 25)
        }

        processor.processCommand(context, controllerUuid, 206, dict)

        val captor = argumentCaptor<PebbleDictionary>()
        verify(transport).sendData(eq(context), eq(controllerUuid), captor.capture())
        assertEquals(145, captor.firstValue.getInteger(PebbleKeys.KEY_CALC_RESULT)?.toInt())
    }

    @Test
    fun testCalculateBolus_returnsErrorStatus_whenConstrainedToZero() {
        whenever(bolusWizard.calculatedTotalInsulin).thenReturn(2.5)
        whenever(bolusWizard.insulinAfterConstraints).thenReturn(0.0)
        whenever(constraintChecker.applyBolusConstraints(any())).thenAnswer { invocation ->
            val obj = invocation.getArgument(0) as ConstraintObject<Double>
            obj.setIfSmaller(0.0, "Pump is suspended", this)
            obj
        }

        val controllerUuid = UUID.randomUUID()
        val dict = PebbleDictionary().apply {
            addInt32(PebbleKeys.KEY_CMD_TYPE, 1) // CALCULATE_BOLUS
            addInt32(PebbleKeys.KEY_TRANS_ID, 207)
            addInt32(PebbleKeys.KEY_CARBS, 40)
        }

        processor.processCommand(context, controllerUuid, 207, dict)

        val captor = argumentCaptor<PebbleDictionary>()
        verify(transport).sendData(eq(context), eq(controllerUuid), captor.capture())
        assertEquals(2, captor.firstValue.getInteger(PebbleKeys.KEY_STATUS_CODE)?.toInt())
        assertEquals("PebbleCommandProcessorTest: Pump is suspended", captor.firstValue.getString(PebbleKeys.KEY_MESSAGE))
    }

    @Test
    fun testSnoozeAlarm_callsUiInteraction() {

        val controllerUuid = UUID.randomUUID()
        val dict = PebbleDictionary()
        dict.addInt32(PebbleKeys.KEY_CMD_TYPE, 5) // SNOOZE_ALARM
        dict.addInt32(PebbleKeys.KEY_TRANS_ID, 123)

        processor.processCommand(context, controllerUuid, 123, dict)

        verify(uiInteraction).stopAlarm("Muted from Pebble")
        val captor = argumentCaptor<PebbleDictionary>()
        verify(transport).sendData(eq(context), eq(controllerUuid), captor.capture())
        assertEquals(0, captor.firstValue.getInteger(PebbleKeys.KEY_STATUS_CODE)?.toInt())
    }

    @Test
    fun testCancelActiveBolus_callsStopBolusDelivering() {
        val controllerUuid = UUID.randomUUID()
        val dict = PebbleDictionary()
        dict.addInt32(PebbleKeys.KEY_CMD_TYPE, 6) // CANCEL_ACTIVE_BOLUS
        dict.addInt32(PebbleKeys.KEY_TRANS_ID, 456)

        processor.processCommand(context, controllerUuid, 456, dict)

        verify(pumpPlugin).stopBolusDelivering()
        val captor = argumentCaptor<PebbleDictionary>()
        verify(transport).sendData(eq(context), eq(controllerUuid), captor.capture())
        assertEquals(0, captor.firstValue.getInteger(PebbleKeys.KEY_STATUS_CODE)?.toInt())
    }

    @Test
    fun testCancelActiveTempTarget_callsPersistenceLayer() {
        val controllerUuid = UUID.randomUUID()
        val dict = PebbleDictionary()
        dict.addInt32(PebbleKeys.KEY_CMD_TYPE, 4) // CANCEL_ACTIVE_TEMP_TARGET
        dict.addInt32(PebbleKeys.KEY_TRANS_ID, 789)

        processor.processCommand(context, controllerUuid, 789, dict)

        verify(persistenceLayer).cancelCurrentTemporaryTargetIfAny(any(), any(), any(), anyOrNull(), any())
        val captor = argumentCaptor<PebbleDictionary>()
        verify(transport).sendData(eq(context), eq(controllerUuid), captor.capture())
        assertEquals(0, captor.firstValue.getInteger(PebbleKeys.KEY_STATUS_CODE)?.toInt())
    }

    @Test
    fun testSetTempTarget_presetEatingSoon_looksUpPreferences() {
        val controllerUuid = UUID.randomUUID()
        whenever(preferences.get(eq(IntKey.OverviewEatingSoonDuration))).thenReturn(45)
        whenever(preferences.get(eq(UnitDoubleKey.OverviewEatingSoonTarget))).thenReturn(90.0)
        whenever(profileUtil.convertToMgdlDetect(90.0)).thenReturn(90.0)
        whenever(profileUtil.fromMgdlToUnits(90.0, GlucoseUnit.MGDL)).thenReturn(90.0)

        val dict = PebbleDictionary()
        dict.addInt32(PebbleKeys.KEY_CMD_TYPE, 3) // SET_TEMP_TARGET
        dict.addInt32(PebbleKeys.KEY_TRANS_ID, 101)
        dict.addInt32(PebbleKeys.KEY_PRESET_TYPE, 1) // EATING_SOON

        processor.processCommand(context, controllerUuid, 101, dict)

        val ttCaptor = argumentCaptor<TT>()
        val listCaptor = argumentCaptor<List<ValueWithUnit>>()
        verify(persistenceLayer).insertAndCancelCurrentTemporaryTarget(
            ttCaptor.capture(), any(), any(), anyOrNull(), listCaptor.capture()
        )
        assertEquals(90.0, ttCaptor.firstValue.lowTarget)
        assertEquals(90.0, ttCaptor.firstValue.highTarget)
        assertEquals(ValueWithUnit.Mgdl(90.0), listCaptor.firstValue[1])

        val captor = argumentCaptor<PebbleDictionary>()
        verify(transport).sendData(eq(context), eq(controllerUuid), captor.capture())
        assertEquals(0, captor.firstValue.getInteger(PebbleKeys.KEY_STATUS_CODE)?.toInt())
    }

    @Test
    fun testSetTempTarget_mgdlTargetWithMmolProfile_usesDetectAndLogsInProfileUnits() {
        val controllerUuid = UUID.randomUUID()
        whenever(profileFunction.getUnits()).thenReturn(GlucoseUnit.MMOL)
        whenever(preferences.get(eq(IntKey.OverviewEatingSoonDuration))).thenReturn(45)
        whenever(preferences.get(eq(UnitDoubleKey.OverviewEatingSoonTarget))).thenReturn(90.0)
        whenever(profileUtil.convertToMgdlDetect(90.0)).thenReturn(90.0)
        whenever(profileUtil.fromMgdlToUnits(90.0, GlucoseUnit.MMOL)).thenReturn(5.0)

        val dict = PebbleDictionary()
        dict.addInt32(PebbleKeys.KEY_CMD_TYPE, 3) // SET_TEMP_TARGET
        dict.addInt32(PebbleKeys.KEY_TRANS_ID, 102)
        dict.addInt32(PebbleKeys.KEY_PRESET_TYPE, 1) // EATING_SOON

        processor.processCommand(context, controllerUuid, 102, dict)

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

}
