package ru.aktime.core.files

import android.content.Context
import android.graphics.Typeface
import android.graphics.Color
import android.graphics.Paint

import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class Entry(val date: String, val work: String, val duration: String, val signature: String,
                 val comment: String = "", val photo: String = "") {
    fun cells() = listOf(date, listOf(work,comment).filter { it.isNotBlank() }.joinToString("\n"),duration,signature)
}
data class Paper(val title: String, val lines: List<String>, val rows: List<Entry> = emptyList())
private val headers = listOf("Дата", "Работа и замечания", "Время", "Подпись")
private fun String.xml() = filter { it >= ' ' || it == '\n' || it == '\t' }
    .replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;")
private fun para(value: String, large: Boolean = false): String =
    value.split('\n').joinToString("") { line ->
        "<w:p><w:r>" + (if (large) "<w:rPr><w:b/><w:sz w:val=\"32\"/></w:rPr>" else "") +
            "<w:t xml:space=\"preserve\">${line.xml()}</w:t></w:r></w:p>"
    }
private fun table(rows: List<Entry>): String {
    if (rows.isEmpty()) return ""
    val widths = listOf(1580,4560,1280,1750)
    val edges = listOf("top","bottom","left","right","insideH","insideV")
        .joinToString("") { "<w:$it w:val=\"single\" w:sz=\"4\" w:color=\"999999\"/>" }
    return buildString {
        append("<w:tbl><w:tblPr><w:tblBorders>$edges</w:tblBorders></w:tblPr><w:tblGrid>")
        widths.forEach { append("<w:gridCol w:w=\"$it\"/>") }
        append("</w:tblGrid>")
        (listOf(headers)+rows.map { it.cells() }).forEachIndexed { i, cells ->
            append("<w:tr>")
            if (i == 0) append("<w:trPr><w:tblHeader/></w:trPr>")
            cells.forEachIndexed { j, text ->
                append("<w:tc><w:tcPr><w:tcW w:w=\"${widths[j]}\" w:type=\"dxa\"/></w:tcPr>${para(text)}</w:tc>")
            }
            append("</w:tr>")
        }
        append("</w:tbl>")
    }
}

private const val REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val RELS = "http://schemas.openxmlformats.org/package/2006/relationships"
private const val DRAW = "http://schemas.openxmlformats.org/drawingml/2006"
private const val MAIN = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"

fun writeDocx(context: Context, paper: Paper, target: OutputStream) {
    ZipOutputStream(target).use { zip ->
        fun part(path: String, xml: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(xml.toByteArray())
            zip.closeEntry()
        }
        part("[Content_Types].xml","""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
            <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
            <Default Extension="xml" ContentType="application/xml"/><Default Extension="jpg" ContentType="image/jpeg"/>
            <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
        part("_rels/.rels","""<Relationships xmlns="$RELS"><Relationship Id="rId1" Type="$REL/officeDocument" Target="word/document.xml"/></Relationships>""")
        val links = StringBuilder()
        val body = buildString {
            append(para(paper.title,true))
            paper.lines.forEach { append(para(it)) }
            append(table(paper.rows))
            paper.rows.filter { it.photo.isNotBlank() }.forEachIndexed { i, row ->
                val n = i+1
                val b = bitmap(localFile(context,row.photo),1200)
                val factor = minOf(5100000.0/b.width,6500000.0/b.height)
                val w = (b.width*factor).toInt()
                val h = (b.height*factor).toInt()
                try {
                    zip.putNextEntry(ZipEntry("word/media/$n.jpg"))
                    check(b.compress(android.graphics.Bitmap.CompressFormat.JPEG,85,zip))
                    zip.closeEntry()
                } finally { b.recycle() }
                links.append("""<Relationship Id="rId$n" Type="$REL/image" Target="media/$n.jpg"/>""")
                append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                append(para("Фото · ${row.date}",true))
                append("""<w:p><w:r><w:drawing><wp:inline><wp:extent cx="$w" cy="$h"/><wp:docPr id="$n" name="Фото $n"/>
                    <a:graphic><a:graphicData uri="$DRAW/picture"><pic:pic>
                    <pic:nvPicPr><pic:cNvPr id="$n" name="$n.jpg"/><pic:cNvPicPr/></pic:nvPicPr>
                    <pic:blipFill><a:blip r:embed="rId$n"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>
                    <pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$w" cy="$h"/></a:xfrm>
                    <a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>
                    </pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>""")
            }
        }
        part("word/_rels/document.xml.rels","""<Relationships xmlns="$RELS">$links</Relationships>""")
        part("word/document.xml","""<w:document xmlns:w="$MAIN" xmlns:r="$REL" xmlns:a="$DRAW/main"
            xmlns:pic="$DRAW/picture" xmlns:wp="$DRAW/wordprocessingDrawing"><w:body>$body
            <w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1260" w:right="1260" w:bottom="1260" w:left="1260"/></w:sectPr>
            </w:body></w:document>""")
    }
}

private fun Paint.lines(value: String, width: Float): List<String> = value.split('\n').flatMap { line ->
    buildList {
        var offset = 0
        while (offset < line.length) {
            var end = offset + breakText(line,offset,line.length,true,width,null).coerceAtLeast(1)
            if (end < line.length) {
                val space = line.lastIndexOf(' ',end)
                if (space > offset) end = space
            }
            add(line.substring(offset,end))
            offset = end
            while (offset < line.length && line[offset] == ' ') offset++
        }
    }
}

fun writePdf(context: Context, paper: Paper, target: OutputStream) {
    val pdf = PortablePdf(context)
    try {
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.BLACK; typeface = Typeface.createFromAsset(context.assets,"NotoSans-Regular.ttf") }
        var number = 0
        var y = 0f
        fun next() {
            pdf.page()
            number++
            pdf.text(number.toString(),535f,812f,pen)
            y = 48f
        }
        run {
            next()
            fun text(value: String, size: Float) {
                pen.textSize = size
                for (line in pen.lines(value,505f)) {
                    if (y + size + 6 > 788) next()
                    pdf.text(line,45f,y+size,pen)
                    y += size+5
                }
                y += 6
            }
            text(paper.title,18f)
            paper.lines.forEach { text(it,12f) }
            val widths = listOf(86f,245f,74f,100f)
            pen.textSize = 10f
            fun stripe(cells: List<String>) {
                var x = 45f
                widths.forEachIndexed { i, width ->
                    pdf.box(x,y,width,20f)
                    pdf.text(cells[i],x+4,y+14,pen)
                    x += width
                }
                y += 20
            }
            if (paper.rows.isNotEmpty()) {
                if (y > 740) next()
                stripe(headers)
            }
            for (row in paper.rows) {
                val columns = row.cells().mapIndexed { i,cell -> pen.lines(cell,widths[i]-9f) }
                val count = columns.maxOf { it.size }
                if (count <= 35 && y + count*20 > 788) { next(); stripe(headers) }
                repeat(count) { i ->
                    if (y > 768) { next(); stripe(headers) }
                    stripe(columns.map { it.getOrNull(i).orEmpty() })
                }
            }
            for (row in paper.rows.filter { it.photo.isNotBlank() }) {
                next()
                text("Фото · ${row.date}",14f)
                val b = bitmap(localFile(context,row.photo),1350)
                try {
                    val scale = minOf(505f/b.width,675f/b.height)
                    pdf.photo(b,45f,y,b.width*scale,b.height*scale)
                } finally { b.recycle() }
            }
        }
        pdf.writeTo(target)
    } finally { pdf.clear() }
}
