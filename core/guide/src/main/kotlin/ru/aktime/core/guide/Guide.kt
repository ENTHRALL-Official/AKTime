package ru.aktime.core.guide

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.ZoneId

val guideTopics = linkedMapOf(
    "schedule" to "Расписание и замены", "exams" to "Сессия и долги",
    "practice" to "Практика", "projects" to "Курсовые и дипломы",
    "support" to "Стипендии и поддержка", "dorm" to "Общежитие",
    "forms" to "Справки и обращения", "campus" to "Корпуса и доступность",
    "work" to "Работа", "digital" to "Пропуск и сервисы", "app" to "Помощь по AKTime"
)

@Serializable
data class GuideAnswer(
    val id: String, val topicId: String, val title: String, val answer: String,
    val steps: List<String>, val keywords: String, val scope: String, val documentId: String,
    val sourceTitle: String, val sourceUrl: String, val url: String, val publisher: String,
    val type: String, val section: String, val revision: String, val checked: String, val expires: String,
    val version: String, val checksum: String, val contact: String = "", val phone: String = "",
    val address: String = "", val page: Int = 0, val form: Boolean = false,
    val stale: Boolean = false, val warning: String = "", val favorite: Boolean = false,
    val recent: Long = 0, val saved: Boolean = false, val savedOriginal: Boolean = false, val archived: Boolean = false,
    val verified: String = "", val related: List<String> = emptyList(),
    val actionIds: List<String> = emptyList(), val yearEnd: String = ""
) {
    val official get() = topicId != "app"
    fun needsReview(today: LocalDate): Boolean =
        official && (stale || today.toString() > expires || (yearEnd.isNotBlank() && today.toString() > yearEnd))
}

@Serializable
data class GuideRoom(val number: String, val building: String, val floor: String,
    val address: String, val purpose: String, val documentId: String = "objects")

interface GuideRepository {
    val answers: Flow<List<GuideAnswer>>
    val rooms: Flow<List<GuideRoom>>
    suspend fun visit(id: String)
    suspend fun favorite(id: String)
    suspend fun save(id: String)
    suspend fun refresh(documentId: String): Boolean
    suspend fun download(documentId: String): android.net.Uri
    suspend fun local(documentId: String): android.net.Uri?
}

internal val moscow: ZoneId = ZoneId.of("Europe/Moscow")

private val aliases = mapOf(
    "общаг" to "общежити", "хвост" to "пересдач", "долг" to "пересдач",
    "задолжен" to "пересдач", "стипух" to "стипенди", "стип" to "стипенди",
    "зачетк" to "зачет", "курсач" to "курсов", "студак" to "студенческ",
    "вкр" to "диплом", "скуд" to "пропуск", "сесс" to "экзамен", "матпом" to "материальн"
)
private val delimiters = Regex("[^а-яa-z0-9]+")
private val endings = Regex("(иями|ями|ыми|ами|ого|ему|ому|ыми|иях|ией|ий|ую|ый|ые|ая|ях|ах|ов|ам|ом|ам|ой|ие|им|ев|ия|ию|ии|ей|ы|и|а|у|ю|е|я)$")
private val ignored = setOf("в","из","на","со","при","или","и","как","что","где","ли","по","за","к","об","для","о","с","мне","это","у","от","найти","нужно","не")
internal fun words(text: String): List<String> = text.lowercase().replace('ё','е')
    .replace(Regex("не[ -]+сдал[аи]?"),"пересдача")
    .split(delimiters).filter { it.isNotBlank() && it !in ignored }
    .map { word ->
        aliases.entries.firstOrNull { word.startsWith(it.key) }?.value
            ?: if (word.length > 4) word.replace(endings,"") else word
    }.distinct()

private fun similar(first: String, second: String): Boolean {
    if (first.length < 4 || kotlin.math.abs(first.length - second.length) > 1) return false
    val a = if (first.length >= second.length) first else second
    val b = if (first.length >= second.length) second else first
    val i = b.indices.firstOrNull { a[it] != b[it] } ?: return true
    return if (a.length == b.length) {
        a.substring(i + 1) == b.substring(i + 1) ||
            (i + 1 < a.length && a[i] == b[i+1] && a[i+1] == b[i] && a.substring(i+2) == b.substring(i+2))
    } else a.substring(i+1) == b.substring(i)
}

class GuideSearch(answers: List<GuideAnswer>) {
    private val corpus = answers.map { a ->
        Triple(a, words(a.title + " " + a.keywords), words(a.answer + " " + guideTopics[a.topicId] + " " + a.contact))
    }
    fun find(query: String): List<GuideAnswer> {
        val q = words(query.take(180))
        if (q.isEmpty()) return if (query.isBlank()) corpus.map { it.first } else emptyList()
        return corpus.mapNotNull { (a, titles, body) ->
            var score = 0
            for (word in q) {
                score += when {
                    word in titles -> 10
                    titles.any { it.startsWith(word) || (it.length >= 4 && word.startsWith(it)) } -> 7
                    titles.any { similar(word,it) } -> 5
                    body.any { it.startsWith(word) } -> 2
                    else -> 0
                }
            }
            if (score == 0) null else a to score
        }.sortedByDescending { it.second }.map { it.first }
    }
}
