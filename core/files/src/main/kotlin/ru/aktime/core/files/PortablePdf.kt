package ru.aktime.core.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.DeflaterOutputStream

/**
 * Small PDF 1.7 writer for the two AKTime exports. The same font is used to measure and
 * print text. Identity-H and ToUnicode keep Cyrillic searchable in independent readers.
 * Input is emitted only as hexadecimal UTF-16 codes, never as PDF instructions.
 */
internal class PortablePdf(private val context: Context) {
    private val objects = mutableListOf<ByteArray>()
    private val pages = mutableListOf<StringBuilder>()
    private val pictures = mutableMapOf<Int,Int>()
    private val widths = sortedMapOf<Int,Int>()

    init { repeat(8) { objects.add(ByteArray(0)) } }
    private fun number(v: Float) = (v * 100).toInt().div(100.0).toString()
    private fun hex(n: Int) = n.toString(16).padStart(4,'0')
    private fun bytes(s: String) = s.toByteArray(Charsets.US_ASCII)
    private fun stream(data: ByteArray, fields: String = "", compress: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        val content = if (compress) {
            val buffer = ByteArrayOutputStream()
            DeflaterOutputStream(buffer).use { it.write(data) }
            buffer.toByteArray()
        } else data
        out.write(bytes("<< /Length ${content.size} $fields ${if (compress) "/Filter /FlateDecode" else ""} >>\nstream\n"))
        out.write(content)
        out.write(bytes("\nendstream"))
        return out.toByteArray()
    }

    fun page() { pages.add(StringBuilder()) }
    fun text(value: String, x: Float, baseline: Float, pen: Paint) {
        val data = buildString {
            for (ch in value) {
                widths.getOrPut(ch.code) { (pen.measureText(ch.toString()) * 1000 / pen.textSize).toInt() }
                append(hex(ch.code))
            }
        }
        pages.last().append("BT /F1 ${number(pen.textSize)} Tf ${number(x)} ${number(842f-baseline)} Td <$data> Tj ET\n")
    }
    fun box(x: Float,y: Float,width: Float,height: Float) {
        pages.last().append("q 0.58 G 0.45 w ${number(x)} ${number(842f-y-height)} ${number(width)} ${number(height)} re S Q\n")
    }
    fun photo(image: Bitmap,x: Float,y: Float,width: Float,height: Float) {
        val data = ByteArrayOutputStream()
        check(image.compress(Bitmap.CompressFormat.JPEG,85,data))
        objects.add(stream(data.toByteArray(),"/Type /XObject /Subtype /Image /Width ${image.width} /Height ${image.height} " +
            "/BitsPerComponent 8 /ColorSpace /DeviceRGB /Filter /DCTDecode",false))
        pictures[pages.lastIndex]=objects.size
        pages.last().append("q ${number(width)} 0 0 ${number(height)} ${number(x)} ${number(842f-y-height)} cm /Photo Do Q\n")
    }

    // Noto Sans contains a standard Unicode BMP cmap, TrueType format 4.
    private fun glyphMap(font:ByteArray):ByteArray {
        val b=ByteBuffer.wrap(font)
        fun u(at:Int)=b.getShort(at).toInt() and 65535
        val table=(0 until u(4)).map {12+it*16}.first { b.getInt(it)==0x636d6170 }
        val cmap=b.getInt(table+8)
        val map=(0 until u(cmap+2)).map { cmap+b.getInt(cmap+8+it*8) }.first { u(it)==4 }
        val segments=u(map+6)/2
        val ends=map+14
        val starts=ends+segments*2+2
        val deltas=starts+segments*2
        val ranges=deltas+segments*2
        val out=ByteBuffer.allocate(65536*2)
        for (code in widths.keys) {
            val i=(0 until segments).firstOrNull { code in u(starts+it*2)..u(ends+it*2) } ?: continue
            val off=ranges+i*2
            val gid=if(u(off)==0) code else u(off+u(off)+2*(code-u(starts+i*2)))
            if (gid!=0) out.putShort(code*2,(gid+u(deltas+i*2)).toShort())
        }
        return out.array()
    }

    fun writeTo(out: OutputStream) {
        val font = context.assets.open("NotoSans-Regular.ttf").use { it.readBytes() }
        val unicode = buildString {
            append("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n")
            append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n")
            append("/CMapName /AkUnicode def\n/CMapType 2 def\n1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n")
            widths.keys.chunked(96).forEach { group ->
                append("${group.size} beginbfchar\n")
                for (n in group) append("<${hex(n)}> <${hex(n)}>\n")
                append("endbfchar\n")
            }
            append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend")
        }
        val list=mutableListOf<Int>()
        pages.forEachIndexed { index, page ->
            objects.add(stream(bytes(page.toString())))
            val photo = pictures[index]?.let { "/XObject << /Photo $it 0 R >>" }.orEmpty()
            objects.add(bytes("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R >> $photo >> /Contents ${objects.size} 0 R >>"))
            list.add(objects.size)
        }
        objects[0]=bytes("<< /Type /Catalog /Pages 2 0 R >>")
        objects[1]=bytes("<< /Type /Pages /Count ${pages.size} /Kids [${list.joinToString(" ") { "$it 0 R" }}] >>")
        objects[2]=bytes("<< /Type /Font /Subtype /Type0 /BaseFont /NotoSans /Encoding /Identity-H /DescendantFonts [4 0 R] /ToUnicode 8 0 R >>")
        val widthArray=widths.entries.joinToString(" ") { "${it.key} [${it.value}]" }
        objects[3]=bytes("<< /Type /Font /Subtype /CIDFontType2 /BaseFont /NotoSans /CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> /FontDescriptor 5 0 R /CIDToGIDMap 7 0 R /W [$widthArray] >>")
        objects[4]=bytes("<< /Type /FontDescriptor /FontName /NotoSans /Flags 32 /FontBBox [-621 -389 2800 1067] /ItalicAngle 0 /Ascent 1069 /Descent -293 /CapHeight 714 /StemV 80 /FontFile2 6 0 R >>")
        objects[5]=stream(font,"/Length1 ${font.size}")
        objects[6]=stream(glyphMap(font))
        objects[7]=stream(bytes(unicode))
        var pos=0L
        fun put(data: ByteArray) { out.write(data);pos+=data.size }
        put(bytes("%PDF-1.7\n"))
        val offsets=objects.mapIndexed { i,data ->
            val start=pos
            put(bytes("${i+1} 0 obj\n"))
            put(data)
            put(bytes("\nendobj\n"))
            start
        }
        val xref=pos
        put(bytes("xref\n0 ${objects.size+1}\n0000000000 65535 f \n"))
        offsets.forEach { put(bytes(it.toString().padStart(10,'0')+" 00000 n \n")) }
        put(bytes("trailer\n<< /Size ${objects.size+1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n"))
    }
    fun clear() { objects.clear(); pages.clear() }
}
