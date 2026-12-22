package com.geonotify.attendance

import android.content.Context
import org.json.JSONObject
import java.time.ZonedDateTime

data class Destination(val lat: Double, val lon: Double)
data class Arrival(val day: String, val at: String, val message: String, val state: String, val detail: String, val group: String = Rule.GROUP)

object Store {
    const val PENDING = "PENDING"
    const val MANUAL = "MANUAL_REQUIRED"
    const val ATTEMPT = "SEND_ATTEMPTED"
    const val ACCEPTED = "SERVER_ACCEPTED"
    const val CLICKED = "SEND_CLICKED"
    const val USER_SENT = "USER_MARKED_SENT"
    const val CANCELLED = "CANCELLED"
    private fun p(c: Context) = c.getSharedPreferences("geonotify", Context.MODE_PRIVATE)
    data class Config(val name: String, val address: String, val radius: Double, val start: java.time.LocalTime, val end: java.time.LocalTime, val days: Set<Int>, val group: String, val template: String, val outStart: java.time.LocalTime = java.time.LocalTime.of(17,0), val outEnd: java.time.LocalTime = java.time.LocalTime.of(20,0), val autoOut: Boolean = false) {
        fun eligible(t: ZonedDateTime) = Rule.eligible(t,start,end,days)
        fun outEligible(t: ZonedDateTime) = Rule.eligible(t,outStart,outEnd,days)
        fun summary() = days.sorted().joinToString(", ") { java.time.DayOfWeek.of(it).name.take(3) } + " · IN ${formatTime(start)}–${formatTime(end)} IST" + (if(autoOut) " · OUT ${formatTime(outStart)}–${formatTime(outEnd)}" else "")
    }
    fun formatTime(t: java.time.LocalTime): String = t.format(java.time.format.DateTimeFormatter.ofPattern("hh:mm a",java.util.Locale.ENGLISH))
    fun config(c: Context): Config = p(c).let { Config(it.getString("name","Nithil Innovations")!!,it.getString("address",Rule.ADDRESS)!!,it.getString("radius","100")!!.toDouble(),java.time.LocalTime.parse(it.getString("start","08:30")),java.time.LocalTime.parse(it.getString("end","09:30")),it.getStringSet("days",(1..6).map { d -> d.toString() }.toSet())!!.map { d -> d.toInt() }.toSet(),it.getString("group",Rule.GROUP)!!,it.getString("template","In Time : {time}")!!,java.time.LocalTime.parse(it.getString("out_start","17:00")),java.time.LocalTime.parse(it.getString("out_end","20:00")),it.getBoolean("auto_out",false)) }
    fun saveConfig(c: Context, v: Config, d: Destination? = null): Boolean {
        val e=p(c).edit().putString("name",v.name).putString("address",v.address).putString("radius",v.radius.toString()).putString("start",v.start.toString()).putString("end",v.end.toString()).putStringSet("days",v.days.map { it.toString() }.toSet()).putString("group",v.group).putString("template",v.template).putString("out_start",v.outStart.toString()).putString("out_end",v.outEnd.toString()).putBoolean("auto_out",v.autoOut)
        if(d!=null) e.putString("lat",d.lat.toString()).putString("lon",d.lon.toString())
        val ok=e.commit()
        if(ok) today(c)?.let { transition(c,it.day,setOf(PENDING),MANUAL,"Settings changed; review recorded message and group") }
        return ok
    }
    // Existing primary location is retained for backward compatibility. Only one point is active.
    data class Workplace(val name:String,val lat:Double,val lon:Double,val radius:Double,val enabled:Boolean=true,val id:String="")
    private const val PRIMARY_ID = "primary"
    fun primaryLocation(c:Context):Destination? {
        val s=p(c)
        val lat=s.getString("lat",null)?.toDoubleOrNull() ?: return null
        val lon=s.getString("lon",null)?.toDoubleOrNull() ?: return null
        return Destination(lat,lon).takeIf { lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0 }
    }
    fun extraLocations(c:Context):List<Workplace> = runCatching {
        val a=org.json.JSONArray(p(c).getString("extra_locations","[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let {
            Workplace(it.getString("name"),it.getDouble("lat"),it.getDouble("lon"),it.getDouble("radius"),it.optBoolean("enabled",true),it.optString("id","legacy-$i"))
        } }
    }.getOrDefault(emptyList())
    fun saveExtra(c:Context,items:List<Workplace>):Boolean {
        if(items.any { !it.lat.isFinite() || !it.lon.isFinite() || !it.radius.isFinite() || it.lat !in -90.0..90.0 || it.lon !in -180.0..180.0 || it.radius !in 10.0..10000.0 }) return false
        val a=org.json.JSONArray()
        items.forEach { a.put(JSONObject().put("id",it.id.ifBlank { java.util.UUID.randomUUID().toString() }).put("name",it.name).put("lat",it.lat).put("lon",it.lon).put("radius",it.radius).put("enabled",true)) }
        return p(c).edit().putString("extra_locations",a.toString()).commit()
    }
    fun locationPoints(c:Context):List<Workplace> = listOfNotNull(primaryLocation(c)?.let {
        Workplace(config(c).name,it.lat,it.lon,config(c).radius,true,PRIMARY_ID)
    }) + extraLocations(c)
    fun activePointId(c:Context):String = p(c).getString("active_point_id",PRIMARY_ID) ?: PRIMARY_ID
    fun activePoint(c:Context):Workplace? {
        val id=activePointId(c)
        return locationPoints(c).firstOrNull { it.id==id } ?: locationPoints(c).firstOrNull { it.id==PRIMARY_ID } ?: locationPoints(c).firstOrNull()
    }
    @Synchronized fun selectPoint(c:Context,id:String):Boolean {
        if(locationPoints(c).none { it.id==id }) return false
        // Retain all historical IN/OUT records; the daily duplicate guard still applies.
        val ok=p(c).edit().putString("active_point_id",id).commit()
        if(ok) {
            outToday(c)?.let { transitionOut(c,it.day,setOf(PENDING),MANUAL,"Active location point changed before OUT send") }
            status(c,"Active point changed; waiting for fresh GPS verification")
        }
        return ok
    }
    fun workplaces(c:Context):List<Workplace> = locationPoints(c) // Saved points, not all attendance targets.
    fun closest(c:Context,fix:android.location.Location):Pair<Workplace,Double>? = activePoint(c)?.let { w ->
        val result=FloatArray(1)
        android.location.Location.distanceBetween(fix.latitude,fix.longitude,w.lat,w.lon,result)
        w to result[0].toDouble()
    }
    fun theme(c: Context) = p(c).getString("theme","System")!!
    fun setTheme(c: Context, value: String) { p(c).edit().putString("theme",value).apply() }
    fun enabled(c: Context) = p(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, value: Boolean) = p(c).edit().putBoolean("enabled", value).commit()
    fun auto(c: Context) = p(c).getBoolean("auto", true)
    fun setAuto(c: Context, value: Boolean) = p(c).edit().putBoolean("auto", value).commit()
    // Attendance, presence and monitoring target the ONE selected location point.
    fun destination(c: Context): Destination? = activePoint(c)?.let { Destination(it.lat,it.lon) }
    fun saveDestination(c: Context, d: Destination) = p(c).edit().putString("lat", d.lat.toString()).putString("lon", d.lon.toString()).commit()
    fun status(c: Context) = p(c).getString("monitor_status", "Not started") ?: "Not started"
    fun status(c: Context, value: String) { p(c).edit().putString("monitor_status", value).apply() }
    private fun key(day: String) = "arrival_$day"
    private fun encode(a: Arrival) = JSONObject().put("day",a.day).put("at",a.at).put("message",a.message).put("state",a.state).put("detail",a.detail).put("group",a.group).toString()
    private fun decode(s: String?): Arrival? = try {
        if (s == null) null else JSONObject(s).let { Arrival(it.getString("day"),it.getString("at"),it.getString("message"),it.getString("state"),it.optString("detail"),it.optString("group",Rule.GROUP)) }
    } catch (_: Exception) { null }
    @Synchronized fun get(c: Context, day: String): Arrival? = decode(p(c).getString(key(day),null))
    fun today(c: Context) = get(c, Rule.now().toLocalDate().toString())
    // An IN submitted manually counts as today's attendance. OUT does not.
    // Uncertain send attempts are included to avoid duplicate group messages.
    fun manualInToday(c: Context): ManualRecord? {
        val day=Rule.now().toLocalDate().toString()
        return manualHistory(c).firstOrNull { it.type=="IN" && it.at.startsWith(day) &&
            it.state in setOf(PENDING,ATTEMPT,CLICKED,ACCEPTED,"USER_CONFIRMED") }
    }
    fun confirmedInToday(c: Context): Boolean =
        today(c)?.state in setOf(ACCEPTED, USER_SENT) ||
        manualInToday(c)?.state in setOf(ACCEPTED, "USER_CONFIRMED")
    fun outToday(c: Context): Arrival? = decode(p(c).getString("exit_${Rule.now().toLocalDate()}",null))
    fun manualOutToday(c: Context): ManualRecord? {
        val day=Rule.now().toLocalDate().toString()
        return manualHistory(c).firstOrNull { it.type=="OUT" && it.at.startsWith(day) &&
            it.state in setOf(PENDING,ATTEMPT,CLICKED,ACCEPTED,"USER_CONFIRMED") }
    }
    @Synchronized fun createOut(c: Context, t: ZonedDateTime, pointId: String): Arrival? {
        val day=t.withZoneSameInstant(Rule.ZONE).toLocalDate().toString()
        val cfg=config(c)
        if (!cfg.autoOut || !cfg.outEligible(t) || !confirmedInToday(c) || manualOutToday(c)!=null ||
            p(c).contains("exit_$day") || activePointId(c)!=pointId) return null
        val a=Arrival("exit_$day",t.toString(),Rule.message(t,"Out Time : {time}"),PENDING,
            "Confirmed exit from selected point $pointId; awaiting WhatsApp",cfg.group)
        return if(p(c).edit().putString("exit_$day",encode(a)).commit()) a else null
    }
    @Synchronized fun transitionOut(c: Context,id:String,from:Set<String>,to:String,detail:String):Boolean {
        if (!id.startsWith("exit_")) return false
        val a=decode(p(c).getString(id,null)) ?: return false
        if(a.state !in from) return false
        return p(c).edit().putString(id,encode(a.copy(state=to,detail=detail))).commit()
    }
    @Synchronized fun create(c: Context, t: ZonedDateTime): Arrival? {
        val day = t.withZoneSameInstant(Rule.ZONE).toLocalDate().toString()
        if (p(c).contains(key(day)) || manualInToday(c) != null) return null
        val a = Arrival(day,t.toString(),Rule.message(t,config(c).template),PENDING,"Location confirmed; awaiting WhatsApp",config(c).group)
        return if (p(c).edit().putString(key(day),encode(a)).commit()) a else null
    }
    @Synchronized fun transition(c: Context, day: String, from: Set<String>, to: String, detail: String): Boolean {
        val a = get(c,day) ?: return false
        if (a.state !in from) return false
        return p(c).edit().putString(key(day),encode(a.copy(state=to,detail=detail))).commit()
    }
    // Separate from verified arrivals: manual messages never authorize automatic attendance.
    data class ManualRecord(val id: String, val at: String, val group: String, val message: String, val state: String, val location: String, val type: String = "IN")
    fun manualHistory(c: Context): List<ManualRecord> = p(c).all.filterKeys { it.startsWith("manual_") }.mapNotNull { (key,value) ->
        runCatching { JSONObject(value as String).let { ManualRecord(key,it.getString("at"),it.getString("group"),it.getString("message"),it.getString("state"),it.getString("location"),it.optString("type", if (it.getString("message").startsWith("Out Time",true)) "OUT" else "IN")) } }.getOrNull()
    }.sortedByDescending { it.at }
    @Synchronized fun recordManual(c: Context, t: ZonedDateTime, cfg: Config, location: String, type: String = "IN"): ManualRecord? {
        require(type == "IN" || type == "OUT")
        val content = if (type == "OUT") Rule.message(t,"Out Time : {time}") else Rule.message(t,cfg.template)
        val r=ManualRecord("manual_"+java.util.UUID.randomUUID(),t.toString(),cfg.group,content,"PREPARED",location,type)
        return if(writeManual(c,r)) r else null
    }
    private fun writeManual(c: Context,r: ManualRecord) = p(c).edit().putString(r.id,JSONObject().put("at",r.at).put("group",r.group).put("message",r.message).put("state",r.state).put("location",r.location).put("type",r.type).toString()).commit()
    @Synchronized fun manualState(c: Context,id: String,state: String): Boolean {
        val r=manualHistory(c).firstOrNull { it.id==id } ?: return false
        if(r.state=="USER_CONFIRMED") return false
        return writeManual(c,r.copy(state=state))
    }
    fun sendJob(c: Context, id: String): Arrival? = when {
        id.startsWith("manual_") -> manualHistory(c).firstOrNull { it.id==id }?.let { Arrival(it.id,it.at,it.message,it.state,it.location,it.group) }
        id.startsWith("exit_") -> decode(p(c).getString(id,null))
        else -> get(c,id)
    }
    fun nextSend(c: Context): Arrival? {
        val pending = manualHistory(c).filter { it.state==PENDING }
        for (r in pending) {
            val age = runCatching { java.time.Duration.between(ZonedDateTime.parse(r.at),Rule.now()).seconds }.getOrDefault(Long.MAX_VALUE)
            if (age !in 0..120) sendTransition(c,r.id,setOf(PENDING),MANUAL,"Manual request expired")
        }
        return manualHistory(c).lastOrNull { it.state==PENDING }?.let { sendJob(c,it.id) } ?:
            outToday(c)?.takeIf { it.state==PENDING } ?: today(c)?.takeIf { it.state==PENDING }
    }
    @Synchronized fun sendTransition(c: Context,id: String,from: Set<String>,to: String,detail: String): Boolean {
        if (id.startsWith("exit_")) return transitionOut(c,id,from,to,detail)
        if (!id.startsWith("manual_")) return transition(c,id,from,to,detail)
        val r=manualHistory(c).firstOrNull { it.id==id } ?: return false
        if(r.state !in from) return false
        android.util.Log.i("GeoNotifySend", "$id: $to ($detail)")
        return writeManual(c,r.copy(state=to))
    }
    fun history(c: Context): List<Arrival> = p(c).all.filterKeys { it.startsWith("arrival_") || it.startsWith("exit_") }.values.mapNotNull { decode(it as? String) }.sortedByDescending { it.day }
}
