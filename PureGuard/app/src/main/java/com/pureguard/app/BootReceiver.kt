package com.pureguard.app
import android.content.*
import android.net.VpnService
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (VpnService.prepare(c) == null) c.startService(Intent(c, DnsVpnService::class.java))
        Reminders.scheduleAll(c)
    }
}
