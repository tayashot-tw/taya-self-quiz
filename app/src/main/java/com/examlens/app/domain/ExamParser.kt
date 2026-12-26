package com.examlens.app.domain

import com.examlens.app.data.model.AnswerSource
import com.examlens.app.data.model.QuestionDraft
import com.examlens.app.data.model.QuestionType

data class AnswerKeyEntry(
    val number: Int,
    val answer: String,
    val explanation: String = ""
)

data class ParsedExamResult(
    val suggestedTitle: String,
    val suggestedSubject: String,
    val questions: List<QuestionDraft>,
    val matchedAnswerKeyCount: Int = 0
)

/**
 * Pure Kotlin rule-based parser for Traditional/Simplified Chinese & English exam papers.
 * Supports True/False, Single Choice, Multi-Select, Fill-in-the-blank, and Short Answer questions,
 * plus automatic cross-page / cross-image question <-> answer-key association.
 */
object ExamParser {

    private val sectionTfRegex = Regex("(是非題|是非|判斷題|對錯題|true\\s*/\\s*false)", RegexOption.IGNORE_CASE)
    private val sectionMultiRegex = Regex("(多選題|複選題|多重選擇|複選|multi\\s*-?\\s*select|multiple\\s*answers)", RegexOption.IGNORE_CASE)
    private val sectionMcRegex = Regex("(單選題|選擇題|單項選擇|multiple\\s*choice|single\\s*choice)", RegexOption.IGNORE_CASE)
    private val sectionFillRegex = Regex("(填充題|填空題|配合題|克漏字|fill\\s*in\\s*the\\s*blank)", RegexOption.IGNORE_CASE)
    private val sectionEssayRegex = Regex("(問答題|簡答題|申論題|計算題|名詞解釋|綜合題|short\\s*answer|essay)", RegexOption.IGNORE_CASE)

    private val answerKeyHeaderRegex = Regex("^(參考答案|標準答案|解答|解答區|解答表|答案區|答案表|正解|Answer\\s*Key)[:：\\s]*$", RegexOption.IGNORE_CASE)
    private val sectionHeaderPrefixRegex = Regex("^([一二三四五六七八九十]+[、.．\\s]|第[一二三四五六七八九十]+大題|[（(][一二三四五六七八九十]+[）)]|Part\\s+[A-Z0-9]+|Section\\s+[A-Z0-9]+)", RegexOption.IGNORE_CASE)

    private val questionStartRegex = Regex(
        """^\s*(?:[（(]\s*([OX○╳✓✗對錯TFtfA-Ea-e1-4,，、]+)?\s*[）)]\s*)?(?:第\s*)?(\d{1,3})\s*[.、．)）]\s*(.+)$"""
    )
    private val leadingBracketAnswerRegex = Regex("""^[（(]\s*([OX○╳✓✗對錯TFtfA-Ea-e,，、]+)\s*[）)]\s*""")
    private val inlineAnswerRegex = Regex("""^[▶►▸▷>◆■•·\-\s]*(?:【?參考答案】?|【?標準答案】?|【?答案】?|【?解答】?|【?正解】?|Ans\.?|Answer)\s*[:：]?\s*(.+)""", RegexOption.IGNORE_CASE)
    private val inlineExplanationRegex = Regex("""^[▶►▸▷>•·\-\s]*(?:【?解析】?|【?詳解】?|說明|Explanation)\s*[:：]?\s*(.+)""", RegexOption.IGNORE_CASE)
    private val optionLineRegex = Regex("""^\s*(?:(?:\[\s*\]|[□☐口])\s*)?[（(]?([A-Ea-eＡ-Ｅ])[）).、．:\s]\s*(.+)$""")
    private val numericOptionLineRegex = Regex("""^\s*[（(]([1-5])[）)]\s*(.+)$""")
    private val blankMarkerRegex = Regex("""(_{2,}|＿{2,}|（\s{1,}）|\(\s{1,}\)|\[\s{1,}\])""")
    private val inlineMultiCueRegex = Regex("""([（(【\[](?:多選|複選|可複選|複選題)[）)】\]]|複選題|多選題|選出所有|哪些正確|何者皆正確)""")
    private val inlineTypeTagRegex = Regex("""^【(是非題|選擇題|單選題|多選題|複選題|填充題|問答題)】\s*""")
    private val exportedBoilerplateRegex = Regex("""^(?:[（(]\s*[）)]\s*正確\s*[（(][O0○][）)]|作答[:：]\s*[_＿]{3,}|作答區[:：]?|科目[:：].*共\s*\d+\s*題|匯出時間[:：].*|姓名[:：]\s*[_＿]{2,}).*$""")

    /**
     * Returns true when OCR/text looks like an exam paper previously exported by our own PDF exporter.
     */
    fun isExportedExamFormat(rawText: String): Boolean {
        val tagHits = Regex("""【(?:是非題|選擇題|單選題|多選題|填充題|問答題)】""").findAll(rawText).count()
        return tagHits >= 2
    }

    /**
     * Parses multiple pages (e.g. multiple photos where some photos are questions and another photo
     * is an answer key sheet in ANY order) and automatically links answers back to questions!
     */
    fun parsePages(pageTexts: List<String>, fallbackTitle: String = "掃描考卷"): ParsedExamResult {
        val nonEmpty = pageTexts.map { it.trim() }.filter { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return ParsedExamResult(fallbackTitle, "一般科目", emptyList())
        if (nonEmpty.size == 1) return parse(nonEmpty.first(), fallbackTitle)

        val questionPageTexts = mutableListOf<String>()
        val externalAnswerMap = linkedMapOf<Int, AnswerKeyEntry>()

        for (pageText in nonEmpty) {
            if (isLikelyStandaloneAnswerKeyPage(pageText)) {
                val extracted = extractAnswerKeyEntries(pageText)
                externalAnswerMap.putAll(extracted)
            } else {
                questionPageTexts.add(pageText)
            }
        }

        // If every page looked like an answer key (edge case), parse all normally
        if (questionPageTexts.isEmpty()) {
            return parse(nonEmpty.joinToString("\n\n"), fallbackTitle)
        }

        val baseParsed = parse(questionPageTexts.joinToString("\n\n"), fallbackTitle)
        if (externalAnswerMap.isEmpty()) {
            return baseParsed
        }

        val (merged, matchedCount) = mergeAnswerKeyIntoDrafts(baseParsed.questions, externalAnswerMap)
        return baseParsed.copy(
            questions = merged,
            matchedAnswerKeyCount = baseParsed.matchedAnswerKeyCount + matchedCount
        )
    }

    /**
     * Determines whether a page is primarily a standalone answer key / answer grid rather than full questions.
     */
    fun isLikelyStandaloneAnswerKeyPage(rawText: String): Boolean {
        if (isExportedExamFormat(rawText)) return false
        val norm = normalizeFullWidthAlphaNum(rawText).trim()
        if (norm.isEmpty()) return false
        val lines = norm.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return false

        val hasAnswerTitle = lines.take(3).any { line ->
            Regex("""(參考答案|標準答案|解答|答案表|正解|Answer\s*Key)""", RegexOption.IGNORE_CASE)
                .containsMatchIn(line)
        }
        val hasOptionMarkers = Regex("""[（(]?[A-D][）).、．]\s*\S{2,}""").findAll(norm).count() >= 3
        if (hasOptionMarkers && !hasAnswerTitle) return false

        val pairs = extractAnswerKeyEntries(norm)
        val avgLineLen = lines.map { it.length }.average()

        // Typical answer sheet: multiple "1.A 2.BC 3.O..." pairs and short lines (no long question stems)
        if (pairs.size >= 3 && avgLineLen <= 28.0 && !hasOptionMarkers) return true
        if (hasAnswerTitle && pairs.size >= 2 && !hasOptionMarkers) return true
        return false
    }

    fun extractAnswerKeyEntries(rawText: String): Map<Int, AnswerKeyEntry> {
        val cleaned = normalizeFullWidthAlphaNum(rawText)
        val map = linkedMapOf<Int, AnswerKeyEntry>()
        val pairRegex = Regex("""(?:^|[\s,，;；|｜])(?:第\s*)?(\d{1,3})\s*(?:題)?\s*[.、．)）:：\-]\s*([A-Ea-eOXox○╳✓✗對錯TFtf1-5,，、]+)""")
        for (line in cleaned.lines()) {
            for (m in pairRegex.findAll(line)) {
                val num = m.groupValues[1].toIntOrNull() ?: continue
                val ans = m.groupValues[2].trim().trimEnd(',', '，', '、', '.', '。')
                if (ans.isNotEmpty() && ans.length <= 12) {
                    map[num] = AnswerKeyEntry(number = num, answer = ans)
                }
            }
        }
        return map
    }

    /**
     * Merges cross-image / external answer keys onto parsed QuestionDrafts by matching `originalNumber`
     * (falling back to 1-based list position). Automatically promotes single-choice questions to
     * MULTI_SELECT when the official answer key contains 2+ option letters (e.g. "A,C,D" or "ACD").
     */
    fun mergeAnswerKeyIntoDrafts(
        drafts: List<QuestionDraft>,
        answerMap: Map<Int, AnswerKeyEntry>
    ): Pair<List<QuestionDraft>, Int> {
        if (drafts.isEmpty() || answerMap.isEmpty()) return drafts to 0

        var matched = 0
        val updated = drafts.mapIndexed { idx, draft ->
            val keyNum = draft.originalNumber ?: (idx + 1)
            val entry = answerMap[keyNum] ?: if (draft.originalNumber != null) answerMap[idx + 1] else null
            if (entry != null && entry.answer.isNotBlank()) {
                matched++
                val ansUpper = normalizeFullWidthAlphaNum(entry.answer).trim().uppercase()
                val isTfAnswer = ansUpper in setOf("O", "X", "○", "╳", "✓", "✗", "對", "錯", "是", "否", "TRUE", "FALSE", "T", "F")
                val promotedType = when {
                    draft.type == QuestionType.MULTIPLE_CHOICE && isMultiLetterAnswer(entry.answer) -> {
                        QuestionType.MULTI_SELECT
                    }
                    draft.type == QuestionType.SHORT_ANSWER && draft.options.isEmpty() && isTfAnswer -> {
                        QuestionType.TRUE_FALSE
                    }
                    else -> draft.type
                }
                val normAns = normalizeAnswerForType(promotedType, entry.answer)
                draft.copy(
                    type = promotedType,
                    correctAnswer = normAns,
                    answerSource = AnswerSource.ORIGINAL,
                    explanation = draft.explanation.ifBlank { entry.explanation }
                )
            } else {
                draft
            }
        }
        return updated to matched
    }

    fun isMultiLetterAnswer(raw: String): Boolean {
        val cleaned = normalizeFullWidthAlphaNum(raw).trim().uppercase()
        if (cleaned in setOf("TRUE", "FALSE", "YES", "NO")) return false
        val letters = Regex("""[A-F]""").findAll(cleaned).map { it.value }.distinct().toList()
        if (letters.size >= 2 && cleaned.replace(Regex("""[A-F,，、\s;；]"""), "").isEmpty()) {
            return true
        }
        val digits = Regex("""[1-5]""").findAll(cleaned).map { it.value }.distinct().toList()
        if (digits.size >= 2 && cleaned.replace(Regex("""[1-5,，、\s;；]"""), "").isEmpty()) {
            return true
        }
        return false
    }

    /**
     * Parses a batch official answer sheet such as:
     * "1. A 2. AC 3. B,D 4. O 5. X" OR simply "A BC D O X" / "ACBOX"
     */
    fun parseBatchOfficialAnswers(rawText: String, questionCount: Int): Map<Int, String> {
        val cleaned = normalizeFullWidthAlphaNum(rawText).trim()
        if (cleaned.isEmpty()) return emptyMap()

        val numbered = mutableMapOf<Int, String>()
        val pairRegex = Regex("""(?:^|[\s,，;；])(\d{1,3})\s*[.、．)）:：\-]\s*([^\s;；]+)""")
        for (m in pairRegex.findAll(cleaned)) {
            val num = m.groupValues[1].toIntOrNull() ?: continue
            if (num in 1..questionCount) {
                numbered[num] = m.groupValues[2].trim().trimEnd(',', '，', '、')
            }
        }
        if (numbered.isNotEmpty()) return numbered

        val tokens = cleaned.split(Regex("""[\s;；\n]+"""))
            .map { it.trim().trimEnd(',', '，') }
            .filter { it.isNotEmpty() }
        if (tokens.size == 1 && tokens[0].length in 2..questionCount &&
            Regex("""^[A-Ea-eOXox1-4]+$""").matches(tokens[0])
        ) {
            return tokens[0].mapIndexed { idx, ch -> (idx + 1) to ch.toString() }.toMap()
        }
        return tokens.take(questionCount).mapIndexed { idx, tok -> (idx + 1) to tok }.toMap()
    }

    private fun normalizeFullWidthAlphaNum(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                in 'Ａ'..'Ｚ' -> sb.append(('A'.code + (ch.code - 'Ａ'.code)).toChar())
                in 'ａ'..'ｚ' -> sb.append(('a'.code + (ch.code - 'ａ'.code)).toChar())
                in '０'..'９' -> sb.append(('0'.code + (ch.code - '０'.code)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun parse(rawText: String, fallbackTitle: String = "掃描考卷"): ParsedExamResult {
        val normalizedLines = normalizeFullWidthAlphaNum(rawText)
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (normalizedLines.isEmpty()) {
            return ParsedExamResult(fallbackTitle, "一般科目", emptyList())
        }

        var title = fallbackTitle
        val firstLine = normalizedLines.first()
        val rawFirstTitle = if (!questionStartRegex.matches(firstLine) &&
            !sectionHeaderPrefixRegex.containsMatchIn(firstLine) &&
            firstLine.length in 3..45
        ) {
            firstLine
        } else {
            null
        }
        if (rawFirstTitle != null) {
            title = rawFirstTitle
                .replace(Regex("""\s*[（(](?:含參考解答|測驗卷)[）)]\s*$"""), "")
                .trim()
                .ifBlank { fallbackTitle }
        }

        val subject = detectSubject(rawText)

        val answerKeyIndex = normalizedLines.indexOfFirst { answerKeyHeaderRegex.matches(it) }
        val bodyLines = if (answerKeyIndex > 0) normalizedLines.subList(0, answerKeyIndex) else normalizedLines
        val answerKeyMap = if (answerKeyIndex > 0) {
            extractAnswerKeyEntries(normalizedLines.subList(answerKeyIndex + 1, normalizedLines.size).joinToString("\n"))
        } else {
            emptyMap()
        }

        var currentSectionType: QuestionType? = null
        val blocks = mutableListOf<RawQuestionBlock>()
        var currentBlock: RawQuestionBlock? = null

        for (line in bodyLines) {
            val detectedSection = detectSectionHeader(line)
            if (detectedSection != null) {
                currentBlock?.let { blocks.add(it) }
                currentBlock = null
                currentSectionType = detectedSection
                continue
            }

            if ((line == title || line == rawFirstTitle) && blocks.isEmpty() && currentBlock == null) {
                continue
            }
            if (exportedBoilerplateRegex.matches(line)) {
                continue
            }

            val qMatch = questionStartRegex.matchEntire(line)
            if (qMatch != null && !isLikelySubOption(line, currentBlock)) {
                currentBlock?.let { blocks.add(it) }
                val leadingAns = qMatch.groupValues[1].trim()
                val num = qMatch.groupValues[2].toIntOrNull()
                val rest = qMatch.groupValues[3].trim()
                currentBlock = RawQuestionBlock(
                    number = num,
                    sectionHint = currentSectionType,
                    leadingAnswer = leadingAns,
                    lines = mutableListOf(rest)
                )
            } else if (currentBlock != null) {
                currentBlock.lines.add(line)
            } else {
                if (line.length >= 6 && !line.startsWith("姓名") && !line.startsWith("班級") && !line.startsWith("座號")) {
                    currentBlock = RawQuestionBlock(
                        number = null,
                        sectionHint = currentSectionType,
                        leadingAnswer = "",
                        lines = mutableListOf(line)
                    )
                }
            }
        }
        currentBlock?.let { blocks.add(it) }

        val drafts = blocks.mapIndexedNotNull { idx, block ->
            val qNum = block.number ?: (idx + 1)
            convertBlockToDraft(block, qNum, answerKeyMap[qNum]?.answer)
        }

        val matchedCount = if (answerKeyMap.isNotEmpty()) {
            drafts.count { it.originalNumber in answerKeyMap && it.correctAnswer.isNotBlank() }
        } else {
            0
        }

        return ParsedExamResult(
            suggestedTitle = title,
            suggestedSubject = subject,
            questions = drafts,
            matchedAnswerKeyCount = matchedCount
        )
    }

    private fun detectSectionHeader(line: String): QuestionType? {
        if (line.length > 45) return null
        val looksLikeHeader = sectionHeaderPrefixRegex.containsMatchIn(line) ||
            line.endsWith("題") || line.contains("每題") || line.contains("共") || line.length <= 10
        if (!looksLikeHeader) return null
        return when {
            sectionTfRegex.containsMatchIn(line) -> QuestionType.TRUE_FALSE
            sectionMultiRegex.containsMatchIn(line) -> QuestionType.MULTI_SELECT
            sectionMcRegex.containsMatchIn(line) -> QuestionType.MULTIPLE_CHOICE
            sectionFillRegex.containsMatchIn(line) -> QuestionType.FILL_IN_BLANK
            sectionEssayRegex.containsMatchIn(line) -> QuestionType.SHORT_ANSWER
            else -> null
        }
    }

    private fun isLikelySubOption(line: String, current: RawQuestionBlock?): Boolean {
        if (current == null) return false
        return line.startsWith("(") && current.lines.size == 1 &&
            (current.sectionHint == QuestionType.MULTIPLE_CHOICE || current.sectionHint == QuestionType.MULTI_SELECT) &&
            Regex("""^\([1-5]\)\s*""").containsMatchIn(line)
    }

    private fun convertBlockToDraft(block: RawQuestionBlock, qNum: Int, keyAnswer: String?): QuestionDraft? {
        var promptLines = mutableListOf<String>()
        val options = mutableListOf<String>()
        var answer = block.leadingAnswer
        var explanation = ""
        var inlineTypeHint: QuestionType? = null

        for (rawLine in block.lines) {
            if (exportedBoilerplateRegex.matches(rawLine)) continue

            val expMatch = inlineExplanationRegex.find(rawLine)
            if (expMatch != null) {
                explanation = expMatch.groupValues[1].trim()
                continue
            }

            val ansMatch = inlineAnswerRegex.find(rawLine)
            if (ansMatch != null) {
                val extracted = ansMatch.groupValues[1].trim()
                if (extracted != "無") answer = extracted
                continue
            }

            val inlineOptions = extractInlineOptions(rawLine)
            if (inlineOptions.size >= 2) {
                val firstOptIdx = rawLine.indexOfFirstOptionMarker()
                if (firstOptIdx > 0) {
                    val stemPart = rawLine.substring(0, firstOptIdx).trim()
                    if (stemPart.isNotEmpty()) promptLines.add(stemPart)
                }
                options.addAll(inlineOptions)
                continue
            }

            val optMatch = optionLineRegex.matchEntire(rawLine)
            if (optMatch != null) {
                options.add(optMatch.groupValues[2].trim())
                continue
            }

            val numOptMatch = numericOptionLineRegex.matchEntire(rawLine)
            if (numOptMatch != null && promptLines.isNotEmpty()) {
                options.add(numOptMatch.groupValues[2].trim())
                continue
            }

            promptLines.add(rawLine)
        }

        var prompt = promptLines.joinToString("\n").trim()
        if (prompt.isEmpty()) return null

        val typeTagMatch = inlineTypeTagRegex.find(prompt)
        if (typeTagMatch != null) {
            inlineTypeHint = QuestionType.fromString(typeTagMatch.groupValues[1])
            prompt = prompt.removeRange(typeTagMatch.range).trim()
        }

        val promptLeadingMatch = leadingBracketAnswerRegex.find(prompt)
        if (promptLeadingMatch != null && answer.isBlank()) {
            answer = promptLeadingMatch.groupValues[1].trim()
            prompt = prompt.removeRange(promptLeadingMatch.range).trim()
        }

        val trailingAnsMatch = Regex("""(?:【?參考答案】?|【?答案】?|【?解答】?|Ans\.?)\s*[:：]\s*(.+)""", RegexOption.IGNORE_CASE).find(prompt)
        if (trailingAnsMatch != null) {
            if (answer.isBlank()) answer = trailingAnsMatch.groupValues[1].trim().trimEnd(')', '）')
            prompt = prompt.substring(0, trailingAnsMatch.range.first).trim().trimEnd('(', '（')
        }

        if (answer.isBlank() && !keyAnswer.isNullOrBlank()) {
            answer = keyAnswer.trim()
        }

        val type = inlineTypeHint?.let { hinted ->
            if (hinted == QuestionType.MULTIPLE_CHOICE && isMultiLetterAnswer(answer)) {
                QuestionType.MULTI_SELECT
            } else {
                hinted
            }
        } ?: inferQuestionType(
            sectionHint = block.sectionHint,
            prompt = prompt,
            options = options,
            rawAnswer = answer
        )

        val normalizedAnswer = normalizeAnswerForType(type, answer)
        val keywords = if (type == QuestionType.FILL_IN_BLANK || type == QuestionType.SHORT_ANSWER) {
            extractKeywords(normalizedAnswer)
        } else {
            emptyList()
        }

        return QuestionDraft(
            type = type,
            prompt = prompt,
            options = if (type.hasOptions) options else emptyList(),
            correctAnswer = normalizedAnswer,
            keywords = keywords,
            explanation = explanation,
            answerSource = if (normalizedAnswer.isNotBlank()) AnswerSource.ORIGINAL else AnswerSource.NONE,
            originalNumber = block.number ?: qNum
        )
    }

    private fun extractInlineOptions(line: String): List<String> {
        val alphaMarkerRegex = Regex("""[（(]?([A-Ea-e])[）).、．]\s*""")
        val alphaMatches = alphaMarkerRegex.findAll(line).toList()
        if (alphaMatches.size >= 2 && alphaMatches.first().groupValues[1].uppercase() == "A") {
            return sliceOptionsFromMatches(line, alphaMatches)
        }
        val numMarkerRegex = Regex("""[（(]([1-5])[）)]\s*""")
        val numMatches = numMarkerRegex.findAll(line).toList()
        if (numMatches.size >= 2 && numMatches.first().groupValues[1] == "1") {
            return sliceOptionsFromMatches(line, numMatches)
        }
        return emptyList()
    }

    private fun sliceOptionsFromMatches(line: String, matches: List<MatchResult>): List<String> {
        val result = mutableListOf<String>()
        for (i in matches.indices) {
            val start = matches[i].range.last + 1
            val end = if (i + 1 < matches.size) matches[i + 1].range.first else line.length
            val text = line.substring(start, end).trim()
            if (text.isNotEmpty()) result.add(text)
        }
        return result
    }

    private fun String.indexOfFirstOptionMarker(): Int {
        val alpha = Regex("""[（(]?A[）).、．]\s*""").find(this)
        if (alpha != null) return alpha.range.first
        val num = Regex("""[（(]1[）)]\s*""").find(this)
        return num?.range?.first ?: -1
    }

    private fun inferQuestionType(
        sectionHint: QuestionType?,
        prompt: String,
        options: List<String>,
        rawAnswer: String
    ): QuestionType {
        if (options.size >= 2) {
            if (sectionHint == QuestionType.MULTI_SELECT ||
                inlineMultiCueRegex.containsMatchIn(prompt) ||
                isMultiLetterAnswer(rawAnswer)
            ) {
                return QuestionType.MULTI_SELECT
            }
            return QuestionType.MULTIPLE_CHOICE
        }
        if (sectionHint != null) return sectionHint

        val ansUpper = rawAnswer.trim().uppercase()
        if (ansUpper in setOf("O", "X", "○", "╳", "✓", "✗", "對", "錯", "是", "否", "TRUE", "FALSE", "T", "F")) {
            return QuestionType.TRUE_FALSE
        }
        if (blankMarkerRegex.containsMatchIn(prompt)) {
            return QuestionType.FILL_IN_BLANK
        }
        if (prompt.startsWith("（") && prompt.contains("）") && prompt.indexOf("）") <= 4) {
            return QuestionType.TRUE_FALSE
        }
        return QuestionType.SHORT_ANSWER
    }

    fun normalizeAnswerForType(type: QuestionType, rawAnswer: String): String {
        val trimmed = normalizeFullWidthAlphaNum(rawAnswer).trim()
        if (trimmed.isEmpty()) return ""
        return when (type) {
            QuestionType.TRUE_FALSE -> {
                when (trimmed.uppercase()) {
                    "O", "○", "✓", "√", "對", "是", "正確", "TRUE", "T", "YES" -> "O"
                    "X", "╳", "✗", "×", "錯", "否", "錯誤", "FALSE", "F", "NO" -> "X"
                    else -> trimmed
                }
            }
            QuestionType.MULTIPLE_CHOICE -> {
                val letter = Regex("""[A-Fa-f]""").find(trimmed)?.value?.uppercase()
                letter ?: when (trimmed) {
                    "1" -> "A"
                    "2" -> "B"
                    "3" -> "C"
                    "4" -> "D"
                    "5" -> "E"
                    else -> trimmed
                }
            }
            QuestionType.MULTI_SELECT -> {
                val alphaLetters = Regex("""[A-Fa-f]""").findAll(trimmed)
                    .map { it.value.uppercase() }
                    .distinct()
                    .sorted()
                    .toList()
                if (alphaLetters.isNotEmpty()) {
                    alphaLetters.joinToString(",")
                } else {
                    val digitLetters = Regex("""[1-5]""").findAll(trimmed)
                        .map { ('A' + (it.value.toInt() - 1)).toString() }
                        .distinct()
                        .sorted()
                        .toList()
                    if (digitLetters.isNotEmpty()) digitLetters.joinToString(",") else trimmed
                }
            }
            QuestionType.FILL_IN_BLANK, QuestionType.SHORT_ANSWER -> trimmed
        }
    }

    private fun extractKeywords(answer: String): List<String> {
        if (answer.isBlank()) return emptyList()
        return answer.split(Regex("""[,，、;；\s]+"""))
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()
            .take(8)
    }

    private fun detectSubject(text: String): String {
        val sample = text.take(500)
        return when {
            sample.contains("英文") || sample.contains("English", ignoreCase = true) -> "英文"
            sample.contains("數學") || sample.contains("方程式") || sample.contains("幾何") -> "數學"
            sample.contains("國文") || sample.contains("成語") || sample.contains("修辭") -> "國文"
            sample.contains("歷史") || sample.contains("地理") || sample.contains("公民") -> "社會"
            sample.contains("自然") || sample.contains("物理") || sample.contains("化學") || sample.contains("生物") -> "自然科學"
            sample.contains("程式") || sample.contains("電腦") || sample.contains("資料結構") -> "資訊科技"
            else -> "一般科目"
        }
    }

    private data class RawQuestionBlock(
        val number: Int?,
        val sectionHint: QuestionType?,
        val leadingAnswer: String,
        val lines: MutableList<String>
    )
}
