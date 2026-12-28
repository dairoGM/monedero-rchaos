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

/** Validacion de formularios: devuelve el mensaje para la persona, o null si el dato vale. */
object Check {
    private val NAME = Regex("[\\p{L}\\p{M}][\\p{L}\\p{M} .'’-]*")
    private val USERNAME = Regex("[a-z0-9._-]+")

    fun tidy(s: String) = s.trim().replace(Regex("\\s+"), " ")

    /** [what] va con articulo: "el nombre", "los apellidos". */
    fun name(s: String, what: String): String? { val v = tidy(s); return when {
        v.isEmpty() -> "Escribe $what"
        !NAME.matches(v) -> "Usa solo letras, sin números ni símbolos"
        v.count(Char::isLetter) < 2 -> "Escribe al menos 2 letras"
        v.length > 80 -> "Máximo 80 caracteres"
        else -> null
    } }

    fun fullName(s: String): String? =
        name(s, "el nombre y los apellidos") ?: if (' ' !in tidy(s)) "Escribe también los apellidos" else null

    fun username(s: String, taken: Collection<String> = emptyList()): String? { val v = s.trim().lowercase(Locale.ROOT); return when {
        v.isEmpty() -> "Escribe el usuario"
        !USERNAME.matches(v) -> "Usa letras sin acentos, números, punto o guion, sin espacios"
        v.length < 3 -> "Escribe al menos 3 caracteres"
        v.length > 40 -> "Máximo 40 caracteres"
        v in taken -> "Ese usuario ya existe"
        else -> null
    } }

    fun password(s: String): String? = when {
        s.isEmpty() -> "Escribe la contraseña"
        s.length < 8 -> "Debe tener al menos 8 caracteres. Tiene ${s.length}."
        s.isBlank() -> "No puede ser solo espacios"
        s.toByteArray().size > 72 -> "Es demasiado larga"
        else -> null
    }

    /** Opcional: vacio vale. */
    fun phone(s: String): String? { val v = digits(s); return when {
        v.isEmpty() && s.isBlank() -> null
        !Regex("\\+?[0-9]+").matches(v) -> "Usa solo números. Puede empezar por +"
        v.count(Char::isDigit) !in 6..15 -> "Debe tener entre 6 y 15 números"
        else -> null
    } }

    /** Quita espacios, guiones y parentesis. */
    fun digits(s: String) = s.filterNot { it.isWhitespace() || it in "-().\u00A0" }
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
