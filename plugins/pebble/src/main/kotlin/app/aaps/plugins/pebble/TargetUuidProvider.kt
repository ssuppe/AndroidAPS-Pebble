package app.aaps.plugins.pebble

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.util.UUID

@SingleIn(AppScope::class)
class TargetUuidProvider(
    private val prefs: SharedPreferences,
    private val aapsLogger: AAPSLogger
) {
    @Inject
    constructor(
        context: Context,
        aapsLogger: AAPSLogger
    ) : this(PreferenceManager.getDefaultSharedPreferences(context), aapsLogger)

    fun registerOnUuidChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterOnUuidChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun getTargetUuid(): UUID {
        val uuidString = prefs.getString(PREF_PEBBLE_UUID, DEFAULT_UUID_STRING)
        return try {
            val uuid = UUID.fromString(uuidString)
            aapsLogger.debug(LTag.PEBBLE, "TargetUuidProvider: Returning UUID: {}", uuid)
            uuid
        } catch (e: Exception) {
            aapsLogger.warn(LTag.PEBBLE, "TargetUuidProvider: Malformed UUID in prefs: {}. Returning default.", uuidString)
            UUID.fromString(DEFAULT_UUID_STRING)
        }
    }

    fun saveTargetUuid(uuidString: String) {
        aapsLogger.debug(LTag.PEBBLE, "TargetUuidProvider: Saving Watchface UUID string: {}", uuidString)
        prefs.edit().putString(PREF_PEBBLE_UUID, uuidString).apply()
    }

    fun getControllerUuid(): UUID {
        val uuidString = prefs.getString(PREF_PEBBLE_CONTROLLER_UUID, DEFAULT_CONTROLLER_UUID_STRING)
        return try {
            val uuid = UUID.fromString(uuidString)
            aapsLogger.debug(LTag.PEBBLE, "TargetUuidProvider: Returning Controller UUID: {}", uuid)
            uuid
        } catch (e: Exception) {
            aapsLogger.warn(LTag.PEBBLE, "TargetUuidProvider: Malformed Controller UUID in prefs: {}. Returning default.", uuidString)
            UUID.fromString(DEFAULT_CONTROLLER_UUID_STRING)
        }
    }

    fun saveControllerUuid(uuidString: String) {
        aapsLogger.debug(LTag.PEBBLE, "TargetUuidProvider: Saving Controller UUID string: {}", uuidString)
        prefs.edit().putString(PREF_PEBBLE_CONTROLLER_UUID, uuidString).apply()
    }

    fun getQuickBolusIncrementTenths(): Int {
        return prefs.getInt(PREF_PEBBLE_QUICK_BOLUS_INCREMENT, DEFAULT_QUICK_BOLUS_INCREMENT_TENTHS)
            .coerceIn(MIN_QUICK_BOLUS_INCREMENT_TENTHS, MAX_QUICK_BOLUS_INCREMENT_TENTHS)
    }

    fun saveQuickBolusIncrementTenths(tenths: Int) {
        val clamped = tenths.coerceIn(MIN_QUICK_BOLUS_INCREMENT_TENTHS, MAX_QUICK_BOLUS_INCREMENT_TENTHS)
        aapsLogger.debug(LTag.PEBBLE, "TargetUuidProvider: Saving Quick Bolus Increment (tenths): {}", clamped)
        prefs.edit().putInt(PREF_PEBBLE_QUICK_BOLUS_INCREMENT, clamped).apply()
    }

    companion object {
        const val PREF_PEBBLE_UUID = "pebble_app_uuid"
        const val PREF_PEBBLE_CONTROLLER_UUID = "pebble_controller_uuid"
        const val PREF_PEBBLE_QUICK_BOLUS_INCREMENT = "pebble_quick_bolus_increment"
        private const val DEFAULT_UUID_STRING = "54D3008F-E144-4712-B201-24BC515C40BA"
        private const val DEFAULT_CONTROLLER_UUID_STRING = "61649763-1EEE-4B93-B838-A87522F90923"
        private const val DEFAULT_QUICK_BOLUS_INCREMENT_TENTHS = 5
        private const val MIN_QUICK_BOLUS_INCREMENT_TENTHS = 1
        private const val MAX_QUICK_BOLUS_INCREMENT_TENTHS = 10
    }
}
