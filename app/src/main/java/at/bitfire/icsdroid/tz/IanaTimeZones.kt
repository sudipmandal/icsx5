/*
 * Copyright © All Contributors. See LICENSE and AUTHORS in the root directory for details.
 */

package at.bitfire.icsdroid.tz

import android.content.Context
import android.util.Log
import at.bitfire.icsdroid.Constants
import org.threeten.bp.Instant
import org.threeten.bp.ZoneId
import org.threeten.bp.ZoneOffset
import org.threeten.bp.format.TextStyle
import org.threeten.bp.zone.TzdbZoneRulesProvider
import org.threeten.bp.zone.ZoneRulesInitializer
import org.threeten.bp.zone.ZoneRulesProvider
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Time-zone database used by the "Convert To TZ" feature.
 *
 * The rules come from the IANA tz database (https://www.iana.org/time-zones). The build
 * downloads `tzdata-latest.tar.gz` from data.iana.org and compiles it into `assets/tzdb/TZDB.dat`
 * (see `app/build.gradle.kts`, task `compileIanaTzdb`), so every build ships the latest
 * IANA release (e.g. 2026f, where America/Vancouver is permanently UTC−07 since 2026-03-09)
 * independently of the – often outdated – tz data of the Android device.
 *
 * The zone list shown to the user comes from the IANA `zone1970.tab` file (canonical zones only).
 */
object IanaTimeZones {

    private const val ASSET_TZDB = "tzdb/TZDB.dat"
    private const val ASSET_ZONES = "tzdb/zone1970.tab"
    private const val ASSET_VERSION = "tzdb/version"
    private const val ASSET_WINDOWS = "tzdb/windowsZones.xml"

    private val initialized = AtomicBoolean(false)

    /** IANA release of the bundled data, e.g. `2026f` */
    var version: String = "?"
        private set

    /** Windows zone name (e.g. `Pacific Standard Time`) → IANA zone, from Unicode CLDR `windowsZones.xml` */
    var windowsZones: Map<String, String> = emptyMap()
        private set

    /** Sorted list of canonical IANA zone IDs */
    var zoneIds: List<String> = emptyList()
        private set

    @Synchronized
    fun init(context: Context) {
        if (initialized.get()) return
        val assets = context.applicationContext.assets
        try {
            ZoneRulesInitializer.setInitializer(object : ZoneRulesInitializer() {
                override fun initializeProviders() {
                    assets.open(ASSET_TZDB).use { stream ->
                        ZoneRulesProvider.registerProvider(TzdbZoneRulesProvider(stream))
                    }
                }
            })
        } catch (e: IllegalStateException) {
            // already initialized (should not happen, as we're the only user of threetenbp)
            Log.w(Constants.TAG, "threetenbp already initialized", e)
        }
        version = assets.open(ASSET_VERSION).bufferedReader().use { it.readText().trim() }
        zoneIds = assets.open(ASSET_ZONES).bufferedReader().useLines { lines ->
            lines.filterNot { it.startsWith("#") || it.isBlank() }
                .mapNotNull { it.split('\t').getOrNull(2) }
                .toSortedSet()
                .toList()
        }
        val regex = Regex("""<mapZone other="([^"]+)" territory="001" type="([^"]+)"""")
        windowsZones = assets.open(ASSET_WINDOWS).bufferedReader().use { r ->
            regex.findAll(r.readText()).associate { it.groupValues[1] to it.groupValues[2] }
        }
        initialized.set(true)
        Log.i(Constants.TAG, "Loaded IANA tzdata $version with ${zoneIds.size} zones, ${windowsZones.size} Windows mappings")
    }

    fun isValid(zoneId: String?): Boolean =
        zoneId != null && try { ZoneId.of(zoneId); true } catch (_: Exception) { false }

    /** Label like `America/Vancouver (UTC−07:00)` using the current IANA offset. */
    fun label(zoneId: String, now: Instant = Instant.now()): String = try {
        val zone = ZoneId.of(zoneId)
        val offset: ZoneOffset = zone.rules.getOffset(now)
        val off = if (offset.totalSeconds == 0) "UTC" else "UTC${offset.id.replace('-', '−')}"
        "$zoneId ($off)"
    } catch (_: Exception) {
        zoneId
    }

    @Suppress("unused")
    fun displayName(zoneId: String): String =
        ZoneId.of(zoneId).getDisplayName(TextStyle.FULL, Locale.getDefault())

}
