package com.asistan.app

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Locale

class PlansActivity : AppCompatActivity() {

    private lateinit var db: MsgDb
    private lateinit var adapter: PlanAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_plans)
        db = MsgDb(this)

        adapter = PlanAdapter(
            emptyList(),
            onClick = { plan ->
                db.setPlanDone(plan.id, !plan.done)
                if (!plan.done) PlanAlarms.cancel(this, plan.id) else PlanAlarms.schedule(
                    this, Plan(plan.id, plan.title, plan.whenMillis, false)
                )
                refresh()
            },
            onLongClick = { plan ->
                db.deletePlan(plan.id)
                PlanAlarms.cancel(this, plan.id)
                Toast.makeText(this, "Silindi: ${plan.title}", Toast.LENGTH_SHORT).show()
                refresh()
            }
        )

        val list = findViewById<RecyclerView>(R.id.list)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        val title = findViewById<EditText>(R.id.title)
        val whenText = findViewById<EditText>(R.id.whenText)
        findViewById<Button>(R.id.add).setOnClickListener {
            val t = title.text.toString().trim()
            if (t.isEmpty()) return@setOnClickListener
            val whenMillis = try {
                SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR"))
                    .parse(whenText.text.toString().trim())?.time ?: System.currentTimeMillis()
            } catch (e: Exception) {
                System.currentTimeMillis()
            }
            val id = db.addPlan(t, whenMillis)
            PlanAlarms.schedule(this, Plan(id, t, whenMillis, false))
            title.setText("")
            refresh()
        }

        refresh()
    }

    private fun refresh() {
        adapter.submit(db.plans(true))
    }
}
