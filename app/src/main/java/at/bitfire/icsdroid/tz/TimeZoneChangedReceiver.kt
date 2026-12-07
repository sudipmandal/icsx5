/*
 * Copyright © All Contributors. See LICENSE and AUTHORS in the root directory for details.
 */

package at.bitfire.icsdroid.tz

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import at.bitfire.icsdroid.Constants
import at.bitfire.icsdroid.SyncWorker

/**
 * Events of subscriptions with "Convert To TZ" are stored relative to the device time zone.
 * When the device zone changes, they have to be rewritten.
 */
class TimeZoneChangedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
            Log.i(Constants.TAG, "Device time zone changed, re-synchronizing converted calendars")
            SyncWorker.run(context, force = true, forceResync = true)
        }
    }
}
