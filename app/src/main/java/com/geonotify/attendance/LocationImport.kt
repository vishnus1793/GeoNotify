package com.geonotify.attendance

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** Parse map pins and follow only trusted Google Maps HTTPS redirects. Never interpret arbitrary numbers as a pin. */
object LocationImport {
    private const val NUMBER = "[+-]?\\d+(?:\\.\\d+)?"
    private fun pair(a:String,b:String):Pair<Double,Double>? {
        val x=a.toDoubleOrNull() ?: return null
        val y=b.toDoubleOrNull() ?: return null
        return if (x.isFinite() && y.isFinite() && x in -90.0..90.0 && y in -180.0..180.0) x to y else null
    }
    fun parse(raw:String):Pair<Double,Double>? {
        val decoded=runCatching { java.net.URLDecoder.decode(raw,"UTF-8") }.getOrDefault(raw)
        // geo:0,0?q=12.3,77.2 uses the q position rather than the placeholder zero.
        val patterns=listOf(
            Regex("!3d($NUMBER)!4d($NUMBER)"),
            Regex("[?&](?:q|query|ll|destination|center)=($NUMBER)\\s*,\\s*($NUMBER)"),
            Regex("@($NUMBER),($NUMBER)"),
            Regex("geo:($NUMBER),($NUMBER)"),
            Regex("^\\s*($NUMBER)\\s*,\\s*($NUMBER)\\s*$")
        )
        for(text in listOf(decoded,raw)) for(pattern in patterns) for(m in pattern.findAll(text)) {
            val found=pair(m.groupValues[1],m.groupValues[2]) ?: continue
            if(text.startsWith("geo:0,0?") && found.first==0.0 && found.second==0.0) continue
            return found
        }
        return null
    }
    private fun googleHost(host:String?):Boolean = when(host?.lowercase()) {
        "goo.gl","maps.app.goo.gl","maps.google.com","www.google.com","google.com","www.google.co.in","google.co.in" -> true
        else -> false
    }
    fun resolve(raw:String):Pair<Double,Double>? {
        parse(raw)?.let { return it }
        var uri=runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        if(uri.scheme!="https" || !googleHost(uri.host)) return null
        repeat(7) {
            val conn=runCatching { URL(uri.toASCIIString()).openConnection() as HttpURLConnection }.getOrNull() ?: return null
            try {
                conn.instanceFollowRedirects=false
                conn.connectTimeout=6000
                conn.readTimeout=6000
                conn.setRequestProperty("User-Agent","Mozilla/5.0 GeoNotify-LocationImport")
                conn.connect()
                val code=conn.responseCode
                if(code in 300..399) {
                    val header=conn.getHeaderField("Location") ?: return null
                    val next=runCatching { uri.resolve(header) }.getOrNull() ?: return null
                    if(next.scheme!="https" || !googleHost(next.host)) return null
                    uri=next
                    parse(uri.toASCIIString())?.let { return it }
                } else {
                    // Some Google short links resolve to an HTML page with an embedded canonical Maps URL.
                    if(code != 200 || (conn.contentLengthLong > 512_000L)) return null
                    val content=conn.inputStream.bufferedReader().use { it.readText().take(512_000) }
                    val unescaped=content.replace("&amp;","&").replace("\\u0026","&").replace("\\/","/")
                    return parse(unescaped)
                }
            } catch (_: Exception) { return null }
            finally { conn.disconnect() }
        }
        return null
    }
}
