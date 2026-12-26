package com.geonotify.attendance

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.*
import android.os.*
import java.time.Instant
import java.time.ZonedDateTime

object Notices {
    const val MONITOR = "monitor"
    const val ARRIVAL = "arrival"
    fun init(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(MONITOR,"Location monitoring",NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(ARRIVAL,"Attendance messages",NotificationManager.IMPORTANCE_HIGH))
    }
    fun open(c: Context): PendingIntent = PendingIntent.getActivity(c,1,Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun monitor(c: Context, text: String): Notification = Notification.Builder(c,MONITOR).setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentTitle("GeoNotify monitoring").setContentText(text).setContentIntent(open(c)).setOngoing(true).build()
    fun arrival(c: Context, a: Arrival, text: String) {
        init(c)
        val n = Notification.Builder(c,ARRIVAL).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("GeoNotify · ${a.message}").setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open(c)).setAutoCancel(true).build()
        try { c.getSystemService(NotificationManager::class.java).notify(202,n) } catch (_: SecurityException) { }
    }
}

object WindowAlarm {
    private var scheduled: Long = 0L
    private fun pending(c: Context) = PendingIntent.getBroadcast(c,31,Intent(c,WindowReceiver::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun schedule(c: Context, force: Boolean = false) {
        val now=Rule.now()
        val cfg=Store.config(c)
        var day=now.toLocalDate()
        // Wake for whichever IN/OUT window begins next. Both windows are same-day.
        val starts=if(cfg.autoOut) listOf(cfg.start,cfg.outStart) else listOf(cfg.start)
        val next=(0..8).flatMap { delta ->
            val date=now.toLocalDate().plusDays(delta.toLong())
            if(date.dayOfWeek.value in cfg.days) starts.map { ZonedDateTime.of(date,it,Rule.ZONE) }
            else emptyList()
        }.filter { it.isAfter(now) }.minOrNull() ?: return
        val am=c.getSystemService(AlarmManager::class.java)
        val millis=next.toInstant().toEpochMilli()
        if (!force && scheduled==millis) return
        try {
            if (Build.VERSION.SDK_INT<31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,millis,pending(c))
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,millis,pending(c))
        } catch (_: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,millis,pending(c)) }
        scheduled=millis
        android.util.Log.i("GeoNotifyMonitor", "Next attendance wake: $next (exact=${Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()})")
    }
    fun cancel(c: Context) { scheduled=0L; c.getSystemService(AlarmManager::class.java).cancel(pending(c)) }
}
// GeoNotify scheduled-background-recovery-v1
class WindowReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // An alarm is one-shot. Re-arm the next IN/OUT wake before starting work;
        // otherwise a denied foreground start can silently lose the next day's alarm.
        WindowAlarm.schedule(context, true)
        if (!Store.enabled(context) || Store.destination(context) == null) return
        android.util.Log.i("GeoNotifyMonitor", "Attendance window alarm received")
        if (MonitorService.wakeRunning()) return
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Store.status(context, "Scheduled start blocked: precise/background location required")
            android.util.Log.w("GeoNotifyMonitor", "Scheduled start: location permission missing")
            return
        }
        try {
            context.startForegroundService(Intent(context, MonitorService::class.java))
            android.util.Log.i("GeoNotifyMonitor", "Scheduled foreground service start requested")
        } catch (e: Exception) {
            val reason = "Scheduled monitoring start denied: ${e.javaClass.simpleName}"
            Store.status(context, reason)
            android.util.Log.e("GeoNotifyMonitor", reason, e)
        }
    }
}

class MonitorService : Service(), LocationListener {
    companion object {
        private var running: MonitorService? = null
        fun wakeRunning(): Boolean { val service=running ?: return false; service.refresh(); return true }
    }
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var engine: HybridLocation
    private val gate = PresenceGate()
    private val exitGate = ExitGate()
    private var gateWorkplace: Store.Workplace? = null
    private var tracking = false
    private var lastFixAt = 0L
    private var target: Destination? = null
    private var selectedPointId: String? = null
    private var configuration: Store.Config? = null
    private var lastStatus = ""
    private var lastMode = ""
    private val tick = object : Runnable {
        override fun run() { refresh(); handler.postDelayed(this,15_000L) }
    }
    override fun onCreate() { super.onCreate(); engine = HybridLocation(this) { onLocationChanged(it) }; Notices.init(this); running=this }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Store.enabled(this) || Store.destination(this) == null || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) { stopSelf(); return START_NOT_STICKY }
        try { startForeground(101,Notices.monitor(this,"Starting")) } catch (e: Exception) { Store.status(this,"Cannot start: ${e.javaClass.simpleName}"); stopSelf(); return START_NOT_STICKY }
        android.util.Log.i("GeoNotifyMonitor", "Foreground monitor started")
        WindowAlarm.schedule(this,true); handler.removeCallbacks(tick); handler.post(tick)
        return START_STICKY
    }
    private fun status(s: String) {
        if (s == lastStatus) return
        lastStatus = s; Store.status(this,s)
        android.util.Log.i("GeoNotifyMonitor", s)
        try { getSystemService(NotificationManager::class.java).notify(101,Notices.monitor(this,s)) } catch (_: Exception) { }
    }
    private fun refresh() {
        val d = Store.destination(this)
        if (!Store.enabled(this) || d == null || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) { stopSelf(); return }
        val cfg=Store.config(this)
        if (target != d || configuration != cfg || selectedPointId != Store.activePointId(this)) { stopTracking(); target = d; configuration=cfg; selectedPointId=Store.activePointId(this); gateWorkplace=null }
        BackgroundSender.pump(this)
        val now = Rule.now()
        val a = Store.today(this)
        WindowAlarm.schedule(this)
        if (a?.state == Store.PENDING && !cfg.eligible(now)) {
            if (Store.transition(this,a.day,setOf(Store.PENDING),Store.MANUAL,"Automatic IN window expired; review before sending manually"))
                Notices.arrival(this,a,"Automatic IN window expired. Open GeoNotify to review.")
        }
        val inDue = cfg.eligible(now) && a==null && Store.manualInToday(this)==null
        val outDue = cfg.autoOut && cfg.outEligible(now) && Store.confirmedInToday(this) &&
            Store.outToday(this)==null && Store.manualOutToday(this)==null
        if (!inDue && !outDue) {
            stopTracking()
            status(when {
                Store.manualOutToday(this)!=null -> "Manual OUT already recorded today; automatic OUT skipped"
                Store.outToday(this)!=null -> "Automatic OUT already recorded today"
                Store.manualInToday(this)!=null && !cfg.autoOut -> "Manual IN recorded today; automatic IN skipped"
                else -> "Waiting for IN/OUT attendance window · ${cfg.summary()}"
            })
            return
        }
        val mode = if(outDue) "OUT" else "IN"
        if(lastMode!=mode) { stopTracking();lastMode=mode }
        if (tracking && (!engine.enabled() || SystemClock.elapsedRealtime() - lastFixAt > 45_000L)) stopTracking()
        if (!tracking) startTracking()
    }
    private fun startTracking() {
        if (!engine.enabled()) { status("Location is off; enable GPS"); return }
        try {
            lastFixAt = SystemClock.elapsedRealtime()
            tracking = engine.start()
            if (!tracking) { status("Location unavailable; retrying"); return }
            wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"GeoNotify:attendance").apply { setReferenceCounted(false); acquire(24*60*60*1000L) }
            status("Waiting for two accurate location fixes")
        } catch (e: Exception) { status("GPS unavailable: ${e.javaClass.simpleName}") }
    }
    private fun stopTracking() { engine.stop(); tracking = false; wakeLock?.let { if (it.isHeld) it.release() }; wakeLock=null; gate.reset();exitGate.reset() }
    override fun onLocationChanged(location: Location) {
        if (!tracking) return
        lastFixAt = SystemClock.elapsedRealtime()
        val d = target ?: return
        val cfg=Store.config(this)
        if (configuration != cfg || Store.destination(this)!=d || selectedPointId!=Store.activePointId(this)) { refresh(); return }
        val now = Rule.now()
        if (!Store.enabled(this)) { stopTracking(); return }
        val outDue=cfg.autoOut && cfg.outEligible(now) && Store.confirmedInToday(this) && Store.outToday(this)==null && Store.manualOutToday(this)==null
        val inDue=cfg.eligible(now) && Store.today(this)==null && Store.manualInToday(this)==null
        if (!outDue && !inDue) { stopTracking(); return }
        val age = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
        val fix = Instant.ofEpochMilli(location.time).atZone(Rule.ZONE)
        if (!HybridLocation.valid(location) || age < 0 || age > 20_000_000_000L || !location.hasAccuracy() || !(if(outDue) cfg.outEligible(fix) else cfg.eligible(fix)) || fix.toLocalDate() != now.toLocalDate() || kotlin.math.abs(location.time - System.currentTimeMillis()) > 30_000L) {
            gate.reset();exitGate.reset()
            status("Waiting for a fresh, precise, non-mock GPS fix")
            return
        }
        val match=Store.closest(this,location) ?: run { status("No workplace coordinates configured"); return }
        if(gateWorkplace!=match.first) { gate.reset(); exitGate.reset();gateWorkplace=match.first }
        val distance = match.second; val accuracy = location.accuracy.toDouble()
        val mock = if (Build.VERSION.SDK_INT >= 31) location.isMock else @Suppress("DEPRECATION") location.isFromMockProvider
        if(outDue) {
            if (mock || accuracy>Rule.MAX_ACCURACY) {
                exitGate.reset()
                status("OUT monitoring: waiting for accurate GPS (±${accuracy.toInt()} m)")
                return
            }
            val departed=exitGate.accept(location.elapsedRealtimeNanos/1_000_000L,distance,accuracy,match.first.radius)
            status(when {
                !exitGate.hasSeenInside() && !departed -> "OUT: confirm presence inside ${match.first.name} first"
                distance-accuracy<=match.first.radius+30 -> "OUT: inside/near ${match.first.name}, ${distance.toInt()} m"
                else -> "OUT: outside ${match.first.name}, verifying sustained departure"
            })
            if (!departed) return
            val out=Store.createOut(this,fix,Store.activePointId(this)) ?: return
            stopTracking()
            if(!Store.auto(this)) {
                Store.sendTransition(this,out.day,setOf(Store.PENDING),Store.MANUAL,"Automatic WhatsApp sender disabled")
                Notices.arrival(this,out,"Departure confirmed. Send OUT manually.")
            } else {
                Notices.arrival(this,out,"Departure confirmed. OUT queued for WhatsApp.")
                BackgroundSender.pump(this)
            }
            status("OUT attendance queued · ${out.message}")
            return
        }
        val reason = when {
            mock -> "Mock GPS fix rejected"
            accuracy > Rule.MAX_ACCURACY -> "GPS accuracy ±${accuracy.toInt()} m; need ±${Rule.MAX_ACCURACY.toInt()} m or better"
            distance + accuracy > match.first.radius -> "${match.first.name}: ${distance.toInt()} m away, accuracy ±${accuracy.toInt()} m; outside safe geofence"
            else -> "Inside ${match.first.name}; verifying second GPS fix"
        }
        status(reason)
        if (!gate.accept(fix,location.elapsedRealtimeNanos/1_000_000L,distance,accuracy,mock,cfg.eligible(fix),match.first.radius)) return
        val a = Store.create(this,fix) ?: return
        stopTracking()
        if (!Store.auto(this)) {
            Store.transition(this,a.day,setOf(Store.PENDING),Store.MANUAL,"Automatic sender disabled")
            Notices.arrival(this,a,"Location confirmed. Open GeoNotify to copy and send your attendance.")
        } else {
            Notices.arrival(this,a,"Location confirmed. Background send queued.")
            // Start the send now, rather than waiting up to 15 seconds for the next tick.
            BackgroundSender.pump(this)
        }
        status("Attendance queued · ${a.message}")
    }
    override fun onProviderDisabled(provider: String) { stopTracking(); status("GPS disabled") }
    override fun onProviderEnabled(provider: String) { refresh() }
    @Deprecated("Legacy callback") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onDestroy() { running=null; handler.removeCallbacksAndMessages(null); stopTracking(); if (!Store.enabled(this)) WindowAlarm.cancel(this); Store.status(this,"Monitoring stopped"); android.util.Log.w("GeoNotifyMonitor", "Foreground monitor destroyed"); super.onDestroy() }
    override fun onBind(intent: Intent?) = null
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val accepted = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
        if (intent.action !in accepted || !Store.enabled(context) || Store.destination(context) == null) return
        // AlarmManager alarms do not survive a device reboot. Restore before trying
        // the foreground service; the latter can be blocked by Android/Realme UI.
        WindowAlarm.schedule(context, true)
        android.util.Log.i("GeoNotifyMonitor", "Rearmed monitoring after ${intent.action}")
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Store.status(context, "Scheduled monitoring needs precise + background location")
            return
        }
        if (MonitorService.wakeRunning()) return
        try {
            context.startForegroundService(Intent(context, MonitorService::class.java))
            android.util.Log.i("GeoNotifyMonitor", "Recovery foreground start requested")
        } catch (e: Exception) {
            Store.status(context, "Monitoring scheduled; foreground start blocked: ${e.javaClass.simpleName}")
            android.util.Log.e("GeoNotifyMonitor", "Recovery foreground start blocked", e)
        }
    }
}

