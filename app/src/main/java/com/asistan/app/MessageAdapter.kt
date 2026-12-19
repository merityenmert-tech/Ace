package com.asistan.app

import android.content.ClipData
import android.content.ClipboardManager
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MessageAdapter(private var items: List<Message>) :
    RecyclerView.Adapter<MessageAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val row: LinearLayout = v.findViewById(R.id.row)
        val bubble: LinearLayout = v.findViewById(R.id.bubble)
        val sender: TextView = v.findViewById(R.id.sender)
        val text: TextView = v.findViewById(R.id.text)
        val meta: TextView = v.findViewById(R.id.meta)
    }

    fun submit(list: List<Message>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_message, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val m = items[position]
        val df = SimpleDateFormat("HH:mm", Locale.getDefault())
        if (m.outgoing) {
            holder.row.gravity = Gravity.END
            holder.bubble.setBackgroundResource(R.drawable.bg_bubble_user)
            holder.sender.text = "Ben"
        } else {
            holder.row.gravity = Gravity.START
            holder.bubble.setBackgroundResource(R.drawable.bg_bubble_assistant)
            holder.sender.text = "${m.sender} · ${m.app}"
        }
        holder.text.text = m.text
        holder.meta.text = df.format(Date(m.ts))
        // Basılı tut: mesajı (kodu) panoya kopyala
        holder.bubble.setOnLongClickListener { v ->
            val cm = v.context.getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("Asistan", m.text))
            Toast.makeText(v.context, "Kopyalandı", Toast.LENGTH_SHORT).show()
            true
        }
    }
}
