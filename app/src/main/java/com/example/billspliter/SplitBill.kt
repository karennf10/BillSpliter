package com.example.billspliter

data class SplitBill(
    var id: String = "",
    var title: String = "",
    var totalBill: Long = 0L,
    var createdAt: Long = 0L,
    var completed: Boolean = false,
    var participants: List<Participant> = emptyList()
)
