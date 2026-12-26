package com.innout.app

import com.innout.app.data.AccountKind
import com.innout.app.data.BalanceCalculator
import com.innout.app.data.OpeningBalances
import com.innout.app.data.PaymentMethod
import com.innout.app.data.Transaction
import com.innout.app.data.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Covers the two fixes this fork exists for:
 *  1. cash in hand is tracked as its own pot alongside the bank account
 *  2. balances carry forward across month boundaries instead of resetting
 */
class BalanceCalculatorTest {

    /** Built with the device zone so [Transaction.localDate] round-trips exactly. */
    private val zone: ZoneId = ZoneId.systemDefault()

    private fun tx(
        id: String,
        amount: Double,
        date: LocalDate,
        type: TransactionType = TransactionType.EXPENSE,
        method: PaymentMethod = PaymentMethod.DEBIT_CARD,
    ) = Transaction(
        id = id,
        title = id,
        amount = amount,
        dateMillis = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
        categoryId = "builtin-others",
        type = type,
        notes = null,
        paymentMethod = method,
    )

    // ---------------------------------------------------------------- carry-forward

    @Test
    fun bankBalanceCarriesForwardIntoNextMonth() {
        val txs = listOf(
            tx("salary", 500.0, LocalDate.of(2026, 1, 15), TransactionType.INCOME),
            tx("rent", 200.0, LocalDate.of(2026, 1, 20)),
        )
        val report = BalanceCalculator.compute(
            transactions = txs,
            opening = OpeningBalances(bank = 1000.0, cash = 0.0, sinceDate = LocalDate.of(2026, 1, 1)),
            month = 2,
            year = 2026,
            today = LocalDate.of(2026, 2, 10),
            carryForwardEnabled = true,
        )

        // January closed at 1000 + 500 - 200 = 1300, and that must be February's opening.
        assertEquals(1300.0, report.monthOpening.bank, 0.001)
        assertEquals(1300.0, report.monthClosing.bank, 0.001)
        assertEquals(0.0, report.monthNet.bank, 0.001)
        assertTrue(report.hasCarryForward)
    }

    @Test
    fun balanceNeverResetsWhenMonthsRollOver() {
        val txs = listOf(
            tx("in", 100.0, LocalDate.of(2026, 1, 5), TransactionType.INCOME),
            tx("out", 40.0, LocalDate.of(2026, 2, 5)),
            tx("out2", 10.0, LocalDate.of(2026, 3, 5)),
        )
        val opening = OpeningBalances(bank = 0.0, cash = 0.0, sinceDate = LocalDate.of(2026, 1, 1))

        val january = BalanceCalculator.compute(txs, opening, 1, 2026, LocalDate.of(2026, 3, 20), true)
        val february = BalanceCalculator.compute(txs, opening, 2, 2026, LocalDate.of(2026, 3, 20), true)
        val march = BalanceCalculator.compute(txs, opening, 3, 2026, LocalDate.of(2026, 3, 20), true)

        assertEquals(0.0, january.monthOpening.bank, 0.001)
        assertEquals(100.0, january.monthClosing.bank, 0.001)
        assertEquals(100.0, february.monthOpening.bank, 0.001)
        assertEquals(60.0, february.monthClosing.bank, 0.001)
        assertEquals(60.0, march.monthOpening.bank, 0.001)
        assertEquals(50.0, march.monthClosing.bank, 0.001)
    }

    @Test
    fun carryForwardDisabledStartsEachMonthFromOpeningBalance() {
        val txs = listOf(tx("salary", 500.0, LocalDate.of(2026, 1, 15), TransactionType.INCOME))
        val report = BalanceCalculator.compute(
            transactions = txs,
            opening = OpeningBalances(bank = 1000.0, cash = 0.0, sinceDate = LocalDate.of(2026, 1, 1)),
            month = 2,
            year = 2026,
            today = LocalDate.of(2026, 2, 10),
            carryForwardEnabled = false,
        )

        assertEquals(1000.0, report.monthOpening.bank, 0.001)
        assertEquals(1000.0, report.monthClosing.bank, 0.001)
        assertFalse(report.hasCarryForward)
    }

    // ---------------------------------------------------------------- cash in hand

    @Test
    fun cashInHandIsTrackedSeparatelyFromBank() {
        val txs = listOf(
            tx("chai", 50.0, LocalDate.of(2026, 3, 3), method = PaymentMethod.CASH),
            tx("salary", 200.0, LocalDate.of(2026, 3, 4), TransactionType.INCOME, PaymentMethod.CASH),
            tx("card", 30.0, LocalDate.of(2026, 3, 5), method = PaymentMethod.DEBIT_CARD),
        )
        val report = BalanceCalculator.compute(
            transactions = txs,
            opening = OpeningBalances(bank = 1000.0, cash = 500.0, sinceDate = LocalDate.of(2026, 3, 1)),
            month = 3,
            year = 2026,
            today = LocalDate.of(2026, 3, 10),
            carryForwardEnabled = true,
        )

        // Cash: 500 - 50 + 200 = 650.  Bank: 1000 - 30 = 970.
        assertEquals(650.0, report.current.cash, 0.001)
        assertEquals(970.0, report.current.bank, 0.001)
        assertEquals(1620.0, report.current.total, 0.001)
    }

    @Test
    fun cashIncomeAndExpenseBothTouchTheCashPot() {
        val txs = listOf(
            tx("found", 20.0, LocalDate.of(2026, 3, 2), TransactionType.INCOME, PaymentMethod.CASH),
            tx("spent", 70.0, LocalDate.of(2026, 3, 3), method = PaymentMethod.CASH),
        )
        val report = BalanceCalculator.compute(
            transactions = txs,
            opening = OpeningBalances(bank = 0.0, cash = 100.0, sinceDate = LocalDate.of(2026, 3, 1)),
            month = 3,
            year = 2026,
            today = LocalDate.of(2026, 3, 10),
            carryForwardEnabled = true,
        )

        assertEquals(50.0, report.current.cash, 0.001)
        assertEquals(-50.0, report.monthNet.cash, 0.001)
    }

    @Test
    fun accountKindDerivesFromPaymentMethod() {
        assertEquals(AccountKind.CASH, AccountKind.of(tx("a", 1.0, LocalDate.of(2026, 1, 1), method = PaymentMethod.CASH)))
        assertEquals(AccountKind.BANK, AccountKind.of(tx("b", 1.0, LocalDate.of(2026, 1, 1), method = PaymentMethod.DEBIT_CARD)))
        assertEquals(AccountKind.BANK, AccountKind.of(tx("c", 1.0, LocalDate.of(2026, 1, 1), method = PaymentMethod.CREDIT_CARD)))
        assertEquals(AccountKind.BANK, AccountKind.of(tx("d", 1.0, LocalDate.of(2026, 1, 1), method = PaymentMethod.UNSPECIFIED)))
    }

    // ---------------------------------------------------------------- opening balances

    @Test
    fun transactionsBeforeOpeningDateAreNotDoubleCounted() {
        val txs = listOf(
            tx("old", 300.0, LocalDate.of(2026, 1, 10)),
            tx("new", 100.0, LocalDate.of(2026, 3, 10)),
        )
        val report = BalanceCalculator.compute(
            transactions = txs,
            // The 1000 was measured on 1 March, so January's 300 is already inside it.
            opening = OpeningBalances(bank = 1000.0, cash = 0.0, sinceDate = LocalDate.of(2026, 3, 1)),
            month = 3,
            year = 2026,
            today = LocalDate.of(2026, 3, 20),
            carryForwardEnabled = true,
        )

        assertEquals(900.0, report.current.bank, 0.001)
    }

    @Test
    fun openingBalanceIsUsedWhenThereAreNoTransactions() {
        val report = BalanceCalculator.compute(
            transactions = emptyList(),
            opening = OpeningBalances(bank = 2500.0, cash = 750.0, sinceDate = LocalDate.of(2026, 4, 1)),
            month = 4,
            year = 2026,
            today = LocalDate.of(2026, 4, 15),
            carryForwardEnabled = true,
        )

        assertEquals(2500.0, report.current.bank, 0.001)
        assertEquals(750.0, report.current.cash, 0.001)
        assertEquals(3250.0, report.current.total, 0.001)
    }

    // ---------------------------------------------------------------- month bookkeeping

    @Test
    fun monthClosingEqualsOpeningPlusMonthNet() {
        val txs = listOf(
            tx("in", 400.0, LocalDate.of(2026, 5, 6), TransactionType.INCOME),
            tx("out", 150.0, LocalDate.of(2026, 5, 20)),
        )
        val report = BalanceCalculator.compute(
            transactions = txs,
            opening = OpeningBalances(bank = 100.0, cash = 0.0, sinceDate = LocalDate.of(2026, 1, 1)),
            month = 5,
            year = 2026,
            today = LocalDate.of(2026, 5, 25),
            carryForwardEnabled = true,
        )

        assertEquals(250.0, report.monthNet.bank, 0.001)
        assertEquals(report.monthOpening.bank + report.monthNet.bank, report.monthClosing.bank, 0.001)
    }

    @Test
    fun asOfDateStopsLaterTransactionsCounting() {
        val txs = listOf(
            tx("before", 100.0, LocalDate.of(2026, 6, 5)),
            tx("after", 999.0, LocalDate.of(2026, 6, 25)),
        )
        val report = BalanceCalculator.compute(
            transactions = txs,
            opening = OpeningBalances(bank = 1000.0, cash = 0.0, sinceDate = LocalDate.of(2026, 6, 1)),
            month = 6,
            year = 2026,
            today = LocalDate.of(2026, 6, 15),
            carryForwardEnabled = true,
            asOfDate = LocalDate.of(2026, 6, 15),
        )

        assertEquals(900.0, report.current.bank, 0.001)
    }

    @Test
    fun closingBalancesByMonthWalksForwardWithoutResetting() {
        val txs = listOf(tx("out", 25.0, LocalDate.of(2026, 2, 10)))
        val history = BalanceCalculator.closingBalancesByMonth(
            transactions = txs,
            opening = OpeningBalances(bank = 500.0, cash = 0.0, sinceDate = LocalDate.of(2026, 1, 1)),
            monthsBack = 2,
            today = LocalDate.of(2026, 3, 15),
        )

        assertEquals(3, history.size)
        // Jan: nothing spent yet -> 500.  Feb: 500 - 25 = 475.  Mar: still 475.
        assertEquals(500.0, history[0].closing.bank, 0.001)
        assertEquals(475.0, history[1].closing.bank, 0.001)
        assertEquals(475.0, history[2].closing.bank, 0.001)
    }
}
