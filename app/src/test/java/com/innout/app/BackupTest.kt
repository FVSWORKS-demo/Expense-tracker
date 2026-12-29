package com.innout.app

import com.innout.app.data.AppTheme
import com.innout.app.data.Backup
import com.innout.app.data.BackupData
import com.innout.app.data.BackupImportResult
import com.innout.app.data.BackupSettings
import com.innout.app.data.BudgetEntry
import com.innout.app.data.CategoryBudget
import com.innout.app.data.CategoryCatalog
import com.innout.app.data.Note
import com.innout.app.data.PaymentMethod
import com.innout.app.data.RecurrenceFrequency
import com.innout.app.data.RecurringTransaction
import com.innout.app.data.SavingsGoal
import com.innout.app.data.Transaction
import com.innout.app.data.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BackupTest {

    @Test
    fun encodesAndDecodesFullBackup() {
        val tx = Transaction(
            id = "11111111-1111-1111-1111-111111111111",
            title = "Coffee",
            amount = 4.5,
            dateMillis = 1_772_000_000_000L,
            categoryId = "builtin-food",
            type = TransactionType.EXPENSE,
            notes = "With friend",
            paymentMethod = PaymentMethod.CREDIT_CARD,
            cardLast4 = "4242",
        )
        val data = BackupData(
            transactions = listOf(tx),
            budgets = listOf(BudgetEntry("03-2026", 1200.0)),
            categoryBudgets = listOf(
                CategoryBudget("03-2026:builtin-food", "03-2026", "builtin-food", 300.0),
            ),
            recurringTransactions = listOf(
                RecurringTransaction(
                    id = "22222222-2222-2222-2222-222222222222",
                    title = "Rent",
                    amount = 900.0,
                    categoryId = "builtin-rent",
                    type = TransactionType.EXPENSE,
                    notes = null,
                    frequency = RecurrenceFrequency.MONTHLY,
                    nextDueDate = LocalDate.of(2026, 4, 1),
                    notifyWhenAdded = true,
                    enabled = true,
                ),
            ),
            savingsGoals = listOf(
                SavingsGoal(
                    id = "33333333-3333-3333-3333-333333333333",
                    name = "Trip",
                    targetAmount = 2000.0,
                    savedAmount = 250.0,
                    targetDate = LocalDate.of(2026, 12, 31),
                    colorHex = "#3474FF",
                    iconKey = "bank",
                ),
            ),
            notes = listOf(
                Note(
                    id = "44444444-4444-4444-4444-444444444444",
                    title = "Birthday",
                    body = "Buy cake",
                    dateEpochDay = LocalDate.of(2026, 5, 10).toEpochDay(),
                    reminderMillis = 1_772_500_000_000L,
                    isYearly = true,
                    isDone = false,
                    colorHex = "#4A74C4",
                    iconKey = "gift",
                    createdAtMillis = 1_771_000_000_000L,
                ),
            ),
            settings = BackupSettings(
                currency = "EUR",
                themeKey = AppTheme.DARK.key,
                defaultCategoryId = "builtin-food",
                shakeEnabled = true,
                dailyReminderEnabled = true,
                dailyReminderHour = 8,
                dailyReminderMinute = 30,
                quickAmounts = listOf(10.0, 20.0),
                openingBankBalance = 500.0,
                openingCashBalance = 40.0,
                openingBalancesSinceEpochDay = 20_000L,
                cardNicknames = mapOf("4242" to "Travel"),
                learnedCategoryRules = mapOf("coffee" to "builtin-food"),
                favouriteCategoryIds = listOf("builtin-food"),
                catalog = CategoryCatalog.initialState(),
            ),
        )

        val encoded = Backup.encode(data)
        val decoded = Backup.decodeBackup(encoded)

        assertEquals(1, decoded.transactions.size)
        val decodedTx = decoded.transactions.first()
        assertEquals(tx.id, decodedTx.id)
        assertEquals(tx.title, decodedTx.title)
        assertEquals(tx.amount, decodedTx.amount, 0.0001)
        assertEquals(tx.dateMillis, decodedTx.dateMillis)
        assertEquals(tx.paymentMethod, decodedTx.paymentMethod)
        assertEquals("4242", decodedTx.cardLast4)

        assertEquals(listOf(BudgetEntry("03-2026", 1200.0)), decoded.budgets)
        assertEquals(data.categoryBudgets, decoded.categoryBudgets)
        assertEquals(data.recurringTransactions, decoded.recurringTransactions)
        assertEquals(data.savingsGoals, decoded.savingsGoals)
        assertEquals(data.notes, decoded.notes)

        val settings = decoded.settings ?: error("Backup settings were not restored")
        assertEquals("EUR", settings.currency)
        assertEquals(AppTheme.DARK.key, settings.themeKey)
        assertEquals(8, settings.dailyReminderHour)
        assertEquals(30, settings.dailyReminderMinute)
        assertEquals(listOf(10.0, 20.0), settings.quickAmounts)
        assertEquals(500.0, settings.openingBankBalance, 0.0001)
        assertEquals(40.0, settings.openingCashBalance, 0.0001)
        assertEquals(20_000L, settings.openingBalancesSinceEpochDay)
        assertEquals(mapOf("4242" to "Travel"), settings.cardNicknames)
        assertEquals(mapOf("coffee" to "builtin-food"), settings.learnedCategoryRules)
        assertEquals(listOf("builtin-food"), settings.favouriteCategoryIds)
        assertEquals(CategoryCatalog.initialState(), settings.catalog)
    }

    @Test
    fun decodesLegacyTransactionArray() {
        val legacy = """
            [
              {
                "id": "11111111-1111-1111-1111-111111111111",
                "title": "Old purchase",
                "price": 3.25,
                "date": 795000000.0,
                "category": "food",
                "type": "expense",
                "notes": "legacy"
              }
            ]
        """.trimIndent()

        val result = Backup.decode(legacy)
        assertEquals(1, result.size)
        val tx = result.first()
        assertEquals("Old purchase", tx.title)
        assertEquals(3.25, tx.amount, 0.0001)
        assertEquals("builtin-food", tx.categoryId)
        assertEquals(TransactionType.EXPENSE, tx.type)
        assertEquals(PaymentMethod.UNSPECIFIED, tx.paymentMethod)
        assertNull(tx.cardLast4)

        val full = Backup.decodeBackup(legacy)
        assertTrue(full.budgets.isEmpty())
        assertTrue(full.notes.isEmpty())
        assertNull(full.settings)
    }

    @Test
    fun importSummaryListsRestoredSections() {
        assertEquals("Nothing to import.", BackupImportResult().summary())
        assertEquals(
            "Imported 2 transactions, 1 monthly budget, 1 category budget, 1 note, settings.",
            BackupImportResult(
                transactions = 2,
                budgets = 1,
                categoryBudgets = 1,
                notes = 1,
                settingsRestored = true,
            ).summary(),
        )
    }
}
