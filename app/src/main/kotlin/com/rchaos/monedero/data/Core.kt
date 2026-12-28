package com.rchaos.monedero.data

import com.rchaos.monedero.BuildConfig
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

object Config {
    const val SUPABASE_URL = BuildConfig.SUPABASE_URL

    /** Clave publica: el acceso lo controlan las funciones app_* (ver supabase/001_esquema.sql). */
    const val SUPABASE_KEY = BuildConfig.SUPABASE_KEY
}

/** Unico sitio donde se define que codigos son tarjetas RCHAO'S. */
object CardCode {
    private val PATTERN = Regex("RC-\\d{6}-[A-Z0-9]{4}")

    /** Extrae el codigo del texto leido, o null si no es una tarjeta de la tienda. */
    fun parse(raw: String?): String? {
        val text = raw?.trim()?.uppercase(Locale.ROOT) ?: return null
        return text.takeIf { PATTERN.matches(it) }
    }

    /** Acepta el codigo escrito a mano sin guiones o con espacios. */
    fun parseTyped(raw: String): String? {
        val s = raw.uppercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        if (s.length != 12) return null
        return parse("${s.take(2)}-${s.substring(2, 8)}-${s.substring(8)}")
    }
}

/** El dinero se maneja siempre en centavos enteros. */
object Money {
    const val MAX_CENTS = 99_999_999_99L
    private fun format() = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US))
    fun plain(cents: Long): String = format().format(BigDecimal.valueOf(abs(cents), 2))
    fun show(cents: Long): String = (if (cents < 0) "−$" else "$") + plain(cents)
    fun signed(cents: Long, isIn: Boolean): String = (if (isIn) "+$" else "−$") + plain(cents)

    /** Texto del teclado ("1200.5") a centavos. */
    fun parse(input: String): Long =
        input.trimEnd('.').ifEmpty { "0" }.toBigDecimal().movePointRight(2).longValueExact()

    /** Aplica una tecla del teclado numerico. */
    fun press(current: String, key: Char): String = when {
        key == '<' -> current.dropLast(1)
        key == '.' -> if ('.' in current) current else current.ifEmpty { "0" } + "."
        '.' in current && current.substringAfter('.').length >= 2 -> current
        '.' !in current && current.length >= 8 -> current
        current == "0" -> key.toString()
        else -> current + key
    }

    fun typing(input: String): String {
        if (input.isEmpty()) return "$0"
        val int = DecimalFormat("#,##0", DecimalFormatSymbols(Locale.US)).format(input.substringBefore('.').toLong())
        return "$" + int + if ('.' in input) "." + input.substringAfter('.') else ""
    }
}

sealed class AppError(message: String) : Exception(message) {
    /** Sin red, servidor caido o respuesta ajena (portal cautivo): se puede seguir en local. */
    class Offline : AppError("Sin conexión con el servidor")
    class Unauthorized : AppError("La sesión ya no es válida. Entra de nuevo.")
    class Rejected(message: String) : AppError(message)
}
