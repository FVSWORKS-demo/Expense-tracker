package com.innout.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** One overall monthly budget entry inside a backup. */
data class BudgetEntry(val monthKey: String, val amount: Double)

/** Everything stored long-term on the device, ready to be serialised to one JSON file. */
data class BackupData(
    val transactions: List<Transaction> = emptyList(),
    val budgets: List<BudgetEntry> = emptyList(),
    val categoryBudgets: List<CategoryBudget> = emptyList(),
    val recurringTransactions: List<RecurringTransaction> = emptyList(),
    val savingsGoals: List<SavingsGoal> = emptyList(),
    val notes: List<Note> = emptyList(),
    val settings: BackupSettings? = null,
)

/**
 * User preferences included in a backup. Device-specific values (backup folder URI, update source,
 * dismissed update ids, pending captures, last quick-add state) are intentionally left out.
 */
data class BackupSettings(
    val currency: String = "USD",
    val themeKey: String = AppTheme.SYSTEM.key,
    val defaultCategoryId: String = BuiltInCategory.FOOD.categoryId,
    val defaultPaymentMethodKey: String = PaymentMethod.UNSPECIFIED.key,
    val shakeEnabled: Boolean = false,
    val shakeSensitivityKey: String = "medium",
    val biometricLockEnabled: Boolean = false,
    val maskWidgetAmounts: Boolean = false,
    val maskAppAmounts: Boolean = false,
    val cardNicknames: Map<String, String> = emptyMap(),
    val showCardBreakdownOnHome: Boolean = true,
    val promptUnknownCardFromSms: Boolean = true,
    val reviewCapturesBeforeSaving: Boolean = true,
    val dailyReminderEnabled: Boolean = false,
    val dailyReminderHour: Int = 20,
    val dailyReminderMinute: Int = 0,
    val learnedCategoryRules: Map<String, String> = emptyMap(),
    val learnedPaymentMethodRules: Map<String, String> = emptyMap(),
    val favouriteCategoryIds: List<String> = emptyList(),
    val quickAmounts: List<Double> = listOf(50.0, 100.0, 250.0, 500.0, 1000.0),
    val openingBankBalance: Double = 0.0,
    val openingCashBalance: Double = 0.0,
    val openingBalancesSinceEpochDay: Long = 0L,
    val carryForwardEnabled: Boolean = true,
    val autoCaptureNotificationsEnabled: Boolean = false,
    val autoCaptureSmsEnabled: Boolean = false,
    val catalog: CategoryCatalogState = CategoryCatalog.initialState(),
)

/** Counts returned by an import so the UI can explain what was restored. */
data class BackupImportResult(
    val transactions: Int = 0,
    val budgets: Int = 0,
    val categoryBudgets: Int = 0,
    val recurringTransactions: Int = 0,
    val savingsGoals: Int = 0,
    val notes: Int = 0,
    val settingsRestored: Boolean = false,
) {
    fun summary(): String {
        val parts = buildList {
            if (transactions > 0) add("$transactions transaction${if (transactions == 1) "" else "s"}")
            if (budgets > 0) add("$budgets monthly budget${if (budgets == 1) "" else "s"}")
            if (categoryBudgets > 0) add("$categoryBudgets category budget${if (categoryBudgets == 1) "" else "s"}")
            if (recurringTransactions > 0) add("$recurringTransactions recurring rule${if (recurringTransactions == 1) "" else "s"}")
            if (savingsGoals > 0) add("$savingsGoals savings goal${if (savingsGoals == 1) "" else "s"}")
            if (notes > 0) add("$notes note${if (notes == 1) "" else "s"}")
            if (settingsRestored) add("settings")
        }
        return if (parts.isEmpty()) "Nothing to import." else "Imported ${parts.joinToString(", ")}."
    }
}

/**
 * Reads and writes JSON backups.
 *
 * Version 2 is a single JSON object with `transactions`, `budgets`, `categoryBudgets`,
 * `recurringTransactions`, `savingsGoals`, `notes` and `settings`. Transaction entries keep the
 * original shape (`{ id, title, price, date, category, type, categoryID, notes, paymentMethod,
 * cardLast4 }`) with numeric dates as seconds since 2001-01-01 UTC (ISO-8601 strings are also
 * accepted on import).
 *
 * Legacy backups that are a bare top-level JSON array of transactions are still accepted by
 * [decodeBackup] and [decode].
 */
object Backup {
    /** Seconds between the Unix epoch (1970) and the 2001-01-01 numeric backup epoch. */
    private const val REFERENCE_EPOCH_OFFSET_SECONDS = 978_307_200.0
    private const val VERSION = 2

    private val json = Json { prettyPrint = true }
    private val catalogJson = Json { ignoreUnknownKeys = true }

    fun encode(data: BackupData): String {
        val root = buildJsonObject {
            put("version", VERSION)
            put("exportedAt", Instant.now().toString())
            put("transactions", buildJsonArray {
                for (t in data.transactions.sortedBy { it.dateMillis }) add(encodeTransaction(t))
            })
            put("budgets", buildJsonArray {
                for (b in data.budgets.sortedBy { it.monthKey }) {
                    add(buildJsonObject {
                        put("monthKey", b.monthKey)
                        put("amount", b.amount)
                    })
                }
            })
            put("categoryBudgets", buildJsonArray {
                for (b in data.categoryBudgets.sortedBy { it.id }) {
                    add(buildJsonObject {
                        put("monthKey", b.monthKey)
                        put("categoryId", b.categoryId)
                        put("amount", b.amount)
                    })
                }
            })
            put("recurringTransactions", buildJsonArray {
                for (r in data.recurringTransactions.sortedBy { it.id }) {
                    add(buildJsonObject {
                        put("id", r.id)
                        put("title", r.title)
                        put("amount", r.amount)
                        put("categoryId", r.categoryId)
                        put("type", r.type.key)
                        if (r.notes != null) put("notes", r.notes)
                        put("frequency", r.frequency.key)
                        put("nextDueDate", r.nextDueDate.toString())
                        put("notifyWhenAdded", r.notifyWhenAdded)
                        put("enabled", r.enabled)
                    })
                }
            })
            put("savingsGoals", buildJsonArray {
                for (g in data.savingsGoals.sortedBy { it.id }) {
                    add(buildJsonObject {
                        put("id", g.id)
                        put("name", g.name)
                        put("targetAmount", g.targetAmount)
                        put("savedAmount", g.savedAmount)
                        if (g.targetDate != null) put("targetDate", g.targetDate.toString())
                        put("colorHex", g.colorHex)
                        put("iconKey", g.iconKey)
                    })
                }
            })
            put("notes", buildJsonArray {
                for (n in data.notes.sortedBy { it.id }) {
                    add(buildJsonObject {
                        put("id", n.id)
                        put("title", n.title)
                        if (n.body != null) put("body", n.body)
                        put("dateEpochDay", n.dateEpochDay)
                        if (n.reminderMillis != null) put("reminderMillis", n.reminderMillis)
                        put("isYearly", n.isYearly)
                        put("isDone", n.isDone)
                        put("colorHex", n.colorHex)
                        put("iconKey", n.iconKey)
                        put("createdAtMillis", n.createdAtMillis)
                    })
                }
            })
            data.settings?.let { put("settings", encodeSettings(it)) }
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    /** Convenience overload for callers that only have transactions. */
    fun encode(transactions: List<Transaction>): String = encode(BackupData(transactions = transactions))

    /**
     * Decodes a full v2 backup object or a legacy top-level transaction array.
     * @throws IllegalArgumentException when the text is not a valid backup.
     */
    fun decodeBackup(text: String): BackupData {
        val root = try {
            Json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("This file isn't valid JSON.", e)
        }
        return when (root) {
            is JsonArray -> BackupData(transactions = root.map { parseTransaction(it) })
            is JsonObject -> parseBackupObject(root)
            else -> throw IllegalArgumentException("Expected a backup object or a list of transactions.")
        }
    }

    /** Transaction-only view, kept for compatibility with the legacy array format. */
    fun decode(text: String): List<Transaction> = decodeBackup(text).transactions

    private fun encodeTransaction(t: Transaction): JsonObject = buildJsonObject {
        put("id", t.id.uppercase())
        put("title", t.title)
        put("price", t.amount)
        put("date", t.dateMillis / 1000.0 - REFERENCE_EPOCH_OFFSET_SECONDS)
        // Keep standard `category` key populated for compatibility; `categoryID` stores the exact id.
        put("category", legacyCategoryKey(t.categoryId))
        put("type", t.type.key)
        put("categoryID", t.categoryId)
        if (t.notes != null) put("notes", t.notes)
        if (t.paymentMethod != PaymentMethod.UNSPECIFIED) put("paymentMethod", t.paymentMethod.key)
        if (t.cardLast4 != null) put("cardLast4", t.cardLast4)
    }

    private fun encodeSettings(s: BackupSettings): JsonObject = buildJsonObject {
        put("currency", s.currency)
        put("theme", s.themeKey)
        put("defaultCategoryId", s.defaultCategoryId)
        put("defaultPaymentMethod", s.defaultPaymentMethodKey)
        put("shakeEnabled", s.shakeEnabled)
        put("shakeSensitivity", s.shakeSensitivityKey)
        put("biometricLockEnabled", s.biometricLockEnabled)
        put("maskWidgetAmounts", s.maskWidgetAmounts)
        put("maskAppAmounts", s.maskAppAmounts)
        put("cardNicknames", buildJsonObject { s.cardNicknames.forEach { (k, v) -> put(k, v) } })
        put("showCardBreakdownOnHome", s.showCardBreakdownOnHome)
        put("promptUnknownCardFromSms", s.promptUnknownCardFromSms)
        put("reviewCapturesBeforeSaving", s.reviewCapturesBeforeSaving)
        put("dailyReminderEnabled", s.dailyReminderEnabled)
        put("dailyReminderHour", s.dailyReminderHour)
        put("dailyReminderMinute", s.dailyReminderMinute)
        put("learnedCategoryRules", buildJsonObject { s.learnedCategoryRules.forEach { (k, v) -> put(k, v) } })
        put("learnedPaymentMethodRules", buildJsonObject { s.learnedPaymentMethodRules.forEach { (k, v) -> put(k, v) } })
        put("favouriteCategoryIds", buildJsonArray { s.favouriteCategoryIds.forEach { add(it) } })
        put("quickAmounts", buildJsonArray { s.quickAmounts.forEach { add(it) } })
        put("openingBankBalance", s.openingBankBalance)
        put("openingCashBalance", s.openingCashBalance)
        put("openingBalancesSinceEpochDay", s.openingBalancesSinceEpochDay)
        put("carryForwardEnabled", s.carryForwardEnabled)
        put("autoCaptureNotificationsEnabled", s.autoCaptureNotificationsEnabled)
        put("autoCaptureSmsEnabled", s.autoCaptureSmsEnabled)
        put("catalog", catalogJson.encodeToJsonElement(CategoryCatalogState.serializer(), s.catalog))
    }

    private fun parseBackupObject(root: JsonObject): BackupData {
        val transactions = root.array("transactions")?.map { parseTransaction(it) } ?: emptyList()
        val budgets = root.array("budgets")?.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val monthKey = obj.text("monthKey")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val amount = obj.decimal("amount") ?: return@mapNotNull null
            if (amount > 0.0 && amount.isFinite()) BudgetEntry(monthKey, amount) else null
        } ?: emptyList()
        val categoryBudgets = root.array("categoryBudgets")?.mapNotNull { parseCategoryBudget(it) } ?: emptyList()
        val recurring = root.array("recurringTransactions")?.mapNotNull { parseRecurring(it) } ?: emptyList()
        val goals = root.array("savingsGoals")?.mapNotNull { parseGoal(it) } ?: emptyList()
        val notes = root.array("notes")?.mapNotNull { parseNote(it) } ?: emptyList()
        val settings = (root["settings"] as? JsonObject)?.let { parseSettings(it) }
        return BackupData(
            transactions = transactions,
            budgets = budgets,
            categoryBudgets = categoryBudgets,
            recurringTransactions = recurring,
            savingsGoals = goals,
            notes = notes,
            settings = settings,
        )
    }

    private fun legacyCategoryKey(categoryId: String): String =
        BuiltInCategory.fromCategoryId(categoryId)?.key ?: BuiltInCategory.OTHERS.key

    private fun parseTransaction(element: JsonElement): Transaction {
        val obj = element as? JsonObject ?: throw IllegalArgumentException("Unexpected entry in file.")
        val title = obj.text("title") ?: throw IllegalArgumentException("A transaction is missing its title.")
        val price = obj.decimal("price")
            ?: throw IllegalArgumentException("\"$title\" is missing its price.")
        val date = parseDate(obj["date"] as? JsonPrimitive)
            ?: throw IllegalArgumentException("\"$title\" has an unreadable date.")

        val legacyCategory = BuiltInCategory.fromKey(obj.text("category")) ?: BuiltInCategory.OTHERS
        val categoryId = obj.text("categoryID")?.takeIf { it.isNotEmpty() } ?: legacyCategory.categoryId

        val id = obj.text("id")?.let { raw -> runCatching { UUID.fromString(raw).toString() }.getOrNull() }
            ?: UUID.randomUUID().toString()

        return Transaction(
            id = id,
            title = title,
            amount = price,
            dateMillis = date,
            categoryId = categoryId,
            type = TransactionType.fromKey(obj.text("type")),
            notes = obj.text("notes")?.takeIf { it.isNotEmpty() },
            paymentMethod = PaymentMethod.fromKey(obj.text("paymentMethod")),
            cardLast4 = obj.text("cardLast4")?.takeIf { it.isNotEmpty() },
        )
    }

    private fun parseCategoryBudget(element: JsonElement): CategoryBudget? {
        val obj = element as? JsonObject ?: return null
        val monthKey = obj.text("monthKey")?.takeIf { it.isNotBlank() } ?: return null
        val categoryId = obj.text("categoryId")?.takeIf { it.isNotBlank() } ?: return null
        val amount = obj.decimal("amount") ?: return null
        if (amount <= 0.0 || !amount.isFinite()) return null
        return CategoryBudget(
            id = "$monthKey:$categoryId",
            monthKey = monthKey,
            categoryId = categoryId,
            amount = amount,
        )
    }

    private fun parseRecurring(element: JsonElement): RecurringTransaction? {
        val obj = element as? JsonObject ?: return null
        val title = obj.text("title")?.takeIf { it.isNotBlank() } ?: return null
        val amount = obj.decimal("amount")?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val nextDue = obj.text("nextDueDate")?.let { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() }
            ?: return null
        val id = obj.text("id")?.let { raw -> runCatching { UUID.fromString(raw).toString() }.getOrNull() }
            ?: UUID.randomUUID().toString()
        return RecurringTransaction(
            id = id,
            title = title,
            amount = amount,
            categoryId = obj.text("categoryId")?.takeIf { it.isNotBlank() } ?: BuiltInCategory.OTHERS.categoryId,
            type = TransactionType.fromKey(obj.text("type")),
            notes = obj.text("notes")?.takeIf { it.isNotEmpty() },
            frequency = RecurrenceFrequency.fromKey(obj.text("frequency")),
            nextDueDate = nextDue,
            notifyWhenAdded = obj.flag("notifyWhenAdded") ?: true,
            enabled = obj.flag("enabled") ?: true,
        )
    }

    private fun parseGoal(element: JsonElement): SavingsGoal? {
        val obj = element as? JsonObject ?: return null
        val name = obj.text("name")?.takeIf { it.isNotBlank() } ?: return null
        val target = obj.decimal("targetAmount")?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val saved = (obj.decimal("savedAmount") ?: 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val id = obj.text("id")?.let { raw -> runCatching { UUID.fromString(raw).toString() }.getOrNull() }
            ?: UUID.randomUUID().toString()
        return SavingsGoal(
            id = id,
            name = name,
            targetAmount = target,
            savedAmount = saved,
            targetDate = obj.text("targetDate")?.let { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() },
            colorHex = obj.text("colorHex") ?: "#3474FF",
            iconKey = obj.text("iconKey") ?: "bank",
        )
    }

    private fun parseNote(element: JsonElement): Note? {
        val obj = element as? JsonObject ?: return null
        val title = obj.text("title")?.takeIf { it.isNotBlank() } ?: return null
        val dateEpochDay = obj.integer("dateEpochDay") ?: return null
        val id = obj.text("id")?.let { raw -> runCatching { UUID.fromString(raw).toString() }.getOrNull() }
            ?: UUID.randomUUID().toString()
        return Note(
            id = id,
            title = title,
            body = obj.text("body")?.takeIf { it.isNotEmpty() },
            dateEpochDay = dateEpochDay,
            reminderMillis = obj.integer("reminderMillis"),
            isYearly = obj.flag("isYearly") ?: false,
            isDone = obj.flag("isDone") ?: false,
            colorHex = obj.text("colorHex") ?: Note.DEFAULT_COLOR,
            iconKey = obj.text("iconKey") ?: Note.DEFAULT_ICON,
            createdAtMillis = obj.integer("createdAtMillis") ?: System.currentTimeMillis(),
        )
    }

    private fun parseSettings(obj: JsonObject): BackupSettings {
        val defaults = BackupSettings()

        fun stringMap(key: String): Map<String, String> {
            val mapObj = obj[key] as? JsonObject ?: return emptyMap()
            return mapObj.mapNotNull { (k, v) ->
                val value = (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
                if (value == null) null else k to value
            }.toMap()
        }

        fun stringList(key: String): List<String> =
            (obj[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.contentOrNull }
                ?: emptyList()

        fun positiveDoubles(key: String): List<Double> =
            (obj[key] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
                ?.filter { it > 0.0 && it.isFinite() }
                ?.distinct()
                ?: emptyList()

        val catalog = (obj["catalog"] as? JsonObject)?.let {
            runCatching { catalogJson.decodeFromJsonElement(CategoryCatalogState.serializer(), it) }.getOrNull()
        } ?: defaults.catalog

        return BackupSettings(
            currency = obj.text("currency") ?: defaults.currency,
            themeKey = obj.text("theme") ?: defaults.themeKey,
            defaultCategoryId = obj.text("defaultCategoryId") ?: defaults.defaultCategoryId,
            defaultPaymentMethodKey = obj.text("defaultPaymentMethod") ?: defaults.defaultPaymentMethodKey,
            shakeEnabled = obj.flag("shakeEnabled") ?: defaults.shakeEnabled,
            shakeSensitivityKey = obj.text("shakeSensitivity") ?: defaults.shakeSensitivityKey,
            biometricLockEnabled = obj.flag("biometricLockEnabled") ?: defaults.biometricLockEnabled,
            maskWidgetAmounts = obj.flag("maskWidgetAmounts") ?: defaults.maskWidgetAmounts,
            maskAppAmounts = obj.flag("maskAppAmounts") ?: defaults.maskAppAmounts,
            cardNicknames = stringMap("cardNicknames"),
            showCardBreakdownOnHome = obj.flag("showCardBreakdownOnHome") ?: defaults.showCardBreakdownOnHome,
            promptUnknownCardFromSms = obj.flag("promptUnknownCardFromSms") ?: defaults.promptUnknownCardFromSms,
            reviewCapturesBeforeSaving = obj.flag("reviewCapturesBeforeSaving") ?: defaults.reviewCapturesBeforeSaving,
            dailyReminderEnabled = obj.flag("dailyReminderEnabled") ?: defaults.dailyReminderEnabled,
            dailyReminderHour = (obj.integer("dailyReminderHour")?.toInt() ?: defaults.dailyReminderHour).coerceIn(0, 23),
            dailyReminderMinute = (obj.integer("dailyReminderMinute")?.toInt() ?: defaults.dailyReminderMinute).coerceIn(0, 59),
            learnedCategoryRules = stringMap("learnedCategoryRules"),
            learnedPaymentMethodRules = stringMap("learnedPaymentMethodRules"),
            favouriteCategoryIds = stringList("favouriteCategoryIds"),
            quickAmounts = positiveDoubles("quickAmounts").ifEmpty { defaults.quickAmounts },
            openingBankBalance = obj.decimal("openingBankBalance") ?: defaults.openingBankBalance,
            openingCashBalance = obj.decimal("openingCashBalance") ?: defaults.openingCashBalance,
            openingBalancesSinceEpochDay = obj.integer("openingBalancesSinceEpochDay") ?: defaults.openingBalancesSinceEpochDay,
            carryForwardEnabled = obj.flag("carryForwardEnabled") ?: defaults.carryForwardEnabled,
            autoCaptureNotificationsEnabled = obj.flag("autoCaptureNotificationsEnabled")
                ?: defaults.autoCaptureNotificationsEnabled,
            autoCaptureSmsEnabled = obj.flag("autoCaptureSmsEnabled") ?: defaults.autoCaptureSmsEnabled,
            catalog = catalog,
        )
    }

    private fun parseDate(primitive: JsonPrimitive?): Long? {
        primitive ?: return null
        primitive.doubleOrNull?.let { seconds ->
            return ((seconds + REFERENCE_EPOCH_OFFSET_SECONDS) * 1000).toLong()
        }
        val text = primitive.contentOrNull ?: return null
        return runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
    }

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.decimal(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.integer(key: String): Long? =
        (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

    private fun JsonObject.flag(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull

    private fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray
}
