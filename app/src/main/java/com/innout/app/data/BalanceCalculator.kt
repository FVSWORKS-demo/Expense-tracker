package com.innout.app.data

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * Which pot of money a transaction settles against.
 *
 * `CASH` is money physically in hand. Everything else (debit card, credit card, UPI, bank
 * transfer, or unspecified) settles through the bank account.
 *
 * The account is *derived* from [Transaction.paymentMethod] rather than stored separately,
 * so the Room schema does not need a migration and existing backups keep working.
 */
enum class AccountKind(val key: String, val displayName: String, val iconKey: String) {
    BANK("bank", "Bank", "bank"),
    CASH("cash", "Cash in hand", "cash");

    companion object {
        fun of(transaction: Transaction): AccountKind =
            if (transaction.paymentMethod == PaymentMethod.CASH) CASH else BANK

        fun fromKey(key: String?): AccountKind =
            entries.firstOrNull { it.key == key } ?: BANK
    }
}

/** Balances for the two accounts. [total] is the combined figure shown on Home. */
data class AccountBalances(val bank: Double, val cash: Double) {
    val total: Double get() = bank + cash

    operator fun plus(other: AccountBalances): AccountBalances =
        AccountBalances(bank + other.bank, cash + other.cash)

    operator fun minus(other: AccountBalances): AccountBalances =
        AccountBalances(bank - other.bank, cash - other.cash)

    fun forKind(kind: AccountKind): Double = when (kind) {
        AccountKind.BANK -> bank
        AccountKind.CASH -> cash
    }

    companion object {
        val ZERO = AccountBalances(0.0, 0.0)
    }
}

/**
 * A point-in-time view of the user's money that spans month boundaries.
 *
 * [monthOpening] is the "brought forward" figure carried into the selected month. This is
 * exactly what stops balances resetting when the calendar rolls over.
 */
data class BalanceReport(
    /** Balance as of [asOfDate]. */
    val current: AccountBalances,
    /** Balance carried into the first instant of the selected month ("brought forward"). */
    val monthOpening: AccountBalances,
    /** Balance at the close of the selected month. */
    val monthClosing: AccountBalances,
    /** Net movement during the selected month only. */
    val monthNet: AccountBalances,
    val carryForwardEnabled: Boolean,
    /** First date included in the calculation (the date opening balances were recorded). */
    val sinceDate: LocalDate,
    val month: Int,
    val year: Int,
    val asOfDate: LocalDate,
) {
    /** True when a prior balance is being carried into the selected month. */
    val hasCarryForward: Boolean get() = carryForwardEnabled && monthOpening.total != 0.0

    /** True when the selected month is a complete (past) month. */
    val isMonthClosed: Boolean get() = monthClosingDate.isBefore(LocalDate.now())

    val monthClosingDate: LocalDate get() = YearMonth.of(year, month).atEndOfMonth()

    val monthName: String
        get() = YearMonth.of(year, month).month.getDisplayName(TextStyle.FULL, Locale.getDefault())
}

/** Where a month's balance figures start from. */
data class OpeningBalances(
    val bank: Double = 0.0,
    val cash: Double = 0.0,
    /** Date the opening balances were measured; transactions before this are already included. */
    val sinceDate: LocalDate,
) {
    fun asAccountBalances(): AccountBalances = AccountBalances(bank, cash)
}

/**
 * Pure-Kotlin balance engine. No Android dependencies, so it is unit-testable on the JVM —
 * matching the style of [AnalyticsCalculator] and [ForecastCalculator].
 *
 * ### Why balances used to reset
 * The original app only ever summed transactions *inside* a single month and had no notion of
 * an opening balance, so every month started from zero. Here the balance is cumulative from
 * [OpeningBalances.sinceDate] onwards, and the previous month's close becomes the next month's
 * open — carry-forward falls out of the arithmetic rather than being a special case.
 */
object BalanceCalculator {

    /**
     * Signed movement of one transaction: income adds, expense subtracts.
     */
    private fun signed(t: Transaction): Double = when (t.type) {
        TransactionType.INCOME -> t.amount
        TransactionType.EXPENSE -> -t.amount
    }

    /** Net movement of all [transactions] affecting [kind], strictly before [before]. */
    fun netBefore(transactions: List<Transaction>, kind: AccountKind, before: LocalDate): Double =
        transactions.filter { AccountKind.of(it) == kind && it.localDate.isBefore(before) }
            .sumOf { signed(it) }

    /** Net movement of all [transactions] affecting [kind] within [month] of [year]. */
    fun netInMonth(transactions: List<Transaction>, kind: AccountKind, month: Int, year: Int): Double {
        val ym = YearMonth.of(year, month)
        return transactions.filter {
            AccountKind.of(it) == kind && YearMonth.from(it.localDate) == ym
        }.sumOf { signed(it) }
    }

    /**
     * Balance of [kind] as of the end of [asOfDate], counting only transactions dated on or
     * after [sinceDate] — anything earlier is already baked into the opening balance.
     */
    fun balanceAsOf(
        transactions: List<Transaction>,
        opening: AccountBalances,
        sinceDate: LocalDate,
        kind: AccountKind,
        asOfDate: LocalDate,
    ): Double {
        val openingFor = opening.forKind(kind)
        val movement = transactions
            .filter {
                AccountKind.of(it) == kind &&
                    !it.localDate.isBefore(sinceDate) &&
                    !it.localDate.isAfter(asOfDate)
            }
            .sumOf { signed(it) }
        return openingFor + movement
    }

    fun compute(
        transactions: List<Transaction>,
        opening: OpeningBalances,
        month: Int,
        year: Int,
        today: LocalDate,
        carryForwardEnabled: Boolean,
        asOfDate: LocalDate = today,
    ): BalanceReport {
        val firstDay = LocalDate.of(year, month, 1)
        val lastDay = YearMonth.of(year, month).atEndOfMonth()
        val since = opening.sinceDate

        // ---- current balance: opening + everything from `since` up to `asOf` ----
        val current = AccountBalances(
            bank = balanceAsOf(transactions, opening.asAccountBalances(), since, AccountKind.BANK, asOfDate),
            cash = balanceAsOf(transactions, opening.asAccountBalances(), since, AccountKind.CASH, asOfDate),
        )

        // ---- movement inside the selected month ----
        val monthNet = AccountBalances(
            bank = netInMonth(transactions, AccountKind.BANK, month, year),
            cash = netInMonth(transactions, AccountKind.CASH, month, year),
        )

        // ---- opening of the selected month ----
        // Carry-forward ON  → everything earned/spent before the month still counts.
        // Carry-forward OFF → each month starts fresh from the configured opening balances.
        val monthOpening = if (carryForwardEnabled) {
            AccountBalances(
                bank = opening.bank + netBefore(transactions, AccountKind.BANK, firstDay),
                cash = opening.cash + netBefore(transactions, AccountKind.CASH, firstDay),
            )
        } else {
            opening.asAccountBalances()
        }

        val monthClosing = monthOpening + monthNet

        return BalanceReport(
            current = current,
            monthOpening = monthOpening,
            monthClosing = monthClosing,
            monthNet = monthNet,
            carryForwardEnabled = carryForwardEnabled,
            sinceDate = since,
            month = month,
            year = year,
            asOfDate = asOfDate,
        )
    }

    /**
     * Month-by-month closing balances, oldest first — used to draw the balance trend and to
     * show the user their carried-forward history.
     */
    fun closingBalancesByMonth(
        transactions: List<Transaction>,
        opening: OpeningBalances,
        monthsBack: Int,
        today: LocalDate,
    ): List<MonthlyBalance> {
        val currentYm = YearMonth.from(today)
        return (monthsBack downTo 0).map { offset ->
            val ym = currentYm.minusMonths(offset.toLong())
            val closing = AccountBalances(
                bank = balanceAsOf(
                    transactions, opening.asAccountBalances(), opening.sinceDate,
                    AccountKind.BANK, ym.atEndOfMonth(),
                ),
                cash = balanceAsOf(
                    transactions, opening.asAccountBalances(), opening.sinceDate,
                    AccountKind.CASH, ym.atEndOfMonth(),
                ),
            )
            MonthlyBalance(ym.year, ym.monthValue, closing)
        }
    }
}

/** Closing balance for one calendar month. */
data class MonthlyBalance(val year: Int, val month: Int, val closing: AccountBalances) {
    val monthName: String
        get() = java.time.Month.of(month).getDisplayName(TextStyle.SHORT, Locale.getDefault())
}
