package com.asistan.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class MsgDb(context: Context) : SQLiteOpenHelper(context, "asistan.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT,sender TEXT NOT NULL,app TEXT NOT NULL,text TEXT NOT NULL,outgoing INTEGER NOT NULL DEFAULT 0,ts INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE plans (id INTEGER PRIMARY KEY AUTOINCREMENT,title TEXT NOT NULL,whenMillis INTEGER NOT NULL,done INTEGER NOT NULL DEFAULT 0)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS messages")
        db.execSQL("DROP TABLE IF EXISTS plans")
        onCreate(db)
    }

    fun addMessage(sender: String, app: String, text: String, outgoing: Boolean): Long {
        val v = ContentValues()
        v.put("sender", sender)
        v.put("app", app)
        v.put("text", text)
        v.put("outgoing", if (outgoing) 1 else 0)
        v.put("ts", System.currentTimeMillis())
        return writableDatabase.insert("messages", null, v)
    }

    /** Son [limit] mesajı eskiden yeniye sıralı döndürür. */
    fun recentMessages(limit: Int = 200): List<Message> {
        val out = ArrayList<Message>()
        // En yeni N kaydı al (DESC), sonra eskiden yeniye çevir.
        readableDatabase.query(
            "messages", null, null, null, null, null, "ts DESC", limit.toString()
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Message(
                        c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
                        c.getInt(4) == 1, c.getLong(5)
                    )
                )
            }
        }
        out.reverse()
        return out
    }

    fun clearMessages() {
        writableDatabase.delete("messages", null, null)
    }

    fun addPlan(title: String, whenMillis: Long): Long {
        val v = ContentValues()
        v.put("title", title)
        v.put("whenMillis", whenMillis)
        v.put("done", 0)
        return writableDatabase.insert("plans", null, v)
    }

    fun plans(includeDone: Boolean = true): List<Plan> {
        val out = ArrayList<Plan>()
        val sel = if (includeDone) null else "done = 0"
        readableDatabase.query("plans", null, sel, null, null, null, "whenMillis ASC").use { c ->
            while (c.moveToNext()) {
                out.add(Plan(c.getLong(0), c.getString(1), c.getLong(2), c.getInt(3) == 1))
            }
        }
        return out
    }

    fun setPlanDone(id: Long, done: Boolean) {
        val v = ContentValues()
        v.put("done", if (done) 1 else 0)
        writableDatabase.update("plans", v, "id = ?", arrayOf(id.toString()))
    }

    fun deletePlan(id: Long) {
        writableDatabase.delete("plans", "id = ?", arrayOf(id.toString()))
    }
}
