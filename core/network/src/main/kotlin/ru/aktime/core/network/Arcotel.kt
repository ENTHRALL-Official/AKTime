package ru.aktime.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import ru.aktime.core.model.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

interface ScheduleSource {
    suspend fun catalog(): List<CatalogItem>
    suspend fun week(group: String, monday: LocalDate): Week
}

class Arcotel : ScheduleSource {
    private val client = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build()
    private val base = "https://arcotel.ru/studentam/raspisanie-i-grafiki/raspisanie-zanyatiy-studentov-ochnoy-i-vecherney-form-obucheniya".toHttpUrl()

    private suspend fun download(url: okhttp3.HttpUrl): String = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder().url(url)
            .header("User-Agent", "AKTime/1.0 (Android; student timetable)")
            .header("Accept", "text/html").header("Accept-Language", "ru").build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val body = try {
                    response.use {
                        if (!it.isSuccessful) throw IOException("HTTP " + it.code)
                        it.body.string()
                    }
                } catch (e: IOException) {
                    continuation.resumeWithException(e)
                    return
                }
                continuation.resume(body)
            }
        })
    }

    override suspend fun catalog() = withContext(Dispatchers.IO) {
        ArcotelParser.catalog(download(base))
    }

    override suspend fun week(group: String, monday: LocalDate) = withContext(Dispatchers.IO) {
        val url = base.newBuilder().addQueryParameter("group", group)
            .addQueryParameter("date", monday.toString()).build()
        ArcotelParser.week(download(url), group, monday)
    }
}

object ArcotelParser {
    private val datePattern = DateTimeFormatter.ofPattern("dd.MM")
    private val header = Regex("""(неч[её]тная|ч[её]тная)\s+неделя\s*\((\d+)\)""", RegexOption.IGNORE_CASE)

    fun catalog(html: String): List<CatalogItem> {
        val doc = Jsoup.parse(html)
        require(doc.selectFirst(".vt234") == null) { "Filtered catalog" }
        fun items(suffix: String) = doc.select("div.vt255$suffix > a.vt256$suffix[data-i][data-nm]").map {
            CatalogItem(it.attr("data-i"), it.attr("data-nm").trim(), suffix.isNotEmpty())
        }.filter { it.name.isNotBlank() && it.id.isNotEmpty() }.distinctBy { it.id }
        val groups = items("")
        val programs = items("_op")
        require(groups.isNotEmpty() && programs.isNotEmpty()) { "Missing catalog" }
        return groups + programs
    }

    fun week(html: String, group: String, monday: LocalDate): Week {
        require(monday == monday.monday())
        val doc = Jsoup.parse(html)
        val period = requireNotNull(doc.selectFirst(".vt234")).text()
        val match = requireNotNull(header.find(period))
        fun link(id: String) = doc.selectFirst("#rasp-$id")?.attr("href")?.let {
            val url = "https://arcotel.ru/".toHttpUrl().resolve(it) ?: error("Invalid link")
            require(url.queryParameter("group") == group)
            url.queryParameter("date")?.also { date ->
                require(LocalDate.parse(date) == monday.plusWeeks(if (id == "prev") -1 else 1))
            }
        }
        val prev = link("prev")
        val next = link("next")
        val lessons = mutableListOf<Lesson>()
        val noLessons = doc.selectFirst(".vt236 h1")?.text()?.contains("Занятий для выбранной группы не найдено", true) == true
        if (!noLessons) {
            val days = doc.select(".vt244.vt244a .vt237[data-i]").associateBy { it.attr("data-i").toInt() }
            require(days.keys == (1..6).toSet())
            val rows = doc.select(".vt244b > .vt244")
            require(rows.isNotEmpty())
            for ((i, day) in days) {
                val date = monday.plusDays(i - 1L)
                require(day.ownText().trim() == date.format(datePattern) && day.select(".vt238").text().isNotBlank())
                for (row in rows) {
                    val raw = row.select(".vt239 > .vt283").text()
                    val number = if (raw == "-") 0 else raw.toInt().also { require(it > 0) }
                    val cell = requireNotNull(row.selectFirst(".vt239.rasp-day.rasp-day$i"))
                    val blocks = cell.select(".vt258")
                    require(blocks.isNotEmpty() || cell.text().isBlank()) { "Unknown lesson markup" }
                    blocks.forEach { lessons += parse(it, date, number) }
                }
            }
            require(lessons.isNotEmpty()) { "Unrecognized empty table" }
        } else require(prev != null || next != null)
        return Week(group, monday.toString(), match.groupValues[2].toInt(),
            !match.groupValues[1].startsWith("не", true), period, prev, next, lessons)
    }

    private fun parse(node: Element, date: LocalDate, number: Int): Lesson {
        val raw = node.select(".vt240").text()
        val (subject, subgroup) = parseSubject(raw)
        require(subject.isNotBlank())
        val place = node.select(".vt242").text().replaceFirst(Regex("""(?i)^ауд\.?\s*:?\s*"""), "")
        val kind = node.select(".vt243").text().ifEmpty {
            when {
                node.selectFirst(".vt243a") != null -> "Лекция"
                node.selectFirst(".vt243b") != null -> "Практические занятия"
                else -> ""
            }
        }
        return Lesson(date.toString(), number, raw, subject, subgroup, node.select(".vt241").text(),
            place.substringBefore(';').trim(), place.substringAfter(';', "").trim(), kind)
    }
}
