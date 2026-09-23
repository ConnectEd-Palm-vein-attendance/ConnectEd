package com.connected.palm.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class EnrolledUser(
    val userId: String,
    val name: String,
    val template: ByteArray,
    val algoVersion: String,
    val createdUtcMillis: Long,
) {
    val createdLocal: String
        get() = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(createdUtcMillis))
}
