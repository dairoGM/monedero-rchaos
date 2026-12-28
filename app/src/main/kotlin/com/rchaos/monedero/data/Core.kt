package com.rchaos.monedero.data

import com.rchaos.monedero.BuildConfig
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.SecureRandom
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
    private val RANDOM = SecureRandom()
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

    /** Texto con hasta 2 decimales a centesimas; null si no es un numero valido. */
    fun hundredths(s: String): Long? = s.trim().replace(',', '.').takeIf { Regex("\\d{1,8}(\\.\\d{1,2})?").matches(it) }?.toBigDecimal()?.movePointRight(2)?.toLong()

    /** [blank]: mensaje si esta vacio. */
    fun amount(s: String, blank: String): String? = when {
        s.isBlank() -> blank
        hundredths(s) == null -> "Usa solo números, con 2 decimales como máximo"
        hundredths(s) == 0L -> "Debe ser mayor que cero"
        else -> null
    }

    fun fee(s: String): String? { val v = hundredths(s); return when {
        s.isBlank() -> "Escribe el porcentaje. Pon 0 si no se cobra"
        v == null -> "Usa solo números, con 2 decimales como máximo"
        v >= 100_00 -> "Debe ser menor que 100"
        else -> null
    } }

    fun count(s: String, max: Int): String? = when {
        s.isBlank() -> "Escribe cuántas quieres"
        (s.toIntOrNull() ?: 0) !in 1..max -> "Debe ser un número de 1 a $max"
        else -> null
    }

    /** [taken]: los de otros clientes. */
    fun pin(s: String, taken: Collection<String> = emptyList()): String? = when {
        s.isEmpty() -> "Escribe un PIN de 4 números o genera uno"
        !Regex("[0-9]{4}").matches(s) -> "Debe tener 4 números"
        s in taken -> "Ese PIN ya lo tiene otro cliente"
        else -> null
    }

    /** Al azar y sin repetir; si casi todos estan en uso, puede coincidir. */
    fun newPin(taken: Collection<String> = emptyList()): String {
        fun one() = "%04d".format(Locale.ROOT, RANDOM.nextInt(10_000))
        repeat(1000) { val p = one(); if (p !in taken) return p }
        return one()
    }

    /** Quita espacios, guiones y parentesis. */
    fun digits(s: String) = s.filterNot { it.isWhitespace() || it in "-().\u00A0" }
}

/**
 * Entrega en USD que se acredita en CUP. Todo en centesimas: [usd] centavos, [rate] CUP por
 * USD y [fee] % de apertura, que solo existe al abrir una tarjeta. El servidor repite la cuenta.
 */
data class Exchange(val usd: Long, val rate: Long, val fee: Long? = null) {
    /** Se redondea al centavo de USD antes de multiplicar, para poder comprobarlo a mano. */
    val feeUsd: Long get() = BigDecimal.valueOf(usd).multiply(BigDecimal.valueOf(fee ?: 0)).movePointLeft(4).setScale(0, RoundingMode.HALF_UP).toLong()
    val cents: Long get() = BigDecimal.valueOf(usd - feeUsd).multiply(BigDecimal.valueOf(rate)).movePointLeft(2).setScale(0, RoundingMode.HALF_UP)
        .min(BigDecimal.valueOf(Money.MAX_CENTS + 1)).toLong()
}

/** Lo que aparece ya escrito al asignar una tarjeta nueva. Lo configura el gerente; [rate] es null hasta entonces. */
data class OpeningDefaults(val usd: Long = 50_00, val fee: Long = 5_00, val rate: Long? = null)

/** El dinero se maneja siempre en centavos enteros. */
object Money {
    const val MAX_CENTS = 99_999_999_99L
    private fun format() = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US))
    fun plain(cents: Long): String = format().format(BigDecimal.valueOf(abs(cents), 2))
    /** Saldos y retiros: siempre en CUP. */
    fun num(cents: Long): String = (if (cents < 0) "−" else "") + plain(cents)
    fun show(cents: Long): String = num(cents) + " CUP"
    fun signed(cents: Long, isIn: Boolean): String = (if (isIn) "+" else "−") + plain(cents) + " CUP"
    fun usd(cents: Long): String = num(cents) + " USD"
    /** Tasa o porcentaje sin decimales de mas: 950, 950.50, 5, 7.5. */
    fun short(hundredths: Long): String = DecimalFormat("#,##0.##", DecimalFormatSymbols(Locale.US)).format(BigDecimal.valueOf(hundredths, 2))

    /** Como [short], pero sin separador de miles: para ponerlo en un campo. */
    fun typed(hundredths: Long): String = short(hundredths).replace(",", "")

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
        if (input.isEmpty()) return "0"
        val int = DecimalFormat("#,##0", DecimalFormatSymbols(Locale.US)).format(input.substringBefore('.').toLong())
        return int + if ('.' in input) "." + input.substringAfter('.') else ""
    }
}

sealed class AppError(message: String) : Exception(message) {
    /** Sin red, servidor caido o respuesta ajena (portal cautivo): se puede seguir en local. */
    class Offline : AppError("Sin conexión con el servidor")
    class Unauthorized : AppError("La sesión ya no es válida. Entra de nuevo.")
    class Rejected(message: String) : AppError(message)
}
