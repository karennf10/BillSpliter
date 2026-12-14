package com.example.billspliter

import android.app.AlertDialog
import android.graphics.Color
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import java.text.NumberFormat
import java.util.Locale

class ParticipantAdapter(
    private val participants: MutableList<Participant>,
    private var maxTotalBill: Long,
    private val onAmountEdited: (editedIndex: Int, newAmount: Long) -> Unit,
    private val onDataChanged: () -> Unit
) : RecyclerView.Adapter<ParticipantAdapter.ViewHolder>() {

    private val rupiahFormat = NumberFormat.getNumberInstance(Locale("id", "ID"))

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvAvatar: TextView = view.findViewById(R.id.tvAvatar)
        val tvName: TextView = view.findViewById(R.id.tvParticipantName)
        val btnStatusPaid: TextView = view.findViewById(R.id.tvStatusPaid)
        val tvAmount: TextView = view.findViewById(R.id.tvParticipantAmount)
        val seekBar: SeekBar = view.findViewById(R.id.seekBarAmount)
        val btnDelete: ImageButton = view.findViewById(R.id.btnDeleteParticipant)
    }

    fun updateTotalBill(newTotal: Long) {
        maxTotalBill = newTotal
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_participant, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val person = participants[position]

        val initials = person.name.trim().take(2).uppercase()
        holder.tvAvatar.text = initials.ifEmpty { "?" }

        // Tampilkan nama + rincian barang jika ada
        holder.tvName.text = if (person.itemNote.isNotEmpty()) {
            "${person.name} (${person.itemNote})"
        } else {
            person.name
        }

        holder.tvAmount.text = "Rp ${rupiahFormat.format(person.amount)}"

        if (person.isPaid) {
            holder.btnStatusPaid.text = "✓ Lunas"
            holder.btnStatusPaid.setBackgroundResource(R.drawable.bg_badge_paid)
            holder.btnStatusPaid.setTextColor(Color.parseColor("#1E7E48"))
        } else {
            holder.btnStatusPaid.text = "Belum Lunas"
            holder.btnStatusPaid.setBackgroundResource(R.drawable.bg_badge_unpaid)
            holder.btnStatusPaid.setTextColor(Color.parseColor("#E04F5F"))
        }

        // Klik tombol Lunas / Belum Lunas
        holder.btnStatusPaid.setOnClickListener {
            person.isPaid = !person.isPaid
            notifyItemChanged(holder.adapterPosition)
            onDataChanged()
        }

        // Klik nominal Rp di kartu anggota untuk ubah jumlah bayar (otomatis hitung sisa untuk anggota lain)
        holder.tvAmount.setOnClickListener { view ->
            val context = view.context
            val idx = holder.adapterPosition
            if (idx == RecyclerView.NO_POSITION) return@setOnClickListener

            val otherSum = participants.filterIndexed { i, _ -> i != idx }.sumOf { it.amount }
            val maxAllowed = if (maxTotalBill > 0) (maxTotalBill - otherSum).coerceAtLeast(0L) else Long.MAX_VALUE

            val etAmount = EditText(context).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                hint = if (maxTotalBill > 0) "Maksimal Rp ${rupiahFormat.format(maxAllowed)}" else "Masukkan nominal Rp"
                if (person.amount > 0) {
                    setText(person.amount.toString())
                    setSelection(text.length)
                }
            }

            AlertDialog.Builder(context)
                .setTitle("Nominal Bayar ${person.name}")
                .setMessage(if (maxTotalBill > 0) "Sisa kuota tagihan tersedia: Rp ${rupiahFormat.format(maxAllowed)}" else "")
                .setView(etAmount)
                .setPositiveButton("Simpan") { _, _ ->
                    val cleanDigits = etAmount.text.toString().replace("[^0-9]".toRegex(), "")
                    val inputAmount = cleanDigits.toLongOrNull() ?: 0L
                    if (maxTotalBill > 0 && inputAmount > maxAllowed) {
                        Toast.makeText(
                            context,
                            "Nominal melebihi sisa tagihan! Otomatis disesuaikan ke Rp ${rupiahFormat.format(maxAllowed)}",
                            Toast.LENGTH_SHORT
                        ).show()
                        onAmountEdited(idx, maxAllowed)
                    } else {
                        onAmountEdited(idx, inputAmount)
                    }
                }
                .setNegativeButton("Batal", null)
                .show()
        }

        // SeekBar terkunci agar total seluruh anggota tidak pernah melebihi Total Bill
        val maxSlider = if (maxTotalBill > 0) maxTotalBill.toInt() else maxOf(person.amount.toInt(), 100000)
        holder.seekBar.setOnSeekBarChangeListener(null)
        holder.seekBar.max = maxSlider
        holder.seekBar.progress = person.amount.toInt().coerceIn(0, maxSlider)

        holder.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val idx = holder.adapterPosition
                    if (idx == RecyclerView.NO_POSITION) return
                    val otherSum = participants.filterIndexed { i, _ -> i != idx }.sumOf { it.amount }
                    val maxAllowed = if (maxTotalBill > 0) (maxTotalBill - otherSum).coerceAtLeast(0L) else Long.MAX_VALUE
                    val rounded = (((progress + 500) / 1000) * 1000L).coerceAtMost(maxAllowed)

                    person.amount = rounded
                    seekBar?.progress = rounded.toInt()
                    holder.tvAmount.text = "Rp ${rupiahFormat.format(rounded)}"
                    onAmountEdited(idx, rounded)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Hapus anggota
        holder.btnDelete.setOnClickListener {
            val idx = holder.adapterPosition
            if (idx != RecyclerView.NO_POSITION) {
                participants.removeAt(idx)
                notifyItemRemoved(idx)
                onDataChanged()
            }
        }
    }

    override fun getItemCount(): Int = participants.size
}
