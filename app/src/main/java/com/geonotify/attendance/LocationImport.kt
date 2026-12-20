package com.geonotify.attendance
object LocationImport {
    fun parse(raw:String):Pair<Double,Double>? {
        val number="[+-]?\\d+(?:\\.\\d+)?"
        val coords="($number)\\s*,\\s*($number)"
        val patterns=listOf("(?:[?&](?:q|query|ll|destination)=|geo:|@)$coords", "^\\s*$coords\\s*$")
        for(pattern in patterns) for(m in Regex(pattern).findAll(raw)) {
            val a=m.groupValues[1].toDoubleOrNull() ?: continue
            val b=m.groupValues[2].toDoubleOrNull() ?: continue
            if(a in -90.0..90.0 && b in -180.0..180.0 && !(raw.startsWith("geo:0,0?") && a==0.0 && b==0.0)) return a to b
        }
        return null
    }
}
