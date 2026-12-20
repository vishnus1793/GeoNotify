import com.geonotify.attendance.*
import java.time.ZonedDateTime

fun main() {
    fun t(s: String) = ZonedDateTime.parse(s+"+05:30[Asia/Kolkata]")
    val monday=t("2026-12-21T08:30:00")
    check(Rule.eligible(monday)); check(!Rule.eligible(monday.minusSeconds(1)))
    check(Rule.eligible(monday.plusMinutes(59))); check(!Rule.eligible(monday.plusHours(1)))
    check(Rule.eligible(monday.plusDays(5))); check(!Rule.eligible(monday.plusDays(6)))
    check(Rule.message(monday.plusMinutes(32))=="In Time : 09:02 AM")
    check(Rule.inside(65.0,35.0)); check(!Rule.inside(66.0,35.0)); check(!Rule.inside(0.0,36.0)); check(!Rule.inside(Double.NaN,10.0))
    val g=PresenceGate()
    check(!g.accept(monday,1000,30.0,10.0,false)); check(!g.accept(monday.plusSeconds(1),2000,30.0,10.0,false)); check(g.accept(monday.plusSeconds(5),6000,30.0,10.0,false))
    check(!g.accept(monday,10000,30.0,10.0,true)); check(!g.accept(monday,11000,30.0,10.0,false)); check(!g.accept(monday,17000,95.0,10.0,false)); check(!g.accept(monday,18000,30.0,10.0,false)); check(!g.accept(monday,65000,30.0,10.0,false))
    check(PresenceDisplay.classify(24.0,8.0,100.0)==PresenceDisplay.State.INSIDE)
    check(PresenceDisplay.classify(120.0,8.0,100.0)==PresenceDisplay.State.OUTSIDE)
    check(PresenceDisplay.classify(98.0,8.0,100.0)==PresenceDisplay.State.UNCERTAIN)
    check(PresenceDisplay.classify(10.0,40.0,100.0)==PresenceDisplay.State.WEAK)
    check(PresenceDisplay.classify(10.0,Double.NaN,100.0)==PresenceDisplay.State.WEAK)
    check(!Rule.eligible(monday.plusHours(10)))
    println("All rule tests passed")
}
