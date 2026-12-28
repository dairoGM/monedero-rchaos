package com.rchaos.monedero.ui

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Dates {
    private val es = Locale("es")
    private fun at(ms: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
    private fun f(p: String) = DateTimeFormatter.ofPattern(p, es)

    fun time(ms: Long) = at(ms).let { "%d:%02d\u00A0%s".format(if (it.hour % 12 == 0) 12 else it.hour % 12, it.minute, if (it.hour < 12) "a.\u00A0m." else "p.\u00A0m.") }
    fun startOfToday(): Long = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    fun today(): String = LocalDate.now().format(f("EEEE, d 'de' MMMM")).replaceFirstChar { it.uppercase() }
    private fun short(d: LocalDate) = d.format(f("d MMM")).replace(".", "")
    fun day(ms: Long): String {
        val d = at(ms).toLocalDate(); val now = LocalDate.now()
        return when (d) {
            now -> "Hoy"; now.minusDays(1) -> "Ayer"
            else -> d.format(f(if (d.year == now.year) "d 'de' MMMM" else "d 'de' MMMM 'de' yyyy"))
        }
    }
    fun dayTime(ms: Long): String {
        val d = at(ms).toLocalDate(); val name = day(ms)
        return (if (name == "Hoy" || name == "Ayer") name else short(d) + if (d.year != LocalDate.now().year) " ${d.year}" else "") + ", " + time(ms)
    }
    fun full(ms: Long) = at(ms).toLocalDate().let { "${short(it)} ${it.year}" }
}
