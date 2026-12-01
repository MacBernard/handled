package com.macbernardsoft.handled.records

import com.macbernardsoft.handled.data.ExpenseEntity
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

data class ParsedReceipt(
    val merchant: String,
    val amountCents: Long,
    val currency: String,
    val expenseDateMillis: Long,
    val categoryGuess: String,
    val rawText: String,
)

data class MonthlyExpenseSummary(
    val yearMonth: YearMonth,
    val label: String,
    val currencyTotalsCents: Map<String, Long>,
    val categoryTotalsCents: Map<String, Long>,
    val count: Int,
)

/**
 * Prompt G3: Pure on-device receipt parser and monthly expense aggregator.
 * Extracts merchant, date, total, currency, and category guess from OCR text.
 */
object ReceiptParser {
    val CATEGORIES = listOf("Meals", "Transport", "Travel", "Utilities", "Supplies", "Bills", "Other")

    private val TOTAL_LINE_REGEX = Regex(
        """(?i)(grand\s+total|total\s+due|amount\s+due|balance\s+due|net\s+total|total|amount\s+paid|paid)\b""",
    )
    private val MONEY_REGEX = Regex(
        """(₦|NGN|\$|USD|£|GBP|€|EUR)?\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\.([0-9]{2}))?(?:\s*(NGN|USD|GBP|EUR))?""",
        RegexOption.IGNORE_CASE,
    )
    private val ISO_DATE_REGEX = Regex("""\b(20\d{2})[-/](0?[1-9]|1[0-2])[-/](0?[1-9]|[12]\d|3[01])\b""")
    private val DMY_DATE_REGEX = Regex("""\b(0?[1-9]|[12]\d|3[01])[-/](0?[1-9]|1[0-2])[-/](20\d{2}|\d{2})\b""")
    private val HEADER_SKIP_REGEX = Regex(
        """(?i)^(receipt|tax invoice|invoice|sales receipt|pos receipt|customer copy|thank you|tel[:\s]|phone[:\s]|date[:\s]|time[:\s]|vat|tin|rc\s*\d)""",
    )

    fun parse(
        rawOcrText: String,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ParsedReceipt {
        val lines = rawOcrText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val merchant = extractMerchant(lines)
        val (amountCents, currency) = extractTotalAndCurrency(lines, rawOcrText)
        val dateMillis = extractDateMillis(rawOcrText, nowMillis, zoneId)
        val category = guessCategory(merchant, rawOcrText)

        return ParsedReceipt(
            merchant = merchant,
            amountCents = amountCents,
            currency = currency,
            expenseDateMillis = dateMillis,
            categoryGuess = category,
            rawText = rawOcrText.trim(),
        )
    }

    fun summarizeMonthly(
        expenses: List<ExpenseEntity>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<MonthlyExpenseSummary> {
        val monthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
        return expenses
            .groupBy { expense ->
                YearMonth.from(Instant.ofEpochMilli(expense.expenseDateMillis).atZone(zoneId))
            }
            .entries
            .sortedByDescending { it.key }
            .map { (ym, items) ->
                val byCurrency = items
                    .groupBy { it.currency.ifBlank { "NGN" } }
                    .mapValues { (_, list) -> list.sumOf { it.amountCents } }
                val byCategory = items
                    .groupBy { it.category.ifBlank { "Other" } }
                    .mapValues { (_, list) -> list.sumOf { it.amountCents } }
                MonthlyExpenseSummary(
                    yearMonth = ym,
                    label = ym.format(monthFormatter),
                    currencyTotalsCents = byCurrency,
                    categoryTotalsCents = byCategory,
                    count = items.size,
                )
            }
    }

    fun formatMoney(amountCents: Long, currency: String): String {
        val symbol = when (currency.uppercase(Locale.US)) {
            "NGN" -> "₦"
            "USD" -> "$"
            "GBP" -> "£"
            "EUR" -> "€"
            else -> "$currency "
        }
        val major = amountCents / 100.0
        return String.format(Locale.US, "%s%,.2f", symbol, major)
    }

    fun parseUserAmountToCents(input: String): Long {
        val cleaned = input.replace(",", "").replace(Regex("[^0-9.]"), "")
        val parsed = cleaned.toDoubleOrNull() ?: return 0L
        return (parsed * 100.0).roundToLong().coerceAtLeast(0L)
    }

    private fun extractMerchant(lines: List<String>): String {
        for (line in lines.take(6)) {
            if (line.length < 3) continue
            if (HEADER_SKIP_REGEX.containsMatchIn(line)) continue
            if (line.count { it.isLetter() } < 2) continue
            return line.take(60)
        }
        return lines.firstOrNull()?.take(60) ?: "Receipt"
    }

    private fun extractTotalAndCurrency(lines: List<String>, fullText: String): Pair<Long, String> {
        val defaultCurrency = detectCurrencySymbol(fullText) ?: "NGN"

        // Pass 1: look specifically at lines mentioning TOTAL / AMOUNT DUE / PAID (bottom-up prefers grand total)
        for (line in lines.asReversed()) {
            if (TOTAL_LINE_REGEX.containsMatchIn(line) && !line.contains("subtotal", ignoreCase = true)) {
                val match = findBestMoneyInLine(line, defaultCurrency)
                if (match != null && match.first > 0L) return match
            }
        }

        // Pass 2: fallback to largest plausible monetary amount anywhere on receipt
        var bestCents = 0L
        var bestCurrency = defaultCurrency
        for (line in lines) {
            if (line.contains("phone", ignoreCase = true) || line.contains("tel", ignoreCase = true)) continue
            val match = findBestMoneyInLine(line, defaultCurrency)
            if (match != null && match.first > bestCents && match.first < 10_000_000_000L) {
                bestCents = match.first
                bestCurrency = match.second
            }
        }
        return bestCents to bestCurrency
    }

    private fun findBestMoneyInLine(line: String, fallbackCurrency: String): Pair<Long, String>? {
        val candidates = MONEY_REGEX.findAll(line).mapNotNull { m ->
            val prefix = m.groupValues[1]
            val wholeStr = m.groupValues[2].replace(",", "")
            val fracStr = m.groupValues[3]
            val suffix = m.groupValues[4]
            val hasCurrency = prefix.isNotEmpty() || suffix.isNotEmpty()
            val hasDecimals = fracStr.isNotEmpty()
            val hasCommas = m.groupValues[2].contains(',')

            // Skip bare years/receipt numbers unless accompanied by currency/decimal/comma or on a total line
            if (!hasCurrency && !hasDecimals && !hasCommas && !TOTAL_LINE_REGEX.containsMatchIn(line)) {
                return@mapNotNull null
            }
            val whole = wholeStr.toLongOrNull() ?: return@mapNotNull null
            val frac = if (fracStr.isNotEmpty()) fracStr.toLongOrNull() ?: 0L else 0L
            val cents = whole * 100L + frac
            val currency = normalizeCurrency(prefix.ifEmpty { suffix }) ?: fallbackCurrency
            cents to currency
        }.toList()

        return candidates.maxByOrNull { it.first }
    }

    private fun detectCurrencySymbol(text: String): String? = when {
        text.contains('₦') || text.contains("NGN", ignoreCase = true) -> "NGN"
        text.contains('$') || text.contains("USD", ignoreCase = true) -> "USD"
        text.contains('£') || text.contains("GBP", ignoreCase = true) -> "GBP"
        text.contains('€') || text.contains("EUR", ignoreCase = true) -> "EUR"
        else -> null
    }

    private fun normalizeCurrency(token: String): String? = when (token.trim().uppercase(Locale.US)) {
        "₦", "NGN" -> "NGN"
        "$", "USD" -> "USD"
        "£", "GBP" -> "GBP"
        "€", "EUR" -> "EUR"
        else -> null
    }

    private fun extractDateMillis(text: String, nowMillis: Long, zoneId: ZoneId): Long {
        ISO_DATE_REGEX.find(text)?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val d = m.groupValues[3].toIntOrNull()
            if (y != null && mo != null && d != null) {
                runCatching {
                    return LocalDate.of(y, mo, d).atTime(12, 0).atZone(zoneId).toInstant().toEpochMilli()
                }
            }
        }
        DMY_DATE_REGEX.find(text)?.let { m ->
            val d = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val rawY = m.groupValues[3].toIntOrNull()
            val y = if (rawY != null && rawY < 100) 2000 + rawY else rawY
            if (y != null && mo != null && d != null) {
                runCatching {
                    return LocalDate.of(y, mo, d).atTime(12, 0).atZone(zoneId).toInstant().toEpochMilli()
                }
            }
        }
        return nowMillis
    }

    private fun guessCategory(merchant: String, fullText: String): String {
        val corpus = "$merchant $fullText".lowercase(Locale.US)
        return when {
            listOf("airline", "flight", "hotel", "marriott", "hilton", "airbnb", "booking", "airport", "lounge").any { it in corpus } -> "Travel"
            listOf("uber", "bolt", "taxi", "fuel", "petrol", "totalenergies", "mobil", "filling station", "parking", "toll").any { it in corpus } -> "Transport"
            listOf("cafe", "coffee", "restaurant", "kitchen", "bistro", "grill", "pizza", "burger", "chicken", "bakery", "dining", "food", "bar").any { it in corpus } -> "Meals"
            listOf("electric", "power", "water", "internet", "airtime", "mtn", "airtel", "glo", "dstv", "phcn", "ekedc", "ikedc", "utility").any { it in corpus } -> "Utilities"
            listOf("invoice", "rent", "subscription", "tuition", "insurance", "bill").any { it in corpus } -> "Bills"
            listOf("pharmacy", "supermarket", "mart", "shoprite", "spar", "office", "stationery", "hardware", "store").any { it in corpus } -> "Supplies"
            else -> "Other"
        }
    }
}
