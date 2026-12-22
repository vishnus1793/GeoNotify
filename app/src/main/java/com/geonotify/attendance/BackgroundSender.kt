package com.geonotify.attendance

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.geonotify.nativewa.bridge.Bridge
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object BackgroundSender {
    private val executor = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    @Volatile private var linked = false
    private fun init(c: Context) {
        val dir = java.io.File(c.noBackupFilesDir,"whatsapp").apply { mkdirs() }
        Bridge.init(java.io.File(dir,"session.db").absolutePath)
        linked = Bridge.linked()
    }
    fun isEnabled(c: Context) = linked
    fun check(c: Context) { val app=c.applicationContext; executor.execute { runCatching { init(app) } } }
    fun pair(c: Context, phone: String, result: (String)->Unit) {
        val app=c.applicationContext
        executor.execute {
            val text=runCatching { init(app); Bridge.pair(phone) }.getOrElse { "Pairing failed: ${it.javaClass.simpleName}" }
            Handler(Looper.getMainLooper()).post { result(text) }
        }
    }
    fun pump(c: Context) {
        if (!busy.compareAndSet(false,true)) return
        val app=c.applicationContext
        executor.execute {
            var lock: android.os.PowerManager.WakeLock? = null
            try {
                lock = app.getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK,"GeoNotify:send").apply { acquire(90_000L) }
                init(app)
                val a=Store.nextSend(app) ?: return@execute
                val manual=a.day.startsWith("manual_")
                val automaticOut=a.day.startsWith("exit_")
                fun eligible() = a.group==Store.config(app).group && (manual || (Store.enabled(app) && Store.auto(app) &&
                    if (automaticOut) Store.config(app).autoOut && Store.config(app).outEligible(Rule.now()) && Store.manualOutToday(app)==null
                    else Store.config(app).eligible(Rule.now())))
                if (!eligible()) { Store.sendTransition(app,a.day,setOf(Store.PENDING),Store.MANUAL,"Settings or schedule changed"); return@execute }
                if (!linked) {
                    Store.status(app,"WhatsApp not linked; attendance waiting to send")
                    android.util.Log.w("GeoNotifySend","Attendance pending: WhatsApp not linked")
                    return@execute
                }
                val jid=runCatching { Bridge.resolve(a.group) }.getOrElse {
                    Store.status(app,"Could not resolve WhatsApp group; check connection and group name")
                    android.util.Log.w("GeoNotifySend","WhatsApp group lookup failed",it)
                    return@execute
                }
                if (!eligible() || Store.nextSend(app)?.day!=a.day) return@execute
                if (!Store.sendTransition(app,a.day,setOf(Store.PENDING),Store.ATTEMPT,"Protocol send started; do not retry uncertain attempts")) return@execute
                try {
                    val id=Bridge.send(jid,a.message)
                    Store.sendTransition(app,a.day,setOf(Store.ATTEMPT),Store.ACCEPTED,"Server accepted message $id; delivery not verified")
                    Notices.arrival(app,a,"WhatsApp accepted the message; delivery not verified.")
                } catch (e: Exception) {
                    android.util.Log.e("GeoNotifySend","Send outcome uncertain; never retry blindly",e)
                    Notices.arrival(app,a,"Send outcome uncertain. Check WhatsApp before retrying.")
                }
            } catch (e: Exception) {
                Store.status(app,"WhatsApp sender unavailable: ${e.javaClass.simpleName}")
                android.util.Log.w("GeoNotifySend","Background sender unavailable",e)
            }
            finally { lock?.let { if(it.isHeld) it.release() }; busy.set(false) }
        }
    }
}
