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
        val office=panel("Location Points")
        val active=Store.activePoint(this)
        add(office,text(active?.name ?: "No location point selected",20f,ink,true)); add(office,text("${active?.radius?.toInt() ?: 0} m geofence · One active point",13f,muted))
        button(office,"Primary point settings") { show("Office configuration") }
        button(office,"Manage location points") { show("Location Points") }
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
        add(body,text("GeoNotify · Location Points update",12f,muted).apply { gravity=android.view.Gravity.CENTER })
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
        else if(screen=="Office configuration") {
            val h = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
            h.addView(ImageButton(this).apply { setImageResource(R.drawable.ic_back); setColorFilter(ink); background=ripple(); contentDescription="Back"; setOnClickListener { show("Settings") } }, LinearLayout.LayoutParams(dp(46), dp(52)))
            val titles=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; addView(text("Office Details",24f,ink,true)); addView(text("Add or update your office location",14f,muted)) }
            h.addView(titles,LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(10) })
            body.addView(h,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(23) })
        }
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
            "Location Points" -> workplaceLocations()
            "Notifications" -> { val p=group("Attendance notifications"); settingRow(p,"Notification settings",R.drawable.ic_bell) { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName)) }; if(Build.VERSION.SDK_INT>=33) button(p,"Allow notifications") { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),12) } }
            "Privacy and data" -> { val p=panel("Local data"); add(p,text("Office settings and attendance records are stored on this device. GPS is used for office presence and attendance validation. Map tiles and address lookup may use network services. WhatsApp sends through an embedded unofficial linked-device client.",15f,ink)); add(p,text("You can revoke location permissions in Android settings.",14f,muted)) }
            "About GeoNotify" -> { val p=panel("GeoNotify 5.1.0"); add(p,text("Location-based attendance · Native Android",15f)); add(p,text("WhatsApp automation is best effort and does not guarantee delivery.",14f,muted)) }
            "Monitoring settings" -> {
        val monitor = panel("Monitoring")
        status=text("Loading…",15f); add(monitor,status)
        monitorSwitch=com.google.android.material.materialswitch.MaterialSwitch(this).apply { text="Attendance automation enabled"; isChecked=Store.enabled(this@MainActivity); setTextColor(ink); setOnCheckedChangeListener { _,checked -> Store.setEnabled(this@MainActivity,checked); if (!checked) { stopService(Intent(this@MainActivity,MonitorService::class.java)); WindowAlarm.cancel(this@MainActivity); Store.today(this@MainActivity)?.let { Store.transition(this@MainActivity,it.day,setOf(Store.PENDING),Store.CANCELLED,"Automation disabled by user") } } else startMonitoring(); refresh() } }; add(monitor,monitorSwitch)
        button(monitor,"Start / resume monitoring") { startMonitoring() }
        add(monitor,text("${Store.config(this).summary()} · ${Store.activePoint(this)?.radius?.toInt() ?: 0} m radius\nOne IN and one OUT per day",14f,muted))
            }
            "Permissions" -> permissionsPage()
            "Office configuration" -> officeDetailsPage(cfg)
            "Attendance schedule" -> attendanceSchedulePage(cfg)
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
    /** Office Details layout. Uses the existing geocoding, GPS, map picker, and save logic. */
    private fun officeDetailsPage(cfg: Store.Config) {
        val border = if (dark) Color.rgb(58, 77, 70) else Color.rgb(217, 229, 223)
        val cardColor = if (dark) Color.rgb(19, 36, 31) else Color.WHITE
        val iconSurface = if (dark) Color.rgb(15, 66, 45) else Color.rgb(225, 244, 233)
        val iconTint = if (dark) Color.rgb(146, 240, 182) else Color.rgb(17, 114, 73)
        fun boxBg(radius: Int = 20) = GradientDrawable().apply {
            setColor(cardColor); cornerRadius=dp(radius).toFloat(); setStroke(dp(1),border)
        }
        fun symbol(iconId:Int):View = FrameLayout(this).apply {
            background=rounded(iconSurface,13)
            addView(homeIcon(iconId,iconTint),FrameLayout.LayoutParams(dp(29),dp(29),android.view.Gravity.CENTER))
        }
        fun editor(label:String,value:String,iconId:Int,numeric:Boolean=false):EditText {
            val row=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL; minimumHeight=dp(82); background=boxBg(); setPadding(dp(12),dp(10),dp(12),dp(10)) }
            row.addView(symbol(iconId),LinearLayout.LayoutParams(dp(49),dp(49)))
            val column=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
            column.addView(text(label,13f,muted))
            val entry=EditText(this).apply {
                setText(value); textSize=16f; setTextColor(ink); setHintTextColor(muted)
                background=null; setPadding(0,dp(2),0,0); minHeight=dp(35)
                setSingleLine(label!="Office Address")
                if(numeric) inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
                else inputType=android.text.InputType.TYPE_CLASS_TEXT or (if(label=="Office Address") android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE else android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
            }
            column.addView(entry,LinearLayout.LayoutParams(-1,-2))
            row.addView(column,LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(14) })
            body.addView(row,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(11) })
            return entry
        }
        val officeName=editor("Office Name",cfg.name,R.drawable.ic_office)
        addressField=editor("Office Address",cfg.address,R.drawable.ic_location)
        val d=Store.primaryLocation(this) ?: Destination(11.16091040942473,77.60765003370867)
        // Coordinates appear side by side, but remain fully editable by the user.
        val coordRow=LinearLayout(this).apply { isBaselineAligned=false; orientation=LinearLayout.HORIZONTAL }
        fun coord(label:String,value:String):EditText {
            val card=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL; background=boxBg(); setPadding(dp(9),dp(12),dp(9),dp(12)) }
            card.addView(symbol(R.drawable.ic_perm_location),LinearLayout.LayoutParams(dp(39),dp(43)))
            val column=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; addView(text(label,12f,muted)) }
            val v=EditText(this).apply { setText(value); setTextColor(ink); textSize=15f; setSingleLine(true); background=null; setPadding(0,0,0,0); inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED }
            column.addView(v,LinearLayout.LayoutParams(-1,-2))
            card.addView(column,LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(8) })
            coordRow.addView(card,LinearLayout.LayoutParams(0,-2,1f).apply { if(label=="Longitude") leftMargin=dp(10) })
            return v
        }
        lat=coord("Latitude",d.lat.toString()); lon=coord("Longitude",d.lon.toString())
        body.addView(coordRow,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(11) })
        val radius=editor("Radius (metres)",cfg.radius.toString(),R.drawable.ic_location,true)
        add(body,text("Allowed radius: 50–500 metres",12f,muted).apply { gravity=android.view.Gravity.END })
        val separator=View(this).apply { setBackgroundColor(border) }
        body.addView(separator,LinearLayout.LayoutParams(-1,dp(1)).apply { topMargin=dp(20); bottomMargin=dp(16) })
        add(body,text("Set Location",17f,ink,true))
        fun locationAction(title:String,sub:String,iconId:Int,action:()->Unit) {
            val card=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL; background=boxBg(18); setPadding(dp(13),dp(11),dp(12),dp(11)); minimumHeight=dp(72); isClickable=true; isFocusable=true; foreground=ripple(18); setOnClickListener { action() } }
            card.addView(symbol(iconId),LinearLayout.LayoutParams(dp(47),dp(47)))
            val column=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; addView(text(title,15f,ink,true)); addView(text(sub,12f,muted)) }
            card.addView(column,LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(13) })
            card.addView(homeIcon(R.drawable.ic_chevron,ink),LinearLayout.LayoutParams(dp(22),dp(22)))
            body.addView(card,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(12) })
        }
        locationAction("Find coordinates from address","Get latitude & longitude from the address",R.drawable.ic_perm_location) { lookup() }
        locationAction("Use current location","Fill with your current GPS location",R.drawable.ic_send) { currentPin() }
        locationAction("Choose pin on map","Select a location directly on the map",R.drawable.ic_location) { mapPicker() }
        val saveButton=com.google.android.material.button.MaterialButton(this).apply {
            text="✓  Confirm and Save Office"; isAllCaps=false; textSize=16f
            cornerRadius=dp(24); setTextColor(Color.WHITE)
            backgroundTintList=android.content.res.ColorStateList.valueOf(if(dark) Color.rgb(29, 123, 78) else green)
            minimumHeight=dp(55)
            setOnClickListener {
                val pin=entered(); val rad=radius.text.toString().trim().toDoubleOrNull()
                if(pin==null || rad==null || rad !in 50.0..500.0 || officeName.text.isBlank() || addressField.text.isBlank()) {
                    toast("Enter valid office details and a radius between 50 and 500 m")
                } else {
                    AlertDialog.Builder(this@MainActivity).setTitle("Confirm actual office pin")
                        .setMessage("${pin.lat}, ${pin.lon}\nRadius: ${rad.toInt()} m\n\nVerify this location before saving.")
                        .setNegativeButton("Cancel",null)
                        .setPositiveButton("Save") { _,_ -> save(cfg.copy(name=officeName.text.toString().trim(),address=addressField.text.toString().trim(),radius=rad),pin) }.show()
                }
            }
        }
        body.addView(saveButton,LinearLayout.LayoutParams(-1,dp(57)).apply { topMargin=dp(27); bottomMargin=dp(18) })
    }

    /** Reference-style permissions hub; permission actions remain Android-system controlled. */
    private fun permissionsPage() {
        add(body, text("Grant the required permissions for reliable attendance monitoring.", 15f, muted))
        val borderColor = if (dark) Color.rgb(48, 66, 59) else Color.rgb(225, 233, 229)
        val cardColor = if (dark) Color.rgb(16, 32, 28) else Color.WHITE
        val tileColor = if (dark) Color.rgb(30, 65, 49) else Color.rgb(232, 246, 238)
        val iconColor = if (dark) Color.rgb(140, 232, 176) else Color.rgb(15, 122, 74)

        fun permissionRow(title: String, subtitle: String, iconId: Int, action: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                minimumHeight = dp(100)
                setPadding(dp(15), dp(14), dp(15), dp(14))
                background = GradientDrawable().apply {
                    setColor(cardColor)
                    cornerRadius = dp(23).toFloat()
                    setStroke(dp(1), borderColor)
                }
                isClickable = true
                isFocusable = true
                foreground = ripple(23)
                setOnClickListener { action() }
                contentDescription = "$title. $subtitle"
            }
            val iconBox = FrameLayout(this).apply {
                background = rounded(tileColor, 15)
            }
            iconBox.addView(ImageView(this).apply {
                setImageResource(iconId)
                setColorFilter(iconColor)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, FrameLayout.LayoutParams(dp(31), dp(31), android.view.Gravity.CENTER))
            row.addView(iconBox, LinearLayout.LayoutParams(dp(56), dp(56)))
            val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            labels.addView(text(title, 16f, ink, true).apply { setSingleLine(false) })
            labels.addView(text(subtitle, 13f, muted).apply { setPadding(0, dp(4), 0, 0) })
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(15); rightMargin = dp(8) })
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_chevron)
                setColorFilter(if (dark) Color.rgb(171, 207, 190) else muted)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
            body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }

        permissionRow("Precise Location", "Allow precise location access to start monitoring", R.drawable.ic_perm_location) {
            if (!fine()) askLocation(10)
            else startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        permissionRow("Background Location", "Allow location access in the background for continuous monitoring", R.drawable.ic_perm_layers) {
            backgroundPermission()
        }
        permissionRow("Exact Alarms", "Allow exact alarms for timely attendance notifications", R.drawable.ic_perm_bell) {
            if (Build.VERSION.SDK_INT >= 31) {
                try { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) }
                catch (_: Exception) { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            } else toast("Exact alarm permission is not required on this Android version")
        }
        permissionRow("Battery Optimization", "Exclude the app from battery optimizations to keep monitoring active", R.drawable.ic_perm_battery) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    /** Attendance Schedule layout aligned to the supplied reference screenshot.
     * Views bind to the existing Config and save through Store.saveConfig().
     */
    private fun attendanceSchedulePage(cfg: Store.Config) {
        val pale = if (dark) Color.rgb(34, 58, 49) else Color.rgb(239, 247, 243)
        val deepGreen = if (dark) green else Color.rgb(0, 92, 52)
        fun card(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(17), dp(16), dp(17))
            background = rounded(surface, 22)
            elevation = dp(1).toFloat()
            body.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
        }
        fun horizontal(parent: LinearLayout): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            parent.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        fun image(res: Int, size: Int = 23): ImageView = ImageView(this).apply {
            setImageResource(res)
            setColorFilter(deepGreen)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        }
        fun section(parent: LinearLayout, title: String, icon: Int) {
            val header = horizontal(parent)
            header.setPadding(dp(12), dp(11), dp(12), dp(11))
            header.background = rounded(pale, 16)
            header.addView(image(icon))
            header.addView(text(title, 17f, ink, true), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(12) })
        }
        fun timeCard(parent: LinearLayout, label: String, initial: java.time.LocalTime): () -> java.time.LocalTime {
            var picked = initial
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(8), dp(12))
                background = GradientDrawable().apply {
                    setColor(surface); cornerRadius = dp(18).toFloat()
                    setStroke(dp(1), if (dark) Color.rgb(65, 79, 72) else Color.rgb(228, 232, 229))
                }
                isClickable = true
                isFocusable = true
            }
            val title = text(label, 13f, muted)
            box.addView(title)
            val content = horizontal(box)
            content.addView(image(R.drawable.ic_history, 21))
            val value = text(Store.formatTime(picked), 19f, deepGreen, true)
            content.addView(value, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(9) })
            box.setOnClickListener {
                android.app.TimePickerDialog(this, { _, hour, minute ->
                    picked = java.time.LocalTime.of(hour, minute)
                    value.text = Store.formatTime(picked)
                }, picked.hour, picked.minute, false).show()
            }
            parent.addView(box, LinearLayout.LayoutParams(0, -2, 1f))
            return { picked }
        }
        fun timeRow(parent: LinearLayout, begin: java.time.LocalTime, finish: java.time.LocalTime): Pair<() -> java.time.LocalTime, () -> java.time.LocalTime> {
            val row = horizontal(parent)
            val beginControl = timeCard(row, "Start Time", begin)
            // A small center gutter, keeping equal-width time cards on narrow devices.
            row.addView(View(this), LinearLayout.LayoutParams(dp(10), dp(1)))
            val endControl = timeCard(row, "End Time", finish)
            return beginControl to endControl
        }

        // Header card: matches the compact icon-and-subtitle design.
        val intro = card()
        val introRow = horizontal(intro)
        val iconBox = LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER
            background = rounded(pale, 18)
            addView(image(R.drawable.ic_history, 30))
        }
        introRow.addView(iconBox, LinearLayout.LayoutParams(dp(62), dp(62)))
        val introText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        introText.addView(text("IN & OUT Schedule", 21f, deepGreen, true))
        introText.addView(text("Configure attendance time windows", 13f, muted))
        introRow.addView(introText, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(14) })

        val inCard = card()
        section(inCard, "IN (Check-In) Window", R.drawable.ic_sun)
        val inRow = timeRow(inCard, cfg.start, cfg.end)

        val outToggleCard = card()
        val outToggleRow = horizontal(outToggleCard)
        outToggleRow.addView(image(R.drawable.ic_send))
        val outLabels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        outLabels.addView(text("Automatically send OUT", 16f, ink, true))
        outLabels.addView(text("Send OUT when you leave the selected point", 12f, muted))
        outToggleRow.addView(outLabels, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(12) })
        val outSwitch = com.google.android.material.materialswitch.MaterialSwitch(this).apply {
            isChecked = cfg.autoOut
            contentDescription = "Automatically send OUT"
        }
        outToggleRow.addView(outSwitch)

        val outCard = card()
        section(outCard, "OUT (Check-Out) Window", R.drawable.ic_send)
        val outRow = timeRow(outCard, cfg.outStart, cfg.outEnd)
        fun updateOutEnabled() {
            outCard.alpha = if (outSwitch.isChecked) 1f else 0.56f
            // Keep time cards editable before enabling automatic OUT.
        }
        outSwitch.setOnCheckedChangeListener { _, _ -> updateOutEnabled() }
        updateOutEnabled()

        val notice = LinearLayout(this).apply {
            gravity = android.view.Gravity.TOP
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(15), dp(14), dp(15))
            background = rounded(pale, 18)
        }
        notice.addView(image(R.drawable.ic_info, 22))
        notice.addView(text("OUT requires a confirmed IN today, accurate GPS inside the selected point, then at least 30 seconds of confirmed departure beyond the geofence. No message is sent on GPS loss.", 13f, ink), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(12) })
        body.addView(notice, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })

        val daysCard = card()
        val daysTitle = horizontal(daysCard)
        daysTitle.addView(image(R.drawable.ic_history))
        daysTitle.addView(text("Working Days", 17f, ink, true), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(12) })
        // Compact equal-width day chips: 4 on the first row, 3 on the second.
        // Remove the platform checkbox drawable, which otherwise forces labels
        // like Mon/Wed/Thu to wrap on narrow phones.
        val checks = mutableMapOf<Int, CheckBox>()
        val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val daysContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        for (rowIndex in 0..1) {
            val daysRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            daysContainer.addView(daysRow, LinearLayout.LayoutParams(-1, -2).apply {
                if (rowIndex == 1) topMargin = dp(9)
            })
            for (columnIndex in 0..3) {
                val index = rowIndex * 4 + columnIndex
                if (index >= labels.size) {
                    daysRow.addView(View(this), LinearLayout.LayoutParams(0, dp(44), 1f))
                    continue
                }
                val day = index + 1
                val label = labels[index]
                val cb = CheckBox(this).apply {
                    buttonDrawable = null // Use the full chip width for its label.
                    textSize = 12f
                    isSingleLine = true
                    maxLines = 1
                    gravity = android.view.Gravity.CENTER
                    minWidth = 0
                    minimumWidth = 0
                    minHeight = dp(44)
                    minimumHeight = dp(44)
                    includeFontPadding = false
                    setPadding(dp(2), 0, dp(2), 0)
                    isChecked = day in cfg.days
                    fun updateChip() {
                        text = if (isChecked) "✓ $label" else "□ $label"
                        setTextColor(if (isChecked) Color.WHITE else ink)
                        background = rounded(if (isChecked) deepGreen else tile, 13)
                    }
                    updateChip()
                    setOnCheckedChangeListener { _, _ -> updateChip() }
                    contentDescription = "$label working day"
                }
                checks[day] = cb
                daysRow.addView(cb, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    leftMargin = dp(3)
                    rightMargin = dp(3)
                })
            }
        }
        daysCard.addView(daysContainer, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(18)
        })

        val actions = card()
        button(actions, "Save Attendance Schedule") {
            val inStart = inRow.first(); val inEnd = inRow.second()
            val outStart = outRow.first(); val outEnd = outRow.second()
            val selectedDays = checks.filterValues { it.isChecked }.keys
            if (!inStart.isBefore(inEnd) || !outStart.isBefore(outEnd) || selectedDays.isEmpty()) {
                toast("Choose valid same-day IN/OUT windows and at least one working day")
            } else {
                save(cfg.copy(start = inStart, end = inEnd, outStart = outStart, outEnd = outEnd,
                    autoOut = outSwitch.isChecked, days = selectedDays))
            }
        }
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
    private fun records()=(Store.history(this).map { DisplayRecord(it.at,"Automatic",it.state,"${it.message}\n${it.group}\n${it.detail}") } + Store.manualHistory(this).map { DisplayRecord(it.at,"Manual ${it.type} Time",it.state,"${it.message}\n${it.group}\n${it.location}") }).sortedByDescending { it.at }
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
        val activeId = Store.activePoint(this)?.id
        val points = Store.locationPoints(this)
        val edge = if (dark) Color.rgb(60, 82, 74) else Color.rgb(220, 231, 224)
        val activeBackground = if (dark) Color.rgb(27, 66, 51) else Color.rgb(230, 246, 236)
        val subdued = if (dark) Color.rgb(28, 42, 37) else Color.WHITE

        fun outline(fill: Int, borderColor: Int, radius: Int = 22): GradientDrawable =
            GradientDrawable().apply {
                setColor(fill)
                cornerRadius = dp(radius).toFloat()
                setStroke(dp(1), borderColor)
            }

        add(body, text("Manage your saved locations and select one for attendance monitoring.", 14f, ink).apply {
            setPadding(dp(3), dp(2), dp(3), dp(8))
        })

        val section = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(15), dp(14), dp(15))
            background = outline(surface, edge, 24)
        }
        body.addView(section, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); bottomMargin = dp(20) })
        val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        heading.addView(homeIcon(R.drawable.ic_location, green), LinearLayout.LayoutParams(dp(28), dp(28)))
        heading.addView(text("Saved Locations", 18f, ink, true), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(12) })
        heading.addView(text("${points.size} ${if (points.size == 1) "Point" else "Points"}", 12f, green, true).apply {
            background = rounded(if (dark) Color.rgb(43, 85, 67) else mint, 20)
            setPadding(dp(11), dp(6), dp(11), dp(6))
        })
        section.addView(heading, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        points.forEach { point ->
            val selected = point.id == activeId
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                minimumHeight = dp(78)
                setPadding(dp(12), dp(10), dp(9), dp(10))
                background = outline(if (selected) activeBackground else subdued, if (selected) green else edge, 18)
                isClickable = true
                isFocusable = true
                contentDescription = "${point.name}, radius ${point.radius.toInt()} metres${if (selected) ", active" else ""}"
                setOnClickListener {
                    if (!selected && Store.selectPoint(this@MainActivity, point.id)) {
                        MonitorService.wakeRunning()
                        if (Store.enabled(this@MainActivity) && fine()) startMonitoring()
                        show("Location Points")
                    }
                }
            }
            val radio = RadioButton(this).apply {
                isChecked = selected
                isClickable = false
                isFocusable = false
                buttonTintList = android.content.res.ColorStateList.valueOf(if (selected) green else muted)
                setPadding(0, 0, 0, 0)
            }
            row.addView(radio, LinearLayout.LayoutParams(dp(38), dp(44)))
            row.addView(View(this).apply { setBackgroundColor(if (selected) green else edge) }, LinearLayout.LayoutParams(dp(1), dp(42)).apply { marginEnd = dp(12) })
            val detail = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            detail.addView(text(point.name, 15f, ink, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            detail.addView(text("Radius: ${point.radius.toInt()} m", 12f, muted).apply { setPadding(0, dp(4), 0, 0) })
            row.addView(detail, LinearLayout.LayoutParams(0, -2, 1f))
            if (selected) {
                row.addView(text("✓ Active", 11f, if (dark) Color.WHITE else green, true).apply {
                    background = rounded(if (dark) Color.rgb(31, 113, 77) else mint, 18)
                    setPadding(dp(9), dp(7), dp(9), dp(7))
                }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(4) })
            }
            val more = TextView(this).apply {
                text = "⋮"
                textSize = 23f
                gravity = android.view.Gravity.CENTER
                setTextColor(ink)
                contentDescription = "Options for ${point.name}"
                isClickable = true
                isFocusable = true
                setOnClickListener { anchor ->
                    val popup = PopupMenu(this@MainActivity, anchor)
                    popup.menu.add("Edit point").setOnMenuItemClickListener {
                        if (point.id == "primary") show("Office configuration")
                        else {
                            val index = Store.extraLocations(this@MainActivity).indexOfFirst { it.id == point.id }
                            if (index >= 0) editWorkplace(index, point)
                        }
                        true
                    }
                    if (point.id != "primary") popup.menu.add("Delete point").setOnMenuItemClickListener {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Delete ${point.name}?")
                            .setMessage("This saved location point will be removed. Existing attendance records are preserved.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Delete") { _, _ ->
                                val existing = Store.extraLocations(this@MainActivity).toMutableList()
                                val removeAt = existing.indexOfFirst { it.id == point.id }
                                if (removeAt >= 0) {
                                    if (Store.activePointId(this@MainActivity) == point.id) Store.selectPoint(this@MainActivity, "primary")
                                    existing.removeAt(removeAt)
                                    if (Store.saveExtra(this@MainActivity, existing)) {
                                        MonitorService.wakeRunning()
                                        show("Location Points")
                                    } else toast("Unable to delete location point")
                                }
                            }.show()
                        true
                    }
                    popup.show()
                }
            }
            row.addView(more, LinearLayout.LayoutParams(dp(36), dp(48)).apply { marginStart = dp(4) })
            section.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }

        fun actionCard(label: String, sub: String, iconId: Int, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                minimumHeight = dp(75)
                setPadding(dp(18), dp(13), dp(15), dp(13))
                background = outline(surface, edge, 20)
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
            row.addView(homeIcon(iconId, green), LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(15) })
            val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            labels.addView(text(label, 15f, ink, true))
            labels.addView(text(sub, 12f, muted).apply { setPadding(0, dp(5), 0, 0) })
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(homeIcon(R.drawable.ic_chevron, ink), LinearLayout.LayoutParams(dp(21), dp(21)))
            body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        }
        actionCard("Add Location Point", "Create a new location with radius", R.drawable.ic_add_point) { editWorkplace(-1, null) }
        actionCard("Import Google Maps Link", "Add a location from a Google Maps link", R.drawable.ic_maps_link) { showLocationLinkInput() }
    }
    private fun showLocationLinkInput() {
        val f=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(12),dp(18),dp(12)) }
        val url=edit(f,"Paste Google Maps location URL","https://")
        AlertDialog.Builder(this).setTitle("Import Location Point")
            .setView(f).setNegativeButton("Cancel",null).setPositiveButton("Import") { _,_ ->
                importCoordinates(url.text.toString()) { xy -> show("Location Points");editWorkplace(-1,null,xy) }
            }.show()
    }
    private fun editWorkplace(index:Int,w:Store.Workplace?, imported:Pair<Double,Double>?=null) {
        val form=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(18),dp(8),dp(18),dp(8)) }
        val name=edit(form,"Point name",w?.name ?: "")
        val latitude=edit(form,"Latitude (filled automatically)",imported?.first?.toString() ?: w?.lat?.toString() ?: "")
        val longitude=edit(form,"Longitude (filled automatically)",imported?.second?.toString() ?: w?.lon?.toString() ?: "")
        val radius=edit(form,"Geofence radius (m)",w?.radius?.toString() ?: "100")
        button(form,"Use current GPS location") { captureExtra { fix -> latitude.setText(fix.latitude.toString()); longitude.setText(fix.longitude.toString()) } }
        button(form,"Paste Google Maps link") {
            val clip=getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            if(clip.isBlank()) { toast("Copy a Google Maps link first") }
            else importCoordinates(clip) { xy -> latitude.setText(xy.first.toString());longitude.setText(xy.second.toString()) }
        }
        val link=edit(form,"Or paste a Maps link here","")
        button(form,"Resolve link") {
            importCoordinates(link.text.toString()) { xy -> latitude.setText(xy.first.toString());longitude.setText(xy.second.toString()) }
        }
        val dialog=AlertDialog.Builder(this).setTitle("Location Point")
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton("Cancel",null).setPositiveButton("Save",null).apply {
                if(index>=0) setNeutralButton("Delete") { _,_ ->
                    val items=Store.extraLocations(this@MainActivity).toMutableList()
                    val old=items.getOrNull(index)
                    if(old!=null) {
                        if(Store.activePointId(this@MainActivity)==old.id) Store.selectPoint(this@MainActivity,"primary")
                        items.removeAt(index);Store.saveExtra(this@MainActivity,items)
                    }
                    MonitorService.wakeRunning();show("Location Points")
                }
            }.create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val x=latitude.text.toString().toDoubleOrNull()
            val y=longitude.text.toString().toDoubleOrNull()
            val r=radius.text.toString().toDoubleOrNull()
            if(name.text.isBlank() || x==null || y==null || r==null || !x.isFinite() || !y.isFinite() || !r.isFinite() || x !in -90.0..90.0 || y !in -180.0..180.0 || r !in 10.0..10000.0) {
                toast("Import or confirm a valid map point and radius");return@setOnClickListener
            }
            val items=Store.extraLocations(this).toMutableList()
            val id=w?.id?.takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString()
            val item=Store.Workplace(name.text.toString().trim(),x,y,r,true,id)
            if(index<0) items.add(item) else items[index]=item
            if(Store.saveExtra(this,items)) {
                dialog.dismiss()
                // A new point is saved but not automatically activated.
                MonitorService.wakeRunning()
                show("Location Points")
            } else toast("Could not save location point")
        } };dialog.show()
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
        val source=raw.trim()
        if(source.isBlank()) { toast("Paste a Google Maps URL or coordinates");return }
        val immediate=LocationImport.parse(source)
        if(immediate!=null) { result(immediate); return }
        toast("Resolving map location…")
        executor.execute {
            val pair=LocationImport.resolve(source)
            runOnUiThread {
                if(isDestroyed) return@runOnUiThread
                if(pair!=null) result(pair)
                else AlertDialog.Builder(this).setTitle("Cannot extract location")
                    .setMessage("This link did not expose a precise pin. Open it in Maps, select the location pin, and share a coordinate-containing link. No point was saved.")
                    .setPositiveButton("OK",null).show()
            }
        }
    }
    private fun handleLocationIntent(i:Intent?) {
        val raw=when(i?.action) { Intent.ACTION_VIEW -> i.dataString; Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT); else -> null } ?: return
        importCoordinates(raw) { xy -> show("Location Points"); editWorkplace(-1,null,xy) }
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
    // 12-hour clock picker displays AM/PM; LocalTime is stored internally without ambiguity.
    private fun timeChoice(p:LinearLayout,label:String,initial:java.time.LocalTime):()->java.time.LocalTime {
        var picked=initial
        val b=button(p,"$label: ${Store.formatTime(initial)}") { }
        b.setOnClickListener {
            android.app.TimePickerDialog(this,{ _,hour,minute ->
                picked=java.time.LocalTime.of(hour,minute)
                b.text="$label: ${Store.formatTime(picked)}"
            },picked.hour,picked.minute,false).show()
        }
        return { picked }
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
    override fun onResume() {
        super.onResume()
        BackgroundSender.check(this)
        resumed=true
        handler.removeCallbacks(update)
        handler.post(update)
        startPresence()
        ensureAttendanceMonitoring()
    }

    /** Recover monitoring whenever GeoNotify is opened, without duplicating attendance. */
    private fun ensureAttendanceMonitoring() {
        if (!Store.enabled(this) || Store.destination(this) == null || !fine()) return
        if (MonitorService.wakeRunning()) return
        try {
            startForegroundService(Intent(this, MonitorService::class.java))
            android.util.Log.i("GeoNotifyMonitor", "Monitoring startup requested from foreground")
        } catch (e: Exception) {
            val reason = "Monitoring startup failed: ${e.javaClass.simpleName}"
            Store.status(this, reason)
            android.util.Log.e("GeoNotifyMonitor", reason, e)
        }
    }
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
        // Test/manual mode: precisely two actions; no time-picker or unrelated controls.
        val chooser = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20),dp(12),dp(20),dp(16))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Manual attendance · Test mode")
            .setView(chooser)
            .create()
        button(chooser,"IN Time") { dialog.dismiss(); confirmManual("IN") }
        button(chooser,"OUT Time") { dialog.dismiss(); confirmManual("OUT") }
        dialog.show()
    }

    private fun confirmManual(type: String) {
        val cfg = Store.config(this)
        val t = Rule.now()
        renderPresence()
        val location = if (::presence.isInitialized) presence.text.toString() else "Location not verified"
        val existing = Store.manualHistory(this).filter {
            it.at.startsWith(t.toLocalDate().toString()) && it.type == type &&
            it.state in setOf(Store.PENDING,Store.ATTEMPT,Store.CLICKED,Store.ACCEPTED,"USER_CONFIRMED")
        }
        val automaticIn = type == "IN" && Store.today(this) != null
        val duplicate = existing.isNotEmpty() || automaticIn
        val msg = if (type == "OUT") Rule.message(t,"Out Time : {time}") else Rule.message(t,cfg.template)
        val warning = buildString {
            if (location != "You're at the office") append("\n\nLocation warning: $location. Manual attendance is not a verified office check-in.")
            if (duplicate) append("\n\nA $type Time attendance may already exist today. Check the WhatsApp group before sending again.")
            if (type == "IN" && Store.enabled(this@MainActivity) && cfg.eligible(t)) append("\n\nAutomatic IN attendance may also run during this window.")
        }
        AlertDialog.Builder(this)
            .setTitle(if(type=="IN") "Confirm IN Time" else "Confirm OUT Time")
            .setMessage("Group: ${cfg.group}\nMessage: $msg\n\nThis queues a background WhatsApp send. No WhatsApp screen will open.$warning")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Send now") { _,_ ->
                // Do not create another pending send for the same attendance type.
                if (duplicate) { toast("$type Time already recorded or pending; review attendance records"); return@setPositiveButton }
                val record=Store.recordManual(this,t,cfg,location,type)
                if(record==null) { toast("Could not save manual $type Time attempt"); return@setPositiveButton }
                if(BackgroundSender.isEnabled(this)) {
                    if(Store.sendTransition(this,record.id,setOf("PREPARED"),Store.PENDING,"User requested manual $type Time")) {
                        toast("$type Time queued for WhatsApp")
                        BackgroundSender.pump(this)
                    }
                } else {
                    Store.manualState(this,record.id,Store.MANUAL)
                    toast("Link WhatsApp in Settings first")
                }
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
