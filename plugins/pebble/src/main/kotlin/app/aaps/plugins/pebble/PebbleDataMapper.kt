package app.aaps.plugins.pebble

import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.plugins.pebble.data.EnrichedData
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem

@SingleIn(AppScope::class)
@Inject
class PebbleDataMapper(
    private val aapsLogger: AAPSLogger
) {
    fun map(data: EnrichedData): Map<UInt, PebbleDictionaryItem> {
        aapsLogger.debug(LTag.PEBBLE, "PebbleDataMapper: Mapping data: {}", data)
        val dict = mutableMapOf<UInt, PebbleDictionaryItem>()

        // 1. BG, Trend, and Time
        data.bg?.let { dict[PebbleKeys.BG.toUInt()] = PebbleDictionaryItem.Int32(it.toInt()) }
        data.trend?.let { dict[PebbleKeys.TREND.toUInt()] = PebbleDictionaryItem.Int32(it) }
        dict[PebbleKeys.TIME.toUInt()] = PebbleDictionaryItem.Int32((data.time / 1000).toInt())

        // 2. Active Treatments (IOB/COB/Basal)
        data.iob?.let { dict[PebbleKeys.IOB.toUInt()] = PebbleDictionaryItem.Text(it) }
        data.cob?.let { dict[PebbleKeys.COB.toUInt()] = PebbleDictionaryItem.Text(it) }
        data.basal?.let { dict[PebbleKeys.BASAL.toUInt()] = PebbleDictionaryItem.Text(it) }
        data.iobDetail?.let { dict[PebbleKeys.IOB_DETAIL.toUInt()] = PebbleDictionaryItem.Text(it) }

        // 3. Deltas
        data.delta?.let { dict[PebbleKeys.DELTA.toUInt()] = PebbleDictionaryItem.Text(it) }
        data.avgDelta?.let { dict[PebbleKeys.AVG_DELTA.toUInt()] = PebbleDictionaryItem.Text(it) }

        // 4. Targets, Units, & Controller Settings
        data.lowTarget?.let { dict[PebbleKeys.LOW_TARGET.toUInt()] = PebbleDictionaryItem.Int32(it) }
        data.highTarget?.let { dict[PebbleKeys.HIGH_TARGET.toUInt()] = PebbleDictionaryItem.Int32(it) }
        data.units?.let { dict[PebbleKeys.UNITS.toUInt()] = PebbleDictionaryItem.Int32(it) }
        data.bolusPercentage?.let { dict[PebbleKeys.KEY_PERCENTAGE.toUInt()] = PebbleDictionaryItem.Int32(it) }
        data.quickBolusIncrement?.let { dict[PebbleKeys.KEY_QUICK_BOLUS_INCREMENT.toUInt()] = PebbleDictionaryItem.Int32(it) }

        // 5. Glucose History
        data.history?.let { dict[PebbleKeys.GLUCOSE_HISTORY.toUInt()] = PebbleDictionaryItem.Bytes(it) }

        return dict
    }
}
