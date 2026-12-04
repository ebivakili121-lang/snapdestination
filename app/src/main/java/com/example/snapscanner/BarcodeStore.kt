
package com.example.snapscanner

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class BarcodeRecord(
    val barcode: String,
    val destination: Int
)

object BarcodeStore {

    private const val DATABASE_NAME = "snapdestination.db"
    private const val DATABASE_VERSION = 2
    private const val TABLE_NAME = "barcodes"

    private lateinit var dbHelper: DatabaseHelper
    private val lock = Any()

    fun initialize(context: Context) {
        synchronized(lock) {
            if (!::dbHelper.isInitialized) {
                dbHelper = DatabaseHelper(context.applicationContext)
            }
        }
    }

    fun normalize(value: String): String {
        val result = StringBuilder()

        for (char in value.trim()) {
            val digit = when (char) {
                in '۰'..'۹' -> char.code - '۰'.code
                in '٠'..'٩' -> char.code - '٠'.code
                else -> -1
            }

            if (digit >= 0) {
                result.append(('0'.code + digit).toChar())
            } else {
                result.append(char)
            }
        }

        return result.toString()
            .trim()
            .uppercase()
            .removePrefix("SHP")
            .substringBefore("_")
            .substringBefore("-")
            .trim()
    }

    fun assign(value: String): Int {
        val barcode = normalize(value)
        if (barcode.isBlank()) return -1

        synchronized(lock) {
            val db = dbHelper.writableDatabase

            val existing = getDestinationFromDb(db, barcode)
            if (existing != null) return existing

            val cursor = db.rawQuery(
                "SELECT COALESCE(MAX(destination), 0) + 1 FROM $TABLE_NAME",
                null
            )

            val destination = try {
                if (cursor.moveToFirst()) cursor.getInt(0) else 1
            } finally {
                cursor.close()
            }

            val values = ContentValues().apply {
                put("barcode", barcode)
                put("destination", destination)
                put("scanned", 0)
            }

            db.insertOrThrow(TABLE_NAME, null, values)
            return destination
        }
    }

    fun getDestination(value: String): Int? {
        val barcode = normalize(value)
        if (barcode.isBlank()) return null

        synchronized(lock) {
            return getDestinationFromDb(
                dbHelper.readableDatabase,
                barcode
            )
        }
    }

    fun markScanned(value: String): Boolean {
        val barcode = normalize(value)
        if (barcode.isBlank()) return false

        synchronized(lock) {
            val values = ContentValues().apply {
                put("scanned", 1)
            }

            val updated = dbHelper.writableDatabase.update(
                TABLE_NAME,
                values,
                "barcode = ?",
                arrayOf(barcode)
            )

            return updated > 0
        }
    }

    fun getUnscanned(): List<BarcodeRecord> {
        synchronized(lock) {
            val result = mutableListOf<BarcodeRecord>()

            val cursor = dbHelper.readableDatabase.query(
                TABLE_NAME,
                arrayOf("barcode", "destination"),
                "scanned = 0",
                null,
                null,
                null,
                "destination ASC"
            )

            cursor.use {
                while (it.moveToNext()) {
                    result.add(
                        BarcodeRecord(
                            barcode = it.getString(0),
                            destination = it.getInt(1)
                        )
                    )
                }
            }

            return result
        }
    }

    fun count(): Int {
        synchronized(lock) {
            val cursor = dbHelper.readableDatabase.rawQuery(
                "SELECT COUNT(*) FROM $TABLE_NAME",
                null
            )

            return try {
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            } finally {
                cursor.close()
            }
        }
    }

    // پاک کردن تمام اطلاعات دوره قبلی
    fun clearAll() {
        synchronized(lock) {
            dbHelper.writableDatabase.delete(
                TABLE_NAME,
                null,
                null
            )
        }
    }

    private fun getDestinationFromDb(
        db: SQLiteDatabase,
        barcode: String
    ): Int? {
        val cursor = db.query(
            TABLE_NAME,
            arrayOf("destination"),
            "barcode = ?",
            arrayOf(barcode),
            null,
            null,
            null
        )

        return try {
            if (cursor.moveToFirst()) cursor.getInt(0) else null
        } finally {
            cursor.close()
        }
    }

    private class DatabaseHelper(context: Context) :
        SQLiteOpenHelper(
            context,
            DATABASE_NAME,
            null,
            DATABASE_VERSION
        ) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE $TABLE_NAME (
                    barcode TEXT PRIMARY KEY,
                    destination INTEGER NOT NULL UNIQUE,
                    scanned INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
        }

        override fun onUpgrade(
            db: SQLiteDatabase,
            oldVersion: Int,
            newVersion: Int
        ) {
            if (oldVersion < 2) {
                db.execSQL(
                    "ALTER TABLE $TABLE_NAME ADD COLUMN scanned INTEGER NOT NULL DEFAULT 0"
                )
            }
        }
    }
}
