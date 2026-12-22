package com.geonotify.attendance

/** Only a confirmed inside -> sustained outside transition constitutes departure.
 * A fresh GPS fix must be provided by the caller; never interpret missing GPS as exit.
 */
class ExitGate(private val minOutsideMs: Long = 30_000L, private val hysteresisM: Double = 30.0) {
    private var armed = false
    private var outsideSince: Long? = null
    private var lastElapsed: Long = -1L
    fun reset() { armed=false; outsideSince=null; lastElapsed=-1L }
    fun accept(elapsedMs:Long, distanceM:Double, accuracyM:Double, radiusM:Double):Boolean {
        if(elapsedMs<=lastElapsed || !distanceM.isFinite() || !accuracyM.isFinite() ||
            accuracyM<=0.0 || accuracyM>Rule.MAX_ACCURACY || radiusM<=0) { outsideSince=null; return false }
        lastElapsed=elapsedMs
        if (distanceM+accuracyM<=radiusM) { armed=true; outsideSince=null; return false }
        if (!armed) return false
        // Require the uncertainty circle to be fully outside, plus margin to avoid GPS jitter.
        if (distanceM-accuracyM<=radiusM+hysteresisM) { outsideSince=null; return false }
        val first=outsideSince
        if (first==null || elapsedMs-first>180_000L) { outsideSince=elapsedMs; return false }
        if (elapsedMs-first<minOutsideMs) return false
        reset();return true
    }
    fun hasSeenInside():Boolean = armed
}
