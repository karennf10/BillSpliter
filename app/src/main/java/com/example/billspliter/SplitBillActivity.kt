package com.example.billspliter

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.firestore.FirebaseFirestore
import java.text.NumberFormat
import java.util.Locale

class SplitBillActivity : AppCompatActivity() {

    data class BillItem(
        var itemName: String = "",
        var unitPrice: Long = 0L,
        var qty: Int = 1,
        var assignedNames: MutableList<String> = mutableListOf()
    ) {
        fun subtotal(): Long = unitPrice * qty
    }

    private lateinit var db: FirebaseFirestore
    private lateinit var adapter: ParticipantAdapter
    private val participants = mutableListOf<Participant>()
    private val billItems = mutableListOf<BillItem>()
    private val rupiahFormat = NumberFormat.getNumberInstance(Locale("id", "ID"))

    private lateinit var billId: String
    private var isNewBill: Boolean = false
    private var hasUserEdited: Boolean = false
    private var createdAtTimestamp: Long = System.currentTimeMillis()

    private var billTitle: String = "Makan Bersama"
    private var totalBill: Long = 0L

    private lateinit var tvBillTitle: TextView
    private lateinit var tvTotalBill: TextView
    private lateinit var tvCollectedInfo: TextView
    private lateinit var tvCollectedPercent: TextView
    private lateinit var progressCollected: ProgressBar
    private lateinit var tvParticipateHeader: TextView
    private lateinit var btnCompleteBill: AppCompatButton
    private lateinit var btnSendBill: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_split_bill)

        db = FirebaseFirestore.getInstance()

        val incomingId = intent.getStringExtra("BILL_ID")
        if (incomingId != null) {
            billId = incomingId
            isNewBill = false
        } else {
            billId = db.collection("split_bills").document().id
            isNewBill = true
        }

        tvBillTitle = findViewById(R.id.tvBillTitle)
        tvTotalBill = findViewById(R.id.tvTotalBillAmount)
        tvCollectedInfo = findViewById(R.id.tvCollectedInfo)
        tvCollectedPercent = findViewById(R.id.tvCollectedPercent)
        progressCollected = findViewById(R.id.progressCollected)
        tvParticipateHeader = findViewById(R.id.tvParticipateHeader)
        btnCompleteBill = findViewById(R.id.btnCompleteBill)
        btnSendBill = findViewById(R.id.btnSendBill)

        val rvParticipants = findViewById<RecyclerView>(R.id.rvParticipants)
        adapter = ParticipantAdapter(
            participants = participants,
            maxTotalBill = totalBill,
            onAmountEdited = { editedIndex, newAmount ->
                hasUserEdited = true
                handleParticipantAmountEdited(editedIndex, newAmount)
            },
            onDataChanged = {
                hasUserEdited = true
                syncAssignedItemsWithParticipants()
                recalculateProgressAndSave()
            }
        )
        rvParticipants.layoutManager = LinearLayoutManager(this)
        rvParticipants.adapter = adapter

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.btnShareTop).setOnClickListener { shareSummaryAll() }

        findViewById<View>(R.id.cardBillName).setOnClickListener { showEditTitleDialog() }
        findViewById<View>(R.id.cardTotalBill).setOnClickListener { showManageItemsDialog() }

        findViewById<TextView>(R.id.btnSplitEvenly).setOnClickListener {
            hasUserEdited = true
            splitEvenly()
        }
        findViewById<TextView>(R.id.btnAddParticipant).setOnClickListener { showAddParticipantDialog() }

        btnCompleteBill.setOnClickListener {
            val allPaid = participants.isNotEmpty() && participants.all { it.isPaid }
            if (!allPaid) {
                Toast.makeText(
                    this,
                    "Ketuk tombol 'Belum Lunas' pada setiap anggota hingga semua Lunas!",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            db.collection("split_bills").document(billId)
                .delete()
                .addOnSuccessListener {
                    Toast.makeText(
                        this,
                        "🎉 Tagihan '$billTitle' lunas & telah dihapus dari daftar!",
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                }
                .addOnFailureListener { e ->
                    Toast.makeText(
                        this,
                        "Gagal menyelesaikan tagihan: ${e.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
        }

        btnSendBill.setOnClickListener {
            showSendBillDialog()
        }

        if (!isNewBill) {
            loadBillFromFirestore(billId)
        } else {
            updateUI()
        }
    }

    private fun loadBillFromFirestore(id: String) {
        db.collection("split_bills").document(id).get()
            .addOnSuccessListener { doc ->
                val bill = doc.toObject(SplitBill::class.java)
                if (bill != null) {
                    billTitle = bill.title
                    totalBill = bill.totalBill
                    if (bill.createdAt > 0L) {
                        createdAtTimestamp = bill.createdAt
                    }
                    participants.clear()
                    participants.addAll(bill.participants)
                    adapter.updateTotalBill(totalBill)
                    updateUI()
                }
            }
    }

    // Jika anggota dihapus, hapus namanya dari daftar pemilih barang & hitung ulang pembagian barang bersama
    private fun syncAssignedItemsWithParticipants() {
        if (billItems.isEmpty()) return
        val activeNames = participants.map { it.name }.toSet()
        var anyItemShared = false
        for (item in billItems) {
            val before = item.assignedNames.size
            item.assignedNames.retainAll { it in activeNames }
            if (item.assignedNames.size != before) {
                anyItemShared = true
            }
        }
        if (anyItemShared) {
            recalculateSharedItemsForAllMembers()
        }
    }

    // Membagi harga tiap barang secara adil ke semua orang yang memilih barang tersebut
    private fun recalculateSharedItemsForAllMembers() {
        if (billItems.isEmpty() || participants.isEmpty()) return

        val amountMap = mutableMapOf<String, Long>().withDefault { 0L }
        val notesMap = mutableMapOf<String, MutableList<String>>()

        for (item in billItems) {
            val sharers = item.assignedNames.filter { name -> participants.any { it.name == name } }
            if (sharers.isNotEmpty()) {
                val baseShare = item.subtotal() / sharers.size
                val remainder = item.subtotal() % sharers.size
                sharers.forEachIndexed { idx, memberName ->
                    val shareForPerson = if (idx == 0) baseShare + remainder else baseShare
                    amountMap[memberName] = amountMap.getValue(memberName) + shareForPerson

                    val label = if (sharers.size > 1) {
                        "${item.itemName} (÷${sharers.size})"
                    } else {
                        "${item.itemName} ${item.qty}pcs"
                    }
                    notesMap.getOrPut(memberName) { mutableListOf() }.add(label)
                }
            }
        }

        for (p in participants) {
            if (notesMap.containsKey(p.name)) {
                p.amount = amountMap.getValue(p.name)
                p.itemNote = notesMap[p.name]!!.joinToString(", ")
            }
        }
        adapter.notifyDataSetChanged()
    }

    private fun handleParticipantAmountEdited(editedIndex: Int, newAmount: Long) {
        if (editedIndex in participants.indices) {
            participants[editedIndex].amount = newAmount
            adapter.notifyDataSetChanged()
            recalculateProgressAndSave()
        }
    }

    private fun recalculateProgressAndSave() {
        updateUI()
        saveToFirestore(showSuccessToast = false)
    }

    private fun updateUI() {
        tvBillTitle.text = billTitle

        // Sisa Total Bill yang barangnya belum dipilih oleh siapapun
        val assignedTotal = if (billItems.isNotEmpty()) {
            billItems.filter { it.assignedNames.isNotEmpty() }.sumOf { it.subtotal() }
        } else {
            participants.sumOf { it.amount }
        }
        val remainingUnassigned = (totalBill - assignedTotal).coerceAtLeast(0L)

        tvTotalBill.text = if (participants.isNotEmpty() && totalBill > 0L) {
            "Rp ${rupiahFormat.format(remainingUnassigned)}"
        } else {
            "Rp ${rupiahFormat.format(totalBill)}"
        }

        tvParticipateHeader.text = "Participate (${participants.size})"

        val collectedAmount = participants.filter { it.isPaid }.sumOf { it.amount }
        val percent = if (totalBill > 0) {
            ((collectedAmount.toDouble() / totalBill.toDouble()) * 100).toInt().coerceIn(0, 100)
        } else {
            0
        }

        tvCollectedInfo.text = "Terkumpul: Rp ${rupiahFormat.format(collectedAmount)} / Rp ${rupiahFormat.format(totalBill)}"
        tvCollectedPercent.text = "$percent%"
        progressCollected.progress = percent

        val allPaid = participants.isNotEmpty() && participants.all { it.isPaid }
        if (allPaid) {
            btnCompleteBill.text = "✓ Completed — Hapus dari Daftar"
            btnCompleteBill.setBackgroundResource(R.drawable.bg_btn_blue)
            btnCompleteBill.setTextColor(Color.WHITE)
        } else {
            val paidCount = participants.count { it.isPaid }
            btnCompleteBill.text = "Completed ($paidCount/${participants.size} Lunas)"
            btnCompleteBill.setBackgroundResource(R.drawable.bg_badge_neutral)
            btnCompleteBill.setTextColor(Color.parseColor("#6E7787"))
        }
    }

    // DIALOG 1: Input Barang Apa Saja, Harga Satuan, dan Berapa Pcs
    private fun showManageItemsDialog() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }

        val tvListSummary = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#1E2432"))
            setPadding(0, 0, 0, 16)
        }

        val etItemName = EditText(this).apply {
            hint = "Nama barang / menu (contoh: Ayam)"
        }
        val etUnitPrice = EditText(this).apply {
            hint = "Harga satuan Rp (contoh: 30000)"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val etQty = EditText(this).apply {
            hint = "Jumlah pcs (contoh: 4)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("1")
        }

        val btnAddItem = Button(this).apply {
            text = "+ Tambah Barang ke Tagihan"
        }

        fun refreshItemSummary() {
            if (billItems.isEmpty()) {
                tvListSummary.text = if (totalBill > 0L) {
                    "Total saat ini: Rp ${rupiahFormat.format(totalBill)}\nTambahkan rincian barang di bawah ini:"
                } else {
                    "Belum ada rincian barang. Masukkan barang, harga satuan, & pcs:"
                }
            } else {
                val lines = billItems.mapIndexed { index, item ->
                    val statusOwner = if (item.assignedNames.isNotEmpty()) {
                        " [✓ ${item.assignedNames.joinToString(", ")}]"
                    } else ""
                    "${index + 1}. ${item.itemName} (${item.qty} pcs × Rp ${rupiahFormat.format(item.unitPrice)}) = Rp ${rupiahFormat.format(item.subtotal())}$statusOwner"
                }.joinToString("\n")
                val sumItems = billItems.sumOf { it.subtotal() }
                tvListSummary.text = "$lines\n\nTotal Semua Barang: Rp ${rupiahFormat.format(sumItems)}"
            }
        }

        refreshItemSummary()

        btnAddItem.setOnClickListener {
            val name = etItemName.text.toString().trim()
            val price = etUnitPrice.text.toString().replace("[^0-9]".toRegex(), "").toLongOrNull() ?: 0L
            val qty = etQty.text.toString().replace("[^0-9]".toRegex(), "").toIntOrNull()?.coerceAtLeast(1) ?: 1

            if (name.isEmpty() || price <= 0L) {
                Toast.makeText(this, "Isi nama barang & harga satuannya terlebih dahulu!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            billItems.add(BillItem(name, price, qty))
            etItemName.text.clear()
            etUnitPrice.text.clear()
            etQty.setText("1")
            refreshItemSummary()
        }

        root.addView(tvListSummary)
        root.addView(etItemName)
        root.addView(etUnitPrice)
        root.addView(etQty)
        root.addView(btnAddItem)

        AlertDialog.Builder(this)
            .setTitle("Rincian Barang & Total Bill")
            .setView(root)
            .setPositiveButton("Simpan Total") { _, _ ->
                val pendingName = etItemName.text.toString().trim()
                val pendingPrice = etUnitPrice.text.toString().replace("[^0-9]".toRegex(), "").toLongOrNull() ?: 0L
                val pendingQty = etQty.text.toString().replace("[^0-9]".toRegex(), "").toIntOrNull()?.coerceAtLeast(1) ?: 1
                if (pendingName.isNotEmpty() && pendingPrice > 0L) {
                    billItems.add(BillItem(pendingName, pendingPrice, pendingQty))
                }

                if (billItems.isNotEmpty()) {
                    hasUserEdited = true
                    totalBill = billItems.sumOf { it.subtotal() }
                    adapter.updateTotalBill(totalBill)
                    recalculateProgressAndSave()
                }
            }
            .setNeutralButton("Reset Barang") { _, _ ->
                billItems.clear()
                totalBill = 0L
                hasUserEdited = true
                adapter.updateTotalBill(0L)
                recalculateProgressAndSave()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // DIALOG 2: Tambah Anggota (1 Barang Bisa Dipilih Lebih dari 1 Orang & Otomatis Dibagi Rata!)
    private fun showAddParticipantDialog() {
        val assignedTotal = if (billItems.isNotEmpty()) {
            billItems.filter { it.assignedNames.isNotEmpty() }.sumOf { it.subtotal() }
        } else {
            participants.sumOf { it.amount }
        }
        val remainingBill = (totalBill - assignedTotal).coerceAtLeast(0L)

        val scrollView = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(52, 28, 52, 16)
        }
        scrollView.addView(layout)

        val tvRemainingInfo = TextView(this).apply {
            text = "Sisa barang belum dipilih: Rp ${rupiahFormat.format(remainingBill)}"
            textSize = 13f
            setTextColor(Color.parseColor("#E04F5F"))
            setPadding(0, 0, 0, 12)
        }

        val etName = EditText(this).apply {
            hint = "Nama anggota (contoh: Karen)"
        }

        val etPhone = EditText(this).apply {
            hint = "No. Telepon / WhatsApp (contoh: 08123456789)"
            inputType = InputType.TYPE_CLASS_PHONE
        }

        val tvChecklistLabel = TextView(this).apply {
            text = if (billItems.isNotEmpty()) {
                "\nCentang barang yang dibayar (bisa pilih barang yang sama untuk patungan):"
            } else {
                "\n(Belum ada barang diinput di Total Bill — otomatis ambil sisa tagihan)"
            }
            textSize = 12f
            setTextColor(Color.parseColor("#3A4252"))
            setPadding(0, 8, 0, 8)
        }

        val tvSelectedTotal = TextView(this).apply {
            text = "Estimasi bayar anggota ini: Rp 0"
            textSize = 13f
            setTextColor(Color.parseColor("#1E7E48"))
            setPadding(0, 12, 0, 4)
        }

        layout.addView(tvRemainingInfo)
        layout.addView(etName)
        layout.addView(etPhone)
        layout.addView(tvChecklistLabel)

        val checkBoxPairs = mutableListOf<Pair<CheckBox, BillItem>>()
        for (item in billItems) {
            val cb = CheckBox(this).apply {
                val existingOwners = item.assignedNames
                text = if (existingOwners.isNotEmpty()) {
                    val splitPreview = item.subtotal() / (existingOwners.size + 1)
                    "${item.itemName} (${item.qty} pcs) - Rp ${rupiahFormat.format(item.subtotal())}\n" +
                            "   ↳ Patungan dgn ${existingOwners.joinToString(", ")} (jadi Rp ${rupiahFormat.format(splitPreview)}/org)"
                } else {
                    "${item.itemName} (${item.qty} pcs) - Rp ${rupiahFormat.format(item.subtotal())}"
                }
                isEnabled = true
                textSize = 13f
            }

            cb.setOnCheckedChangeListener { _, _ ->
                var estimatedForMember = 0L
                var newlyClaimedTotal = 0L

                for ((box, billItem) in checkBoxPairs) {
                    if (box.isChecked) {
                        val totalSharers = billItem.assignedNames.size + 1
                        estimatedForMember += billItem.subtotal() / totalSharers
                        if (billItem.assignedNames.isEmpty()) {
                            newlyClaimedTotal += billItem.subtotal()
                        }
                    }
                }

                val sisaSetelahCentang = (remainingBill - newlyClaimedTotal).coerceAtLeast(0L)
                tvSelectedTotal.text = "Estimasi bayar anggota ini: Rp ${rupiahFormat.format(estimatedForMember)}"
                tvRemainingInfo.text = "Sisa barang belum dipilih: Rp ${rupiahFormat.format(sisaSetelahCentang)}"
            }

            checkBoxPairs.add(cb to item)
            layout.addView(cb)
        }

        if (billItems.isEmpty() && remainingBill > 0L) {
            tvSelectedTotal.text = "Total bayar anggota ini (sisa): Rp ${rupiahFormat.format(remainingBill)}"
        }
        layout.addView(tvSelectedTotal)

        AlertDialog.Builder(this)
            .setTitle("Tambah Anggota")
            .setView(scrollView)
            .setPositiveButton("Tambah") { _, _ ->
                val name = etName.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, "Nama anggota wajib diisi!", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                if (participants.any { it.name.equals(name, ignoreCase = true) }) {
                    Toast.makeText(this, "Nama '$name' sudah ada di daftar!", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                val selectedItems = checkBoxPairs.filter { it.first.isChecked }.map { it.second }

                if (billItems.isNotEmpty() && selectedItems.isEmpty()) {
                    Toast.makeText(this, "Centang minimal 1 barang yang dibayar oleh $name!", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                hasUserEdited = true

                if (selectedItems.isNotEmpty()) {
                    selectedItems.forEach { it.assignedNames.add(name) }
                    participants.add(
                        Participant(
                            name = name,
                            amount = 0L,
                            isPaid = false,
                            phone = etPhone.text.toString().trim(),
                            email = "",
                            itemNote = ""
                        )
                    )
                    recalculateSharedItemsForAllMembers()
                } else {
                    participants.add(
                        Participant(
                            name = name,
                            amount = remainingBill,
                            isPaid = false,
                            phone = etPhone.text.toString().trim(),
                            email = "",
                            itemNote = ""
                        )
                    )
                }

                adapter.updateTotalBill(totalBill)
                recalculateProgressAndSave()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun splitEvenly() {
        if (participants.isEmpty()) {
            recalculateProgressAndSave()
            return
        }
        if (totalBill > 0L) {
            val baseShare = totalBill / participants.size
            val remainder = totalBill % participants.size
            participants.forEachIndexed { index, p ->
                p.amount = if (index == 0) baseShare + remainder else baseShare
            }
        }
        adapter.notifyDataSetChanged()
        recalculateProgressAndSave()
    }

    private fun showEditTitleDialog() {
        val et = EditText(this).apply { setText(billTitle) }
        AlertDialog.Builder(this)
            .setTitle("Nama Tagihan")
            .setView(et)
            .setPositiveButton("Simpan") { _, _ ->
                val text = et.text.toString().trim()
                if (text.isNotEmpty()) {
                    hasUserEdited = true
                    billTitle = text
                    recalculateProgressAndSave()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showSendBillDialog() {
        if (participants.isEmpty()) {
            Toast.makeText(this, "Tambahkan anggota terlebih dahulu!", Toast.LENGTH_SHORT).show()
            return
        }

        val labels = participants.map { p ->
            val status = if (p.isPaid) "Lunas" else "Rp ${rupiahFormat.format(p.amount)}"
            val contact = p.phone.ifEmpty { "Input nomor saat kirim" }
            "${p.name} ($status) • $contact"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Kirim Tagihan ke Anggota")
            .setItems(labels) { _, which ->
                val selected = participants[which]
                chooseSendChannel(selected)
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun chooseSendChannel(person: Participant) {
        val options = arrayOf(
            "📱 Kirim via WhatsApp / SMS (${person.phone.ifEmpty { "isi nomor" }})",
            "✉️ Kirim via Email (${person.email.ifEmpty { "isi email" }})"
        )

        AlertDialog.Builder(this)
            .setTitle("Kirim ke ${person.name}")
            .setItems(options) { _, channel ->
                val message = buildBillMessage(person)
                if (channel == 0) {
                    if (person.phone.isNotEmpty()) {
                        sendToPhone(person.phone, message)
                    } else {
                        promptContactAndSend(person, isPhone = true, message = message)
                    }
                } else {
                    if (person.email.isNotEmpty()) {
                        sendToEmail(person.email, message)
                    } else {
                        promptContactAndSend(person, isPhone = false, message = message)
                    }
                }
            }
            .show()
    }

    private fun promptContactAndSend(person: Participant, isPhone: Boolean, message: String) {
        val et = EditText(this).apply {
            hint = if (isPhone) "Masukkan nomor WA/HP (08...)" else "Masukkan alamat email..."
            inputType = if (isPhone) InputType.TYPE_CLASS_PHONE else InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }

        AlertDialog.Builder(this)
            .setTitle(if (isPhone) "Nomor Telepon ${person.name}" else "Email ${person.name}")
            .setView(et)
            .setPositiveButton("Kirim Sekarang") { _, _ ->
                val input = et.text.toString().trim()
                if (input.isNotEmpty()) {
                    hasUserEdited = true
                    if (isPhone) {
                        person.phone = input
                        saveToFirestore(false)
                        sendToPhone(input, message)
                    } else {
                        person.email = input
                        saveToFirestore(false)
                        sendToEmail(input, message)
                    }
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun buildBillMessage(person: Participant): String {
        val statusText = if (person.isPaid) "SUDAH LUNAS ✅" else "BELUM LUNAS"
        val itemInfo = if (person.itemNote.isNotEmpty()) "\n• Barang dibayar: ${person.itemNote}" else ""
        return "Halo ${person.name}! 👋\n" +
                "Berikut rincian patungan untuk *$billTitle*:$itemInfo\n" +
                "• Bagian kamu: *Rp ${rupiahFormat.format(person.amount)}*\n" +
                "• Total keseluruhan: Rp ${rupiahFormat.format(totalBill)}\n" +
                "• Status: $statusText\n\n" +
                "Dikirim via Bill Splitter"
    }

    private fun sendToPhone(phone: String, message: String) {
        val cleanPhone = phone.replace("[^0-9+]".toRegex(), "")
        val waPhone = if (cleanPhone.startsWith("0")) "62${cleanPhone.substring(1)}" else cleanPhone
        try {
            val waIntent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("https://api.whatsapp.com/send?phone=$waPhone&text=${Uri.encode(message)}")
            }
            startActivity(waIntent)
        } catch (e: Exception) {
            val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$cleanPhone")).apply {
                putExtra("sms_body", message)
            }
            startActivity(smsIntent)
        }
    }

    private fun sendToEmail(email: String, message: String) {
        val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:")
            putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
            putExtra(Intent.EXTRA_SUBJECT, "Tagihan Split Bill: $billTitle")
            putExtra(Intent.EXTRA_TEXT, message)
        }
        try {
            startActivity(Intent.createChooser(emailIntent, "Pilih Aplikasi Email"))
        } catch (e: Exception) {
            Toast.makeText(this, "Tidak ada aplikasi email terpasang.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareSummaryAll() {
        val itemsText = if (billItems.isNotEmpty()) {
            "\nDaftar Barang:\n" + billItems.joinToString("\n") {
                "• ${it.itemName} (${it.qty} pcs × Rp ${rupiahFormat.format(it.unitPrice)}) = Rp ${rupiahFormat.format(it.subtotal())}"
            } + "\n"
        } else ""

        val detail = participants.joinToString("\n") {
            val note = if (it.itemNote.isNotEmpty()) " [${it.itemNote}]" else ""
            "- ${it.name}$note: Rp ${rupiahFormat.format(it.amount)} (${if (it.isPaid) "Lunas" else "Belum Lunas"})"
        }
        val text = "Split Bill: $billTitle\nTotal: Rp ${rupiahFormat.format(totalBill)}$itemsText\nRincian Anggota:\n$detail"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, "Bagikan Ringkasan Tagihan"))
    }

    private fun saveToFirestore(showSuccessToast: Boolean) {
        if (isNewBill && !hasUserEdited) return

        val data = hashMapOf(
            "title" to billTitle,
            "totalBill" to totalBill,
            "participants" to participants,
            "createdAt" to createdAtTimestamp
        )

        db.collection("split_bills").document(billId).set(data)
            .addOnSuccessListener {
                if (showSuccessToast) {
                    Toast.makeText(this, "Tagihan tersimpan ke Cloud!", Toast.LENGTH_SHORT).show()
                }
            }
    }
}
