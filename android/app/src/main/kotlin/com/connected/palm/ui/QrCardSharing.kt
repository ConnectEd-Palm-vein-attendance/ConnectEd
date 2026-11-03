package com.connected.palm.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.connected.palm.data.Student
import com.connected.palm.qr.QrCards
import com.connected.palm.qr.toQrCard
import com.connected.palm.ui.theme.Danger
import kotlinx.coroutines.launch

// Implements: FR-04 (card issuance) -- QR card generation entry points (per learner, whole class, enrol wizard).

/** Builds the cards for [students] of the active class and opens the share/print sheet. */
class QrCardSharer internal constructor(
    val busy: Boolean,
    val error: String?,
    val share: (List<Student>) -> Unit,
)

@Composable
fun rememberQrCardSharer(session: SessionViewModel): QrCardSharer {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    return QrCardSharer(busy, error) { students ->
        if (busy) return@QrCardSharer
        val school = session.activeSchool?.name ?: session.activeClass?.schoolId.orEmpty()
        val className = session.activeClass?.name.orEmpty()
        if (students.isEmpty()) {
            error = "No learners to print cards for."
            return@QrCardSharer
        }
        busy = true
        error = null
        scope.launch {
            try {
                val token = session.installToken() // opens the DB on first use: off the main thread
                val cards = students.mapNotNull { it.toQrCard(school, className, token) }
                if (cards.isEmpty()) {
                    error = "No learners to print cards for."
                    return@launch
                }
                val stem = if (students.size == 1) students.first().let { it.csgStudentId ?: "local-${it.id}" } else className
                val file = QrCards.createPdf(context, cards, stem)
                QrCards.share(context, file, if (students.size == 1) "QR card" else "QR cards - $className")
            } catch (e: Exception) {
                error = "Couldn't create the QR card PDF. Try again."
            } finally {
                busy = false
            }
        }
    }
}

/** The enrol wizard's "Can't scan? Print QR Card instead" link. Needs a saved learner (the card
 *  encodes a roster id), so it is only enabled once the learner row exists. */
@Composable
fun QrCardFallbackLink(student: Student?, session: SessionViewModel) {
    val sharer = rememberQrCardSharer(session)
    TextButton(onClick = { student?.let { sharer.share(listOf(it)) } }, enabled = student != null && !sharer.busy) {
        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Can't scan? Print QR Card instead", style = MaterialTheme.typography.labelMedium)
    }
    if (student == null) {
        Text(
            "Add the learner above first, then a QR card can be printed.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    sharer.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Danger) }
}
