package com.examlens.app.domain

import com.examlens.app.data.model.QuestionDraft
import java.io.File

/** Each character maps one displayed choice to its position in the original. CAB means A → C. */
object QuestionOrigin {
    private fun identity(size: Int) = (0 until size).joinToString("") { ('A' + it).toString() }

    fun shuffle(previous: String?, permutation: List<Int>): String {
        val order = previous ?: identity(permutation.size)
        if (order.toList().sorted().joinToString("") != identity(permutation.size)) return "?"
        return permutation.joinToString("") { order[it].toString() }
    }

    // Only old copies without an explicit link may use this fallback. Never select the first
    // of several matching papers, or assume that a shared full-page photo identifies a question.
    fun legacyOrder(copy: QuestionDraft, original: QuestionDraft): String? {
        val crop = copy.sourceImagePaths.firstOrNull { File(it).name.startsWith("qcrop_") }
        if (crop != null) {
            if (crop !in original.sourceImagePaths) return null
        } else {
            if (copy.type != original.type || copy.prompt.trim() != original.prompt.trim()) return null
            if (copy.sourceRawText.isNotBlank() && copy.sourceRawText != original.sourceRawText) return null
        }
        val opts = original.options
        if (copy.options.size != opts.size || opts.distinct().size != opts.size ||
            copy.options.toSet() != opts.toSet()) return null
        return copy.options.joinToString("") { ('A' + opts.indexOf(it)).toString() }
    }

    data class Projection(val original: QuestionDraft, val order: String)

    /** Only changed fields should overwrite the bank when the test was taken before a later edit. */
    fun project(before: QuestionDraft, edit: QuestionDraft, bank: QuestionDraft): Projection? {
        val old = before.optionOrder ?: identity(before.options.size)
        if (old.toList().sorted().joinToString("") != identity(before.options.size)) return null
        if (before.options.size != bank.options.size) return null
        val size = edit.options.size
        val slots = old.take(size) + identity(size).drop(old.length)
        val sorted = slots.toList().sorted()
        val order = slots.map { 'A' + sorted.indexOf(it) }.joinToString("")
        val structural = size != old.length || before.type != edit.type
        val legacy = before.originKey == null
        val options = sorted.mapIndexed { orig, slot ->
            val i = slots.indexOf(slot)
            if (structural || legacy || before.options[i] != edit.options[i]) edit.options[i]
            else bank.options[orig]
        }
        val updatedAnswer = when {
            !structural && !legacy && before.correctAnswer == edit.correctAnswer -> bank.correctAnswer
            !edit.type.hasOptions || edit.correctAnswer.isBlank() -> edit.correctAnswer
            else -> {
                val normalized = ExamParser.normalizeAnswerForType(edit.type, edit.correctAnswer)
                val letters = normalized.split(",").map { token ->
                    val ch = token.trim().singleOrNull() ?: return null
                    order.getOrNull(ch - 'A') ?: return null
                }
                letters.distinct().sorted().joinToString(",")
            }
        }
        return Projection(bank.copy(
            type = if (structural || legacy) edit.type else bank.type,
            prompt = if (legacy || before.prompt != edit.prompt) edit.prompt else bank.prompt,
            options = options,
            correctAnswer = updatedAnswer,
            keywords = if (legacy || before.keywords != edit.keywords) edit.keywords else bank.keywords,
            explanation = if (legacy || before.explanation != edit.explanation) edit.explanation else bank.explanation
        ), order)
    }
}
