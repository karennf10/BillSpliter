package com.example.billspliter

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.text.NumberFormat
import java.util.Locale

class GroupBillAdapter(
    private val bills: List<SplitBill>,
    private val onItemClick: (SplitBill) -> Unit
) : RecyclerView.Adapter<GroupBillAdapter.ViewHolder>() {

    private val rupiahFormat = NumberFormat.getNumberInstance(Locale("id", "ID"))

    // Palet warna bertumpuk ala Wallet Folder (Gold, Plum, Deep Blue, Coral, Peach)
    private val folderColors = listOf(
        "#E5A93B",
        "#9B6B9E",
        "#2B5876",
        "#FF5E62",
        "#FF8C5A"
    )

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val folderContainer: FolderNotchLayout = view.findViewById(R.id.folderContainer)
        val tvItemTitle: TextView = view.findViewById(R.id.tvItemTitle)
        val tvItemParticipants: TextView = view.findViewById(R.id.tvItemParticipants)
        val tvItemTotal: TextView = view.findViewById(R.id.tvItemTotal)
        val tvItemBadgeStatus: TextView = view.findViewById(R.id.tvItemBadgeStatus)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_group_bill, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val bill = bills[position]
        val totalMembers = bill.participants.size
        val paidCount = bill.participants.count { it.isPaid }

        val colorHex = folderColors[position % folderColors.size]
        holder.folderContainer.setFolderColor(Color.parseColor(colorHex))
        holder.folderContainer.elevation = (6 + position * 2).toFloat()

        holder.tvItemTitle.text = bill.title
        holder.tvItemParticipants.text = "$totalMembers Anggota • $paidCount Lunas"
        holder.tvItemTotal.text = "Rp ${rupiahFormat.format(bill.totalBill)}"

        if (bill.completed || (totalMembers > 0 && paidCount == totalMembers)) {
            holder.tvItemBadgeStatus.text = "COMPLETED ✓"
        } else {
            holder.tvItemBadgeStatus.text = "$paidCount/$totalMembers Lunas"
        }

        holder.folderContainer.setOnClickListener {
            onItemClick(bill)
        }
    }

    override fun getItemCount(): Int = bills.size
}