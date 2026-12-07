package com.example.billspliter

data class Participant(
    var name: String = "",
    var amount: Long = 0L,
    var isPaid: Boolean = false,
    var phone: String = "",
    var email: String = "",
    var itemNote: String = ""
)