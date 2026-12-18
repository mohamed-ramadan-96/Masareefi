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
    version = 2,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): MasareefiDao

    companion object {
        const val DB_NAME = "masareefi.db"
        const val SCHEMA_VERSION = 2

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }

        /** Closes Room so the database file can be copied/replaced (backup). */
        fun closeInstance() {
            synchronized(this) {
                instance?.close()
                instance = null
            }
        }
    }
}
