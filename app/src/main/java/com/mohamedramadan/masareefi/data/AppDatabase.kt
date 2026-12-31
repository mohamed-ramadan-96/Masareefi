package com.mohamedramadan.masareefi.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mohamedramadan.masareefi.domain.FlowType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

class Converters {
    @TypeConverter
    fun flowTypeToString(type: FlowType): String = type.name

    @TypeConverter
    fun stringToFlowType(value: String): FlowType = FlowType.valueOf(value)
}

/**
 * v1 -> v2: bills can be paid in installments.
 *
 * A new `bill_payments` table holds one row per installment. A bill that was
 * marked paid in v1 becomes a single payment of its actual paid amount
 * (falling back to the default amount). `month_bills` is then recreated
 * without the old `paid` / `actualPaidCents` columns. No user data is lost.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `bill_payments` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`monthBillId` INTEGER NOT NULL, " +
                "`amountCents` INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_bill_payments_monthBillId` " +
                "ON `bill_payments` (`monthBillId`)"
        )
        // Paid v1 bills become one installment each, at the actual amount.
        db.execSQL(
            "INSERT INTO `bill_payments` (`monthBillId`, `amountCents`) " +
                "SELECT `id`, COALESCE(`actualPaidCents`, `defaultAmountCents`) " +
                "FROM `month_bills` WHERE `paid` = 1"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `month_bills_new` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`monthKey` TEXT NOT NULL, " +
                "`templateId` INTEGER, " +
                "`name` TEXT NOT NULL, " +
                "`defaultAmountCents` INTEGER NOT NULL, " +
                "`sortOrder` INTEGER NOT NULL)"
        )
        db.execSQL(
            "INSERT INTO `month_bills_new` " +
                "(`id`, `monthKey`, `templateId`, `name`, `defaultAmountCents`, `sortOrder`) " +
                "SELECT `id`, `monthKey`, `templateId`, `name`, `defaultAmountCents`, `sortOrder` " +
                "FROM `month_bills`"
        )
        db.execSQL("DROP TABLE `month_bills`")
        db.execSQL("ALTER TABLE `month_bills_new` RENAME TO `month_bills`")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_month_bills_monthKey` " +
                "ON `month_bills` (`monthKey`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_month_bills_templateId` " +
                "ON `month_bills` (`templateId`)"
        )
    }
}

/** v2 -> v3: each bill payment records when it was paid. Old rows stay null. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `bill_payments` ADD COLUMN `paidAtMillis` INTEGER")
    }
}

/** v3 -> v4: a month can carry its own starting-amount override. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `months` ADD COLUMN `overrideAmountCents` INTEGER")
    }
}

@Database(
    entities = [
        SettingsEntity::class,
        BillTemplateEntity::class,
        MonthEntity::class,
        MonthBillEntity::class,
        BillPaymentEntity::class,
        VariableExpenseEntity::class,
        FlowEntity::class
    ],
    version = 4,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): MasareefiDao

    companion object {
        const val DB_NAME = "masareefi.db"
        const val SCHEMA_VERSION = 4

        private val _instanceFlow = MutableStateFlow<AppDatabase?>(null)

        /**
         * The live Room instance, or null while a restore is swapping the
         * database file. The data layer collects this and rebinds to the
         * new instance in place, so a restore needs no process restart
         * (and shows no flash): flows keep their last value while null,
         * then emit the restored data.
         */
        val instanceFlow: StateFlow<AppDatabase?> = _instanceFlow.asStateFlow()

        /** True between closeForRestore() and reopenAfterRestore(). */
        @Volatile
        private var swapping = false

        fun get(context: Context): AppDatabase =
            _instanceFlow.value ?: synchronized(this) {
                _instanceFlow.value ?: run {
                    check(!swapping) {
                        "قاعدة البيانات بتتستبدل دلوقتي، حاول تاني بعد الاستعادة."
                    }
                    Room.databaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java,
                        DB_NAME
                    ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build()
                        .also { _instanceFlow.value = it }
                }
            }

        /**
         * The current instance for a read/write: creates it on first use,
         * or waits out an in-progress restore swap instead of reopening
         * the old file mid-swap. Writes issued during a restore therefore
         * land on the restored database, never on the closed one.
         */
        suspend fun awaitInstance(context: Context): AppDatabase {
            _instanceFlow.value?.let { return it }
            if (!swapping) return get(context)
            return instanceFlow.filterNotNull().first()
        }

        /**
         * Closes Room so a restore can replace the database file. Until
         * reopenAfterRestore(), instanceFlow is null (flows hold their
         * last value) and get() refuses to reopen the old file.
         */
        fun closeForRestore() {
            synchronized(this) {
                swapping = true
                _instanceFlow.value?.close()
                _instanceFlow.value = null
            }
        }

        /**
         * Reopens Room on the swapped-in (or rolled-back) file and
         * publishes the new instance, rebinding every collector. Forces
         * the file open so a bad restore fails here, while rollback is
         * still possible, instead of on the next user action.
         */
        fun reopenAfterRestore(context: Context): AppDatabase =
            synchronized(this) {
                swapping = false
                try {
                    get(context).also { it.openHelper.writableDatabase }
                } catch (error: Exception) {
                    _instanceFlow.value?.close()
                    _instanceFlow.value = null
                    throw error
                }
            }
    }
}
