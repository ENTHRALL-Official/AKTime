package ru.aktime.core.files

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Подстановка в проверенный бланк «Технический отчёт» АКТ.
 * Контрольная сумма фиксирует именно версию разметки. При иной редакции
 * остаётся ручное заполнение оригинала в справочнике, без догадок о полях.
 */
internal const val REPORT_REVISION = "0c835469c9cb47403b2ee8696cf383f9d65d3bd1b9fdc3a5acaace75643e47bb"

data class CoverFields(val org:String, val specialty:String, val group:String, val module:String)

internal fun fillCover(bytes:ByteArray, fields:CoverFields):ByteArray {
    require(MessageDigest.getInstance("SHA-256").digest(bytes).hex()==REPORT_REVISION) {
        "Редакция бланка изменилась. Заполните оригинал из справочника."
    }
    require(fields.module.matches(Regex("[0-9]{2}"))) { "Укажите две цифры после ПМ." }
    val out=ByteArrayOutputStream()
    ZipOutputStream(out).use { output ->
        ZipInputStream(bytes.inputStream()).use { input ->
            while(true) {
                val e=input.nextEntry ?: break
                output.putNextEntry(ZipEntry(e.name))
                if(e.name=="word/document.xml") {
                    val xml=input.readBytes().decodeToString()
                    output.write(coverXml(xml,fields).toByteArray())
                } else input.copyTo(output)
                output.closeEntry()
            }
        }
    }
    return out.toByteArray()
}

private fun coverXml(xml:String, fields:CoverFields):String {
    fun addRun(cell:String, text:String):String {
        val where=cell.lastIndexOf("</w:p>")
        check(where>=0)
        val escaped=text.trim().filterNot { it.isISOControl() }.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
        val value="<w:r><w:rPr><w:sz w:val=\"22\"/></w:rPr><w:t>$escaped</w:t></w:r>"
        return cell.take(where)+value+cell.drop(where)
    }
    val beginning=xml.indexOf("по ПМ.")
    val code=xml.indexOf("<w:t>__</w:t>",beginning)
    check(beginning>=0 && code>beginning)
    val typed=xml.take(code)+xml.drop(code).replaceFirst("<w:t>__</w:t>","<w:t>${fields.module}</w:t>")
    var table=-1
    return Regex("""<w:tbl\b.*?</w:tbl>""",RegexOption.DOT_MATCHES_ALL).replace(typed) { t ->
        table++
        var row=-1
        Regex("""<w:tr\b.*?</w:tr>""",RegexOption.DOT_MATCHES_ALL).replace(t.value) { r ->
            row++
            var col=-1
            Regex("""<w:tc\b.*?</w:tc>""",RegexOption.DOT_MATCHES_ALL).replace(r.value) { c ->
                col++
                when {
                    table==0 && row==0 && col==0 -> addRun(c.value,fields.org)
                    table==0 && row==1 && col==0 -> addRun(c.value,fields.specialty)
                    table==1 && row==0 && col==1 -> addRun(c.value,fields.group)
                    else -> c.value
                }
            }
        }
    }
}

suspend fun exportCover(context:Context, source:Uri, destination:Uri, fields:CoverFields) = withContext(Dispatchers.IO) {
    val original=requireNotNull(context.contentResolver.openInputStream(source)).use { it.limited(2_000_000) }
    val draft=fillCover(original,fields)
    requireNotNull(context.contentResolver.openOutputStream(destination)).use { it.write(draft) }
}
