package com.asistan.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PlanAdapter(
    private var items: List<Plan>,
    private val onClick: (Plan) -> Unit,
    private val onLongClick: (Plan) -> Unit
) : RecyclerView.Adapter<PlanAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.title)
        val whenText: TextView = v.findViewById(R.id.whenText)
    }

    fun submit(list: List<Plan>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_plan, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val p = items[position]
        holder.title.text = (if (p.done) "✓ " else "") + p.title
        holder.whenText.text = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR"))
            .format(Date(p.whenMillis))
        holder.itemView.setOnClickListener { onClick(p) }
        holder.itemView.setOnLongClickListener {
            onLongClick(p)
            true
        }
    }
}
