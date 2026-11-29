package app.aaps.plugins.pebble

import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.plugins.pebble.data.EnrichedData
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock

class PebbleDataMapperTest {

    private val logger: AAPSLogger = mock()
    private val mapper = PebbleDataMapper(logger)

    @Test
    fun testMap_populatesBgTrendTime_withCorrectTrendArrow() {
        val data = EnrichedData(
            bg = 120.0,
            trend = 1,
            time = 123456789000L
        )

        val dict = mapper.map(data)

        assertEquals(PebbleDictionaryItem.Int32(120), dict[PebbleKeys.BG.toUInt()])
        assertEquals(PebbleDictionaryItem.Int32(1), dict[PebbleKeys.TREND.toUInt()])
        assertNull(dict[PebbleKeys.IOB.toUInt()])
        assertNull(dict[PebbleKeys.COB.toUInt()])
        assertEquals(PebbleDictionaryItem.Int32(123456789), dict[PebbleKeys.TIME.toUInt()])
    }

    @Test
    fun testMap_handlesNullValues() {
        val data = EnrichedData(
            bg = null,
            trend = null,
            time = 123456789000L
        )

        val dict = mapper.map(data)

        assertNull(dict[PebbleKeys.BG.toUInt()])
        assertNull(dict[PebbleKeys.TREND.toUInt()])
        assertNull(dict[PebbleKeys.IOB.toUInt()])
        assertNull(dict[PebbleKeys.COB.toUInt()])
        assertEquals(PebbleDictionaryItem.Int32(123456789), dict[PebbleKeys.TIME.toUInt()])
    }

    @Test
    fun testMap_populatesAllExpandedKeys_withCorrectFormats() {
        val historyBytes = ByteArray(36) { idx -> idx.toByte() }
        val data = EnrichedData(
            bg = 120.0,
            trend = 1,
            time = 123456789000L,
            iob = "0.32 U",
            cob = "0g",
            basal = "0.90",
            iobDetail = "(0.02|0.31)",
            delta = "+3",
            avgDelta = "+5",
            history = historyBytes,
            lowTarget = 70,
            highTarget = 180,
            units = 0,
            bolusPercentage = 75,
            quickBolusIncrement = 5
        )

        val dict = mapper.map(data)

        assertEquals(PebbleDictionaryItem.Int32(120), dict[PebbleKeys.BG.toUInt()])
        assertEquals(PebbleDictionaryItem.Int32(1), dict[PebbleKeys.TREND.toUInt()])
        assertEquals(PebbleDictionaryItem.Int32(123456789), dict[PebbleKeys.TIME.toUInt()])
        assertEquals(PebbleDictionaryItem.Text("0.32 U"), dict[PebbleKeys.IOB.toUInt()])
        assertEquals(PebbleDictionaryItem.Text("0g"), dict[PebbleKeys.COB.toUInt()])
        assertEquals(PebbleDictionaryItem.Text("0.90"), dict[PebbleKeys.BASAL.toUInt()])
        assertEquals(PebbleDictionaryItem.Text("(0.02|0.31)"), dict[PebbleKeys.IOB_DETAIL.toUInt()])
        assertEquals(PebbleDictionaryItem.Text("+3"), dict[PebbleKeys.DELTA.toUInt()])
        assertEquals(PebbleDictionaryItem.Text("+5"), dict[PebbleKeys.AVG_DELTA.toUInt()])
        assertEquals(PebbleDictionaryItem.Int32(70), dict[PebbleKeys.LOW_TARGET.toUInt()])
        assertEquals(PebbleDictionaryItem.Int32(180), dict[PebbleKeys.HIGH_TARGET.toUInt()])
        assertEquals(PebbleDictionaryItem.Int32(0), dict[PebbleKeys.UNITS.toUInt()])
        assertEquals(PebbleDictionaryItem.Int32(75), dict[PebbleKeys.KEY_PERCENTAGE.toUInt()])
        assertEquals(PebbleDictionaryItem.Int32(5), dict[PebbleKeys.KEY_QUICK_BOLUS_INCREMENT.toUInt()])

        val actualHistory = (dict[PebbleKeys.GLUCOSE_HISTORY.toUInt()] as? PebbleDictionaryItem.Bytes)?.value
        assertNotNull(actualHistory)
        assertArrayEquals(historyBytes, actualHistory)
    }

    @Test
    fun testMap_handlesNullFields_gracefully() {
        val data = EnrichedData(
            bg = null,
            trend = null,
            time = 123456789000L
        )

        val dict = mapper.map(data)

        assertNull(dict[PebbleKeys.BG.toUInt()])
        assertNull(dict[PebbleKeys.TREND.toUInt()])
        assertEquals(PebbleDictionaryItem.Int32(123456789), dict[PebbleKeys.TIME.toUInt()])
        assertNull(dict[PebbleKeys.IOB.toUInt()])
        assertNull(dict[PebbleKeys.COB.toUInt()])
        assertNull(dict[PebbleKeys.BASAL.toUInt()])
        assertNull(dict[PebbleKeys.IOB_DETAIL.toUInt()])
        assertNull(dict[PebbleKeys.DELTA.toUInt()])
        assertNull(dict[PebbleKeys.AVG_DELTA.toUInt()])
        assertNull(dict[PebbleKeys.GLUCOSE_HISTORY.toUInt()])
        assertNull(dict[PebbleKeys.LOW_TARGET.toUInt()])
        assertNull(dict[PebbleKeys.HIGH_TARGET.toUInt()])
        assertNull(dict[PebbleKeys.UNITS.toUInt()])
        assertNull(dict[PebbleKeys.KEY_PERCENTAGE.toUInt()])
        assertNull(dict[PebbleKeys.KEY_QUICK_BOLUS_INCREMENT.toUInt()])
    }
}
