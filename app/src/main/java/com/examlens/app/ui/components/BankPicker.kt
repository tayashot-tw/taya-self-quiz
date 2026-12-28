package com.examlens.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.examlens.app.data.model.ExamEntity

/** A scrollable menu keeps long titles and older banks accessible on small screens. */
@Composable
fun BankPicker(
    exams: List<ExamEntity>,
    selectedId: Long?,
    allLabel: String? = null,
    counts: Map<Long, Int>? = null,
    onSelect: (ExamEntity?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = exams.firstOrNull { it.id == selectedId }
    fun choose(exam: ExamEntity?) {
        expanded = false
        onSelect(exam)
    }
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            enabled = exams.isNotEmpty(),
            onClick = { expanded = true }
        ) {
            Column(Modifier.weight(1f)) {
                if (selected != null) BankLabel(selected, counts)
                else Text(allLabel ?: "請選擇原始題庫")
            }
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(max = 300.dp).heightIn(max = 360.dp)
        ) {
            if (allLabel != null) {
                DropdownMenuItem(text = { Text(allLabel) }, onClick = { choose(null) })
            }
            exams.forEach { exam ->
                DropdownMenuItem(
                    text = { BankLabel(exam, counts) },
                    onClick = { choose(exam) }
                )
            }
        }
    }
}

@Composable
private fun BankLabel(exam: ExamEntity, counts: Map<Long, Int>?) {
    val count = if (counts == null) "" else " · ${counts[exam.id] ?: 0} 題"
    Column {
        Text(exam.title)
        Text(
            "${exam.subject}$count · ${formatTimeShort(exam.createdAt)}",
            style = MaterialTheme.typography.bodySmall
        )
    }
}
