package com.geonotify.attendance

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.View
import android.widget.*
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : androidx.appcompat.app.AppCompatActivity() {
    private lateinit var body: LinearLayout
    private lateinit var lat: EditText
    private lateinit var lon: EditText
    private lateinit var status: TextView
    private lateinit var history: TextView
    private lateinit var access: TextView
    private lateinit var message: TextView
    private lateinit var copyButton: Button
    private lateinit var actionsButton: Button
    private lateinit var checkTime: TextView
    private lateinit var presence: TextView
    private lateinit var metrics: TextView
    private lateinit var updated: TextView
    private lateinit var presenceDot: TextView
    private var presencePulse: android.animation.ObjectAnimator? = null
    private var resumed = false
    private var listening = false
    private var presenceStarted = 0L
    private var latestFix: Location? = null
    private val locationManager by lazy { getSystemService(LocationManager::class.java) }
    private val presenceEngine by lazy { HybridLocation(this) { location ->
        if (resumed && page in livePages) {
            val old = latestFix
            if (old == null || !HybridLocation.valid(old, 10_000L) || location.accuracy <= old.accuracy || location.elapsedRealtimeNanos-old.elapsedRealtimeNanos >= 5_000_000_000L) latestFix = location
            renderPresence()
        }
    } }
    private var cancelPin: (() -> Unit)? = null
    private val presenceTick = object : Runnable {
        override fun run() {
            if (!resumed || page !in livePages) return
            syncPresence()
            renderPresence()
            handler.postDelayed(this, 5000L)
        }
    }
    private fun stopPresence() {
        handler.removeCallbacks(presenceTick)
        presenceEngine.stop()
        listening=false; latestFix=null
        presencePulse?.cancel(); presencePulse=null
    }
    private fun syncPresence() {
        val allowed = resumed && page in livePages && fine() && Store.destination(this)!=null && presenceEngine.enabled()
        if (!allowed) {
            presenceEngine.stop()
            listening=false; latestFix=null; return
        }
        if (listening && SystemClock.elapsedRealtime() - presenceStarted > 30_000L && latestFix?.let { HybridLocation.valid(it) } != true) { presenceEngine.stop(); listening = false }
        if (!listening) {
            presenceStarted = SystemClock.elapsedRealtime()
            listening=presenceEngine.start(cached=false)
        }
    }
    private fun startPresence() {
        if(!resumed || page !in livePages) return
        handler.removeCallbacks(presenceTick)
        presencePulse?.cancel()
        presencePulse=android.animation.ObjectAnimator.ofFloat(presenceDot,"alpha",1f,0.45f,1f).apply { duration=1800; repeatCount=android.animation.ValueAnimator.INFINITE; start() }
        handler.post(presenceTick)
    }
    private fun renderPresence() {
        if(page !in livePages || !::presence.isInitialized) return
        val d=Store.destination(this)
        val cfg=Store.config(this)
        val fix=latestFix
        var distance: Double?=null
        var accuracy: Double?=null
        var stamp="No fresh location yet"
        val label=when {
            d==null -> "Confirm office coordinates"
            !fine() -> "Location permission required"
            !presenceEngine.enabled() -> "Location disabled"
            !listening -> "Location unavailable"
            fix==null -> "Acquiring location…"
            else -> {
                val age=SystemClock.elapsedRealtimeNanos()-fix.elapsedRealtimeNanos
                val mock=if(Build.VERSION.SDK_INT>=31) fix.isMock else @Suppress("DEPRECATION") fix.isFromMockProvider
                if(mock) "Mock location rejected"
                else if(age !in 0..20_000_000_000L) "Waiting for fresh location"
                else {
                    val result=FloatArray(1)
                    val match=Store.closest(this,fix) ?: return
                    distance=match.second
                    result[0]=match.second.toFloat()
                    accuracy=if(fix.hasAccuracy()) fix.accuracy.toDouble() else null
                    stamp="${fix.provider ?: "unknown"} · Updated " + java.time.Instant.ofEpochMilli(fix.time).atZone(Rule.ZONE).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss",Locale.ENGLISH)) + " IST"
                    when(PresenceDisplay.classify(result[0].toDouble(),accuracy ?: Double.NaN,match.first.radius)) {
                        PresenceDisplay.State.INSIDE -> "You're at the office"
                        PresenceDisplay.State.OUTSIDE -> "You're away from the office"
                        PresenceDisplay.State.UNCERTAIN -> "Near boundary · uncertain"
                        PresenceDisplay.State.WEAK -> "Weak location accuracy"
                    }
                }
            }
        }
        presence.text=label
        val dist=distance?.let { if(it>=1000) String.format(Locale.ENGLISH,"%.2f km",it/1000) else String.format(Locale.ENGLISH,"%.0f m",it) } ?: "—"
        val acc=accuracy?.takeIf { it.isFinite() && it>0 }?.let { String.format(Locale.ENGLISH,"±%.0f m",it) } ?: "—"
        metrics.text="Distance: $dist    ·    Accuracy: $acc"
        updated.text=stamp.replaceFirstChar { it.uppercase() }
        if(page=="Today's Attendance") { metrics.text="Accuracy: $acc"; presenceDot.text="Location status"; if(label=="You're at the office") presence.text="Inside workplace" }
        presenceDot.text=if(label=="You're at the office") "●  Inside geofence" else if(label=="You're away from the office") "●  Outside geofence" else "●  Live location"
        
    }
    private var pulse: android.animation.ObjectAnimator? = null
    private lateinit var monitorSwitch: com.google.android.material.materialswitch.MaterialSwitch
    private lateinit var autoSwitch: com.google.android.material.materialswitch.MaterialSwitch
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val dark get() = Store.theme(this)=="Dark" || (Store.theme(this)=="System" && (resources.configuration.uiMode and 48) == 32)
    private val ink get() = if(appearanceFlag("contrast",false)) { if(dark) Color.WHITE else Color.BLACK } else if(dark) Color.rgb(230,240,235) else Color.rgb(32,32,32)
    private val green get() = if(!appearanceFlag("dynamic",true) || appearanceChoice("color",0)==0) { if(dark) Color.rgb(120,220,185) else Color.rgb(23,107,87) } else blend(paletteColors[appearanceChoice("color",0).coerceIn(0,6)],if(dark) Color.WHITE else Color.BLACK,if(dark) .30f else .25f)
    private val muted get() = if(appearanceFlag("contrast",false)) ink else if(dark) Color.rgb(170,190,180) else Color.rgb(105,105,105)
    private val update = object : Runnable { override fun run() { refresh(); handler.postDelayed(this,1500) } }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun text(s: String, size: Float = 15f, color: Int = ink, bold: Boolean = false) = TextView(this).apply { text=s; textSize=size; setTextColor(color); if (bold) setTypeface(typeface,Typeface.BOLD); setLineSpacing(dp(3).toFloat(),1f) }
    private fun panel(title: String): LinearLayout {
        val p = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),dp(15),dp(16),dp(15)); background=GradientDrawable().apply { setColor(if(dark) Color.rgb(30,43,39) else Color.WHITE); cornerRadius=dp(24).toFloat(); if(page in listOf("Home","Today's Attendance")) setStroke(dp(1),if(dark) Color.rgb(55,70,65) else Color.rgb(222,232,226)) } }
        body.addView(p,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(16) }); p.addView(text(title,18f,green,true)); return p
    }
    private fun add(p: LinearLayout,v: View) { p.addView(v,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(8) }) }
    private fun button(p: LinearLayout,s: String,action: ()->Unit): Button = com.google.android.material.button.MaterialButton(this).apply { text=s; isAllCaps=false; cornerRadius=dp(20); minHeight=dp(48); backgroundTintList=android.content.res.ColorStateList.valueOf(if(appearanceChoice("style",0)==2) mint else green); if(appearanceChoice("style",0)==1) { background=accentFill(); backgroundTintList=null }; setTextColor(if(appearanceChoice("style",0)==2) ink else if(dark) Color.BLACK else Color.WHITE); setOnClickListener { action() }; add(p,this) }
    private fun field(hintText: String): EditText = EditText(this).apply { hint=hintText; inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED; setSingleLine(true); setTextColor(ink); background=rounded(tile,14); setPadding(dp(14),dp(12),dp(14),dp(12)); minHeight=dp(48) }
    private val surface get() = if(dark) Color.rgb(32,38,36) else Color.WHITE
    private val tile get() = if(dark) Color.rgb(43,50,47) else Color.rgb(247,247,247)
    private fun rounded(color: Int, radius: Int = 24) = GradientDrawable().apply { setColor(color); cornerRadius=dp(appearanceRadius(radius)).toFloat() }
    private fun ripple(radius: Int = 14) = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(if(dark) 0x22FFFFFF else 0x16000000),null,rounded(Color.WHITE,radius))
    private fun group(label: String): LinearLayout {
        add(body,text(label,15f,muted,true))
        return LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; background=rounded(surface); setPadding(dp(8),dp(6),dp(8),dp(6)); body.addView(this,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(8); bottomMargin=dp(20) }) }
    }
    private fun iconTile(id: Int) = ImageView(this).apply { setImageResource(id); setColorFilter(green); background=rounded(mint,12); setPadding(dp(10),dp(10),dp(10),dp(10)); importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private fun settingRow(p: LinearLayout, label: String, icon: Int, action: ()->Unit) {
        val row=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL; minimumHeight=dp(58); setPadding(dp(6),dp(5),dp(8),dp(5)); background=ripple(); isClickable=true; isFocusable=true; setOnClickListener { action() } }
        row.addView(iconTile(icon),LinearLayout.LayoutParams(dp(40),dp(40)))
        row.addView(text(label,15f),LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(12) })
        row.addView(ImageView(this).apply { setImageResource(R.drawable.ic_chevron); setColorFilter(muted); importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO },LinearLayout.LayoutParams(dp(20),dp(20)))
        p.addView(row,LinearLayout.LayoutParams(-1,-2))
    }
    private fun setAutomation(checked: Boolean) {
        Store.setEnabled(this,checked)
        if(!checked) { stopService(Intent(this,MonitorService::class.java)); WindowAlarm.cancel(this); Store.today(this)?.let { Store.transition(this,it.day,setOf(Store.PENDING),Store.CANCELLED,"Automation disabled by user") } }
        else startMonitoring()
        refresh()
    }
    private fun settingsHome() {
        val cfg=Store.config(this)
        val office=panel("Workplace locations")
        add(office,text(cfg.name,20f,ink,true)); add(office,text(cfg.address,14f,muted)); add(office,text("${cfg.radius.toInt()} m geofence",13f,muted))
        button(office,"Office settings") { show("Office configuration") }
        button(office,"Additional locations") { show("Workplace locations") }
        val general=group("General")
        settingRow(general,"Office configuration",R.drawable.ic_office) { show("Office configuration") }
        settingRow(general,"Attendance schedule",R.drawable.ic_history) { show("Attendance schedule") }
        settingRow(general,"WhatsApp configuration",R.drawable.ic_chat) { show("WhatsApp settings") }
        settingRow(general,"Appearance",R.drawable.ic_sun) { show("Appearance") }
        val automation=group("Automation")
        val row=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL; minimumHeight=dp(58); setPadding(dp(6),dp(5),dp(8),dp(5)) }
        row.addView(iconTile(R.drawable.ic_location),LinearLayout.LayoutParams(dp(40),dp(40)))
        row.addView(com.google.android.material.materialswitch.MaterialSwitch(this).apply { text="Auto attendance"; setTextColor(ink); textSize=15f; isChecked=Store.enabled(this@MainActivity); setOnCheckedChangeListener { _,checked -> setAutomation(checked) } },LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(12) })
        automation.addView(row)
        settingRow(automation,"Location monitoring",R.drawable.ic_location) { show("Monitoring settings") }
        settingRow(automation,"Notifications",R.drawable.ic_bell) { show("Notifications") }
        settingRow(automation,"Battery optimization",R.drawable.ic_battery) { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        settingRow(automation,"App permissions",R.drawable.ic_shield) { show("Permissions") }
        val about=group("About")
        settingRow(about,"Privacy and data",R.drawable.ic_shield) { show("Privacy and data") }
        settingRow(about,"About GeoNotify",R.drawable.ic_info) { show("About GeoNotify") }
        add(body,text("GeoNotify · Version 4.6.0",12f,muted).apply { gravity=android.view.Gravity.CENTER })
    }
    private val livePages = setOf("Home", "Today's Attendance")
    private var page="Home"
    private lateinit var addressField: EditText
    private fun edit(p: LinearLayout, label: String, value: String): EditText { add(p,text(label,13f,muted)); return EditText(this).apply { setText(value); setTextColor(ink); setHintTextColor(muted); background=rounded(tile,14); setPadding(dp(14),dp(12),dp(14),dp(12)); minHeight=dp(48); add(p,this) } }
    override fun onCreate(savedInstanceState: Bundle?) { setTheme(if(dark) R.style.AppThemeDark else R.style.AppTheme); super.onCreate(savedInstanceState); Notices.init(this); show(savedInstanceState?.getString("page") ?: "Home"); if(savedInstanceState==null) handleLocationIntent(intent) }
    private fun show(screen: String) {
        stopPresence()
        page=screen
        pulse?.cancel()
        val bg=if(dark) Color.rgb(18,22,21) else Color.rgb(245,247,248)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window,false)
        window.statusBarColor=Color.TRANSPARENT; window.navigationBarColor=Color.TRANSPARENT
        androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).apply { isAppearanceLightStatusBars=!dark; isAppearanceLightNavigationBars=!dark }
        val outer=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(bg) }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(outer) { v, insets ->
            val bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout() or androidx.core.view.WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom); insets
        }
        val scroll=ScrollView(this).apply { isFillViewport=true; isVerticalScrollBarEnabled=false; if(screen=="Home") background=HomeArt(false) }
        body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(if(screen=="Home") 12 else 18),dp(20),dp(if(screen=="Home") 12 else 18),dp(24)) }
        scroll.addView(body); outer.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val tabs=listOf("Home","Today's Attendance","Settings")
        val icons=listOf(R.drawable.ic_home,R.drawable.ic_history,R.drawable.ic_settings)
        val nav=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL; background=rounded(if(dark) 0xF52A302E.toInt() else 0xF5FFFFFF.toInt(),28); elevation=dp(3).toFloat(); setPadding(dp(6),dp(8),dp(6),dp(8)) }
        tabs.forEachIndexed { i,n ->
            val selected=if(screen in tabs) screen==n else i==2
            val item=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=android.view.Gravity.CENTER; minimumHeight=dp(54); contentDescription=n; isSelected=selected; foreground=ripple(20); setOnClickListener { if(n!=page) show(n) } }
            val pill=FrameLayout(this).apply { if(selected) background=rounded(mint,24) }
            pill.addView(homeIcon(icons[i],if(selected) green else ink),FrameLayout.LayoutParams(dp(24),dp(24),android.view.Gravity.CENTER))
            item.addView(pill,LinearLayout.LayoutParams(dp(66),dp(32)))
            item.addView(text(n,11f,if(selected) green else ink,selected).apply { gravity=android.view.Gravity.CENTER; maxLines=2; includeFontPadding=false },LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(4) })
            nav.addView(item,LinearLayout.LayoutParams(0,-2,if(i==1) 1.65f else 1f))
        }
        outer.addView(nav,LinearLayout.LayoutParams(-1,-2).apply { setMargins(dp(10),dp(4),dp(10),dp(8)) }); setContentView(outer)
        androidx.core.view.ViewCompat.requestApplyInsets(outer)
        if(appearanceFlag("motion",true)) { body.alpha=0f; body.translationY=dp(8).toFloat(); body.animate().alpha(1f).translationY(0f).setDuration(200).start() }
        if(screen in livePages) homeHeader()
        else if(screen=="Appearance") {
            val row=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL }; row.addView(ImageButton(this).apply { setImageResource(R.drawable.ic_back); setColorFilter(ink); background=ripple(); contentDescription="Back"; setOnClickListener { show("Settings") } },LinearLayout.LayoutParams(dp(40),dp(48))); val labels=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; addView(text("Appearance",23f,ink,true)); addView(text("Personalize the look and feel of GeoNotify",12f,muted)) }; row.addView(labels,LinearLayout.LayoutParams(0,-2,1f)); row.addView(homeIcon(if(dark) R.drawable.ic_moon_theme else R.drawable.ic_sun),LinearLayout.LayoutParams(dp(32),dp(32))); body.addView(row,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(18) })
        } else {
            val header=android.widget.FrameLayout(this)
            header.addView(text(screen,20f,ink,true).apply { gravity=android.view.Gravity.CENTER; setPadding(dp(48),0,dp(48),0) },android.widget.FrameLayout.LayoutParams(-1,dp(56)))
            header.addView(ImageButton(this).apply { setImageResource(R.drawable.ic_back); setColorFilter(ink); background=ripple(); contentDescription="Back"; setOnClickListener { show(if(screen=="Settings") "Home" else "Settings") } },android.widget.FrameLayout.LayoutParams(dp(44),dp(44),android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL))
            body.addView(header,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(12) })
        }
        val cfg=Store.config(this)
        when(screen) {
            "Home" -> {
                homeDashboard()
            }
            "Today's Attendance" -> {
                attendanceDashboard()
            }
            "Settings" -> settingsHome()
            "Workplace locations" -> workplaceLocations()
            "Notifications" -> { val p=group("Attendance notifications"); settingRow(p,"Notification settings",R.drawable.ic_bell) { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName)) }; if(Build.VERSION.SDK_INT>=33) button(p,"Allow notifications") { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),12) } }
            "Privacy and data" -> { val p=panel("Local data"); add(p,text("Office settings and attendance records are stored on this device. GPS is used for office presence and attendance validation. Map tiles and address lookup may use network services. WhatsApp sends through an embedded unofficial linked-device client.",15f,ink)); add(p,text("You can revoke location permissions in Android settings.",14f,muted)) }
            "About GeoNotify" -> { val p=panel("GeoNotify 4.6.0"); add(p,text("Location-based attendance · Native Android",15f)); add(p,text("WhatsApp automation is best effort and does not guarantee delivery.",14f,muted)) }
            "Monitoring settings" -> {
        val monitor = panel("Monitoring")
        status=text("Loading…",15f); add(monitor,status)
        monitorSwitch=com.google.android.material.materialswitch.MaterialSwitch(this).apply { text="Attendance automation enabled"; isChecked=Store.enabled(this@MainActivity); setTextColor(ink); setOnCheckedChangeListener { _,checked -> Store.setEnabled(this@MainActivity,checked); if (!checked) { stopService(Intent(this@MainActivity,MonitorService::class.java)); WindowAlarm.cancel(this@MainActivity); Store.today(this@MainActivity)?.let { Store.transition(this@MainActivity,it.day,setOf(Store.PENDING),Store.CANCELLED,"Automation disabled by user") } } else startMonitoring(); refresh() } }; add(monitor,monitorSwitch)
        button(monitor,"Start / resume monitoring") { startMonitoring() }
        add(monitor,text("${Store.config(this).summary()} · ${Store.config(this).radius.toInt()} m radius\nOne check-in per day",14f,muted))
            }
            "Permissions" -> { val perms=panel("Android permissions")
        button(perms,"Grant precise location / start monitoring") { startMonitoring() }
        button(perms,"Allow background location / restart support") { backgroundPermission() }
        if (Build.VERSION.SDK_INT >= 33) button(perms,"Allow attendance notifications") { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),12) }
        if (Build.VERSION.SDK_INT >= 31) button(perms,"Allow exact alarms (recommended)") { try { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:$packageName"))) } catch (_: Exception) { toast("Exact alarm settings unavailable") } }
        button(perms,"Battery optimization settings") { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }
            "Office configuration" -> {
                val dest=panel("Office details"); val name=edit(dest,"Office name",cfg.name); addressField=edit(dest,"Office address",cfg.address)
                lat=field("Latitude"); lon=field("Longitude"); val d=Store.destination(this) ?: Destination(11.16091040942473,77.60765003370867); lat.setText(d.lat.toString()); lon.setText(d.lon.toString()); add(dest,text("Latitude",13f,muted)); add(dest,lat); add(dest,text("Longitude",13f,muted)); add(dest,lon)
                val radius=edit(dest,"Radius in metres (50–500)",cfg.radius.toString())
                button(dest,"Find coordinates from address") { lookup() }; button(dest,"Use current location") { currentPin() }; button(dest,"Choose pin on map") { mapPicker() }
                button(dest,"Confirm and save office") { val pin=entered(); val rad=radius.text.toString().toDoubleOrNull(); if(pin==null || rad==null || rad !in 50.0..500.0 || name.text.isBlank() || addressField.text.isBlank()) toast("Enter valid office details") else AlertDialog.Builder(this).setTitle("Confirm actual office pin").setMessage("${pin.lat}, ${pin.lon}").setNegativeButton("Cancel",null).setPositiveButton("Save") { _,_ -> save(cfg.copy(name=name.text.toString().trim(),address=addressField.text.toString().trim(),radius=rad),pin) }.show() }
            }
            "Attendance schedule" -> { val p=panel("Working hours · IST"); val start=edit(p,"Start (HH:mm)",cfg.start.toString()); val end=edit(p,"End (HH:mm)",cfg.end.toString()); val days=(1..7).associateWith { d -> CheckBox(this).apply { text=java.time.DayOfWeek.of(d).name; setTextColor(ink); isChecked=d in cfg.days; add(p,this) } }; button(p,"Save schedule") { val a=runCatching { java.time.LocalTime.parse(start.text.toString()) }.getOrNull(); val b=runCatching { java.time.LocalTime.parse(end.text.toString()) }.getOrNull(); val selected=days.filterValues { it.isChecked }.keys; if(a==null || b==null || !a.isBefore(b) || selected.isEmpty()) toast("Choose valid same-day hours and at least one day") else save(cfg.copy(start=a,end=b,days=selected)) } }
            "WhatsApp settings" -> { val wa=panel("Delivery"); val group=edit(wa,"Exact group title",cfg.group); val template=edit(wa,"Message template · {time}",cfg.template); access=text("",13f,muted); add(wa,access)
        autoSwitch=com.google.android.material.materialswitch.MaterialSwitch(this).apply { text="Attempt automatic WhatsApp sending"; setTextColor(ink); isChecked=Store.auto(this@MainActivity); setOnCheckedChangeListener { _,checked -> Store.setAuto(this@MainActivity,checked); refresh() } }; add(wa,autoSwitch)
        add(wa,text("Enable only if this exact chat title is unique and belongs to your attendance group. Sending does not open WhatsApp. Delivery is not guaranteed.",13f,muted))
                button(wa,"Link WhatsApp account") { val phone=EditText(this).apply { hint="Country code + number (digits only)"; inputType=android.text.InputType.TYPE_CLASS_PHONE }; AlertDialog.Builder(this).setTitle("Link WhatsApp").setView(phone).setNegativeButton("Cancel",null).setPositiveButton("Get pairing code") { _,_ -> val n=phone.text.toString().filter { it.isDigit() }; if(n.length !in 8..15) toast("Enter international phone number") else BackgroundSender.pair(this,n) { code -> AlertDialog.Builder(this).setTitle("WhatsApp pairing").setMessage(code+"\nOpen WhatsApp → Linked devices → Link a device → Link with phone number instead.").setPositiveButton("Close",null).show() } }.show() }; button(wa,"Refresh linked status") { BackgroundSender.check(this); toast("Checking link; wait a moment") }; button(wa,"Save WhatsApp settings") { if(group.text.isBlank() || template.text.isBlank()) toast("Enter group and message") else save(cfg.copy(group=group.text.toString().trim(),template=template.text.toString())) }
            }
            "Appearance" -> appearancePage()
        }
        refresh()
        if(screen in livePages) startPresence()
    }
    private val appearancePrefs get() = getSharedPreferences("appearance_v47", MODE_PRIVATE)
    private fun appearanceFlag(key:String, fallback:Boolean)=appearancePrefs.getBoolean(key,fallback)
    private fun appearanceChoice(key:String, fallback:Int)=appearancePrefs.getInt(key,fallback)
    private val paletteColors = intArrayOf(0xFF20B47C.toInt(),0xFF148ACB.toInt(),0xFF5351D9.toInt(),0xFF843ED2.toInt(),0xFFD43E79.toInt(),0xFFE88732.toInt(),0xFF149FA6.toInt())
    private fun blend(a:Int,b:Int,t:Float)=androidx.core.graphics.ColorUtils.blendARGB(a,b,t)
    private fun accentFill(): GradientDrawable {
        val style=appearanceChoice("style",0)
        val base=if(style==2) mint else green
        return GradientDrawable().apply {
            if(style==1) { orientation=GradientDrawable.Orientation.LEFT_RIGHT; colors=intArrayOf(blend(green,Color.BLACK,.25f),green) } else setColor(base)
            cornerRadius=dp(appearanceRadius(20)).toFloat()
        }
    }
    private fun appearanceRadius(n:Int)=when(appearanceChoice("corners",1)){0->(n*.55f).toInt();2->(n*1.35f).toInt();else->n}
    private fun appearancePage() {
        fun saveChoice(k:String,v:Int) { appearancePrefs.edit().putInt(k,v).apply(); show("Appearance") }
        fun section(title:String,subtitle:String,icon:Int):LinearLayout {
            val p=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; background=rounded(surface,24); setPadding(dp(14),dp(14),dp(14),dp(14)) }
            val row=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL }
            row.addView(iconTile(icon),LinearLayout.LayoutParams(dp(42),dp(42)))
            val labels=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; addView(text(title,16f,ink,true)); if(subtitle.isNotEmpty()) addView(text(subtitle,12f,muted)) }
            row.addView(labels,LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(10) }); p.addView(row)
            body.addView(p,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(12) }); return p
        }
        fun choices(p:LinearLayout,labels:List<String>,subs:List<String>,icons:List<Int>?,selected:Int,action:(Int)->Unit) {
            val row=LinearLayout(this).apply { isBaselineAligned=false }
            labels.forEachIndexed { i,label ->
                val selectedNow=i==selected
                val cell=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=android.view.Gravity.CENTER; minimumHeight=dp(if(icons!=null) 82 else 56); setPadding(dp(3),dp(8),dp(3),dp(8)); background=GradientDrawable().apply { setColor(if(selectedNow) mint else tile); cornerRadius=dp(appearanceRadius(16)).toFloat(); setStroke(dp(1),if(selectedNow) green else tile) }; foreground=ripple(); isSelected=selectedNow; setOnClickListener { action(i) } }
                if(icons!=null) cell.addView(homeIcon(icons[i],if(selectedNow) green else ink),LinearLayout.LayoutParams(dp(24),dp(24)))
                else if(labels.size==3 && labels[0]=="Solid") cell.addView(View(this).apply { background=GradientDrawable().apply { if(i==1) { orientation=GradientDrawable.Orientation.LEFT_RIGHT; colors=intArrayOf(blend(green,Color.BLACK,.35f),green) } else setColor(if(i==2) blend(green,surface,.65f) else green); cornerRadius=dp(10).toFloat() } },LinearLayout.LayoutParams(dp(40),dp(12)))
                cell.addView(text(label,13f,if(selectedNow) green else ink,true).apply { gravity=android.view.Gravity.CENTER }); if(subs[i].isNotEmpty()) cell.addView(text(subs[i],10f,muted).apply { gravity=android.view.Gravity.CENTER })
                row.addView(cell,LinearLayout.LayoutParams(0,-1,1f).apply { if(i>0) leftMargin=dp(6) })
            }; p.addView(row,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(12) })
        }
        val modes=listOf("System","Light","Dark")
        choices(section("Theme Mode","Choose how the app looks",R.drawable.ic_sun),modes,listOf("Follow device","Clean & bright","Easy on eyes"),listOf(R.drawable.ic_device_theme,R.drawable.ic_sun,R.drawable.ic_moon_theme),modes.indexOf(Store.theme(this))) { Store.setTheme(this,modes[it]); recreate() }
        val colors=section("App Color","Pick your preferred accent color",R.drawable.ic_palette_theme)
        val swatches=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER }
        paletteColors.forEachIndexed { i,c ->
            val selected=i==appearanceChoice("color",0)
            val cell=FrameLayout(this).apply { contentDescription=listOf("Green","Blue","Indigo","Purple","Pink","Orange","Teal")[i]; isSelected=selected; setOnClickListener { saveChoice("color",i) } }
            val dot=text(if(selected) "✓" else "",16f,Color.WHITE,true).apply { gravity=android.view.Gravity.CENTER; background=GradientDrawable().apply { setColor(c); shape=GradientDrawable.OVAL; if(selected) setStroke(dp(2),ink) } }
            cell.addView(dot,FrameLayout.LayoutParams(dp(29),dp(29),android.view.Gravity.CENTER)); swatches.addView(cell,LinearLayout.LayoutParams(0,dp(44),1f))
        }; add(colors,swatches)
        choices(section("Accent Style","Choose UI accent appearance",R.drawable.ic_layers_theme),listOf("Solid","Gradient","Soft"),listOf("","",""),null,appearanceChoice("style",0)) { saveChoice("style",it) }
        val more=section("More Appearance Options","",R.drawable.ic_settings)
        fun toggle(title:String,sub:String,key:String,default:Boolean,icon:Int) {
            val row=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL; setPadding(0,dp(8),0,dp(8)) }
            row.addView(homeIcon(icon,muted),LinearLayout.LayoutParams(dp(24),dp(24)))
            val labels=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; addView(text(title,14f,ink,true)); addView(text(sub,11f,muted)) }
            row.addView(labels,LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(10) })
            row.addView(com.google.android.material.materialswitch.MaterialSwitch(this).apply { contentDescription=title; isChecked=appearanceFlag(key,default); setOnCheckedChangeListener { _,checked -> appearancePrefs.edit().putBoolean(key,checked).apply(); show("Appearance") } }); add(more,row)
        }
        toggle("Dynamic Colors","Use selected color across the app","dynamic",true,R.drawable.ic_palette_theme)
        toggle("High Contrast","Improve text and element visibility","contrast",false,R.drawable.ic_contrast_theme)
        toggle("Material Motion","Smooth animations and transitions","motion",true,R.drawable.ic_chevron)
        add(more,text("Rounded Corners",14f,ink,true)); choices(more,listOf("Sharp","Rounded","Soft"),listOf("","",""),null,appearanceChoice("corners",1)) { saveChoice("corners",it) }
        val preview=section("Preview","See how your theme and color look",R.drawable.ic_eye_theme)
        val sample=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; background=rounded(tile,16); setPadding(dp(12),dp(10),dp(12),dp(10)); addView(text("GeoNotify",17f,green,true)); addView(text("Your personalized appearance",12f,muted)); addView(text("Sample action",13f,if(appearanceChoice("style",0)==2) ink else if(dark) Color.BLACK else Color.WHITE,true).apply { gravity=android.view.Gravity.CENTER; background=accentFill() },LinearLayout.LayoutParams(-1,dp(36)).apply { topMargin=dp(8) }) }; add(preview,sample)
    }
    private val mint get() = if(appearanceFlag("dynamic",true) && appearanceChoice("color",0)!=0) blend(surface,green,.18f) else if(dark) Color.rgb(42,69,59) else Color.rgb(222,241,232)
    private val homeInk get() = if(dark) ink else Color.rgb(16,24,32)
    private fun homeIcon(id: Int, color: Int = green) = ImageView(this).apply { setImageResource(id); setColorFilter(color); scaleType=ImageView.ScaleType.FIT_CENTER; importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private fun homeHeader() {
        val row=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL; setPadding(dp(10),dp(8),dp(10),dp(8)) }
        row.addView(homeIcon(R.drawable.ic_location,Color.WHITE).apply { background=rounded(Color.rgb(9,83,62),8); setPadding(dp(8),dp(8),dp(8),dp(8)) },LinearLayout.LayoutParams(dp(32),dp(32)))
        row.addView(text("GeoNotify",25f,homeInk,true),LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(14) })
        row.addView(ImageButton(this).apply { setImageResource(R.drawable.ic_profile); setColorFilter(homeInk); background=ripple(); contentDescription="Profile and settings"; setOnClickListener { show("Settings") } },LinearLayout.LayoutParams(dp(44),dp(44)))
        body.addView(row)
    }
    private fun homeCard()=GradientDrawable().apply { setColor(surface); cornerRadius=dp(appearanceRadius(22)).toFloat(); setStroke(dp(1),if(dark) Color.rgb(55,70,65) else Color.rgb(230,234,234)) }
    private fun homeDashboard() {
        body.addView(text(Rule.now().format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM",Locale.ENGLISH)),15f,muted).apply { setPadding(dp(10),0,0,0) },LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(18); bottomMargin=dp(20) })
        val card=FrameLayout(this).apply { background=homeCard(); clipToOutline=true; elevation=dp(2).toFloat() }
        card.addView(ImageView(this).apply { setImageDrawable(HomeArt(true)); scaleType=ImageView.ScaleType.FIT_XY },FrameLayout.LayoutParams(-1,-1))
        val m=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(17),dp(20),dp(17),dp(18)) }
        presenceDot=text("●  Live location",12f,green,true).apply { background=rounded(mint,20); setPadding(dp(10),dp(5),dp(10),dp(5)) }
        m.addView(presenceDot,LinearLayout.LayoutParams(-2,-2))
        presence=text("Acquiring location…",21f,homeInk,true)
        m.addView(presence,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(22) })
        metrics=text("Distance: —    ·    Accuracy: —",14f,muted)
        m.addView(metrics,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(7) })
        m.addView(View(this).apply { setBackgroundColor(if(dark) 0x335fffff else 0xFFDDE5E2.toInt()) },LinearLayout.LayoutParams(-1,dp(1)).apply { topMargin=dp(30); bottomMargin=dp(9) })
        val footer=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL }
        footer.addView(homeIcon(R.drawable.ic_signal),LinearLayout.LayoutParams(dp(19),dp(19)))
        updated=text("No fresh location yet",12f,muted)
        footer.addView(updated,LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(7) }); m.addView(footer)
        card.addView(m,FrameLayout.LayoutParams(-1,-2)); body.addView(card,LinearLayout.LayoutParams(-1,-2))
        val actions=LinearLayout(this).apply { isBaselineAligned=false }
        fun actionCard(title: String, icon: Int, click: ()->Unit): LinearLayout {
            val p=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; background=homeCard(); elevation=dp(2).toFloat(); minimumHeight=dp(164); setPadding(dp(17),dp(18),dp(14),dp(16)); foreground=ripple(22); isClickable=true; isFocusable=true; setOnClickListener { click() } }
            p.addView(homeIcon(icon),LinearLayout.LayoutParams(dp(36),dp(36)))
            val line=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL }
            line.addView(text(title,17f,homeInk,true),LinearLayout.LayoutParams(0,-2,1f)); line.addView(homeIcon(R.drawable.ic_chevron,muted),LinearLayout.LayoutParams(dp(17),dp(17)))
            p.addView(line,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(14) }); return p
        }
        val wa=actionCard("WhatsApp\nConnection",R.drawable.ic_whatsapp) { show("WhatsApp settings") }
        access=text("Checking…",12f,green,true).apply { setPadding(dp(9),dp(5),dp(9),dp(5)); background=rounded(mint,20) }
        wa.addView(access,LinearLayout.LayoutParams(-2,-2).apply { topMargin=dp(12) })
        val manual=actionCard("Manual\nAttendance",R.drawable.ic_send) { newManual() }
        manual.addView(text("Send using current IST time",13f,muted),LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(8) })
        actions.addView(wa,LinearLayout.LayoutParams(0,dp(180),1f).apply { rightMargin=dp(6) }); actions.addView(manual,LinearLayout.LayoutParams(0,dp(180),1f).apply { leftMargin=dp(6) })
        body.addView(actions,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(26) })
    }
    private lateinit var recordsPanel: LinearLayout
    private var recordSignature=""
    private var expandedRecords=false
    private var recordPage=0
    private lateinit var reviewPanel: LinearLayout
    private fun attendanceDashboard() {
        add(body,text("Today's Attendance",26f,green,true))
        add(body,text(Rule.now().format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy",Locale.ENGLISH)),15f,muted))
        val p=panel("")
        p.removeAllViews()
        p.background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(surface,mint)).apply { cornerRadius=dp(appearanceRadius(22)).toFloat() }
        val row=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL }
        val art=FrameLayout(this).apply { background=HomeArt(true) }
        art.addView(homeIcon(R.drawable.ic_location),FrameLayout.LayoutParams(dp(38),dp(38),android.view.Gravity.CENTER))
        row.addView(art,LinearLayout.LayoutParams(dp(100),dp(100)))
        val col=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(12),0,0,0) }
        presenceDot=text("Location status",13f,muted); col.addView(presenceDot)
        presence=text("Acquiring location…",18f,homeInk,true); col.addView(presence)
        metrics=text("Accuracy: —",13f,green,true).apply { background=rounded(mint,20); setPadding(dp(8),dp(5),dp(8),dp(5)) }; add(col,metrics)
        updated=text("",11f,muted); add(col,updated)
        row.addView(col,LinearLayout.LayoutParams(0,-2,1f)); add(p,row)
        copyButton=button(p,"Send Attendance") { newManual() }
        actionsButton=button(p,"More Actions") { attendanceMenu() }.apply { backgroundTintList=android.content.res.ColorStateList.valueOf(surface); setTextColor(homeInk); (this as com.google.android.material.button.MaterialButton).strokeWidth=dp(1); (this as com.google.android.material.button.MaterialButton).strokeColor=android.content.res.ColorStateList.valueOf(green) }
        reviewPanel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; visibility=View.GONE }; add(p,reviewPanel)
        recordsPanel=panel("Attendance Records")
        recordSignature=""; renderRecords()
    }
    private data class DisplayRecord(val at:String,val kind:String,val state:String,val detail:String)
    private fun records()=(Store.history(this).map { DisplayRecord(it.at,"Automatic",it.state,"${it.message}\n${it.group}\n${it.detail}") } + Store.manualHistory(this).map { DisplayRecord(it.at,"Manual",it.state,"${it.message}\n${it.group}\n${it.location}") }).sortedByDescending { it.at }
    private fun renderRecords() {
        val all=records(); val signature="$expandedRecords:$recordPage:"+all.toString(); if(signature==recordSignature) return; recordSignature=signature
        recordsPanel.removeAllViews()
        val head=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL }
        head.addView(homeIcon(R.drawable.ic_history),LinearLayout.LayoutParams(dp(24),dp(24)))
        head.addView(text("Attendance Records",17f,homeInk,true),LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(6) })
        head.addView(text(if(expandedRecords) "Show less" else "View All ›",13f,green,true).apply { setOnClickListener { expandedRecords=!expandedRecords; recordPage=0; renderRecords() } }); recordsPanel.addView(head)
        if(all.isEmpty()) add(recordsPanel,text("No attendance records",14f,muted))
        val pages=maxOf(1,(all.size+9)/10); recordPage=recordPage.coerceIn(0,pages-1)
        (if(expandedRecords) all.drop(recordPage*10).take(10) else all.take(5)).forEach { r ->
            add(recordsPanel,View(this).apply { setBackgroundColor(tile) }); recordsPanel.getChildAt(recordsPanel.childCount-1).layoutParams.height=dp(1)
            val ok=r.state in setOf(Store.ACCEPTED,Store.USER_SENT,"USER_CONFIRMED")
            val row=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL; minimumHeight=dp(52); setOnClickListener { recordDetails(r) } }
            row.addView(homeIcon(R.drawable.ic_location,if(ok) green else muted).apply { background=rounded(if(ok) mint else tile,10); setPadding(dp(8),dp(8),dp(8),dp(8)) },LinearLayout.LayoutParams(dp(38),dp(38)))
            val col=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(8),0,dp(4),0) }; col.addView(text(r.kind,14f,homeInk,true)); col.addView(text(runCatching { java.time.ZonedDateTime.parse(r.at).withZoneSameInstant(Rule.ZONE).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy · hh:mm a",Locale.ENGLISH)) }.getOrDefault(r.at),11f,muted)); row.addView(col,LinearLayout.LayoutParams(0,-2,1f))
            row.addView(text(r.state.lowercase().replace('_',' ').replaceFirstChar { it.uppercase() },10f,if(ok) green else muted,true).apply { background=rounded(if(ok) mint else tile,20); setPadding(dp(6),dp(4),dp(6),dp(4)) }); row.addView(homeIcon(R.drawable.ic_chevron,muted),LinearLayout.LayoutParams(dp(16),dp(16))); add(recordsPanel,row)
        }
        if(expandedRecords) {
            val nav=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL }
            nav.addView(text("‹ Previous",13f,green,true).apply { isEnabled=recordPage>0; alpha=if(isEnabled) 1f else .4f; setOnClickListener { if(recordPage>0) { recordPage--; renderRecords() } } })
            nav.addView(text("${recordPage+1} / $pages",12f,muted).apply { gravity=android.view.Gravity.CENTER },LinearLayout.LayoutParams(0,-2,1f))
            nav.addView(text("Next ›",13f,green,true).apply { isEnabled=recordPage+1<pages; alpha=if(isEnabled) 1f else .4f; setOnClickListener { if(recordPage+1<pages) { recordPage++; renderRecords() } } }); add(recordsPanel,nav)
        }
    }
    private fun recordDetails(r:DisplayRecord) { AlertDialog.Builder(this).setTitle(r.kind+" attendance").setMessage("${r.at}\n${r.state}\n${r.detail}").setPositiveButton("Close",null).show() }
    private fun workplaceLocations() {
        val p=panel("Additional workplace locations")
        val list=Store.extraLocations(this)
        list.forEachIndexed { i,w ->
            button(p,"${w.name} · ${w.radius.toInt()} m") { editWorkplace(i,w) }
        }
        button(p,"Add workplace location") { editWorkplace(-1,null) }
    }
    private fun editWorkplace(index:Int,w:Store.Workplace?, imported:Pair<Double,Double>?=null) {
        val form=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(18),dp(8),dp(18),dp(8)) }
        val name=edit(form,"Name",w?.name ?: ""); val latitude=edit(form,"Latitude",imported?.first?.toString() ?: w?.lat?.toString() ?: ""); val longitude=edit(form,"Longitude",imported?.second?.toString() ?: w?.lon?.toString() ?: ""); val radius=edit(form,"Radius (m)",w?.radius?.toString() ?: "100")
        button(form,"Use current location") { captureExtra { fix -> latitude.setText(fix.latitude.toString()); longitude.setText(fix.longitude.toString()) } }
        button(form,"Paste location link") {
            val clip=getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            importCoordinates(clip) { xy -> latitude.setText(xy.first.toString()); longitude.setText(xy.second.toString()) }
        }
        val enabled=CheckBox(this).apply { text="Enabled"; isChecked=w?.enabled ?: true }; form.addView(enabled)
        val dialog=AlertDialog.Builder(this).setTitle("Workplace location").setView(ScrollView(this).apply { addView(form) }).setNegativeButton("Cancel",null).setPositiveButton("Save",null).apply { if(index>=0) setNeutralButton("Remove") { _,_ -> Store.saveExtra(this@MainActivity,Store.extraLocations(this@MainActivity).filterIndexed { i,_ -> i!=index }); show("Workplace locations") } }.create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val x=latitude.text.toString().toDoubleOrNull(); val y=longitude.text.toString().toDoubleOrNull(); val r=radius.text.toString().toDoubleOrNull()
            if(name.text.isBlank() || x==null || y==null || r==null || x !in -90.0..90.0 || y !in -180.0..180.0 || r !in 10.0..10000.0) { toast("Enter valid name, coordinates and radius"); return@setOnClickListener }
            val items=Store.extraLocations(this).toMutableList(); val item=Store.Workplace(name.text.toString(),x,y,r,enabled.isChecked); if(index<0) items.add(item) else items[index]=item
            if(Store.saveExtra(this,items)) { dialog.dismiss(); show("Workplace locations") } else toast("Save failed")
        } }; dialog.show()
    }
    private var pendingCapture: ((Location)->Unit)?=null
    private fun captureExtra(result:(Location)->Unit) {
        if(!fine()) { pendingCapture=result; askLocation(12); return }
        cancelPin?.invoke()
        var best:Location?=null; var done=false
        val dialog=ProgressDialog(this).apply { setMessage("Finding your location…"); setCancelable(true) }
        lateinit var engine:HybridLocation; lateinit var timeout:Runnable
        fun finish(use:Boolean) {
            if(done) return
            done=true; handler.removeCallbacks(timeout); engine.stop(); cancelPin=null; dialog.dismiss()
            if(!use || isDestroyed) return
            val fix=best?.takeIf { HybridLocation.valid(it,30_000L) && it.accuracy<=100f }
            if(fix==null) { toast("No usable location. Try again outdoors."); return }
            AlertDialog.Builder(this).setTitle("Use current location?").setMessage("Accuracy: ±${fix.accuracy.toInt()} m. Verify before saving.").setNegativeButton("Cancel",null).setPositiveButton("Use location") { _,_ -> result(fix) }.show()
        }
        engine=HybridLocation(this) { fix -> if(!done) { if(best==null || !HybridLocation.valid(best!!) || fix.accuracy<best!!.accuracy) best=fix; if(best!!.accuracy<=25f) finish(true) } }
        timeout=Runnable { finish(true) }; cancelPin={ finish(false) }; dialog.setOnCancelListener { finish(false) }; dialog.show()
        if(engine.start(1000L,true)) handler.postDelayed(timeout,30_000L) else finish(true)
    }
    private fun importCoordinates(raw:String, result:(Pair<Double,Double>)->Unit) {
        val decoded=Uri.decode(raw)
        val pair=LocationImport.parse(decoded)
        if(pair!=null) result(pair) else toast("No coordinates found. Open short links in Maps and share a coordinate link or copy latitude, longitude.")
    }
    private fun handleLocationIntent(i:Intent?) {
        val raw=when(i?.action) { Intent.ACTION_VIEW -> i.dataString; Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT); else -> null } ?: return
        importCoordinates(raw) { xy -> show("Workplace locations"); editWorkplace(-1,null,xy) }
    }
    override fun onNewIntent(intent:Intent) { super.onNewIntent(intent); setIntent(intent); handleLocationIntent(intent) }
    private inner class HomeArt(private val radar:Boolean): android.graphics.drawable.Drawable() {
        private val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun draw(c:android.graphics.Canvas) {
            val w=bounds.width().toFloat(); val h=bounds.height().toFloat(); if(w<=0 || h<=0) return
            c.save(); c.translate(bounds.left.toFloat(),bounds.top.toFloat())
            if(radar) {
                paint.shader=android.graphics.LinearGradient(0f,0f,w,h,if(dark) 0xFF202B28.toInt() else Color.WHITE,if(dark) 0xFF29463D.toInt() else 0xFFE0EEE8.toInt(),android.graphics.Shader.TileMode.CLAMP); c.drawRect(0f,0f,w,h,paint); paint.shader=null
                val x=w*.83f; val y=h*.47f; val r=w*.115f
                for(i in 3 downTo 1) { paint.color=if(dark) 0x123FC99A else 0x1160B99A; c.drawCircle(x,y,r*i/1.5f,paint) }
                paint.color=Color.WHITE; c.drawCircle(x,y,dp(9).toFloat(),paint); paint.color=0xFF16805D.toInt(); c.drawCircle(x,y,dp(6).toFloat(),paint)
                paint.color=0x88FFFFFF.toInt(); paint.style=android.graphics.Paint.Style.STROKE; paint.strokeWidth=dp(2).toFloat(); val path=android.graphics.Path().apply { moveTo(w*.64f,0f); cubicTo(w*.65f,h*.4f,w*.91f,h*.18f,w*.88f,0f); moveTo(w*.73f,h*.8f); cubicTo(w*.57f,h*.35f,w*.95f,h*.3f,w,h*.14f) }; c.drawPath(path,paint); paint.style=android.graphics.Paint.Style.FILL
            } else {
                paint.color=if(dark) 0x122D9978 else 0xFFE8F2EE.toInt(); val path=android.graphics.Path().apply { moveTo(0f,h*.91f); cubicTo(w*.2f,h*.76f,w*.35f,h*.93f,w*.55f,h*.85f); cubicTo(w*.76f,h*.73f,w*.9f,h*.77f,w,h*.79f); lineTo(w,h); lineTo(0f,h); close() }; c.drawPath(path,paint)
            }; c.restore()
        }
        override fun setAlpha(alpha:Int) { paint.alpha=alpha }
        override fun setColorFilter(filter:android.graphics.ColorFilter?) { paint.colorFilter=filter }
        override fun getOpacity()=android.graphics.PixelFormat.TRANSLUCENT
    }
    private fun save(cfg: Store.Config, d: Destination? = null) { if(Store.saveConfig(this,cfg,d)) { if(Store.enabled(this) && Store.destination(this)!=null) { WindowAlarm.schedule(this,true); if(fine()) startMonitoring() }; toast("Settings saved"); show("Settings") } else toast("Save failed") }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("page",page); super.onSaveInstanceState(outState) }
    override fun onBackPressed() { if(page=="Home") super.onBackPressed() else show(if(page in listOf("Settings","Today's Attendance")) "Home" else "Settings") }
    private fun mapPicker() {
        val d=entered() ?: return
        org.osmdroid.config.Configuration.getInstance().apply { userAgentValue=packageName; osmdroidBasePath=java.io.File(cacheDir,"maps"); osmdroidTileCache=java.io.File(osmdroidBasePath,"tiles") }; val map=org.osmdroid.views.MapView(this)
        map.setTileSource(org.osmdroid.tileprovider.tilesource.TileSourceFactory.MAPNIK); map.setMultiTouchControls(true); map.controller.setZoom(17.0); map.controller.setCenter(org.osmdroid.util.GeoPoint(d.lat,d.lon))
        val marker=org.osmdroid.views.overlay.Marker(map); marker.position=org.osmdroid.util.GeoPoint(d.lat,d.lon); marker.setAnchor(0.5f,1f); map.overlays.add(marker)
        map.overlays.add(org.osmdroid.views.overlay.MapEventsOverlay(object: org.osmdroid.events.MapEventsReceiver { override fun singleTapConfirmedHelper(p: org.osmdroid.util.GeoPoint): Boolean { marker.position=p; map.invalidate(); return true }; override fun longPressHelper(p: org.osmdroid.util.GeoPoint)=singleTapConfirmedHelper(p) }))
        val layout=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; addView(text("Tap map to choose pin · © OpenStreetMap contributors",12f)); addView(map,LinearLayout.LayoutParams(-1,dp(360))) }
        val dialog=AlertDialog.Builder(this).setTitle("Select office location").setView(layout).setNegativeButton("Cancel",null).setPositiveButton("Use pin") { _,_ -> lat.setText(marker.position.latitude.toString()); lon.setText(marker.position.longitude.toString()) }.create(); dialog.setOnDismissListener { map.onPause(); map.onDetach() }; map.onResume(); dialog.show()
    }
    override fun onResume() { super.onResume(); BackgroundSender.check(this); resumed=true; handler.removeCallbacks(update); handler.post(update); startPresence() }
    override fun onPause() { resumed=false; cancelPin?.invoke(); stopPresence(); handler.removeCallbacks(update); super.onPause() }
    override fun onDestroy() { cancelPin?.invoke(); stopPresence(); pulse?.cancel(); executor.shutdownNow(); super.onDestroy() }
    private fun refresh() {
        val d=Store.destination(this)
        if(page=="Monitoring settings") status.text=if(!Store.enabled(this)) "Disabled" else if(d==null) "Confirm office coordinates in Settings" else Store.status(this)
        if(page=="WhatsApp settings") access.text=if(BackgroundSender.isEnabled(this)) "WhatsApp linked" else "WhatsApp not linked"
        val a=Store.today(this)
        if(page=="Home") { val linked=BackgroundSender.isEnabled(this); access.text=if(linked) "✓ Linked" else "Not linked"; access.setTextColor(if(linked) green else muted); access.background=rounded(if(linked) mint else tile,20) }
        if(page=="Today's Attendance") {
            copyButton.isEnabled=true
            actionsButton.isEnabled=true
            renderRecords()
        }
    }
    private fun toast(s: String) = Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    private fun entered(): Destination? {
        val a=lat.text.toString().trim().toDoubleOrNull(); val b=lon.text.toString().trim().toDoubleOrNull()
        if (a==null || b==null || !a.isFinite() || !b.isFinite() || a !in -90.0..90.0 || b !in -180.0..180.0) { toast("Enter valid latitude and longitude"); return null }
        return Destination(a,b)
    }
    private fun fine() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
    private fun askLocation(code: Int) { requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION),code) }
    private fun startMonitoring() {
        if (!Store.enabled(this)) { toast("Enable attendance automation first"); return }
        if (Store.destination(this)==null) { toast("Confirm and save office coordinates first"); return }
        if (!fine()) { askLocation(10); return }
        try { startForegroundService(Intent(this,MonitorService::class.java)); toast("Monitoring started") } catch (e: Exception) { toast("Unable to start: ${e.javaClass.simpleName}") }
    }
    private fun backgroundPermission() {
        if (!fine()) { askLocation(10); return }
        if (checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)==PackageManager.PERMISSION_GRANTED) { toast("Background location already allowed"); return }
        if (Build.VERSION.SDK_INT==29) requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),13)
        else AlertDialog.Builder(this).setTitle("Allow all the time").setMessage("In App info → Permissions → Location, choose Allow all the time and keep precise location enabled. This is used to restore monitoring after reboot.").setPositiveButton("App settings") { _,_ -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName"))) }.setNegativeButton("Cancel",null).show()
    }
    private fun lookup() {
        if (!Geocoder.isPresent()) { toast("No geocoder on this phone. Enter coordinates manually."); return }
        val query=addressField.text.toString()
        toast("Looking up office address…")
        executor.execute {
            val result=try { @Suppress("DEPRECATION") Geocoder(this,Locale.ENGLISH).getFromLocationName(query,1)?.firstOrNull() } catch (_: Exception) { null }
            runOnUiThread { if (isDestroyed || page!="Office configuration") return@runOnUiThread; if (result==null || !result.hasLatitude() || !result.hasLongitude()) toast("Address not resolved. Enter coordinates or use GPS at the office.") else { lat.setText(result.latitude.toString()); lon.setText(result.longitude.toString()); toast("Candidate pin found. Verify it before saving.") } }
        }
    }
    private fun currentPin() {
        if (!fine()) { askLocation(11); return }
        cancelPin?.invoke()
        val dialog = ProgressDialog(this).apply { setMessage("Finding your location…"); setCancelable(true) }
        var best: Location? = null
        var finished = false
        lateinit var engine: HybridLocation
        lateinit var timeout: Runnable
        fun applyPin(fix: Location) {
            if (isDestroyed || !resumed || page != "Office configuration") return
            lat.setText(fix.latitude.toString()); lon.setText(fix.longitude.toString())
            toast("Location ±${fix.accuracy.toInt()} m. Verify and save.")
        }
        fun finish(showResult: Boolean) {
            if (finished) return
            finished = true; handler.removeCallbacks(timeout); engine.stop(); cancelPin = null; dialog.dismiss()
            if (!showResult || isDestroyed || !resumed || page != "Office configuration") return
            val fix = best?.takeIf { HybridLocation.valid(it, 30_000L) && it.accuracy <= 100f }
            if (fix == null) {
                AlertDialog.Builder(this).setTitle("Location unavailable")
                    .setMessage("No recent usable fix. Enable Google Location Accuracy or choose a pin manually.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Retry") { _, _ -> currentPin() }.show()
            } else if (fix.accuracy <= 25f) applyPin(fix)
            else AlertDialog.Builder(this).setTitle("Approximate location found")
                .setMessage("Accuracy ±${fix.accuracy.toInt()} m (${fix.provider}). Verify the pin before saving.")
                .setNegativeButton("Cancel", null).setNeutralButton("Retry") { _, _ -> currentPin() }
                .setPositiveButton("Use location") { _, _ ->
                    if (HybridLocation.valid(fix, 30_000L)) applyPin(fix) else toast("Location expired. Retry or choose a pin.")
                }.show()
        }
        engine = HybridLocation(this) { fix ->
            if (!finished) {
                if (best == null || !HybridLocation.valid(best!!) || fix.accuracy <= best!!.accuracy) best = fix
                dialog.setMessage("Finding your location…\nAccuracy: ±${best!!.accuracy.toInt()} m\nProvider: ${best!!.provider}")
                if (best!!.accuracy <= 25f) finish(true)
            }
        }
        timeout = Runnable { finish(true) }
        cancelPin = { finish(false) }
        dialog.setOnCancelListener { finish(false) }; dialog.setOnDismissListener { finish(false) }
        dialog.show()
        if (engine.start(1000L, cached = true)) handler.postDelayed(timeout, 30_000L) else finish(true)
    }
    private fun attendanceMenu() {
        val a=Store.today(this)
        val menu=PopupMenu(this,actionsButton)
        menu.menu.add("Review manual sends").setOnMenuItemClickListener { reviewManual(); true }
        if(a==null) { menu.show(); return }
        menu.menu.add("View details").setOnMenuItemClickListener { AlertDialog.Builder(this).setTitle("Attendance details").setMessage("${a.at}\n${a.group}\n${a.message}\n${a.state}\n${a.detail}").setPositiveButton("Close",null).show(); true }
        if(a.state in setOf(Store.MANUAL,Store.ATTEMPT,Store.CLICKED)) menu.menu.add("Mark as sent manually").setOnMenuItemClickListener {
            AlertDialog.Builder(this).setTitle("Confirm manual send").setMessage("Have you sent this message to ${a.group}?").setNegativeButton("Cancel",null).setPositiveButton("Confirm") { _,_ -> Store.transition(this,a.day,setOf(Store.MANUAL,Store.ATTEMPT,Store.CLICKED),Store.USER_SENT,"User confirmed message sent"); refresh() }.show(); true
        }
        if(a.state==Store.PENDING) menu.menu.add("Cancel automatic send").setOnMenuItemClickListener {
            AlertDialog.Builder(this).setTitle("Cancel automatic send?").setMessage("Your recorded attendance will be retained.").setNegativeButton("Keep",null).setPositiveButton("Cancel send") { _,_ -> Store.transition(this,a.day,setOf(Store.PENDING),Store.CANCELLED,"User cancelled automatic send"); refresh() }.show(); true
        }
        if(a.state==Store.MANUAL) menu.menu.add("Retry automatic send").setOnMenuItemClickListener {
            AlertDialog.Builder(this).setTitle("Retry WhatsApp?").setMessage("Confirm the message has not already been sent to ${a.group}.").setNegativeButton("Cancel",null).setPositiveButton("Retry") { _,_ ->
                if(!Store.enabled(this) || !Store.auto(this) || !Store.config(this).eligible(Rule.now()) || !BackgroundSender.isEnabled(this) || a.group!=Store.config(this).group) toast("Retry unavailable. Check schedule, group, permissions and automation settings.")
                else if(Store.transition(this,a.day,setOf(Store.MANUAL),Store.PENDING,"User requested retry")) { toast("Retry queued"); BackgroundSender.pump(this) }
                refresh()
            }.show(); true
        }
        menu.show()
    }
    private fun newManual() {
        val cfg=Store.config(this)
        val t=Rule.now()
        renderPresence()
        val location=presence.text.toString()
        val duplicate=Store.today(this)!=null || Store.manualHistory(this).any { it.at.startsWith(t.toLocalDate().toString()) }
        val warning=buildString {
            if(location!="You're at the office") append("\n\nLocation warning: $location. This is not a verified office check-in.")
            if(duplicate) append("\n\nDuplicate warning: an attendance record or manual attempt already exists today. Check the group before sending.")
            if(Store.enabled(this@MainActivity) && cfg.eligible(t)) append("\n\nAutomatic attendance may also run during this window.")
        }
        AlertDialog.Builder(this).setTitle("Manual attendance")
            .setMessage("Group: ${cfg.group}\nMessage: ${Rule.message(t,cfg.template)}\n\nGeoNotify will queue a background send. No WhatsApp screen will open.$warning")
            .setNegativeButton("Cancel",null).setPositiveButton("Send now") { _,_ ->
                val record=Store.recordManual(this,t,cfg,location)
                if(record==null) { toast("Could not save manual attempt"); return@setPositiveButton }
                if (BackgroundSender.isEnabled(this)) {
                    if (Store.sendTransition(this,record.id,setOf("PREPARED"),Store.PENDING,"User requested automatic manual send")) { toast("WhatsApp send queued"); BackgroundSender.pump(this) }
                    refresh(); return@setPositiveButton
                }
                Store.manualState(this,record.id,Store.MANUAL); toast("Link WhatsApp in settings first")
                refresh()
            }.show()
    }
    private fun reviewManual() {
        reviewPanel.removeAllViews(); reviewPanel.visibility=View.VISIBLE
        add(reviewPanel,text("Review manual sends",16f,green,true))
        val records=Store.manualHistory(this).filter { it.state !in setOf("USER_CONFIRMED",Store.ACCEPTED,Store.PENDING,Store.ATTEMPT) }
        if(records.isEmpty()) add(reviewPanel,text("No unconfirmed manual sends",13f,muted))
        records.forEach { r ->
            add(reviewPanel,text("${r.at.take(16)} · ${r.state}",13f,ink,true))
            add(reviewPanel,text("${r.group} · ${r.message}",13f,muted))
            button(reviewPanel,"Review / mark as sent") {
                reviewPanel.removeAllViews()
                add(reviewPanel,text("Confirm only if you actually sent this message to ${r.group}: ${r.message}",14f,ink))
                button(reviewPanel,"Mark as sent") { Store.manualState(this,r.id,"USER_CONFIRMED"); refresh(); reviewManual() }
                button(reviewPanel,"Cancel") { reviewManual() }
            }
        }
        button(reviewPanel,"Close review") { reviewPanel.visibility=View.GONE }
    }
    private fun manual() {
        val a=Store.today(this) ?: return
        if (a.state in setOf(Store.PENDING,Store.CANCELLED)) Store.transition(this,a.day,setOf(a.state),Store.MANUAL,"User chose manual sending")
        val current=Store.today(this) ?: return
        if (current.state !in setOf(Store.MANUAL,Store.ATTEMPT,Store.CLICKED)) return
        val action={ getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Attendance",current.message)); val launch=packageManager.getLaunchIntentForPackage("com.whatsapp"); if (launch!=null) { toast("Paste into ${current.group}"); startActivity(launch) } else toast("Message copied; WhatsApp not installed"); Unit }
        if (current.state in setOf(Store.ATTEMPT,Store.CLICKED)) AlertDialog.Builder(this).setTitle("Check for duplicate messages").setMessage("A send may already have occurred. Check the group before pasting or sending again.").setNegativeButton("Cancel",null).setPositiveButton("Copy and open") { _,_ -> action() }.show() else action()
    }
    override fun onRequestPermissionsResult(requestCode: Int,permissions: Array<out String>,grantResults: IntArray) { super.onRequestPermissionsResult(requestCode,permissions,grantResults); if(requestCode==12) { val cb=pendingCapture; pendingCapture=null; if(fine() && cb!=null) captureExtra(cb) }; if (requestCode==10 && fine()) startMonitoring(); if (requestCode==11 && fine() && page=="Office configuration") currentPin(); refresh() }
}
