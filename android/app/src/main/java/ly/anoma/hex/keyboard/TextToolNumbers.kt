package ly.anoma.hex.keyboard

import java.math.BigDecimal
import java.math.MathContext
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

internal object TextToolNumbers {
    private const val MAX_EXPRESSION = 512
    private val precision = MathContext.DECIMAL128
    private val decimal = """(?:[0-9]++(?:\.[0-9]*+)?|\.[0-9]++)"""
    private val expressionNumber = Regex("""$decimal(?:[eE][+-]?[0-9]{1,3})?""")
    private val plainNumber = Regex("""([+-]?)([0-9]+)(\.[0-9]+)?""")
    private val groupedNumber = Regex("""[+-]?(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\.[0-9]+)?""")

    fun calculate(text: String): String? = arithmetic(text) {
        printable(Calculator(text).evaluate())
    }

    fun group(text: String): String? {
        if (text.length > MAX_EXPRESSION) return null
        val match = plainNumber.matchEntire(text.trim()) ?: return null
        val (sign, digits, fraction) = match.destructured
        val grouped = digits.reversed().chunked(3).joinToString(",").reversed()
        return sign + grouped + fraction
    }

    fun ungroup(text: String): String? {
        if (text.length > MAX_EXPRESSION) return null
        val input = text.trim()
        return input.takeIf(groupedNumber::matches)?.replace(",", "")
    }

    private fun printable(value: BigDecimal) = bounded(value).stripTrailingZeros().toPlainString()

    private fun bounded(value: BigDecimal): BigDecimal {
        // Check both magnitude and scale so even repeated products and powers stay cheap.
        require(value.scale() in -256..256 && value.precision() - value.scale() in -256..256)
        return value
    }

    private inline fun arithmetic(text: String, block: () -> String?): String? {
        if (text.length > MAX_EXPRESSION) return null
        return try { block() } catch (_: IllegalArgumentException) { null } catch (_: ArithmeticException) { null }
    }

    /** Decimal arithmetic, with postfix percent, infix "of", and right-associative integer powers. */
    private class Calculator(private val text: String) {
        private var index = 0

        fun evaluate(): BigDecimal {
            val result = sum(0)
            skipSpace()
            require(index == text.length)
            return result
        }

        private fun sum(depth: Int): BigDecimal {
            var value = product(depth)
            while (true) {
                value = bounded(when {
                    consume("+") -> value.add(product(depth), precision)
                    consume("-") || consume("−") -> value.subtract(product(depth), precision)
                    else -> return value
                })
            }
        }

        private fun product(depth: Int): BigDecimal {
            var value = unary(depth)
            while (true) {
                value = bounded(when {
                    consume("*") || consume("×") || consume("of") -> value.multiply(unary(depth), precision)
                    consume("/") || consume("÷") -> value.divide(unary(depth), precision)
                    else -> return value
                })
            }
        }

        private fun unary(depth: Int): BigDecimal {
            require(depth <= 24)
            return when {
                consume("+") -> unary(depth + 1)
                consume("-") || consume("−") -> unary(depth + 1).negate()
                else -> power(depth)
            }
        }

        private fun power(depth: Int): BigDecimal {
            var value = primary(depth)
            if (consume("%")) value = bounded(value.movePointLeft(2))
            if (!consume("^")) return value
            val exponent = unary(depth + 1).intValueExact()
            require(exponent in -100..100)
            return bounded(value.pow(exponent, precision))
        }

        private fun primary(depth: Int): BigDecimal {
            if (consume("(")) {
                val value = sum(depth + 1)
                require(consume(")"))
                return value
            }
            val token = expressionNumber.matchAt(text, index)?.value ?: throw IllegalArgumentException()
            require(token.length <= 64)
            index += token.length
            return bounded(token.toBigDecimal(precision))
        }

        private fun consume(token: String): Boolean {
            skipSpace()
            if (!text.startsWith(token, index, ignoreCase = token == "of")) return false
            if (token == "of" && text.getOrNull(index + token.length)?.isLetter() == true) return false
            index += token.length
            return true
        }

        private fun skipSpace() {
            while (index < text.length && text[index].isWhitespace()) index++
        }
    }

    private data class UnitSize(val dimension: String, val factor: BigDecimal, val symbol: String)

    private val sizes = buildMap {
        fun unit(dimension: String, factor: String, symbol: String, vararg aliases: String) {
            val size = UnitSize(dimension, factor.toBigDecimal(), symbol)
            put(symbol, size)
            aliases.forEach { put(it, size) }
        }
        unit("length", "0.001", "mm")
        unit("length", "0.01", "cm")
        unit("length", "1", "m", "meter", "meters", "metre", "metres")
        unit("length", "1000", "km")
        unit("length", "0.0254", "in", "inch", "inches")
        unit("length", "0.3048", "ft", "foot", "feet")
        unit("length", "0.9144", "yd", "yard", "yards")
        unit("length", "1609.344", "mi", "mile", "miles")
        unit("mass", "0.001", "mg")
        unit("mass", "1", "g", "gram", "grams")
        unit("mass", "1000", "kg")
        unit("mass", "28.349523125", "oz", "ounce", "ounces")
        unit("mass", "453.59237", "lb", "lbs", "pound", "pounds")
        unit("volume", "1", "mL", "ml", "milliliter", "milliliters", "millilitre", "millilitres")
        unit("volume", "1000", "L", "l", "liter", "liters", "litre", "litres")
        unit("volume", "4.92892159375", "US tsp", "us tsp", "tsp")
        unit("volume", "14.78676478125", "US tbsp", "us tbsp", "tbsp")
        unit("volume", "29.5735295625", "US fl oz", "us fl oz", "fl oz")
        unit("volume", "236.5882365", "US cup", "us cup", "cup", "cups", "US cups")
        unit("volume", "473.176473", "US pt", "us pt", "pt", "pint", "pints", "US pint", "US pints")
        unit("volume", "946.352946", "US qt", "us qt", "qt", "quart", "quarts", "US quart", "US quarts")
        unit("volume", "3785.411784", "US gal", "us gal", "gal", "gallon", "gallons", "US gallon", "US gallons")
        unit("volume", "5", "Metric tsp", "Australian tsp")
        unit("volume", "15", "Metric tbsp")
        unit("volume", "20", "Australian tbsp")
        unit("volume", "250", "Metric cup", "Metric cups", "Australian cup", "Australian cups")
        unit("volume", "5.91938802083333", "Imperial tsp")
        unit("volume", "17.7581640625", "Imperial tbsp")
        unit("volume", "28.4130625", "Imperial fl oz")
        unit("volume", "284.130625", "Imperial cup", "Imperial cups")
        unit("volume", "568.26125", "Imperial pt", "Imperial pint", "Imperial pints")
        unit("volume", "1136.5225", "Imperial qt", "Imperial quart", "Imperial quarts")
        unit("volume", "4546.09", "Imperial gal", "Imperial gallon", "Imperial gallons")
        unit("duration", "0.001", "ms")
        unit("duration", "1", "s", "sec", "second", "seconds")
        unit("duration", "60", "min", "minute", "minutes")
        unit("duration", "3600", "h", "hr", "hour", "hours")
        unit("duration", "86400", "d", "day", "days")
        unit("speed", "3.6", "m/s")
        unit("speed", "1", "km/h", "kph")
        unit("speed", "1.609344", "mph")
    }

    private val conversion = Regex("""([+\-−]?$decimal)\s*([a-zA-Z°/ ]{1,32}?)\s+(?:in|to|→)\s+([a-zA-Z°/ ]{1,32})""")
    private val temperatures = mapOf(
        "C" to "°C", "°C" to "°C", "celsius" to "°C",
        "F" to "°F", "°F" to "°F", "fahrenheit" to "°F", "K" to "K", "kelvin" to "K",
    )
    private val conversionPrecision = MathContext(12)
    private val zeroKelvin = BigDecimal("273.15")
    private val freezingFahrenheit = BigDecimal("32")
    private val five = BigDecimal("5")
    private val nine = BigDecimal("9")

    fun convertUnits(text: String): String? = arithmetic(text) {
        val match = conversion.matchEntire(text.trim()) ?: return@arithmetic null
        val (quantity, from, to) = match.destructured
        if (quantity.length > 64) return@arithmetic null
        val number = quantity.replace('−', '-').toBigDecimal()
        val source = from.trim()
        val target = to.trim()
        val fromTemp = temperatures[source] ?: temperatures[source.lowercase()]
        val toTemp = temperatures[target] ?: temperatures[target.lowercase()]
        if (fromTemp != null && toTemp != null) {
            return@arithmetic temperature(number, fromTemp, toTemp)?.let { "${printable(it.round(conversionPrecision))} $toTemp" }
        }

        val fromSize = sizes[source] ?: return@arithmetic null
        val toSize = sizes[target] ?: return@arithmetic null
        if (fromSize.dimension != toSize.dimension) return@arithmetic null
        val result = number.multiply(fromSize.factor).divide(toSize.factor, conversionPrecision)
        "${printable(result)} ${toSize.symbol}"
    }

    private fun temperature(value: BigDecimal, from: String, to: String): BigDecimal? {
        val celsius = when (from) {
            "°C" -> value
            "°F" -> value.subtract(freezingFahrenheit).multiply(five).divide(nine, precision)
            else -> value.subtract(zeroKelvin)
        }
        if (celsius < zeroKelvin.negate()) return null
        if (from == to) return value
        return when (to) {
            "°C" -> celsius
            "°F" -> celsius.multiply(nine).divide(five, precision).add(freezingFahrenheit)
            else -> celsius.add(zeroKelvin)
        }
    }

    private val timeConversion = Regex(
        """(?:(\d{4}-\d{2}-\d{2})[T ])?(\d{2}:\d{2}(?::\d{2})?)\s+(\S+)\s+(?:in|to|→)\s+(\S+)""",
    )

    private val regional = Regex("""tsp|tbsp|cups?|fl oz|pt|pints?|qt|quarts?|gal|gallons?""")
    private val clockRegion = Regex("""\bIST\b""")

    fun regions(input: String): Map<String, String> {
        if (timeConversion.matches(input) && clockRegion.containsMatchIn(input)) {
            return mapOf("India" to "+05:30", "Ireland" to "Europe/Dublin", "Israel" to "Asia/Jerusalem")
                .mapValues { (_, zone) -> clockRegion.replace(input, zone) }
        }
        val units = conversion.matchEntire(input)?.groupValues ?: return emptyMap()
        val ambiguous = listOf(units[2].trim(), units[3].trim()).filter(regional::matches)
        if (ambiguous.isEmpty()) return emptyMap()
        val systems = mutableListOf("US", "Imperial")
        if (ambiguous.all { it in listOf("tsp", "tbsp", "cup", "cups") }) systems += listOf("Metric", "Australian")
        return systems.associateWith { system ->
            fun qualify(unit: String) = if (unit.trim() in ambiguous) "$system ${unit.trim()}" else unit.trim()
            "${units[1]} ${qualify(units[2])} in ${qualify(units[3])}"
        }
    }

    fun result(input: String) = convertTime(input) ?: convertUnits(input) ?: calculate(input)

    fun hint(line: String): String? {
        if (line.length !in 3..256 || line.none(Char::isDigit)) return null
        val input = line.trim()
        if (input.none { it in "+−×÷*^%" } && !input.contains(" in ") && !input.contains(" to ") &&
            !input.contains(" of ") && !input.contains('→') && !input.contains(" - ") && !input.contains(" / ")) return null
        if (regions(input).isNotEmpty()) {
            if (timeConversion.matches(input)) return "Choose time zone"
            return if (convertUnits(input) != null) "Choose units" else null
        }
        return result(input)?.takeIf { it.length <= 48 }?.let { "= $it" }
    }

    fun convertTime(text: String): String? {
        if (text.length > 256) return null
        val match = timeConversion.matchEntire(text.trim()) ?: return null
        val (date, time, source, target) = match.destructured
        return try {
            val from = zone(source) ?: return null
            val to = zone(target) ?: return null
            if (date.isEmpty()) {
                if (!from.rules.isFixedOffset || !to.rules.isFixedOffset) return null
                val anchor = LocalDateTime.parse("2000-01-01T$time")
                val result = anchor.atZone(from).withZoneSameInstant(to)
                val rollover = when {
                    result.toLocalDate() < anchor.toLocalDate() -> " (previous day)"
                    result.toLocalDate() > anchor.toLocalDate() -> " (next day)"
                    else -> ""
                }
                "${displayTime(result.toLocalTime(), time)} ${to.id}$rollover"
            } else {
                val local = LocalDateTime.parse("${date}T$time")
                val offset = from.rules.getValidOffsets(local).singleOrNull() ?: return null
                val result = local.atOffset(offset).atZoneSameInstant(to)
                "${result.toLocalDate()} ${displayTime(result.toLocalTime(), time)} ${to.id}"
            }
        } catch (_: DateTimeException) {
            null
        }
    }

    private fun displayTime(result: LocalTime, input: String): String {
        val time = result.toString()
        return if (time.length == 5 && input.length > 5) "$time:00" else time
    }

    // Ambiguous abbreviations such as IST and CST must be written as an offset or a region.
    private fun zone(name: String): ZoneId? = when {
        name == "UTC" || name == "GMT" -> ZoneId.of(name)
        name == "Z" -> ZoneId.of("UTC")
        name.startsWith('+') || name.startsWith('-') -> ZoneOffset.of(name)
        '/' in name -> ZoneId.of(name)
        else -> null
    }
}
